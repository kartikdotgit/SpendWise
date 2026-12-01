package com.spendtrack.app.notifications

import android.content.Context
import androidx.room.withTransaction
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.ListenerEventLogEntity
import com.spendtrack.app.data.local.MerchantRuleEntity
import com.spendtrack.app.data.local.MutedSenderRuleEntity
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.FinanceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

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
 * Coordinates offline notification ingestion, Phase 2 multi-alert duplicate merging,
 * two-tier auto-categorization, learning-loop updates, sender muting, and draft approval.
 */
class NotificationDraftRepository(
    private val database: SpendTrackDatabase,
    private val dictionary: KeywordDictionary = KeywordDictionary.load(null),
    private val financeRepository: FinanceRepository = FinanceRepository(database),
    private val selfTransferNamesProvider: () -> Set<String> = { emptySet() },
) {
    constructor(context: Context, database: SpendTrackDatabase) : this(
        database = database,
        dictionary = KeywordDictionary.load(context),
        financeRepository = FinanceRepository(database),
        selfTransferNamesProvider = { NotificationAutoDraftPreferences.getSelfTransferNames(context) },
    )

    private val categoryMatcher = MerchantCategoryMatcher(dictionary)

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

    suspend fun clearListenerEvents() {
        database.listenerEventLogs().clear()
    }

    suspend fun ingestNotification(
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

        val accounts = database.accounts().observeAll().first()
        val parsed = when (
            val outcome = OfflineTransactionParser.parse(
                input = input,
                accounts = accounts,
                checkPackageAllowlist = checkPackageAllowlist,
                customAllowlistedPackages = customAllowlistedPackages,
                selfTransferNames = selfTransferNames,
            )
        ) {
            is ParseOutcome.Ignored -> return CaptureResult.Ignored(outcome.reason, outcome.detail)
            is ParseOutcome.Parsed -> outcome.transaction
        }

        // Check muted sender/keyword rules before staging a draft
        val mutedList = database.mutedSenderRules().getAll()
        val matchedMute = findMatchingMuteRule(input, parsed.merchantName, mutedList)
        if (matchedMute != null) {
            return CaptureResult.Ignored(
                RejectionReason.MUTED_BY_USER_RULE,
                "Muted rule: ${matchedMute.keyword.ifBlank { AllowlistedApps.displayName(matchedMute.sourcePackage) }}"
            )
        }

        val categories = database.categories().observeAll().first()

        return database.withTransaction {
            val pendingDao = database.pendingTransactions()
            val duplicate = findDuplicateDraft(parsed)

            if (duplicate != null) {
                val incomingBodyNorm = normalizeBodyForDedup(parsed.rawText)
                val existingPrimaryNorm = normalizeBodyForDedup(primaryBodyBeforeMerge(duplicate.rawText))
                val isSamePackageRepost = duplicate.sourcePackage == parsed.sourcePackage &&
                    incomingBodyNorm.isNotEmpty() &&
                    (existingPrimaryNorm == incomingBodyNorm || duplicate.rawText.contains(parsed.rawText.trim()))
                val isCrossPackageApprovedDuplicateBody = duplicate.sourcePackage != parsed.sourcePackage &&
                    duplicate.status == PendingTransactionStatus.APPROVED &&
                    incomingBodyNorm.isNotEmpty() &&
                    duplicate.rawText.contains(parsed.rawText.trim())
                if (isSamePackageRepost || isCrossPackageApprovedDuplicateBody) {
                    return@withTransaction CaptureResult.DeduplicatedNoChange(duplicate)
                }

                val merged = mergeDraft(duplicate, parsed, categories)
                pendingDao.update(merged)
                return@withTransaction CaptureResult.Merged(
                    draft = merged,
                    shouldUpdateNotification = merged.status == PendingTransactionStatus.PENDING
                )
            }

            // Check opposite-leg self-transfer pairing before creating a new EXPENSE/INCOME/single-leg TRANSFER draft
            val oppositeLegPairing = findOppositeLegTransferMatch(
                parsed = parsed,
                accounts = accounts,
                selfTransferNames = selfTransferNames,
            )
            if (oppositeLegPairing != null) {
                val candidate = oppositeLegPairing.candidate
                if (candidate.status == PendingTransactionStatus.PENDING) {
                    val paired = pairIntoPendingTransferDraft(
                        existing = candidate,
                        incoming = parsed,
                        debitAccountId = oppositeLegPairing.debitAccountId,
                        creditAccountId = oppositeLegPairing.creditAccountId,
                    )
                    pendingDao.update(paired)
                    return@withTransaction CaptureResult.Merged(
                        draft = paired,
                        shouldUpdateNotification = true,
                    )
                } else if (candidate.status == PendingTransactionStatus.APPROVED) {
                    // Do not mutate an already-approved ledger entry; classify incoming leg as TRANSFER with From/To pre-filled
                    val incomingDraft = PendingTransactionEntity(
                        rawTitle = parsed.rawTitle,
                        rawText = parsed.rawText,
                        sourcePackage = parsed.sourcePackage,
                        postedAt = parsed.postedAt,
                        amountPaise = parsed.amountPaise,
                        type = TransactionType.TRANSFER,
                        merchantName = "Self Transfer",
                        matchedAccountId = oppositeLegPairing.debitAccountId,
                        destinationAccountId = oppositeLegPairing.creditAccountId,
                        suggestedCategoryId = null,
                        utrOrRef = parsed.utrOrRef,
                        status = PendingTransactionStatus.PENDING,
                        createdAt = System.currentTimeMillis(),
                    )
                    val newId = pendingDao.insert(incomingDraft)
                    return@withTransaction CaptureResult.Created(incomingDraft.copy(id = newId))
                }
            }

            val suggestion = categoryMatcher.resolveSuggestion(
                merchantName = parsed.merchantName,
                rawText = parsed.rawText,
                type = parsed.type,
                categories = categories,
                merchantRuleDao = database.merchantRules()
            )

            val effectiveType = if (
                suggestion.source == CategoryMatchSource.LEARNED_RULE &&
                suggestion.learnedType == TransactionType.TRANSFER &&
                parsed.type == TransactionType.EXPENSE
            ) {
                TransactionType.TRANSFER
            } else {
                parsed.type
            }

            val effectiveCategoryId = if (effectiveType == TransactionType.TRANSFER) {
                null
            } else if (suggestion.source == CategoryMatchSource.LEARNED_RULE &&
                suggestion.learnedType != null &&
                suggestion.learnedType != effectiveType
            ) {
                // Avoid applying an Expense learned category to an Income refund, etc.; fallback to Tier 2 for actual type
                categoryMatcher.resolveSuggestion(
                    merchantName = parsed.merchantName,
                    rawText = parsed.rawText,
                    type = effectiveType,
                    categories = categories,
                    merchantRuleDao = database.merchantRules(),
                    skipTier1 = true
                ).categoryId
            } else {
                suggestion.categoryId
            }

            val entity = PendingTransactionEntity(
                rawTitle = parsed.rawTitle,
                rawText = parsed.rawText,
                sourcePackage = parsed.sourcePackage,
                postedAt = parsed.postedAt,
                amountPaise = parsed.amountPaise,
                type = effectiveType,
                merchantName = parsed.merchantName,
                matchedAccountId = parsed.matchedAccountId,
                destinationAccountId = parsed.destinationAccountId,
                suggestedCategoryId = effectiveCategoryId,
                utrOrRef = parsed.utrOrRef,
                status = PendingTransactionStatus.PENDING,
                createdAt = System.currentTimeMillis()
            )
            val newId = pendingDao.insert(entity)
            CaptureResult.Created(entity.copy(id = newId))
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
        val parsed = when (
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
            is ParseOutcome.Parsed -> outcome.transaction
        }

        val mutedList = database.mutedSenderRules().getAll()
        val matchedMute = findMatchingMuteRule(input, parsed.merchantName, mutedList)
        if (matchedMute != null) {
            return SandboxTestResult(
                isParsed = false,
                rejectionReason = RejectionReason.MUTED_BY_USER_RULE,
                rejectionDetail = "Suppressed by muted rule \"${matchedMute.keyword}\""
            )
        }

        val categories = database.categories().observeAll().first()
        val suggestion = categoryMatcher.resolveSuggestion(
            merchantName = parsed.merchantName,
            rawText = parsed.rawText,
            type = parsed.type,
            categories = categories,
            merchantRuleDao = database.merchantRules()
        )
        val effectiveType = if (
            suggestion.source == CategoryMatchSource.LEARNED_RULE &&
            suggestion.learnedType == TransactionType.TRANSFER &&
            parsed.type == TransactionType.EXPENSE
        ) TransactionType.TRANSFER else parsed.type

        val matchedCategory = if (effectiveType == TransactionType.TRANSFER) {
            null
        } else {
            suggestion.categoryId?.let { id -> categories.firstOrNull { it.id == id } }
        }

        val matchedAccount = parsed.matchedAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
        val destinationAccount = parsed.destinationAccountId?.let { id -> accounts.firstOrNull { it.id == id } }

        return SandboxTestResult(
            isParsed = true,
            amountBigDecimal = parsed.amountBigDecimal,
            amountPaise = parsed.amountPaise,
            type = effectiveType,
            cleanedMerchant = parsed.merchantName,
            matchedAccount = matchedAccount,
            destinationAccount = destinationAccount,
            suggestedCategory = matchedCategory,
            categoryMatchSource = if (matchedCategory != null) suggestion.source else CategoryMatchSource.NONE,
            utrOrRef = parsed.utrOrRef
        )
    }

    suspend fun approveDraft(
        draftId: Long,
        fallbackDefaultAccountId: Long? = null,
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
            val destAccountId = draft.destinationAccountId?.takeIf { dst ->
                dst != fromAccount.id && accounts.any { it.id == dst }
            } ?: return@withTransaction ApproveResult.NeedsAttention("Select a valid destination account before approving this transfer.")
            resolvedAccount = fromAccount
            resolvedDestId = destAccountId
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = description,
                amountPaise = draft.amountPaise,
                categoryId = 0L,
                accountId = fromAccount.id,
                destinationAccountId = destAccountId,
                type = TransactionType.TRANSFER,
                recordAsIncome = true
            )
        } else {
            resolvedAccount = draft.matchedAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
                ?: fallbackDefaultAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
                ?: accounts.firstOrNull { !it.isCreditCard }
                ?: accounts.firstOrNull()
                ?: return@withTransaction ApproveResult.NeedsAttention("Add or select an account before approving this draft.")
            resolvedDestId = draft.destinationAccountId
            val isIncome = draft.type == TransactionType.INCOME
            val suggestedCategory = draft.suggestedCategoryId?.let { catId ->
                categories.firstOrNull { it.id == catId && it.isIncomeCategory == isIncome && !it.isDisabled }
            }
            val resolvedCategory = suggestedCategory ?: resolveFallbackCategory(categories, isIncome)
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = description,
                amountPaise = draft.amountPaise,
                categoryId = resolvedCategory?.id ?: 0L,
                accountId = resolvedAccount.id,
                type = draft.type,
                recordAsIncome = if (isIncome) (resolvedCategory?.recordAsIncome ?: true) else true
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

        val updatedDraft = draft.copy(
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
    ): ApproveResult = database.withTransaction {
        val pendingDao = database.pendingTransactions()
        val draft = pendingDao.getById(draftId) ?: return@withTransaction ApproveResult.AlreadyHandled
        if (draft.status != PendingTransactionStatus.PENDING) {
            return@withTransaction ApproveResult.AlreadyHandled
        }
        if (linkSettlementPersonId != null && editedTransaction.type == TransactionType.TRANSFER) {
            return@withTransaction ApproveResult.NeedsAttention("Transfer drafts cannot be linked to a Personal Ledger settlement.")
        }

        // When approving & linking in one step, ensure addTransaction records the real bank balance movement
        // once, and linkTransactionToSettlement applies the calculation exclusion without double-mutating balance.
        val txForInsert = if (linkSettlementPersonId != null) {
            editedTransaction.copy(id = 0L, isExcludedFromCalculations = false, keepInAccountBalance = false)
        } else {
            editedTransaction.copy(id = 0L)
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

        val updatedDraft = draft.copy(
            status = PendingTransactionStatus.APPROVED,
            merchantName = editedMerchant.ifBlank { draft.merchantName },
            type = editedTransaction.type,
            amountPaise = editedTransaction.amountPaise,
            matchedAccountId = editedTransaction.accountId,
            destinationAccountId = editedTransaction.destinationAccountId,
            suggestedCategoryId = chosenCatId.takeIf { it > 0L }
        )
        pendingDao.update(updatedDraft)
        ApproveResult.Approved(txId, updatedDraft)
    }

    suspend fun dismissDraft(draftId: Long): Boolean = database.withTransaction {
        val pendingDao = database.pendingTransactions()
        val draft = pendingDao.getById(draftId) ?: return@withTransaction false
        if (draft.status != PendingTransactionStatus.PENDING) return@withTransaction false
        pendingDao.update(
            draft.copy(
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
    ): Boolean = database.withTransaction {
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
                draft.copy(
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

    suspend fun deleteMutedRule(rule: MutedSenderRuleEntity) {
        database.mutedSenderRules().deleteById(rule.id)
    }

    suspend fun deleteMerchantRule(rule: MerchantRuleEntity) {
        database.merchantRules().delete(rule)
    }

    private suspend fun upsertMerchantRule(
        merchantName: String,
        categoryId: Long,
        type: TransactionType
    ) {
        val key = MerchantRuleNormalizer.normalizeKey(merchantName)
        if (key.isBlank()) return
        val existing = database.merchantRules().getByMerchant(key)
        val now = System.currentTimeMillis()
        database.merchantRules().upsert(
            MerchantRuleEntity(
                normalizedMerchant = key,
                categoryId = categoryId,
                defaultType = type,
                matchCount = (existing?.matchCount ?: 0) + 1,
                lastUpdatedAt = now
            )
        )
    }

    suspend fun hasCapturedNotificationSnapshot(
        sourcePackage: String,
        postedAt: Long,
        rawText: String
    ): Boolean {
        val incomingNorm = normalizeBodyForDedup(rawText)
        if (incomingNorm.isBlank()) return false
        return database.pendingTransactions()
            .findExactSnapshots(sourcePackage, postedAt)
            .any { entity ->
                normalizeBodyForDedup(primaryBodyBeforeMerge(entity.rawText)) == incomingNorm
            }
    }

    private data class OppositeLegTransferMatch(
        val candidate: PendingTransactionEntity,
        val debitAccountId: Long?,
        val creditAccountId: Long?,
    )

    private suspend fun findDuplicateDraft(parsed: ParsedNotificationTransaction): PendingTransactionEntity? {
        val dao = database.pendingTransactions()
        val incomingUtr = parsed.utrOrRef?.trim()?.takeIf { it.isNotBlank() }

        // 1. Both UTRs present and equal (case-insensitive) -> match within PENDING or 24h APPROVED window
        if (incomingUtr != null) {
            val byUtr = dao.findByUtr(incomingUtr)
            if (byUtr != null &&
                byUtr.amountPaise == parsed.amountPaise &&
                (
                    byUtr.status == PendingTransactionStatus.PENDING ||
                        abs(parsed.postedAt - byUtr.postedAt) <= UTR_APPROVED_WINDOW_MS
                    )
            ) {
                val isSameType = byUtr.type == parsed.type
                val isComplementarySingleLegTransfer = isSameType &&
                    byUtr.type == TransactionType.TRANSFER &&
                    isComplementaryTransferLegs(byUtr, parsed)
                val isReciprocalCrossPkg = byUtr.type == TransactionType.TRANSFER &&
                    parsed.type == TransactionType.TRANSFER &&
                    byUtr.sourcePackage != parsed.sourcePackage &&
                    abs(parsed.postedAt - byUtr.postedAt) <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
                    isReciprocalTransferPair(byUtr, parsed)
                val isLegOfAlreadyPairedTransfer = byUtr.type == TransactionType.TRANSFER &&
                    byUtr.matchedAccountId != null &&
                    byUtr.destinationAccountId != null &&
                    (matchesPairedTransferLeg(byUtr, parsed) || isReciprocalCrossPkg)

                if ((isSameType && !isComplementarySingleLegTransfer) || isLegOfAlreadyPairedTransfer) {
                    val samePackageOnApproved = byUtr.status == PendingTransactionStatus.APPROVED &&
                        byUtr.sourcePackage == parsed.sourcePackage
                    val isSameRepost = samePackageOnApproved &&
                        normalizeBodyForDedup(primaryBodyBeforeMerge(byUtr.rawText)) == normalizeBodyForDedup(parsed.rawText)
                    if (!samePackageOnApproved || isSameRepost) {
                        return byUtr
                    }
                }
            }
        }

        // 2. Inspect candidates in +/- 5 min window with same amount & type
        val candidates = dao.findCandidatesInWindow(
            amountPaise = parsed.amountPaise,
            type = parsed.type,
            minPostedAt = parsed.postedAt - DUPLICATE_WINDOW_MS,
            maxPostedAt = parsed.postedAt + DUPLICATE_WINDOW_MS
        )
        candidates.firstOrNull { candidate ->
            isCompatibleWindowCandidate(candidate, parsed, incomingUtr)
        }?.let { return it }

        // 3. Also check if incoming is a duplicate/3rd alert for an already-paired TRANSFER in the +/- 5 min window
        val pairedTransfers = dao.findCandidatesInWindow(
            amountPaise = parsed.amountPaise,
            type = TransactionType.TRANSFER,
            minPostedAt = parsed.postedAt - DUPLICATE_WINDOW_MS,
            maxPostedAt = parsed.postedAt + DUPLICATE_WINDOW_MS
        )
        return pairedTransfers.firstOrNull { candidate ->
            candidate.matchedAccountId != null &&
                candidate.destinationAccountId != null &&
                isUtrCompatible(candidate.utrOrRef, incomingUtr) &&
                (
                    matchesPairedTransferLeg(candidate, parsed) ||
                        (
                            parsed.type == TransactionType.TRANSFER &&
                                candidate.sourcePackage != parsed.sourcePackage &&
                                abs(candidate.postedAt - parsed.postedAt) <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
                                isReciprocalTransferPair(candidate, parsed)
                            )
                    ) &&
                !(candidate.status == PendingTransactionStatus.APPROVED && hasAlreadyMergedTransferLeg(candidate, parsed))
        }
    }

    private fun isReciprocalTransferPair(
        existing: PendingTransactionEntity,
        incoming: ParsedNotificationTransaction,
    ): Boolean {
        val eSrc = existing.matchedAccountId ?: return false
        val eDst = existing.destinationAccountId ?: return false
        val iSrc = incoming.matchedAccountId ?: return false
        val iDst = incoming.destinationAccountId ?: return false
        return eSrc != eDst && eSrc == iDst && eDst == iSrc
    }

    private fun hasAlreadyMergedTransferLeg(
        existing: PendingTransactionEntity,
        incoming: ParsedNotificationTransaction,
    ): Boolean {
        if (abs(existing.postedAt - incoming.postedAt) <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
            incoming.sourcePackage != existing.sourcePackage &&
            !hasAlreadyMergedFromPackage(existing, incoming.sourcePackage)
        ) {
            return false
        }
        // Within ±120s from shared SMS inbox (e.g. HDFC SMS + Slice SMS), check whether this exact alert leg/suffix was already captured
        if (abs(existing.postedAt - incoming.postedAt) <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
            incoming.sourcePackage == existing.sourcePackage &&
            incoming.matchedAccountId != existing.matchedAccountId
        ) {
            val primaryBody = normalizeBodyForDedup(primaryBodyBeforeMerge(existing.rawText))
            val incomingBody = normalizeBodyForDedup(incoming.rawText)
            val alreadyContainsBody = incomingBody.isNotBlank() && existing.rawText.contains(incoming.rawText.trim())
            val sameSuffixAlreadyPresent = incoming.extractedAccountSuffixes.isNotEmpty() &&
                incoming.extractedAccountSuffixes.any { suffix -> primaryBody.contains(suffix) }
            if (!alreadyContainsBody && !sameSuffixAlreadyPresent) {
                return false
            }
        }
        return hasAlreadyMergedFromPackage(existing, incoming.sourcePackage)
    }

    private fun isComplementaryTransferLegs(
        existing: PendingTransactionEntity,
        incoming: ParsedNotificationTransaction,
    ): Boolean {
        val existingDebitOnly = existing.matchedAccountId != null && existing.destinationAccountId == null
        val existingCreditOnly = existing.matchedAccountId == null && existing.destinationAccountId != null
        val incomingDebitOnly = incoming.isDebitLeg && incoming.matchedAccountId != null && incoming.destinationAccountId == null
        val incomingCreditOnly = incoming.isCreditLeg && incoming.matchedAccountId == null && incoming.destinationAccountId != null
        return (existingDebitOnly && incomingCreditOnly) || (existingCreditOnly && incomingDebitOnly)
    }

    private fun matchesPairedTransferLeg(
        paired: PendingTransactionEntity,
        incoming: ParsedNotificationTransaction,
    ): Boolean {
        return when (incoming.type) {
            TransactionType.EXPENSE -> incoming.matchedAccountId == null || incoming.matchedAccountId == paired.matchedAccountId
            TransactionType.INCOME -> incoming.matchedAccountId == null || incoming.matchedAccountId == paired.destinationAccountId
            TransactionType.TRANSFER -> {
                (incoming.matchedAccountId == null || incoming.matchedAccountId == paired.matchedAccountId) &&
                    (incoming.destinationAccountId == null || incoming.destinationAccountId == paired.destinationAccountId)
            }
        }
    }

    private fun isUtrCompatible(existingUtrRaw: String?, incomingUtrRaw: String?): Boolean {
        val existingUtr = existingUtrRaw?.trim()?.takeIf { it.isNotBlank() }
        val incomingUtr = incomingUtrRaw?.trim()?.takeIf { it.isNotBlank() }
        return existingUtr == null || incomingUtr == null || existingUtr.equals(incomingUtr, ignoreCase = true)
    }

    private suspend fun findOppositeLegTransferMatch(
        parsed: ParsedNotificationTransaction,
        accounts: List<AccountEntity>,
        selfTransferNames: Set<String>,
    ): OppositeLegTransferMatch? {
        val incomingIsDebitLeg = parsed.type == TransactionType.EXPENSE ||
            (parsed.type == TransactionType.TRANSFER && parsed.isDebitLeg && parsed.destinationAccountId == null)
        val incomingIsCreditLeg = parsed.type == TransactionType.INCOME ||
            (parsed.type == TransactionType.TRANSFER && parsed.isCreditLeg && parsed.matchedAccountId == null)
        if (!incomingIsDebitLeg && !incomingIsCreditLeg) return null

        val oppositeType = if (incomingIsDebitLeg) TransactionType.INCOME else TransactionType.EXPENSE
        val dao = database.pendingTransactions()
        val candidates = dao.findOppositeLegTransferCandidates(
            amountPaise = parsed.amountPaise,
            oppositeType = oppositeType,
            minPostedAt = parsed.postedAt - DUPLICATE_WINDOW_MS,
            maxPostedAt = parsed.postedAt + DUPLICATE_WINDOW_MS,
        )

        val incomingUtr = parsed.utrOrRef?.trim()?.takeIf { it.isNotBlank() }
        for (candidate in candidates) {
            val candidateMatchesOppositeDirection = if (incomingIsDebitLeg) {
                candidate.type == TransactionType.INCOME ||
                    (candidate.type == TransactionType.TRANSFER && candidate.matchedAccountId == null && candidate.destinationAccountId != null)
            } else {
                candidate.type == TransactionType.EXPENSE ||
                    (candidate.type == TransactionType.TRANSFER && candidate.matchedAccountId != null && candidate.destinationAccountId == null)
            }
            if (!candidateMatchesOppositeDirection) continue

            val debitAccountId: Long?
            val creditAccountId: Long?
            if (incomingIsDebitLeg) {
                debitAccountId = parsed.matchedAccountId
                creditAccountId = if (candidate.type == TransactionType.TRANSFER) {
                    candidate.destinationAccountId
                } else {
                    candidate.matchedAccountId
                }
            } else {
                debitAccountId = candidate.matchedAccountId
                creditAccountId = if (parsed.type == TransactionType.TRANSFER) {
                    parsed.destinationAccountId
                } else {
                    parsed.matchedAccountId
                }
            }

            // (a) Distinct non-null accounts, OR single known account when self-transfer signal is present without conflict
            val candidateHasSelfSignal = candidate.type == TransactionType.TRANSFER ||
                OfflineTransactionParser.matchesSelfTransferName(candidate.merchantName, selfTransferNames) ||
                OfflineTransactionParser.findOwnAccountInMerchantString(candidate.merchantName, accounts) != null
            val hasAnySelfSignal = parsed.hasSelfTransferCue || candidateHasSelfSignal

            val accountsQualify = when {
                debitAccountId != null && creditAccountId != null -> debitAccountId != creditAccountId
                debitAccountId != null || creditAccountId != null -> hasAnySelfSignal
                else -> false
            }
            if (!accountsQualify) continue

            // (b) UTR/Ref compatibility: conflicting UTRs NEVER pair
            val candidateUtr = candidate.utrOrRef?.trim()?.takeIf { it.isNotBlank() }
            if (incomingUtr != null && candidateUtr != null && !incomingUtr.equals(candidateUtr, ignoreCase = true)) {
                continue
            }

            // (c) Anti-false-positive gate: at least one of the 3 strong signals must hold
            val hasSharedUtr = incomingUtr != null && candidateUtr != null && incomingUtr.equals(candidateUtr, ignoreCase = true)
            val hasDistinctAccountSameCounterparty = debitAccountId != null &&
                creditAccountId != null &&
                debitAccountId != creditAccountId &&
                isMeaningfulMerchant(parsed.merchantName) &&
                isMeaningfulMerchant(candidate.merchantName) &&
                OfflineTransactionParser.normalizePersonTokens(parsed.merchantName) ==
                OfflineTransactionParser.normalizePersonTokens(candidate.merchantName)

            if (!hasSharedUtr && !hasAnySelfSignal && !hasDistinctAccountSameCounterparty) {
                continue
            }

            return OppositeLegTransferMatch(
                candidate = candidate,
                debitAccountId = debitAccountId,
                creditAccountId = creditAccountId,
            )
        }
        return null
    }

    private fun pairIntoPendingTransferDraft(
        existing: PendingTransactionEntity,
        incoming: ParsedNotificationTransaction,
        debitAccountId: Long?,
        creditAccountId: Long?,
    ): PendingTransactionEntity {
        val mergedUtr = existing.utrOrRef?.trim()?.takeIf { it.isNotBlank() } ?: incoming.utrOrRef
        val mergedRawText = appendMergedNotificationText(existing.rawText, existing.rawTitle, incoming)
        val secondaryPkg = incoming.sourcePackage.takeIf { it != existing.sourcePackage } ?: existing.secondarySourcePackage
        return existing.copy(
            rawText = mergedRawText,
            secondarySourcePackage = secondaryPkg,
            type = TransactionType.TRANSFER,
            merchantName = "Self Transfer",
            matchedAccountId = debitAccountId,
            destinationAccountId = creditAccountId,
            suggestedCategoryId = null,
            utrOrRef = mergedUtr,
        )
    }

    private fun isCompatibleWindowCandidate(
        candidate: PendingTransactionEntity,
        incoming: ParsedNotificationTransaction,
        incomingUtr: String?
    ): Boolean {
        if (candidate.type == TransactionType.TRANSFER &&
            incoming.type == TransactionType.TRANSFER &&
            isComplementaryTransferLegs(candidate, incoming)
        ) {
            return false
        }

        val candidateUtr = candidate.utrOrRef?.trim()?.takeIf { it.isNotBlank() }

        // If both sides have UTRs: match only if equal; never merge conflicting UTRs
        if (incomingUtr != null && candidateUtr != null) {
            if (!incomingUtr.equals(candidateUtr, ignoreCase = true)) {
                return false
            }
            if (candidate.status == PendingTransactionStatus.APPROVED &&
                candidate.sourcePackage == incoming.sourcePackage &&
                normalizeBodyForDedup(primaryBodyBeforeMerge(candidate.rawText)) != normalizeBodyForDedup(incoming.rawText)
            ) {
                return false
            }
            return true
        }

        // Same-package rules when at least one side has null UTR
        if (candidate.sourcePackage == incoming.sourcePackage) {
            // Never mix null UTR with non-null UTR for same-package alerts, and never suppress into APPROVED
            if (incomingUtr != null || candidateUtr != null) return false
            if (candidate.status != PendingTransactionStatus.PENDING) return false
            if (abs(candidate.postedAt - incoming.postedAt) > SAME_PACKAGE_DEBOUNCE_WINDOW_MS) return false

            val candidateNorm = normalizeBodyForDedup(primaryBodyBeforeMerge(candidate.rawText))
            val incomingNorm = normalizeBodyForDedup(incoming.rawText)
            return incomingNorm.isNotEmpty() && candidateNorm == incomingNorm
        }

        // Cross-package rules when at least one side has null UTR within +/- 5 min
        val isReciprocalCrossPkgSelfTransfer = candidate.type == TransactionType.TRANSFER &&
            incoming.type == TransactionType.TRANSFER &&
            candidate.sourcePackage != incoming.sourcePackage &&
            abs(candidate.postedAt - incoming.postedAt) <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
            isReciprocalTransferPair(candidate, incoming)
        if (!isReciprocalCrossPkgSelfTransfer) {
            if (candidate.matchedAccountId != null &&
                incoming.matchedAccountId != null &&
                candidate.matchedAccountId != incoming.matchedAccountId
            ) {
                return false
            }
            if (candidate.destinationAccountId != null &&
                incoming.destinationAccountId != null &&
                candidate.destinationAccountId != incoming.destinationAccountId
            ) {
                return false
            }
        }
        if (!isReciprocalCrossPkgSelfTransfer && !areMerchantsCompatible(candidate.merchantName, incoming.merchantName)) {
            return false
        }
        if (candidate.status == PendingTransactionStatus.APPROVED &&
            hasAlreadyMergedFromPackage(candidate, incoming.sourcePackage)
        ) {
            return false
        }
        return true
    }

    private fun appendMergedNotificationText(
        existingRawText: String,
        existingRawTitle: String,
        incoming: ParsedNotificationTransaction,
    ): String {
        val secondarySourceName = AllowlistedApps.displayName(incoming.sourcePackage)
        val incomingBodyTrimmed = incoming.rawText.trim()
        return if (incomingBodyTrimmed.isBlank() || existingRawText.contains(incomingBodyTrimmed)) {
            existingRawText
        } else {
            buildString {
                append(existingRawText.trimEnd())
                append("\n\n--- Merged from ")
                append(secondarySourceName)
                append(" (")
                append(incoming.sourcePackage)
                append(") ---\n")
                if (incoming.rawTitle.isNotBlank() && incoming.rawTitle != existingRawTitle) {
                    append(incoming.rawTitle).append(": ")
                }
                append(incomingBodyTrimmed)
            }
        }
    }

    private suspend fun mergeDraft(
        existing: PendingTransactionEntity,
        incoming: ParsedNotificationTransaction,
        categories: List<CategoryEntity>
    ): PendingTransactionEntity {
        val existingIsUpi = AllowlistedApps.isUpiApp(existing.sourcePackage)
        val incomingIsUpi = AllowlistedApps.isUpiApp(incoming.sourcePackage)

        val mergedMerchant = when {
            existing.type == TransactionType.TRANSFER -> existing.merchantName
            incomingIsUpi && !existingIsUpi && isMeaningfulMerchant(incoming.merchantName) -> incoming.merchantName
            existingIsUpi && !incomingIsUpi && isMeaningfulMerchant(existing.merchantName) -> existing.merchantName
            !isMeaningfulMerchant(existing.merchantName) && isMeaningfulMerchant(incoming.merchantName) -> incoming.merchantName
            else -> existing.merchantName
        }

        // Preserve matched account last-4 digits from bank SMS if missing or if incoming has explicit suffix match
        val mergedAccountId = when {
            existing.type == TransactionType.TRANSFER -> existing.matchedAccountId ?: incoming.matchedAccountId
            existing.matchedAccountId == null -> incoming.matchedAccountId
            !incomingIsUpi && incoming.matchedByLastFour && incoming.matchedAccountId != null && existingIsUpi ->
                incoming.matchedAccountId
            else -> existing.matchedAccountId
        }
        val mergedDestinationAccountId = existing.destinationAccountId ?: incoming.destinationAccountId
        val mergedUtr = existing.utrOrRef?.takeIf { it.isNotBlank() } ?: incoming.utrOrRef
        val mergedRawText = appendMergedNotificationText(existing.rawText, existing.rawTitle, incoming)
        val secondaryPkg = incoming.sourcePackage.takeIf { it != existing.sourcePackage } ?: existing.secondarySourcePackage

        val resolvedCategoryId = if (existing.type == TransactionType.TRANSFER) {
            null
        } else if (mergedMerchant != existing.merchantName || existing.suggestedCategoryId == null) {
            categoryMatcher.resolveSuggestion(
                merchantName = mergedMerchant,
                rawText = mergedRawText,
                type = existing.type,
                categories = categories,
                merchantRuleDao = database.merchantRules()
            ).categoryId ?: existing.suggestedCategoryId
        } else {
            existing.suggestedCategoryId
        }

        return existing.copy(
            rawText = mergedRawText,
            secondarySourcePackage = secondaryPkg,
            merchantName = mergedMerchant,
            matchedAccountId = mergedAccountId,
            destinationAccountId = mergedDestinationAccountId,
            utrOrRef = mergedUtr,
            suggestedCategoryId = resolvedCategoryId
        )
    }

    private fun findMatchingMuteRule(
        input: CapturedNotificationInput,
        cleanedMerchant: String,
        rules: List<MutedSenderRuleEntity>
    ): MutedSenderRuleEntity? {
        if (rules.isEmpty()) return null
        val combined = OfflineTransactionParser.normalizeText(
            "${input.title}\n${input.preferredBody}\n${input.subText}\n$cleanedMerchant"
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
            ?: matching.firstOrNull { it.name.equals(if (isIncome) "Other income" else "Other", ignoreCase = true) }
            ?: matching.firstOrNull()
    }

    private fun areMerchantsCompatible(first: String, second: String): Boolean {
        if (!isMeaningfulMerchant(first) || !isMeaningfulMerchant(second)) return true
        val normFirst = normalizeMerchantTokens(first)
        val normSecond = normalizeMerchantTokens(second)
        if (normFirst.isBlank() || normSecond.isBlank()) return true
        if (normFirst == normSecond) return true
        if (normFirst.length >= 3 && normSecond.contains(normFirst)) return true
        if (normSecond.length >= 3 && normFirst.contains(normSecond)) return true
        val tokensFirst = normFirst.split(' ').filter { it.length >= 3 }.toSet()
        val tokensSecond = normSecond.split(' ').filter { it.length >= 3 }.toSet()
        return tokensFirst.isNotEmpty() && tokensSecond.isNotEmpty() && (tokensFirst intersect tokensSecond).isNotEmpty()
    }

    private fun hasAlreadyMergedFromPackage(
        existing: PendingTransactionEntity,
        incomingPackage: String
    ): Boolean {
        if (existing.sourcePackage == incomingPackage) return true
        val displayName = AllowlistedApps.displayName(incomingPackage)
        return existing.rawText.contains("--- Merged from $displayName") ||
            existing.rawText.contains("($incomingPackage)")
    }

    private fun primaryBodyBeforeMerge(rawText: String): String =
        rawText.substringBefore("\n\n--- Merged from ").trim()

    private fun normalizeBodyForDedup(rawText: String): String =
        OfflineTransactionParser.normalizeText(rawText)
            .trim()
            .replace(Regex("""\s+"""), " ")

    private fun normalizeMerchantTokens(name: String): String =
        name.lowercase(java.util.Locale.ROOT)
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .trim()
            .replace(Regex("""\s+"""), " ")

    private fun isMeaningfulMerchant(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotBlank() &&
            !trimmed.equals("Transaction", ignoreCase = true) &&
            !trimmed.equals("Merchant", ignoreCase = true)
    }

    companion object {
        const val DUPLICATE_WINDOW_MS: Long = 5 * 60 * 1000L
        const val SELF_TRANSFER_DEDUP_WINDOW_MS: Long = 120 * 1000L
        const val SAME_PACKAGE_DEBOUNCE_WINDOW_MS: Long = 15 * 1000L
        const val UTR_APPROVED_WINDOW_MS: Long = 24 * 60 * 60 * 1000L
        const val MAX_LISTENER_EVENTS: Int = 20
    }
}
