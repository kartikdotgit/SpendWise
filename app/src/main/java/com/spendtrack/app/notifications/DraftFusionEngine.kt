package com.spendtrack.app.notifications

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.TransactionType
import java.util.Locale
import kotlin.math.abs

sealed class FusionDecision {
    data class UpdateExisting(
        val updated: PendingTransactionEntity,
        val shouldUpdateNotification: Boolean,
        val confidenceScore: Int,
    ) : FusionDecision()

    data class NoChange(
        val existing: PendingTransactionEntity,
    ) : FusionDecision()

    data class CreateNew(
        val entity: PendingTransactionEntity,
        val confidenceScore: Int,
    ) : FusionDecision()
}

/**
 * Pure-Kotlin multi-source draft fusion engine.
 * Combines signals from UPI/Bank apps, SMS notifications, and Email notifications
 * into a single enriched draft while preventing false merges and duplicate resurrection.
 */
object DraftFusionEngine {

    const val TIER1_REFERENCE_WINDOW_MS: Long = 24L * 60 * 60 * 1000L
    const val CROSS_APP_DEDUP_WINDOW_MS: Long = 2L * 60 * 1000L
    const val TIER2_FUZZY_WINDOW_MS: Long = 10L * 60 * 1000L
    const val SAME_PACKAGE_DEBOUNCE_WINDOW_MS: Long = 15L * 1000L
    const val SELF_TRANSFER_DEDUP_WINDOW_MS: Long = 120L * 1000L

