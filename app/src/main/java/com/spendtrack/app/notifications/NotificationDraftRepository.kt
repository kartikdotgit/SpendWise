package com.spendtrack.app.notifications

import android.content.Context
import androidx.room.withTransaction
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.ListenerEventLogEntity
import com.spendtrack.app.data.local.MerchantRuleEntity
import com.spendtrack.app.data.local.MutedSenderRuleEntity
import com.spendtrack.app.data.local.PendingTransactionDao
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.nullIfBlank
import com.spendtrack.app.sync.smartDeleteMerchantRule
import com.spendtrack.app.sync.upsertSyncedMerchantRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Collections
import java.util.WeakHashMap

sealed class CaptureResult {
    data class Created(val draft: PendingTransactionEntity) : CaptureResult()
    data class Merged(
        val draft: PendingTransactionEntity,
        val shouldUpdateNotification: Boolean
    ) : CaptureResult()
    data class DeduplicatedNoChange(val draft: PendingTransactionEntity) : CaptureResult()
    data class Ignored(val reason: RejectionReason, val detail: String) : CaptureResult()
}

sealed class ApproveResult {
    data class Approved(val transactionId: Long, val draft: PendingTransactionEntity) : ApproveResult()
    data object AlreadyHandled : ApproveResult()
    data class NeedsAttention(val reason: String) : ApproveResult()
}

data class SandboxTestResult(
    val isParsed: Boolean,
    val rejectionReason: RejectionReason? = null,
    val rejectionDetail: String = "",
    val amountBigDecimal: BigDecimal? = null,
    val amountPaise: Long? = null,
    val type: TransactionType? = null,
    val cleanedMerchant: String? = null,
    val matchedAccount: AccountEntity? = null,
    val destinationAccount: AccountEntity? = null,
    val suggestedCategory: CategoryEntity? = null,
    val categoryMatchSource: CategoryMatchSource = CategoryMatchSource.NONE,
    val utrOrRef: String? = null,
)

/**
 * Coordinates offline notification ingestion, atomic multi-source fusion via [DraftFusionEngine],
 * two-tier auto-categorization, learning-loop updates, sender muting, and draft approval.
 */