    internal const val BUNDLED_NOTIFICATION_KEY_MARKER = ":inbox:"
    private val genericMerchantTokens = setOf("cafe", "hotel", "store", "payment", "upi", "bank")
    private val maskedOrTruncatedMerchantRegex = Regex("""\*|\.{3}|…|\bX{2,}\b""")
    private val corporateSuffixRegex = Regex(
        """\b(?:pvt\.?\s*ltd\.?|private\s+limited|limited|ltd\.?|llp|inc\.?|corp\.?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val numericClutterRegex = Regex("""\d{3,}""")

    private enum class MerchantQuality(val rank: Int) {
        GENERIC(1),
        RAW_VPA(2),
        CLEAN_HUMAN_NAME(3),
        SAVED_RULE(4),
    }

    suspend fun fuse(
        incoming: ParsedTransactionSignal,
        referenceCandidates: List<PendingTransactionEntity>,
        fuzzyCandidates: List<PendingTransactionEntity>,
        pairedTransferCandidates: List<PendingTransactionEntity>,
        oppositeLegCandidates: List<PendingTransactionEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        selfTransferNames: Set<String>,
        resolveCategorySuggestion: suspend (merchantName: String, rawText: String, type: TransactionType) -> CategorySuggestion,
        resolveFallbackCategorySuggestion: suspend (merchantName: String, rawText: String, type: TransactionType) -> CategorySuggestion,
        hasSavedMerchantRule: suspend (merchantName: String) -> Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): FusionDecision {
        // 0. Same-package exact snapshot/body repost deduplication
        // An InboxStyle row may repeat a child notification under a different Android key.
        val exactRepost = (referenceCandidates + fuzzyCandidates + pairedTransferCandidates)
            .distinctBy { it.id }
            .firstOrNull { candidate ->
                candidate.sourcePackage == incoming.packageName &&
                    isSameNotificationOrDebouncedRepost(candidate, incoming) &&
                    (
                        candidate.status == PendingTransactionStatus.PENDING ||
                            candidate.status == PendingTransactionStatus.APPROVED
                        )
            }
        if (exactRepost != null) {
            return FusionDecision.NoChange(exactRepost)
        }

        // 1. Tier 1: Exact normalized reference match (+/- 24h) across PENDING, APPROVED, DISMISSED
        val incomingRef = SignalNormalization.normalizeUpiReference(incoming.upiReference)
        if (incomingRef != null) {
            val tier1Match = referenceCandidates.firstOrNull { candidate ->
                isTier1ReferenceCompatible(candidate, incoming, incomingRef)
            }
            if (tier1Match != null) {
                return handleMatchedCandidate(
                    existing = tier1Match,
                    incoming = incoming,
                    categories = categories,
                    resolveCategorySuggestion = resolveCategorySuggestion,
                    hasSavedMerchantRule = hasSavedMerchantRule,
                    nowMs = nowMs,
                )
            }
        }

        // 2. Tier 2: Cross-app (+/- 2 min ignoring merchant/category/sourcePackage) & fuzzy delayed (+/- 10 min) match
        val tier2Match = fuzzyCandidates
            .filter { candidate -> isTier2Compatible(candidate, incoming, incomingRef) }
            .minWithOrNull(
                compareBy<PendingTransactionEntity>(
                    { candidate ->
                        if (candidate.matchedAccountId != null &&
                            candidate.matchedAccountId == incoming.resolvedAccountId
                        ) 0 else 1
                    },
                    { candidate -> if (areMerchantsCompatible(candidate, incoming)) 0 else 1 },
                    { candidate -> if (candidate.status == PendingTransactionStatus.PENDING) 0 else 1 },
                    { candidate -> abs(candidate.postedAt - incoming.eventTimestampMs) }
                )
            ) ?: pairedTransferCandidates.firstOrNull { candidate ->
            isPairedTransferCompatible(candidate, incoming, incomingRef)
        }

        if (tier2Match != null) {
            return handleMatchedCandidate(
                existing = tier2Match,
                incoming = incoming,
                categories = categories,
                resolveCategorySuggestion = resolveCategorySuggestion,
                hasSavedMerchantRule = hasSavedMerchantRule,
                nowMs = nowMs,
            )
        }

        // 3. Opposite-leg self-transfer pairing check
        val oppositePairing = findOppositeLegTransferMatch(
            incoming = incoming,
            candidates = oppositeLegCandidates,
            accounts = accounts,
            selfTransferNames = selfTransferNames,
        )
        if (oppositePairing != null) {
            val candidate = oppositePairing.candidate
            if (candidate.status == PendingTransactionStatus.PENDING) {
                val paired = pairIntoPendingTransferDraft(
                    existing = candidate,
                    incoming = incoming,
                    debitAccountId = oppositePairing.debitAccountId,
                    creditAccountId = oppositePairing.creditAccountId,
                    nowMs = nowMs,
                )
                return FusionDecision.UpdateExisting(
                    updated = paired,
                    shouldUpdateNotification = true,
                    confidenceScore = computeMergedConfidence(paired, incoming),
                )
            } else if (candidate.status == PendingTransactionStatus.APPROVED) {
                return handleMatchedCandidate(
                    existing = candidate,
                    incoming = incoming,
                    categories = categories,
                    resolveCategorySuggestion = resolveCategorySuggestion,
                    hasSavedMerchantRule = hasSavedMerchantRule,
                    nowMs = nowMs,
                )
            }
        }

        // 4. Create new PENDING draft with two-tier category resolution
        val suggestion = resolveCategorySuggestion(
            incoming.merchantName,
            incoming.rawText,
            incoming.transactionType
        )
        val effectiveType = if (
            suggestion.source == CategoryMatchSource.LEARNED_RULE &&
            suggestion.learnedType == TransactionType.TRANSFER &&
            incoming.transactionType == TransactionType.EXPENSE
        ) {
            TransactionType.TRANSFER
        } else {
            incoming.transactionType
        }
        val effectiveCategoryId = if (effectiveType == TransactionType.TRANSFER) {
            null
        } else if (suggestion.source == CategoryMatchSource.LEARNED_RULE &&
            suggestion.learnedType != null &&
            suggestion.learnedType != effectiveType
        ) {
            resolveFallbackCategorySuggestion(incoming.merchantName, incoming.rawText, effectiveType).categoryId
        } else {
            suggestion.categoryId
        }

        val initialChannels = NotificationSourceChannel.canonicalCsv(listOf(incoming.channel))
        val accountMap = accounts.associateBy { it.id }
        val resolvedFrom = incoming.resolvedAccountId?.let { accountMap[it] }
        val resolvedTo = incoming.destinationAccountId?.let { accountMap[it] }
        val safeMatchedAccountId = if (effectiveType != TransactionType.TRANSFER && resolvedFrom?.isSliceAtom == true) {
            null
        } else {
            incoming.resolvedAccountId
        }
        val safeDestinationAccountId = if (effectiveType == TransactionType.TRANSFER &&
            resolvedTo != null &&
            resolvedFrom != null &&
            !SliceAccountPolicy.canReceiveTransaction(
                target = resolvedTo,
                type = TransactionType.TRANSFER,
                sourceAccount = resolvedFrom,
            )
        ) {
            null
        } else {
            incoming.destinationAccountId
        }
        val entity = PendingTransactionEntity(
            rawTitle = incoming.rawTitle,
            rawText = incoming.rawText,
            sourcePackage = incoming.packageName,
            postedAt = incoming.eventTimestampMs,
            amountPaise = incoming.amountPaise,
            type = effectiveType,
            merchantName = incoming.merchantName,
            matchedAccountId = safeMatchedAccountId,
            destinationAccountId = safeDestinationAccountId,
            suggestedCategoryId = effectiveCategoryId,
            utrOrRef = incoming.upiReference,
            upiReference = incomingRef,
            status = PendingTransactionStatus.PENDING,
            createdAt = nowMs,
            sourceChannels = initialChannels,
            sourceCount = 1,
            notificationKey = incoming.notificationKey,
        )
        return FusionDecision.CreateNew(
            entity = entity,
            confidenceScore = incoming.confidenceScore,
        )
    }

    private suspend fun handleMatchedCandidate(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        categories: List<CategoryEntity>,
        resolveCategorySuggestion: suspend (merchantName: String, rawText: String, type: TransactionType) -> CategorySuggestion,
        hasSavedMerchantRule: suspend (merchantName: String) -> Boolean,
        nowMs: Long,
    ): FusionDecision {
        // Cross-package identical body on an already-settled draft -> no change
        val incomingNorm = normalizeBodyForDedup(incoming.rawText)
        if (existing.sourcePackage != incoming.packageName &&
            existing.status == PendingTransactionStatus.APPROVED &&
            incomingNorm.isNotEmpty() &&
            existing.rawText.contains(incoming.rawText.trim())
        ) {
            return FusionDecision.NoChange(existing)
        }

        // APPROVED or DISMISSED: never resurrect or overwrite settled/user fields; optionally record channel provenance
        if (existing.status == PendingTransactionStatus.APPROVED || existing.status == PendingTransactionStatus.DISMISSED) {
            val updatedSettled = attachProvenanceWithoutResurrecting(existing, incoming, nowMs)
            return if (updatedSettled == existing) {
                FusionDecision.NoChange(existing)
            } else {
                FusionDecision.UpdateExisting(
                    updated = updatedSettled,
                    shouldUpdateNotification = false,
                    confidenceScore = computeMergedConfidence(updatedSettled, incoming),
                )
            }
        }

        // PENDING + isUserEdited: attach provenance only, never overwrite user edits
        if (existing.isUserEdited) {
            val updatedEdited = attachProvenanceToPendingUserEdited(existing, incoming, nowMs)
            return FusionDecision.UpdateExisting(
                updated = updatedEdited,
                shouldUpdateNotification = true,
                confidenceScore = computeMergedConfidence(updatedEdited, incoming),
            )
        }

        // PENDING + !isUserEdited: full field-level precedence merge
        val merged = mergePendingFields(
            existing = existing,
            incoming = incoming,
            categories = categories,
            resolveCategorySuggestion = resolveCategorySuggestion,
            hasSavedMerchantRule = hasSavedMerchantRule,
            nowMs = nowMs,
        )
        return FusionDecision.UpdateExisting(
            updated = merged,
            shouldUpdateNotification = true,
            confidenceScore = computeMergedConfidence(merged, incoming),
        )
    }

    private fun attachProvenanceWithoutResurrecting(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        nowMs: Long,
    ): PendingTransactionEntity {
        val existingChannels = SignalNormalization.channelsForEntity(existing)
        val mergedChannels = existingChannels + incoming.channel
        val channelsCsv = NotificationSourceChannel.canonicalCsv(mergedChannels)
        val isNewSourcePackage = !hasAlreadyMergedFromPackage(existing, incoming.packageName)
        val mergedSourceCount = maxOf(
            existing.sourceCount + if (isNewSourcePackage) 1 else 0,
            mergedChannels.size
        )
        val secondaryPkg = existing.secondarySourcePackage
            ?: incoming.packageName.takeIf { it != existing.sourcePackage }
        val existingRef = SignalNormalization.normalizeUpiReference(existing.upiReference ?: existing.utrOrRef)
        val incomingRef = SignalNormalization.normalizeUpiReference(incoming.upiReference)
        val mergedUpiRef = existingRef ?: incomingRef
        val mergedUtr = existing.utrOrRef?.takeIf { it.isNotBlank() } ?: mergedUpiRef
        val mergedRawText = if (existing.status == PendingTransactionStatus.DISMISSED) {
            ""
        } else {
            appendMergedNotificationText(existing.rawText, existing.rawTitle, incoming)
        }

        val hasMetadataChange = incoming.channel !in existingChannels ||
            secondaryPkg != existing.secondarySourcePackage ||
            mergedUpiRef != existing.upiReference ||
            mergedUtr != existing.utrOrRef ||
            mergedRawText != existing.rawText ||
            channelsCsv != existing.sourceChannels ||
            mergedSourceCount != existing.sourceCount
        if (!hasMetadataChange) return existing

        return existing.copy(
            rawText = mergedRawText,
            secondarySourcePackage = secondaryPkg,
            upiReference = mergedUpiRef,
            utrOrRef = mergedUtr,
            sourceChannels = channelsCsv,
            sourceCount = mergedSourceCount,
            lastMergedAtEpochMs = nowMs,
        )
    }

    private fun attachProvenanceToPendingUserEdited(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        nowMs: Long,
    ): PendingTransactionEntity {
        val mergedChannels = SignalNormalization.channelsForEntity(existing) + incoming.channel
        val channelsCsv = NotificationSourceChannel.canonicalCsv(mergedChannels)
        val isNewSourcePackage = !hasAlreadyMergedFromPackage(existing, incoming.packageName)
        val mergedSourceCount = maxOf(
            existing.sourceCount + if (isNewSourcePackage) 1 else 0,
            mergedChannels.size
        )
        val secondaryPkg = existing.secondarySourcePackage
            ?: incoming.packageName.takeIf { it != existing.sourcePackage }
        val existingRef = SignalNormalization.normalizeUpiReference(existing.upiReference ?: existing.utrOrRef)
        val incomingRef = SignalNormalization.normalizeUpiReference(incoming.upiReference)
        val mergedUpiRef = existingRef ?: incomingRef
        val mergedUtr = existing.utrOrRef?.takeIf { it.isNotBlank() } ?: mergedUpiRef
        val mergedRawText = appendMergedNotificationText(existing.rawText, existing.rawTitle, incoming)
        return existing.copy(
            rawText = mergedRawText,
            secondarySourcePackage = secondaryPkg,
            upiReference = mergedUpiRef,
            utrOrRef = mergedUtr,
            sourceChannels = channelsCsv,
            sourceCount = mergedSourceCount,
            lastMergedAtEpochMs = nowMs,
            notificationKey = existing.notificationKey ?: incoming.notificationKey,
        )
    }

    private suspend fun mergePendingFields(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        categories: List<CategoryEntity>,
        resolveCategorySuggestion: suspend (merchantName: String, rawText: String, type: TransactionType) -> CategorySuggestion,
        hasSavedMerchantRule: suspend (merchantName: String) -> Boolean,
        nowMs: Long,
    ): PendingTransactionEntity {
        val existingChannels = SignalNormalization.channelsForEntity(existing)
        val mergedChannels = existingChannels + incoming.channel
        val channelsCsv = NotificationSourceChannel.canonicalCsv(mergedChannels)
        val isNewSourcePackage = !hasAlreadyMergedFromPackage(existing, incoming.packageName)
        val mergedSourceCount = maxOf(
            existing.sourceCount + if (isNewSourcePackage) 1 else 0,
            mergedChannels.size
        )

        val upgradedToIncomingTransfer = existing.status == PendingTransactionStatus.PENDING &&
            existing.type != TransactionType.TRANSFER &&
            incoming.transactionType == TransactionType.TRANSFER &&
            incoming.resolvedAccountId != null &&
            incoming.destinationAccountId != null
        val mergedType = if (upgradedToIncomingTransfer) TransactionType.TRANSFER else existing.type

        // Merchant precedence: saved MerchantRule > clean human name (longer/cleaner wins) > raw VPA > generic label
        val mergedMerchant = chooseBestMerchant(existing, incoming, hasSavedMerchantRule)

        // Account precedence: fill missing accountId without overwriting already-resolved fields
        val mergedAccountId = if (upgradedToIncomingTransfer && existing.type == TransactionType.INCOME) {
            incoming.resolvedAccountId
        } else {
            existing.matchedAccountId ?: incoming.resolvedAccountId
        }
        val mergedDestinationAccountId = if (upgradedToIncomingTransfer && existing.type == TransactionType.INCOME) {
            existing.destinationAccountId ?: existing.matchedAccountId ?: incoming.destinationAccountId
        } else {
            existing.destinationAccountId ?: incoming.destinationAccountId
        }

        // Reference: fill missing UTR/Ref without overwriting already-resolved fields
        val incomingRef = SignalNormalization.normalizeUpiReference(incoming.upiReference)
        val existingRef = SignalNormalization.normalizeUpiReference(existing.upiReference ?: existing.utrOrRef)
        val mergedUpiRef = existingRef ?: incomingRef
        val mergedUtr = existing.utrOrRef?.takeIf { it.isNotBlank() } ?: mergedUpiRef

        // Earliest timestamp wins (real-time push/SMS beats delayed email)
        val mergedPostedAt = if (existing.postedAt > 0L && incoming.eventTimestampMs > 0L) {
            minOf(existing.postedAt, incoming.eventTimestampMs)
        } else {
            existing.postedAt.takeIf { it > 0L } ?: incoming.eventTimestampMs
        }

        val mergedRawText = appendMergedNotificationText(existing.rawText, existing.rawTitle, incoming)
        val secondaryPkg = existing.secondarySourcePackage
            ?: incoming.packageName.takeIf { it != existing.sourcePackage }

        // Category: preserve already-resolved non-fallback category; fill if missing or fallback "Other"
        val existingCategoryIsFallbackOrEmpty = existing.suggestedCategoryId == null ||
            categories.firstOrNull { it.id == existing.suggestedCategoryId }?.let { cat ->
                cat.isSystemFallback ||
                    (!cat.isIncomeCategory && cat.name.equals("Other", ignoreCase = true)) ||
                    (cat.isIncomeCategory && (cat.name.equals("Transfer", ignoreCase = true) || cat.name.equals("Other income", ignoreCase = true)))
            } == true
        val resolvedCategoryId = if (mergedType == TransactionType.TRANSFER) {
            null
        } else if (existingCategoryIsFallbackOrEmpty) {
            resolveCategorySuggestion(mergedMerchant, mergedRawText, mergedType).categoryId
                ?: resolveCategorySuggestion(incoming.merchantName, incoming.rawText, mergedType).categoryId
                ?: existing.suggestedCategoryId
        } else {
            existing.suggestedCategoryId
        }

        return existing.copy(
            rawText = mergedRawText,
            postedAt = mergedPostedAt,
            secondarySourcePackage = secondaryPkg,
            type = mergedType,
            merchantName = mergedMerchant,
            matchedAccountId = mergedAccountId,
            destinationAccountId = mergedDestinationAccountId,
            utrOrRef = mergedUtr,
            upiReference = mergedUpiRef,
            suggestedCategoryId = resolvedCategoryId,
            sourceChannels = channelsCsv,
            sourceCount = mergedSourceCount,
            lastMergedAtEpochMs = nowMs,
            notificationKey = existing.notificationKey ?: incoming.notificationKey,
        )
    }

    private suspend fun chooseBestMerchant(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        hasSavedMerchantRule: suspend (merchantName: String) -> Boolean,
    ): String {
        val existingQuality = classifyExistingMerchantQuality(existing, hasSavedMerchantRule)
        val incomingQuality = classifyIncomingMerchantQuality(incoming, hasSavedMerchantRule)
        if (incomingQuality.rank > existingQuality.rank) return incoming.merchantName
        if (existingQuality.rank > incomingQuality.rank) return existing.merchantName

        val existingTrimmed = existing.merchantName.trim()
        val incomingTrimmed = incoming.merchantName.trim()

        // Prefer unmasked / non-truncated counterparty name over masked/ellipsis strings
        val existingMasked = maskedOrTruncatedMerchantRegex.containsMatchIn(existingTrimmed)
        val incomingMasked = maskedOrTruncatedMerchantRegex.containsMatchIn(incomingTrimmed)
        if (existingMasked && !incomingMasked) return incoming.merchantName
        if (!existingMasked && incomingMasked) return existing.merchantName

        // Preserve clean UPI app consumer name over corporate SMS/Email narration (e.g. "Swiggy" vs "Swiggy India Pvt Ltd")
        val existingIsUpi = AllowlistedApps.isUpiApp(existing.sourcePackage)
        val incomingIsUpi = AllowlistedApps.isUpiApp(incoming.packageName)
        val existingIsSmsOrEmail = AllowlistedApps.isSmsApp(existing.sourcePackage) || AllowlistedApps.isEmailApp(existing.sourcePackage)
        val incomingIsSmsOrEmail = AllowlistedApps.isSmsApp(incoming.packageName) || AllowlistedApps.isEmailApp(incoming.packageName)
        val existingHasCorpSuffix = corporateSuffixRegex.containsMatchIn(existingTrimmed)
        val incomingHasCorpSuffix = corporateSuffixRegex.containsMatchIn(incomingTrimmed)
        if (existingIsUpi && !existingHasCorpSuffix && incomingIsSmsOrEmail && incomingHasCorpSuffix) {
            return existing.merchantName
        }
        if (incomingIsUpi && !incomingHasCorpSuffix && existingIsSmsOrEmail && existingHasCorpSuffix) {
            return incoming.merchantName
        }

        // Prefer name without numeric reference/ID clutter
        val existingHasDigits = numericClutterRegex.containsMatchIn(existingTrimmed)
        val incomingHasDigits = numericClutterRegex.containsMatchIn(incomingTrimmed)
        if (existingHasDigits && !incomingHasDigits) return incoming.merchantName
        if (!existingHasDigits && incomingHasDigits) return existing.merchantName

        // Within same cleanliness tier, prefer the longer counterparty name
        if (incomingTrimmed.length > existingTrimmed.length) return incoming.merchantName
        if (existingTrimmed.length > incomingTrimmed.length) return existing.merchantName

        // Equal length & quality: prefer UPI app over SMS/Email if existing isn't UPI app
        if (incomingIsUpi && !existingIsUpi && !incoming.isGenericMerchant) {
            return incoming.merchantName
        }
        return existing.merchantName
    }

    private suspend fun classifyExistingMerchantQuality(
        existing: PendingTransactionEntity,
        hasSavedMerchantRule: suspend (merchantName: String) -> Boolean,
    ): MerchantQuality {
        val name = existing.merchantName.trim()
        if (OfflineTransactionParser.isGenericMerchantLabel(name, existing.sourcePackage)) {
            return MerchantQuality.GENERIC
        }
        if (hasSavedMerchantRule(name)) {
            return MerchantQuality.SAVED_RULE
        }
        val looksRawVpa = name.contains('@') ||
            existing.rawText.contains("${name}@", ignoreCase = true)
        return if (looksRawVpa) MerchantQuality.RAW_VPA else MerchantQuality.CLEAN_HUMAN_NAME
    }

    private suspend fun classifyIncomingMerchantQuality(
        incoming: ParsedTransactionSignal,
        hasSavedMerchantRule: suspend (merchantName: String) -> Boolean,
    ): MerchantQuality {
        if (incoming.isGenericMerchant ||
            OfflineTransactionParser.isGenericMerchantLabel(incoming.merchantName, incoming.packageName)
        ) return MerchantQuality.GENERIC
        if (hasSavedMerchantRule(incoming.merchantName)) return MerchantQuality.SAVED_RULE
        return if (incoming.isRawVpaMerchant) MerchantQuality.RAW_VPA else MerchantQuality.CLEAN_HUMAN_NAME
    }

    private fun isTier1ReferenceCompatible(
        candidate: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        incomingRef: String,
    ): Boolean {
        if (candidate.amountPaise != incoming.amountPaise) return false
        if (abs(candidate.postedAt - incoming.eventTimestampMs) > TIER1_REFERENCE_WINDOW_MS) return false

        val candidateRef = SignalNormalization.normalizeUpiReference(candidate.upiReference ?: candidate.utrOrRef)
            ?: return false
        if (!candidateRef.equals(incomingRef, ignoreCase = true)) return false

        val isSameType = candidate.type == incoming.transactionType
        val isComplementarySingleLegTransfer = isSameType &&
            candidate.type == TransactionType.TRANSFER &&
            isComplementaryTransferLegs(candidate, incoming)
        val isReciprocalCrossPkg = candidate.type == TransactionType.TRANSFER &&
            incoming.transactionType == TransactionType.TRANSFER &&
            candidate.sourcePackage != incoming.packageName &&
            abs(incoming.eventTimestampMs - candidate.postedAt) <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
            isReciprocalTransferPair(candidate, incoming)
        val isLegOfAlreadyPairedTransfer = candidate.type == TransactionType.TRANSFER &&
            candidate.matchedAccountId != null &&
            candidate.destinationAccountId != null &&
            (matchesPairedTransferLeg(candidate, incoming) || isReciprocalCrossPkg)
        val isLegOfIncomingPairedTransfer = incoming.transactionType == TransactionType.TRANSFER &&
            incoming.resolvedAccountId != null &&
            incoming.destinationAccountId != null &&
            candidate.status == PendingTransactionStatus.PENDING &&
            (
                (candidate.type == TransactionType.EXPENSE &&
                    (candidate.matchedAccountId == null || candidate.matchedAccountId == incoming.resolvedAccountId)) ||
                    (candidate.type == TransactionType.INCOME &&
                        (candidate.matchedAccountId == null || candidate.matchedAccountId == incoming.destinationAccountId)) ||
                    (candidate.type == TransactionType.TRANSFER &&
                        (candidate.matchedAccountId == null || candidate.matchedAccountId == incoming.resolvedAccountId) &&
                        (candidate.destinationAccountId == null || candidate.destinationAccountId == incoming.destinationAccountId))
                )

        if ((candidate.type == TransactionType.TRANSFER || incoming.transactionType == TransactionType.TRANSFER) &&
            !areMerchantsCompatible(candidate, incoming)
        ) return false

        if (!((isSameType && !isComplementarySingleLegTransfer) || isLegOfAlreadyPairedTransfer || isLegOfIncomingPairedTransfer)) {
            return false
        }
        return true
    }

    private fun isTier2Compatible(
        candidate: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        incomingRef: String?,
    ): Boolean {
        if (candidate.amountPaise != incoming.amountPaise) return false
        if (candidate.type != incoming.transactionType) return false
        val deltaMs = abs(candidate.postedAt - incoming.eventTimestampMs)
        if (deltaMs > TIER2_FUZZY_WINDOW_MS) return false

        if (candidate.type == TransactionType.TRANSFER &&
            incoming.transactionType == TransactionType.TRANSFER &&
            isComplementaryTransferLegs(candidate, incoming)
        ) {
            return false
        }

        // Guard 1: Conflicting non-blank UPI references / UTRs NEVER merge
        val candidateRef = SignalNormalization.normalizeUpiReference(candidate.upiReference ?: candidate.utrOrRef)
        if (incomingRef != null && candidateRef != null && !incomingRef.equals(candidateRef, ignoreCase = true)) {
            return false
        }

        if (candidate.type == TransactionType.TRANSFER && !areMerchantsCompatible(candidate, incoming)) {
            return false
        }

        // Guard 2: Same-package guard when UTRs don't match
        if (candidate.sourcePackage == incoming.packageName) {
            if (candidate.notificationKey != null && incoming.notificationKey != null) {
                return candidate.notificationKey == incoming.notificationKey
            }
            if (incomingRef != null || candidateRef != null) return false
            if (candidate.status != PendingTransactionStatus.PENDING) return false
            if (deltaMs > SAME_PACKAGE_DEBOUNCE_WINDOW_MS) return false
            return isSameBodyRepost(candidate, incoming)
        }

        // Guard 3: Never swallow a second distinct alert from an already-merged secondary package without matching UTR
        if (hasAlreadyMergedFromPackage(candidate, incoming.packageName)) {
            return false
        }

        val isReciprocalCrossPkgSelfTransfer = candidate.type == TransactionType.TRANSFER &&
            incoming.transactionType == TransactionType.TRANSFER &&
            candidate.sourcePackage != incoming.packageName &&
            deltaMs <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
            isReciprocalTransferPair(candidate, incoming)

        // Guard 4: Different non-null resolved account IDs NEVER merge (null allowed on either side)
        if (!isReciprocalCrossPkgSelfTransfer) {
            if (candidate.matchedAccountId != null &&
                incoming.resolvedAccountId != null &&
                candidate.matchedAccountId != incoming.resolvedAccountId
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

        // Within symmetric +/- 2 min window: match (type, amount, accountId) ignoring merchantName, category, and sourcePackage
        if (deltaMs <= CROSS_APP_DEDUP_WINDOW_MS) {
            return true
        }

        // Outside +/- 2 min (2..10 min): delayed cross-channel fusion requires compatible merchant and new channel
        if (!isReciprocalCrossPkgSelfTransfer &&
            !areMerchantsCompatible(candidate, incoming)
        ) {
            return false
        }

        val existingChannels = SignalNormalization.channelsForEntity(candidate)
        val channelIsNew = incoming.channel !in existingChannels

        if (candidate.status == PendingTransactionStatus.APPROVED || candidate.status == PendingTransactionStatus.DISMISSED) {
            return channelIsNew
        }

        return channelIsNew || carriesStrictlyRicherMissingFields(candidate, incoming, incomingRef)
    }

    private fun isPairedTransferCompatible(
        candidate: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        incomingRef: String?,
    ): Boolean {
        if (candidate.type != TransactionType.TRANSFER) return false
        if (candidate.amountPaise != incoming.amountPaise) return false
        if (abs(candidate.postedAt - incoming.eventTimestampMs) > TIER2_FUZZY_WINDOW_MS) return false
        if (candidate.matchedAccountId == null || candidate.destinationAccountId == null) return false

        val candidateRef = SignalNormalization.normalizeUpiReference(candidate.upiReference ?: candidate.utrOrRef)
        if (incomingRef != null && candidateRef != null && !incomingRef.equals(candidateRef, ignoreCase = true)) {
            return false
        }
        val isReciprocal = incoming.transactionType == TransactionType.TRANSFER &&
            candidate.sourcePackage != incoming.packageName &&
            abs(candidate.postedAt - incoming.eventTimestampMs) <= SELF_TRANSFER_DEDUP_WINDOW_MS &&
            isReciprocalTransferPair(candidate, incoming)
        if (!matchesPairedTransferLeg(candidate, incoming) && !isReciprocal) return false
        if (!areMerchantsCompatible(candidate, incoming)) return false
        if ((candidate.status == PendingTransactionStatus.APPROVED || candidate.status == PendingTransactionStatus.DISMISSED) &&
            hasAlreadyMergedFromPackage(candidate, incoming.packageName)
        ) {
            return false
        }
        return true
    }

    private fun carriesStrictlyRicherMissingFields(
        candidate: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
        incomingRef: String?,
    ): Boolean {
        if (candidate.matchedAccountId == null && incoming.resolvedAccountId != null) return true
        val candidateRef = SignalNormalization.normalizeUpiReference(candidate.upiReference ?: candidate.utrOrRef)
        if (candidateRef == null && incomingRef != null) return true
        if (OfflineTransactionParser.isGenericMerchantLabel(candidate.merchantName, candidate.sourcePackage) &&
            !incoming.isGenericMerchant
        ) {
            return true
        }
        return false
    }

    private data class OppositeLegTransferMatch(
        val candidate: PendingTransactionEntity,
        val debitAccountId: Long?,
        val creditAccountId: Long?,
    )

    private fun findOppositeLegTransferMatch(
        incoming: ParsedTransactionSignal,
        candidates: List<PendingTransactionEntity>,
        accounts: List<AccountEntity>,
        selfTransferNames: Set<String>,
    ): OppositeLegTransferMatch? {
        val incomingIsDebitLeg = incoming.transactionType == TransactionType.EXPENSE ||
            (incoming.transactionType == TransactionType.TRANSFER && incoming.isDebitLeg && incoming.destinationAccountId == null)
        val incomingIsCreditLeg = incoming.transactionType == TransactionType.INCOME ||
            (incoming.transactionType == TransactionType.TRANSFER && incoming.isCreditLeg && incoming.resolvedAccountId == null)
        if (!incomingIsDebitLeg && !incomingIsCreditLeg) return null

        val incomingRef = SignalNormalization.normalizeUpiReference(incoming.upiReference)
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
                debitAccountId = incoming.resolvedAccountId
                creditAccountId = if (candidate.type == TransactionType.TRANSFER) {
                    candidate.destinationAccountId
                } else {
                    candidate.matchedAccountId
                }
            } else {
                debitAccountId = candidate.matchedAccountId
                creditAccountId = if (incoming.transactionType == TransactionType.TRANSFER) {
                    incoming.destinationAccountId
                } else {
                    incoming.resolvedAccountId
                }
            }

            val candidateHasSelfSignal = candidate.type == TransactionType.TRANSFER ||
                OfflineTransactionParser.matchesSelfTransferName(candidate.merchantName, selfTransferNames) ||
                OfflineTransactionParser.findOwnAccountInMerchantString(candidate.merchantName, accounts) != null
            val hasAnySelfSignal = incoming.hasSelfTransferCue || candidateHasSelfSignal

            val accountsQualify = when {
                debitAccountId != null && creditAccountId != null -> {
                    val debitAccount = accounts.firstOrNull { it.id == debitAccountId }
                    val creditAccount = accounts.firstOrNull { it.id == creditAccountId }
                    debitAccountId != creditAccountId && (
                        creditAccount == null ||
                            SliceAccountPolicy.canReceiveTransaction(
                                target = creditAccount,
                                type = TransactionType.TRANSFER,
                                sourceAccount = debitAccount,
                            )
                        )
                }
                debitAccountId != null || creditAccountId != null -> hasAnySelfSignal
                else -> false
            }
            if (!accountsQualify) continue

            val candidateRef = SignalNormalization.normalizeUpiReference(candidate.upiReference ?: candidate.utrOrRef)
            if (incomingRef != null && candidateRef != null && !incomingRef.equals(candidateRef, ignoreCase = true)) {
                continue
            }

            val hasSharedRef = incomingRef != null && candidateRef != null && incomingRef.equals(candidateRef, ignoreCase = true)
            val deltaMs = abs(candidate.postedAt - incoming.eventTimestampMs)
            val withinTimeWindow = if (hasSharedRef) deltaMs <= TIER1_REFERENCE_WINDOW_MS else deltaMs <= TIER2_FUZZY_WINDOW_MS
            if (!withinTimeWindow || !areMerchantsCompatible(candidate, incoming)) continue

            val hasDistinctAccountSameCounterparty = debitAccountId != null &&
                creditAccountId != null &&
                debitAccountId != creditAccountId &&
                isMeaningfulMerchant(incoming.merchantName) &&
                isMeaningfulMerchant(candidate.merchantName) &&
                OfflineTransactionParser.normalizePersonTokens(incoming.merchantName) ==
                OfflineTransactionParser.normalizePersonTokens(candidate.merchantName)

            if (!hasSharedRef && !hasAnySelfSignal && !hasDistinctAccountSameCounterparty) {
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
        incoming: ParsedTransactionSignal,
        debitAccountId: Long?,
        creditAccountId: Long?,
        nowMs: Long,
    ): PendingTransactionEntity {
        val existingRef = SignalNormalization.normalizeUpiReference(existing.upiReference ?: existing.utrOrRef)
        val incomingRef = SignalNormalization.normalizeUpiReference(incoming.upiReference)
        val mergedUpiRef = existingRef ?: incomingRef
        val mergedUtr = existing.utrOrRef?.trim()?.takeIf { it.isNotBlank() } ?: mergedUpiRef
        val mergedRawText = appendMergedNotificationText(existing.rawText, existing.rawTitle, incoming)
        val secondaryPkg = existing.secondarySourcePackage
            ?: incoming.packageName.takeIf { it != existing.sourcePackage }
        val mergedChannels = SignalNormalization.channelsForEntity(existing) + incoming.channel
        val mergedPostedAt = if (existing.postedAt > 0L && incoming.eventTimestampMs > 0L) {
            minOf(existing.postedAt, incoming.eventTimestampMs)
        } else {
            existing.postedAt
        }
        return existing.copy(
            rawText = mergedRawText,
            postedAt = mergedPostedAt,
            secondarySourcePackage = secondaryPkg,
            type = TransactionType.TRANSFER,
            merchantName = when {
                isMeaningfulMerchant(existing.merchantName) &&
                    !OfflineTransactionParser.isGenericMerchantLabel(existing.merchantName, existing.sourcePackage) ->
                    existing.merchantName
                isMeaningfulMerchant(incoming.merchantName) && !incoming.isGenericMerchant &&
                    !OfflineTransactionParser.isGenericMerchantLabel(incoming.merchantName, incoming.packageName) ->
                    incoming.merchantName
                else -> "Self Transfer"
            },
            matchedAccountId = debitAccountId,
            destinationAccountId = creditAccountId,
            suggestedCategoryId = null,
            utrOrRef = mergedUtr,
            upiReference = mergedUpiRef,
            sourceChannels = NotificationSourceChannel.canonicalCsv(mergedChannels),
            sourceCount = mergedChannels.size,
            lastMergedAtEpochMs = nowMs,
        )
    }

    private fun isReciprocalTransferPair(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
    ): Boolean {
        val eSrc = existing.matchedAccountId ?: return false
        val eDst = existing.destinationAccountId ?: return false
        val iSrc = incoming.resolvedAccountId ?: return false
        val iDst = incoming.destinationAccountId ?: return false
        return eSrc != eDst && eSrc == iDst && eDst == iSrc
    }

    private fun isComplementaryTransferLegs(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
    ): Boolean {
        val existingDebitOnly = existing.matchedAccountId != null && existing.destinationAccountId == null
        val existingCreditOnly = existing.matchedAccountId == null && existing.destinationAccountId != null
        val incomingDebitOnly = incoming.isDebitLeg && incoming.resolvedAccountId != null && incoming.destinationAccountId == null
        val incomingCreditOnly = incoming.isCreditLeg && incoming.resolvedAccountId == null && incoming.destinationAccountId != null
        return (existingDebitOnly && incomingCreditOnly) || (existingCreditOnly && incomingDebitOnly)
    }

    private fun matchesPairedTransferLeg(
        paired: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
    ): Boolean {
        return when (incoming.transactionType) {
            TransactionType.EXPENSE -> incoming.resolvedAccountId == null || incoming.resolvedAccountId == paired.matchedAccountId
            TransactionType.INCOME -> incoming.resolvedAccountId == null || incoming.resolvedAccountId == paired.destinationAccountId
            TransactionType.TRANSFER -> {
                (incoming.resolvedAccountId == null || incoming.resolvedAccountId == paired.matchedAccountId) &&
                    (incoming.destinationAccountId == null || incoming.destinationAccountId == paired.destinationAccountId)
            }
        }
    }

    private fun areMerchantsCompatible(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
    ): Boolean {
        val existingGeneric = OfflineTransactionParser.isGenericMerchantLabel(existing.merchantName, existing.sourcePackage)
        val incomingGeneric = incoming.isGenericMerchant ||
            OfflineTransactionParser.isGenericMerchantLabel(incoming.merchantName, incoming.packageName)
        if (existingGeneric || incomingGeneric) return true
        if (!isMeaningfulMerchant(existing.merchantName) || !isMeaningfulMerchant(incoming.merchantName)) return true

        val normFirst = normalizeMerchantTokens(existing.merchantName)
        val normSecond = normalizeMerchantTokens(incoming.merchantName)
        if (normFirst.isBlank() || normSecond.isBlank()) return true
        if (normFirst == normSecond) return true

        val compactFirst = normFirst.replace(" ", "")
        val compactSecond = normSecond.replace(" ", "")
        if (compactFirst.length >= 3 && compactFirst == compactSecond) return true
        val tokensFirst = normFirst.split(' ').filter { it.length >= 3 && it !in genericMerchantTokens }.toSet()
        val tokensSecond = normSecond.split(' ').filter { it.length >= 3 && it !in genericMerchantTokens }.toSet()
        return tokensFirst.isNotEmpty() && tokensSecond.isNotEmpty() &&
            (tokensFirst.containsAll(tokensSecond) || tokensSecond.containsAll(tokensFirst))
    }

    private fun isSameNotificationOrDebouncedRepost(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
    ): Boolean {
        if (existing.notificationKey != null && incoming.notificationKey != null) {
            if (existing.notificationKey == incoming.notificationKey) return isSameBodyRepost(existing, incoming)
            val existingBundled = existing.notificationKey.contains(BUNDLED_NOTIFICATION_KEY_MARKER)
            val incomingBundled = incoming.notificationKey.contains(BUNDLED_NOTIFICATION_KEY_MARKER)
            if (existingBundled == incomingBundled) return false
        }
        val deltaMs = abs(existing.postedAt - incoming.eventTimestampMs)
        return deltaMs <= SAME_PACKAGE_DEBOUNCE_WINDOW_MS && isSameBodyRepost(existing, incoming)
    }

    private fun isSameBodyRepost(
        existing: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
    ): Boolean {
        val incomingNorm = normalizeBodyForDedup(incoming.rawText)
        if (incomingNorm.isEmpty()) return false
        val primaryNorm = normalizeBodyForDedup(primaryBodyBeforeMerge(existing.rawText))
        return primaryNorm == incomingNorm || existing.rawText.contains(incoming.rawText.trim())
    }

    private fun hasAlreadyMergedFromPackage(
        existing: PendingTransactionEntity,
        incomingPackage: String,
    ): Boolean {
        if (existing.sourcePackage == incomingPackage) return true
        val displayName = AllowlistedApps.displayName(incomingPackage)
        return existing.rawText.contains("--- Merged from $displayName") ||
            existing.rawText.contains("($incomingPackage)")
    }

    private fun appendMergedNotificationText(
        existingRawText: String,
        existingRawTitle: String,
        incoming: ParsedTransactionSignal,
    ): String {
        val secondarySourceName = AllowlistedApps.displayName(incoming.packageName)
        val incomingBodyTrimmed = incoming.rawText.trim()
        return if (incomingBodyTrimmed.isBlank() || existingRawText.contains(incomingBodyTrimmed)) {
            existingRawText
        } else {
            buildString {
                append(existingRawText.trimEnd())
                append("\n\n--- Merged from ")
                append(secondarySourceName)
                append(" (")
                append(incoming.packageName)
                append(") ---\n")
                if (incoming.rawTitle.isNotBlank() && incoming.rawTitle != existingRawTitle) {
                    append(incoming.rawTitle).append(": ")
                }
                append(incomingBodyTrimmed)
            }
        }
    }

    private fun computeMergedConfidence(
        merged: PendingTransactionEntity,
        incoming: ParsedTransactionSignal,
    ): Int {
        val base = SignalNormalization.computeConfidenceScore(
            amountPaise = merged.amountPaise,
            resolvedAccountId = merged.matchedAccountId ?: merged.destinationAccountId,
            accountLast4 = incoming.accountLast4,
            upiReference = merged.upiReference ?: merged.utrOrRef,
            isGenericMerchant = OfflineTransactionParser.isGenericMerchantLabel(merged.merchantName, merged.sourcePackage),
            isRawVpaMerchant = false,
        )
        val channelBoost = (merged.sourceCount - 1).coerceAtLeast(0) * 10
        return (maxOf(base, incoming.confidenceScore) + channelBoost).coerceIn(0, 100)
    }

    private fun primaryBodyBeforeMerge(rawText: String): String =
        rawText.substringBefore("\n\n--- Merged from ").trim()

    private fun normalizeBodyForDedup(rawText: String): String =
        OfflineTransactionParser.normalizeText(rawText)
            .trim()
            .replace(Regex("""\s+"""), " ")

    private fun normalizeMerchantTokens(name: String): String =
        name.lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .trim()
            .replace(Regex("""\s+"""), " ")

    private fun isMeaningfulMerchant(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotBlank() &&
            !trimmed.equals("Transaction", ignoreCase = true) &&
            !trimmed.equals("Merchant", ignoreCase = true) &&
            !trimmed.equals("Self", ignoreCase = true) &&
            !trimmed.equals("Self Transfer", ignoreCase = true)
    }
}