class NotificationDraftRepository(
    private val database: SpendTrackDatabase,
    private val dictionary: KeywordDictionary = KeywordDictionary.load(null),
    private val financeRepository: FinanceRepository = FinanceRepository(database),
    private val selfTransferNamesProvider: () -> Set<String> = { emptySet() },
    private val onEmailPreviewMissing: () -> Unit = {},
) {
    constructor(context: Context, database: SpendTrackDatabase) : this(
        database = database,
        dictionary = KeywordDictionary.load(context),
        financeRepository = FinanceRepository(database),
        selfTransferNamesProvider = { NotificationAutoDraftPreferences.getSelfTransferNames(context) },
        onEmailPreviewMissing = { NotificationAutoDraftPreferences.setEmailPreviewMissingDetected(context, true) },
    )

    private val categoryMatcher = MerchantCategoryMatcher(dictionary)
    private val ingestMutex: Mutex = mutexForDatabase(database)

    val pendingDrafts: Flow<List<PendingTransactionEntity>> =
        database.pendingTransactions().observeByStatus(PendingTransactionStatus.PENDING)

    val pendingCount: Flow<Int> = database.pendingTransactions().observePendingCount()

    val mutedRules: Flow<List<MutedSenderRuleEntity>> = database.mutedSenderRules().observeAll()

    val merchantRules: Flow<List<MerchantRuleEntity>> = database.merchantRules().observeAll()

    val recentListenerEvents: Flow<List<ListenerEventLogEntity>> =
        database.listenerEventLogs().observeRecent(MAX_LISTENER_EVENTS)

    suspend fun getRecentListenerEvents(): List<ListenerEventLogEntity> =
        database.listenerEventLogs().getRecent(MAX_LISTENER_EVENTS)

    suspend fun recordListenerEvent(
        packageName: String,
        outcomeReason: String,
        timestamp: Long = System.currentTimeMillis()
    ) = ingestMutex.withLock {
        recordListenerEventUnlocked(packageName, outcomeReason, timestamp)
    }

    internal suspend fun recordListenerEventUnlocked(
        packageName: String,
        outcomeReason: String,
        timestamp: Long = System.currentTimeMillis()
    ) {
        database.withTransaction {
            val dao = database.listenerEventLogs()
            dao.insert(
                ListenerEventLogEntity(
                    timestamp = timestamp,
                    packageName = packageName,
                    outcomeReason = outcomeReason
                )
            )
            dao.trimToLatest(MAX_LISTENER_EVENTS)
        }
    }

    internal suspend fun <T> withIngestionLock(block: suspend () -> T): T =
        ingestMutex.withLock { block() }

    suspend fun clearListenerEvents() {
        database.listenerEventLogs().clear()
    }

    suspend fun ingestNotification(
        input: CapturedNotificationInput,
        checkPackageAllowlist: Boolean = true,
        isPackageEnabledInSettings: Boolean = true,
        customAllowlistedPackages: Set<String> = emptySet(),
        selfTransferNames: Set<String> = selfTransferNamesProvider(),
        onAfterPersist: (suspend (CaptureResult) -> Unit)? = null,
    ): CaptureResult = ingestMutex.withLock {
        val result = ingestNotificationUnlocked(
            input = input,
            checkPackageAllowlist = checkPackageAllowlist,
            isPackageEnabledInSettings = isPackageEnabledInSettings,
            customAllowlistedPackages = customAllowlistedPackages,
            selfTransferNames = selfTransferNames,
        )
        onAfterPersist?.invoke(result)
        result
    }

    internal suspend fun ingestNotificationUnlocked(
        input: CapturedNotificationInput,
        checkPackageAllowlist: Boolean = true,
        isPackageEnabledInSettings: Boolean = true,
        customAllowlistedPackages: Set<String> = emptySet(),
        selfTransferNames: Set<String> = selfTransferNamesProvider(),
    ): CaptureResult {
        if (checkPackageAllowlist && !AllowlistedApps.isAllowlisted(input.sourcePackage, customAllowlistedPackages)) {
            return CaptureResult.Ignored(
                RejectionReason.NON_ALLOWLISTED_PACKAGE,
                "Package ${input.sourcePackage} is not allowlisted"
            )
        }
        if (!isPackageEnabledInSettings) {
            return CaptureResult.Ignored(
                RejectionReason.APP_DISABLED_IN_SETTINGS,
                "${AllowlistedApps.displayName(input.sourcePackage)} is disabled in Auto-Draft settings"
            )
        }

        var missingPreviewTriggered = false
        val result = database.withTransaction {
            val accounts = database.accounts().observeAll().first()
            val signal = parseToSignal(
                input = input,
                accounts = accounts,
                checkPackageAllowlist = checkPackageAllowlist,
                customAllowlistedPackages = customAllowlistedPackages,
                selfTransferNames = selfTransferNames,
                onMissingPreview = { missingPreviewTriggered = true },
            ) ?: return@withTransaction lastIgnoredResultFor(
                input = input,
                accounts = accounts,
                checkPackageAllowlist = checkPackageAllowlist,
                customAllowlistedPackages = customAllowlistedPackages,
                selfTransferNames = selfTransferNames,
            )

            // Check muted sender/keyword rules before staging or fusing a draft
            val mutedList = database.mutedSenderRules().getAll()
            val matchedMute = findMatchingMuteRule(input, signal.merchantName, mutedList)
            if (matchedMute != null) {
                return@withTransaction CaptureResult.Ignored(
                    RejectionReason.MUTED_BY_USER_RULE,
                    "Muted rule: ${matchedMute.keyword.ifBlank { AllowlistedApps.displayName(matchedMute.sourcePackage) }}"
                )
            }

            val categories = database.categories().observeAll().first()
            val pendingDao = database.pendingTransactions()
            val incomingRef = SignalNormalization.normalizeUpiReference(signal.upiReference)
            val referenceCandidates = if (incomingRef != null) {
                pendingDao.findByReferenceInWindow(
                    amountPaise = signal.amountPaise,
                    upiReference = incomingRef,
                    minPostedAt = signal.eventTimestampMs - DraftFusionEngine.TIER1_REFERENCE_WINDOW_MS,
                    maxPostedAt = signal.eventTimestampMs + DraftFusionEngine.TIER1_REFERENCE_WINDOW_MS,
                )
            } else {
                emptyList()
            }
            val fuzzyCandidates = pendingDao.findFusionCandidatesInWindow(
                amountPaise = signal.amountPaise,
                type = signal.transactionType,
                minPostedAt = signal.eventTimestampMs - DraftFusionEngine.TIER2_FUZZY_WINDOW_MS,
                maxPostedAt = signal.eventTimestampMs + DraftFusionEngine.TIER2_FUZZY_WINDOW_MS,
            )
            val pairedTransferCandidates = if (signal.transactionType != TransactionType.TRANSFER) {
                pendingDao.findFusionCandidatesInWindow(
                    amountPaise = signal.amountPaise,
                    type = TransactionType.TRANSFER,
                    minPostedAt = signal.eventTimestampMs - DraftFusionEngine.TIER2_FUZZY_WINDOW_MS,
                    maxPostedAt = signal.eventTimestampMs + DraftFusionEngine.TIER2_FUZZY_WINDOW_MS,
                )
            } else {
                emptyList()
            }
            val oppositeType = if (
                signal.transactionType == TransactionType.EXPENSE ||
                (signal.transactionType == TransactionType.TRANSFER && signal.isDebitLeg && signal.destinationAccountId == null)
            ) {
                TransactionType.INCOME
            } else {
                TransactionType.EXPENSE
            }
            val oppositeWindowMs = if (incomingRef != null) {
                DraftFusionEngine.TIER1_REFERENCE_WINDOW_MS
            } else {
                DraftFusionEngine.TIER2_FUZZY_WINDOW_MS
            }
            val oppositeLegCandidates = pendingDao.findOppositeLegTransferCandidates(
                amountPaise = signal.amountPaise,
                oppositeType = oppositeType,
                minPostedAt = signal.eventTimestampMs - oppositeWindowMs,
                maxPostedAt = signal.eventTimestampMs + oppositeWindowMs,
            )

            val decision = DraftFusionEngine.fuse(
                incoming = signal,
                referenceCandidates = referenceCandidates,
                fuzzyCandidates = fuzzyCandidates,
                pairedTransferCandidates = pairedTransferCandidates,
                oppositeLegCandidates = oppositeLegCandidates,
                accounts = accounts,
                categories = categories,
                selfTransferNames = selfTransferNames,
                resolveCategorySuggestion = { merchant, raw, type ->
                    categoryMatcher.resolveSuggestion(
                        merchantName = merchant,
                        rawText = raw,
                        type = type,
                        categories = categories,
                        merchantRuleDao = database.merchantRules()
                    )
                },
                resolveFallbackCategorySuggestion = { merchant, raw, type ->
                    categoryMatcher.resolveSuggestion(
                        merchantName = merchant,
                        rawText = raw,
                        type = type,
                        categories = categories,
                        merchantRuleDao = database.merchantRules(),
                        skipTier1 = true
                    )
                },
                hasSavedMerchantRule = { merchant ->
                    val key = MerchantRuleNormalizer.normalizeKey(merchant)
                    key.isNotBlank() && database.merchantRules().getByMerchant(key) != null
                },
                nowMs = System.currentTimeMillis(),
            )

            val digest = snapshotDigest(input.sourcePackage, input.postedAt, input.preferredBody)
            when (decision) {
                is FusionDecision.NoChange -> {
                    val previous = decision.existing.withPrimarySnapshotDigest().withSnapshotDigest(digest)
                    if (previous != decision.existing) pendingDao.update(previous)
                    CaptureResult.DeduplicatedNoChange(previous)
                }
                is FusionDecision.UpdateExisting -> {
                    val existingDigests = decision.updated.snapshotDigests
                        ?: pendingDao.getById(decision.updated.id)?.withPrimarySnapshotDigest()?.snapshotDigests
                    val updated = decision.updated.copy(snapshotDigests = existingDigests).withSnapshotDigest(digest)
                    pendingDao.update(updated)
                    CaptureResult.Merged(
                        draft = updated,
                        shouldUpdateNotification = decision.shouldUpdateNotification &&
                            decision.updated.status == PendingTransactionStatus.PENDING
                    )
                }
                is FusionDecision.CreateNew -> {
                    if (hasUnbackedFinalizedTransaction(decision.entity, pendingDao)) {
                        CaptureResult.Ignored(
                            RejectionReason.ALREADY_FINALIZED,
                            "Matches recently finalized transaction"
                        )
                    } else {
                        val entity = decision.entity.withSnapshotDigest(digest)
                        val newId = pendingDao.insert(entity)
                        CaptureResult.Created(entity.copy(id = newId))
                    }
                }
            }
        }
        if (missingPreviewTriggered) {
            onEmailPreviewMissing()
        }
        return result
    }

    private suspend fun hasUnbackedFinalizedTransaction(
        candidate: PendingTransactionEntity,
        pendingDao: PendingTransactionDao,
    ): Boolean {
        val zone = ZoneId.systemDefault()
        val localDate = Instant.ofEpochMilli(candidate.postedAt).atZone(zone).toLocalDate()
        val eventEpochDay = localDate.toEpochDay()
        val startOfDayMs = localDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfDayMs = localDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val nearMidnightPrev = (candidate.postedAt - startOfDayMs) <= DraftFusionEngine.CROSS_APP_DEDUP_WINDOW_MS
        val nearMidnightNext = (endOfDayMs - candidate.postedAt) <= DraftFusionEngine.CROSS_APP_DEDUP_WINDOW_MS
        val candidateRef = SignalNormalization.normalizeUpiReference(candidate.upiReference ?: candidate.utrOrRef)
        val candidateTokens = significantMatchTokens(candidate.merchantName)

        val finalizedMatches = database.transactions()
            .getDateRange(eventEpochDay - 1L, eventEpochDay + 1L)
            .filter { tx ->
                val matchesBase = tx.amountPaise == candidate.amountPaise &&
                    tx.type == candidate.type &&
                    (tx.dateEpochDay == eventEpochDay ||
                        (nearMidnightPrev && tx.dateEpochDay == eventEpochDay - 1L) ||
                        (nearMidnightNext && tx.dateEpochDay == eventEpochDay + 1L)) &&
                    (candidate.matchedAccountId == null || tx.accountId == candidate.matchedAccountId) &&
                    (candidate.type != TransactionType.TRANSFER ||
                        candidate.destinationAccountId == null ||
                        tx.destinationAccountId == candidate.destinationAccountId)
                if (!matchesBase) return@filter false
                val refMatches = candidateRef != null && (
                    tx.externalHash?.equals(candidateRef, ignoreCase = true) == true ||
                        tx.description.contains(candidateRef, ignoreCase = true)
                    )
                val matchedTokens = significantMatchTokens(tx.description)
                val merchantMatches = candidateTokens.isNotEmpty() && matchedTokens.containsAll(candidateTokens)
                refMatches || merchantMatches
            }
        if (finalizedMatches.isEmpty()) return false

        val approvedDraftsInDayRange = pendingDao.findFusionCandidatesInWindow(
            amountPaise = candidate.amountPaise,
            type = candidate.type,
            minPostedAt = startOfDayMs - 24L * 60L * 60L * 1000L,
            maxPostedAt = endOfDayMs + 24L * 60L * 60L * 1000L,
        ).filter { it.status == PendingTransactionStatus.APPROVED }

        val finalizedByBucket = finalizedMatches.groupingBy { it.dateEpochDay to it.accountId }.eachCount()
        val approvedByBucket = approvedDraftsInDayRange.groupingBy { draft ->
            val draftDay = Instant.ofEpochMilli(draft.postedAt).atZone(zone).toLocalDate().toEpochDay()
            draftDay to draft.matchedAccountId
        }.eachCount()

        return finalizedByBucket.any { (bucket, txCount) ->
            txCount > (approvedByBucket[bucket] ?: 0)
        }
    }

    private fun significantMatchTokens(text: String): Set<String> =
        text.lowercase(java.util.Locale.ROOT)
            .split(merchantWordBoundary)
            .filter { it.length >= 3 && it !in FINALIZED_MATCH_STOPWORDS }
            .toSet()

    private fun parseToSignal(
        input: CapturedNotificationInput,
        accounts: List<AccountEntity>,
        checkPackageAllowlist: Boolean,
        customAllowlistedPackages: Set<String>,
        selfTransferNames: Set<String>,
        onMissingPreview: () -> Unit,
    ): ParsedTransactionSignal? {
        if (AllowlistedApps.isEmailApp(input.sourcePackage)) {
            return when (
                val outcome = EmailNotificationParser.parse(
                    input = input,
                    accounts = accounts,
                    checkPackageAllowlist = checkPackageAllowlist,
                    customAllowlistedPackages = customAllowlistedPackages,
                    selfTransferNames = selfTransferNames,
                )
            ) {
                is EmailParseOutcome.Parsed -> outcome.signal
                is EmailParseOutcome.MissingPreview -> {
                    onMissingPreview()
                    null
                }
                is EmailParseOutcome.Ignored -> null
            }
        }
        return when (
            val outcome = OfflineTransactionParser.parse(
                input = input,
                accounts = accounts,
                checkPackageAllowlist = checkPackageAllowlist,
                customAllowlistedPackages = customAllowlistedPackages,
                selfTransferNames = selfTransferNames,
            )
        ) {
            is ParseOutcome.Parsed -> outcome.transaction.toSignal()
            is ParseOutcome.Ignored -> null
        }
    }

    private fun lastIgnoredResultFor(
        input: CapturedNotificationInput,
        accounts: List<AccountEntity>,
        checkPackageAllowlist: Boolean,
        customAllowlistedPackages: Set<String>,
        selfTransferNames: Set<String>,
    ): CaptureResult.Ignored {
        if (AllowlistedApps.isEmailApp(input.sourcePackage)) {
            return when (
                val outcome = EmailNotificationParser.parse(
                    input = input,
                    accounts = accounts,
                    checkPackageAllowlist = checkPackageAllowlist,
                    customAllowlistedPackages = customAllowlistedPackages,
                    selfTransferNames = selfTransferNames,
                )
            ) {
                is EmailParseOutcome.Ignored -> CaptureResult.Ignored(outcome.reason, outcome.detail)
                is EmailParseOutcome.MissingPreview -> CaptureResult.Ignored(RejectionReason.NOT_A_TRANSACTION, outcome.detail)
                is EmailParseOutcome.Parsed -> CaptureResult.Ignored(RejectionReason.NOT_A_TRANSACTION, "")
            }
        }
        return when (
            val outcome = OfflineTransactionParser.parse(
                input = input,
                accounts = accounts,
                checkPackageAllowlist = checkPackageAllowlist,
                customAllowlistedPackages = customAllowlistedPackages,
                selfTransferNames = selfTransferNames,
            )
        ) {
            is ParseOutcome.Ignored -> CaptureResult.Ignored(outcome.reason, outcome.detail)
            is ParseOutcome.Parsed -> CaptureResult.Ignored(RejectionReason.NOT_A_TRANSACTION, "")
        }
    }

    /**
     * Strictly read-only sandbox evaluation used by Test Parser UI.
     * Never writes to pending_transactions, transactions, accounts, merchant_rules, or muted_sender_rules.
     */
    suspend fun evaluateSandbox(
        input: CapturedNotificationInput,
        checkPackageAllowlist: Boolean = true,
        isPackageEnabledInSettings: Boolean = true,
        customAllowlistedPackages: Set<String> = emptySet(),
        selfTransferNames: Set<String> = selfTransferNamesProvider(),
    ): SandboxTestResult {
        if (checkPackageAllowlist &&
            input.sourcePackage.isNotBlank() &&
            !AllowlistedApps.isAllowlisted(input.sourcePackage, customAllowlistedPackages)
        ) {
            return SandboxTestResult(
                isParsed = false,
                rejectionReason = RejectionReason.NON_ALLOWLISTED_PACKAGE,
                rejectionDetail = "Package ${input.sourcePackage} is not on the allowlist"
            )
        }
        if (!isPackageEnabledInSettings && input.sourcePackage.isNotBlank()) {
            return SandboxTestResult(
                isParsed = false,
                rejectionReason = RejectionReason.APP_DISABLED_IN_SETTINGS,
                rejectionDetail = "${AllowlistedApps.displayName(input.sourcePackage)} is currently toggled off"
            )
        }

        val accounts = database.accounts().observeAll().first()
        val signal = if (AllowlistedApps.isEmailApp(input.sourcePackage)) {
            when (
                val outcome = EmailNotificationParser.parse(
                    input = input,
                    accounts = accounts,
                    checkPackageAllowlist = checkPackageAllowlist,
                    customAllowlistedPackages = customAllowlistedPackages,
                    selfTransferNames = selfTransferNames,
                )
            ) {
                is EmailParseOutcome.Ignored -> return SandboxTestResult(
                    isParsed = false,
                    rejectionReason = outcome.reason,
                    rejectionDetail = outcome.detail
                )
                is EmailParseOutcome.MissingPreview -> return SandboxTestResult(
                    isParsed = false,
                    rejectionReason = RejectionReason.NOT_A_TRANSACTION,
                    rejectionDetail = outcome.detail
                )
                is EmailParseOutcome.Parsed -> outcome.signal
            }
        } else {
            when (
                val outcome = OfflineTransactionParser.parse(
                    input = input,
                    accounts = accounts,
                    checkPackageAllowlist = checkPackageAllowlist,
                    customAllowlistedPackages = customAllowlistedPackages,
                    selfTransferNames = selfTransferNames,
                )
            ) {
                is ParseOutcome.Ignored -> return SandboxTestResult(
                    isParsed = false,
                    rejectionReason = outcome.reason,
                    rejectionDetail = outcome.detail
                )
                is ParseOutcome.Parsed -> outcome.transaction.toSignal()
            }
        }

        val mutedList = database.mutedSenderRules().getAll()
        val matchedMute = findMatchingMuteRule(input, signal.merchantName, mutedList)
        if (matchedMute != null) {
            return SandboxTestResult(
                isParsed = false,
                rejectionReason = RejectionReason.MUTED_BY_USER_RULE,
                rejectionDetail = "Suppressed by muted rule \"${matchedMute.keyword}\""
            )
        }

        val categories = database.categories().observeAll().first()
        val suggestion = categoryMatcher.resolveSuggestion(
            merchantName = signal.merchantName,
            rawText = signal.rawText,
            type = signal.transactionType,
            categories = categories,
            merchantRuleDao = database.merchantRules()
        )
        val effectiveType = if (
            suggestion.source == CategoryMatchSource.LEARNED_RULE &&
            suggestion.learnedType == TransactionType.TRANSFER &&
            signal.transactionType == TransactionType.EXPENSE
        ) TransactionType.TRANSFER else signal.transactionType

        val matchedCategory = if (effectiveType == TransactionType.TRANSFER) {
            null
        } else {
            suggestion.categoryId?.let { id -> categories.firstOrNull { it.id == id } }
        }

        val matchedAccount = signal.resolvedAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
        val destinationAccount = signal.destinationAccountId?.let { id -> accounts.firstOrNull { it.id == id } }

        return SandboxTestResult(
            isParsed = true,
            amountBigDecimal = BigDecimal.valueOf(signal.amountPaise, 2),
            amountPaise = signal.amountPaise,
            type = effectiveType,
            cleanedMerchant = signal.merchantName,
            matchedAccount = matchedAccount,
            destinationAccount = destinationAccount,
            suggestedCategory = matchedCategory,
            categoryMatchSource = if (matchedCategory != null) suggestion.source else CategoryMatchSource.NONE,
            utrOrRef = signal.upiReference
        )
    }

    suspend fun updatePendingDraftEdits(
        draftId: Long,
        merchantName: String? = null,
        amountPaise: Long? = null,
        type: TransactionType? = null,
        matchedAccountId: Long? = null,
        destinationAccountId: Long? = null,
        suggestedCategoryId: Long? = null,
        updateMatchedAccount: Boolean = false,
        updateDestinationAccount: Boolean = false,
        updateSuggestedCategory: Boolean = false,
    ): PendingTransactionEntity? = ingestMutex.withLock {
        database.withTransaction {
            val pendingDao = database.pendingTransactions()
            val draft = pendingDao.getById(draftId) ?: return@withTransaction null
            if (draft.status != PendingTransactionStatus.PENDING) return@withTransaction draft
            val updated = draft.copy(
                merchantName = merchantName?.trim()?.ifBlank { draft.merchantName } ?: draft.merchantName,
                amountPaise = amountPaise ?: draft.amountPaise,
                type = type ?: draft.type,
                matchedAccountId = if (updateMatchedAccount) matchedAccountId else draft.matchedAccountId,
                destinationAccountId = if (updateDestinationAccount) destinationAccountId else draft.destinationAccountId,
                suggestedCategoryId = if (updateSuggestedCategory) suggestedCategoryId else draft.suggestedCategoryId,
                isUserEdited = true,
            )
            pendingDao.update(updated)
            updated
        }
    }

    suspend fun approveDraft(
        draftId: Long,
        fallbackDefaultAccountId: Long? = null,
        linkSettlementPersonId: Long? = null,
    ): ApproveResult = ingestMutex.withLock {
        approveDraftUnlocked(draftId, fallbackDefaultAccountId, linkSettlementPersonId)
    }

    internal suspend fun approveDraftUnlocked(
        draftId: Long,
        fallbackDefaultAccountId: Long?,
        linkSettlementPersonId: Long? = null,
    ): ApproveResult = database.withTransaction {
        val pendingDao = database.pendingTransactions()
        val draft = pendingDao.getById(draftId) ?: return@withTransaction ApproveResult.AlreadyHandled
        if (draft.status != PendingTransactionStatus.PENDING) {
            return@withTransaction ApproveResult.AlreadyHandled
        }
        if (linkSettlementPersonId != null && draft.type == TransactionType.TRANSFER) {
            return@withTransaction ApproveResult.NeedsAttention("Transfer drafts cannot be linked to a Personal Ledger settlement.")
        }

        val accounts = database.accounts().observeAll().first()
        val categories = database.categories().observeAll().first()

        val dateEpochDay = Instant.ofEpochMilli(draft.postedAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .toEpochDay()

        val description = draft.merchantName.ifBlank { draft.rawTitle.ifBlank { "Transaction" } }

        val resolvedAccount: AccountEntity
        val resolvedDestId: Long?
        val txEntity = if (draft.type == TransactionType.TRANSFER) {
            val fromAccount = draft.matchedAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
                ?: return@withTransaction ApproveResult.NeedsAttention("Select a source account before approving this transfer.")
            val destAccount = draft.destinationAccountId?.takeIf { dst -> dst != fromAccount.id }
                ?.let { dst -> accounts.firstOrNull { it.id == dst } }
                ?: return@withTransaction ApproveResult.NeedsAttention("Select a valid destination account before approving this transfer.")
            if (!SliceAccountPolicy.canReceiveTransaction(
                    target = destAccount,
                    type = TransactionType.TRANSFER,
                    sourceAccount = fromAccount,
                )
            ) {
                return@withTransaction ApproveResult.NeedsAttention(
                    "Slice Atom pockets can only receive transfers from your main Slice savings account."
                )
            }
            resolvedAccount = fromAccount
            resolvedDestId = destAccount.id
            val transferHash = buildNotificationExternalHash(
                accountSyncId = fromAccount.syncId,
                epochDay = dateEpochDay,
                amountPaise = draft.amountPaise,
                type = TransactionType.TRANSFER,
                candidateRefOrDesc = SignalNormalization.normalizeUpiReference(draft.upiReference ?: draft.utrOrRef) ?: description,
            )
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = description,
                amountPaise = draft.amountPaise,
                categoryId = 0L,
                accountId = fromAccount.id,
                destinationAccountId = destAccount.id,
                type = TransactionType.TRANSFER,
                recordAsIncome = true,
                externalHash = transferHash,
            )
        } else {
            resolvedAccount = draft.matchedAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
                ?: fallbackDefaultAccountId?.let { id -> accounts.firstOrNull { it.id == id && !it.isSliceAtom } }
                ?: accounts.firstOrNull { !it.isCreditCard && !it.isSliceAtom }
                ?: accounts.firstOrNull { !it.isSliceAtom }
                ?: return@withTransaction ApproveResult.NeedsAttention("Add or select an account before approving this draft.")
            if (!SliceAccountPolicy.canReceiveTransaction(
                    target = resolvedAccount,
                    type = draft.type,
                    isSystemInterest = false,
                )
            ) {
                return@withTransaction ApproveResult.NeedsAttention(
                    "Slice Atom pockets cannot receive external transactions. Edit this draft to select your main Slice savings account."
                )
            }
            resolvedDestId = draft.destinationAccountId
            val isIncome = draft.type == TransactionType.INCOME
            val suggestedCategory = draft.suggestedCategoryId?.let { catId ->
                categories.firstOrNull { it.id == catId && it.isIncomeCategory == isIncome && !it.isDisabled }
            }
            val resolvedCategory = suggestedCategory ?: resolveFallbackCategory(categories, isIncome)
            val txHash = buildNotificationExternalHash(
                accountSyncId = resolvedAccount.syncId,
                epochDay = dateEpochDay,
                amountPaise = draft.amountPaise,
                type = draft.type,
                candidateRefOrDesc = SignalNormalization.normalizeUpiReference(draft.upiReference ?: draft.utrOrRef) ?: description,
            )
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = description,
                amountPaise = draft.amountPaise,
                categoryId = resolvedCategory?.id ?: 0L,
                accountId = resolvedAccount.id,
                type = draft.type,
                recordAsIncome = if (isIncome) (resolvedCategory?.recordAsIncome ?: true) else true,
                externalHash = txHash,
            )
        }

        val txId = financeRepository.addTransaction(txEntity)
        if (linkSettlementPersonId != null) {
            financeRepository.linkTransactionToSettlement(
                transactionId = txId,
                personId = linkSettlementPersonId,
                excludeFromCalculations = true
            )
        }

        if (draft.type == TransactionType.TRANSFER) {
            upsertMerchantRule(description, categoryId = 0L, type = TransactionType.TRANSFER)
        } else if (draft.suggestedCategoryId != null && txEntity.categoryId == draft.suggestedCategoryId) {
            upsertMerchantRule(description, categoryId = txEntity.categoryId, type = draft.type)
        }

        val updatedDraft = draft.withPrimarySnapshotDigest().copy(
            status = PendingTransactionStatus.APPROVED,
            matchedAccountId = resolvedAccount.id,
            destinationAccountId = resolvedDestId,
        )
        pendingDao.update(updatedDraft)
        ApproveResult.Approved(txId, updatedDraft)
    }

    suspend fun approveDraftWithEditedTransaction(
        draftId: Long,
        editedTransaction: TransactionEntity,
        linkSettlementPersonId: Long? = null,
    ): ApproveResult = ingestMutex.withLock {
        database.withTransaction {
        val pendingDao = database.pendingTransactions()
        val draft = pendingDao.getById(draftId) ?: return@withTransaction ApproveResult.AlreadyHandled
        if (draft.status != PendingTransactionStatus.PENDING) {
            return@withTransaction ApproveResult.AlreadyHandled
        }
        if (linkSettlementPersonId != null && editedTransaction.type == TransactionType.TRANSFER) {
            return@withTransaction ApproveResult.NeedsAttention("Transfer drafts cannot be linked to a Personal Ledger settlement.")
        }

        val accounts = database.accounts().observeAll().first()
        val srcAccount = accounts.firstOrNull { it.id == editedTransaction.accountId }
        val dstAccount = editedTransaction.destinationAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
        if (editedTransaction.type == TransactionType.TRANSFER) {
            if (dstAccount != null && !SliceAccountPolicy.canReceiveTransaction(
                    target = dstAccount,
                    type = TransactionType.TRANSFER,
                    sourceAccount = srcAccount,
                )
            ) {
                return@withTransaction ApproveResult.NeedsAttention(
                    "Slice Atom pockets can only receive transfers from your main Slice savings account."
                )
            }
        } else if (srcAccount != null && !SliceAccountPolicy.canReceiveTransaction(
                target = srcAccount,
                type = editedTransaction.type,
                isSystemInterest = false,
            )
        ) {
            return@withTransaction ApproveResult.NeedsAttention(
                "Slice Atom pockets cannot receive external transactions."
            )
        }

        val editedHash = editedTransaction.externalHash.nullIfBlank() ?: buildNotificationExternalHash(
            accountSyncId = srcAccount?.syncId ?: editedTransaction.accountId.toString(),
            epochDay = editedTransaction.dateEpochDay,
            amountPaise = editedTransaction.amountPaise,
            type = editedTransaction.type,
            candidateRefOrDesc = SignalNormalization.normalizeUpiReference(draft.upiReference ?: draft.utrOrRef)
                ?: editedTransaction.description.ifBlank { draft.merchantName },
        )
        val txForInsert = if (linkSettlementPersonId != null) {
            editedTransaction.copy(
                id = 0L,
                isExcludedFromCalculations = false,
                keepInAccountBalance = false,
                externalHash = editedHash,
            )
        } else {
            editedTransaction.copy(id = 0L, externalHash = editedHash)
        }
        val txId = financeRepository.addTransaction(txForInsert)
        if (linkSettlementPersonId != null) {
            financeRepository.linkTransactionToSettlement(
                transactionId = txId,
                personId = linkSettlementPersonId,
                excludeFromCalculations = editedTransaction.isExcludedFromCalculations
            )
        }

        val editedMerchant = editedTransaction.description.trim()
        val chosenCatId = if (editedTransaction.type == TransactionType.TRANSFER) 0L else editedTransaction.categoryId
        if (editedMerchant.isNotBlank()) {
            upsertMerchantRule(editedMerchant, chosenCatId, editedTransaction.type)
        }
        val originalKey = MerchantRuleNormalizer.normalizeKey(draft.merchantName)
        val editedKey = MerchantRuleNormalizer.normalizeKey(editedMerchant)
        if (originalKey.isNotBlank() && originalKey != editedKey) {
            upsertMerchantRule(draft.merchantName, chosenCatId, editedTransaction.type)
        }

        val zone = ZoneId.systemDefault()
        val originalTime = Instant.ofEpochMilli(draft.postedAt).atZone(zone).toLocalTime()
        val editedPostedAt = LocalDate.ofEpochDay(editedTransaction.dateEpochDay)
            .atTime(originalTime).atZone(zone).toInstant().toEpochMilli()
        val updatedDraft = draft.withPrimarySnapshotDigest().copy(
            status = PendingTransactionStatus.APPROVED,
            postedAt = editedPostedAt,
            merchantName = editedMerchant.ifBlank { draft.merchantName },
            type = editedTransaction.type,
            amountPaise = editedTransaction.amountPaise,
            matchedAccountId = editedTransaction.accountId,
            destinationAccountId = editedTransaction.destinationAccountId,
            suggestedCategoryId = chosenCatId.takeIf { it > 0L },
            isUserEdited = true,
        )
        pendingDao.update(updatedDraft)
        ApproveResult.Approved(txId, updatedDraft)
        }
    }

    suspend fun dismissDraft(draftId: Long): Boolean = ingestMutex.withLock {
        dismissDraftUnlocked(draftId)
    }

    internal suspend fun dismissDraftUnlocked(draftId: Long): Boolean = database.withTransaction {
        val pendingDao = database.pendingTransactions()
        val draft = pendingDao.getById(draftId) ?: return@withTransaction false
        if (draft.status != PendingTransactionStatus.PENDING) return@withTransaction false
        pendingDao.update(
            draft.withPrimarySnapshotDigest().copy(
                rawTitle = "",
                rawText = "",
                status = PendingTransactionStatus.DISMISSED
            )
        )
        true
    }

    suspend fun ignoreSimilarAlerts(
        draftId: Long,
        keyword: String,
        sourcePackage: String? = null
    ): Boolean = ingestMutex.withLock {
        database.withTransaction {
        val cleanKeyword = keyword.trim()
        require(cleanKeyword.isNotBlank() || !sourcePackage.isNullOrBlank()) {
            "Provide a keyword or app to mute"
        }
        val existingRules = database.mutedSenderRules().getAll()
        val duplicateRule = existingRules.any {
            it.sourcePackage == sourcePackage && it.keyword.equals(cleanKeyword, ignoreCase = true)
        }
        if (!duplicateRule) {
            val label = when {
                cleanKeyword.isNotBlank() && !sourcePackage.isNullOrBlank() ->
                    "$cleanKeyword · ${AllowlistedApps.displayName(sourcePackage)}"
                cleanKeyword.isNotBlank() -> cleanKeyword
                else -> AllowlistedApps.displayName(sourcePackage)
            }
            database.mutedSenderRules().insert(
                MutedSenderRuleEntity(
                    sourcePackage = sourcePackage,
                    keyword = cleanKeyword,
                    displayLabel = label,
                    createdAt = System.currentTimeMillis()
                )
            )
        }
        val draft = database.pendingTransactions().getById(draftId)
        if (draft != null && draft.status == PendingTransactionStatus.PENDING) {
            database.pendingTransactions().update(
                draft.withPrimarySnapshotDigest().copy(
                    rawTitle = "",
                    rawText = "",
                    status = PendingTransactionStatus.DISMISSED
                )
            )
            true
        } else {
            false
        }
        }
    }

    suspend fun deleteMutedRule(rule: MutedSenderRuleEntity) {
        database.mutedSenderRules().deleteById(rule.id)
    }

    suspend fun deleteMerchantRule(rule: MerchantRuleEntity) {
        database.smartDeleteMerchantRule(rule)
    }

    private suspend fun upsertMerchantRule(
        merchantName: String,
        categoryId: Long,
        type: TransactionType
    ) {
        val key = MerchantRuleNormalizer.normalizeKey(merchantName)
        if (key.isBlank()) return
        database.upsertSyncedMerchantRule(
            normalizedMerchant = key,
            categoryId = categoryId,
            defaultType = type,
        )
    }

    suspend fun hasCapturedNotificationSnapshot(
        sourcePackage: String,
        postedAt: Long,
        rawText: String
    ): Boolean = ingestMutex.withLock {
        hasCapturedNotificationSnapshotUnlocked(sourcePackage, postedAt, rawText)
    }

    internal suspend fun hasCapturedNotificationSnapshotUnlocked(
        sourcePackage: String,
        postedAt: Long,
        rawText: String
    ): Boolean {
        val digest = snapshotDigest(sourcePackage, postedAt, rawText) ?: return false
        val pendingDao = database.pendingTransactions()
        return pendingDao.hasSnapshotDigest(digest) ||
            pendingDao.findExactSnapshots(sourcePackage, postedAt).any { entity ->
                snapshotDigest(sourcePackage, postedAt, primaryBodyBeforeMerge(entity.rawText)) == digest
            }
    }

    private fun PendingTransactionEntity.withPrimarySnapshotDigest(): PendingTransactionEntity =
        if (snapshotDigests != null) this else withSnapshotDigest(
            snapshotDigest(sourcePackage, postedAt, primaryBodyBeforeMerge(rawText))
        )

    private fun PendingTransactionEntity.withSnapshotDigest(digest: String?): PendingTransactionEntity {
        if (digest == null || snapshotDigests?.contains(digest) == true) return this
        return copy(snapshotDigests = listOfNotNull(snapshotDigests, digest).joinToString(","))
    }

    private fun snapshotDigest(sourcePackage: String, postedAt: Long, rawText: String): String? {
        val body = normalizeBodyForDedup(rawText)
        if (body.isBlank()) return null
        val snapshot = "$sourcePackage\u0000$postedAt\u0000$body"
        return sha256(snapshot)
    }

    private fun findMatchingMuteRule(
        input: CapturedNotificationInput,
        cleanedMerchant: String,
        rules: List<MutedSenderRuleEntity>
    ): MutedSenderRuleEntity? {
        if (rules.isEmpty()) return null
        val combined = OfflineTransactionParser.normalizeText(
            "${input.title}\n${input.preferredBody}\n$cleanedMerchant"
        )
        return rules.firstOrNull { rule ->
            val packageMatches = rule.sourcePackage == null || rule.sourcePackage == input.sourcePackage
            val keywordMatches = rule.keyword.isBlank() || combined.contains(rule.keyword, ignoreCase = true)
            packageMatches && keywordMatches
        }
    }

    private fun resolveFallbackCategory(categories: List<CategoryEntity>, isIncome: Boolean): CategoryEntity? {
        val matching = categories.filter { it.isIncomeCategory == isIncome && !it.isDisabled }
        return matching.firstOrNull { it.isSystemFallback }
            ?: matching.firstOrNull { it.name.equals(if (isIncome) "Transfer" else "Other", ignoreCase = true) }
            ?: matching.firstOrNull()
    }

    private fun primaryBodyBeforeMerge(rawText: String): String =
        rawText.substringBefore("\n\n--- Merged from ").trim()

    private fun normalizeBodyForDedup(rawText: String): String =
        OfflineTransactionParser.normalizeText(rawText)
            .trim()
            .replace(whitespace, " ")

    companion object {
        private val merchantWordBoundary = Regex("[^a-z0-9]+")
        private val whitespace = Regex("""\s+""")

        const val CROSS_APP_DEDUP_WINDOW_MS: Long = DraftFusionEngine.CROSS_APP_DEDUP_WINDOW_MS
        const val DUPLICATE_WINDOW_MS: Long = DraftFusionEngine.TIER2_FUZZY_WINDOW_MS
        const val SELF_TRANSFER_DEDUP_WINDOW_MS: Long = DraftFusionEngine.SELF_TRANSFER_DEDUP_WINDOW_MS
        const val SAME_PACKAGE_DEBOUNCE_WINDOW_MS: Long = DraftFusionEngine.SAME_PACKAGE_DEBOUNCE_WINDOW_MS
        const val UTR_APPROVED_WINDOW_MS: Long = DraftFusionEngine.TIER1_REFERENCE_WINDOW_MS
        const val MAX_LISTENER_EVENTS: Int = 20

        internal fun buildNotificationExternalHash(
            accountSyncId: String,
            epochDay: Long,
            amountPaise: Long,
            type: TransactionType,
            candidateRefOrDesc: String,
        ): String {
            val normalizedRefOrHash = candidateRefOrDesc
                .trim()
                .replace(whitespace, " ")
                .lowercase(java.util.Locale.ROOT)
            return "notif:$accountSyncId:$epochDay:$amountPaise:${type.name}:$normalizedRefOrHash"
        }

        internal suspend fun <T> withIngestionLock(database: SpendTrackDatabase, block: suspend () -> T): T =
            mutexForDatabase(database).withLock { block() }

        internal fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        private val FINALIZED_MATCH_STOPWORDS = setOf(
            "upi", "paid", "sent", "received", "payment", "transfer", "debited", "credited",
            "inr", "bank", "card", "account", "the", "and", "for", "from", "via", "purchase",
            "spent", "txn", "transaction", "cafe", "hotel", "store"
        )

        private val databaseMutexes = Collections.synchronizedMap(WeakHashMap<SpendTrackDatabase, Mutex>())

        private fun mutexForDatabase(db: SpendTrackDatabase): Mutex =
            synchronized(databaseMutexes) {
                databaseMutexes.getOrPut(db) { Mutex() }
            }
    }
}
