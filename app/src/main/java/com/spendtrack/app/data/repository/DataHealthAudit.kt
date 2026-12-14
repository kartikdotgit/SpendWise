package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CardPaymentEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.MerchantRuleEntity
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.RecurringOccurrenceEntity
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.WalletEffect
import com.spendtrack.app.data.local.allocationEffectsByTransaction
import com.spendtrack.app.data.local.walletEffect
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementTransactionMatcher
import java.time.LocalDate
import kotlin.math.abs

data class AccountBalanceAuditItem(
    val account: AccountEntity,
    val storedBalancePaise: Long,
    val ledgerNetPaise: Long,
    val impliedOpeningPaise: Long,
    val missingInterestPaise: Long,
    val unpairedCardPaymentPaise: Long,
    val hasAnomaly: Boolean,
    val summaryNote: String,
)

data class InterestContinuityAuditItem(
    val account: AccountEntity,
    val missingDaysCount: Int,
    val missingInterestPaise: Long,
    val shiftedDatesCount: Int,
    val firstMissingDate: LocalDate?,
    val lastMissingDate: LocalDate?,
    val shiftedItems: List<DateShiftedInterestItem>,
)

data class CategoryDirectionMismatchItem(
    val transaction: TransactionEntity,
    val currentCategory: CategoryEntity,
    val suggestedCategory: CategoryEntity?,
)

data class OrphanedCategoryReferenceItem(
    val entityType: String,
    val description: String,
    val orphanedCategoryId: Long,
    val transaction: TransactionEntity? = null,
    val merchantRule: MerchantRuleEntity? = null,
    val suggestedCategory: CategoryEntity?,
)

data class OrphanedRecurringOccurrenceItem(
    val occurrence: RecurringOccurrenceEntity,
    val reason: String,
)

data class UnpairedCardPaymentItem(
    val cardPayment: CardPaymentEntity,
    val sourceAccountName: String,
    val cardAccountName: String,
    val matchingExistingTransferId: Long?,
)

data class MalformedOwedItem(
    val owed: OwedEntity,
    val reason: String,
)

data class DataHealthReport(
    val balanceAudits: List<AccountBalanceAuditItem>,
    val interestIssues: List<InterestContinuityAuditItem>,
    val categoryMismatches: List<CategoryDirectionMismatchItem>,
    val orphanedRecurringOccurrences: List<OrphanedRecurringOccurrenceItem>,
    val unpairedCardPayments: List<UnpairedCardPaymentItem>,
    val malformedOwedRows: List<MalformedOwedItem>,
    val orphanedCategoryReferences: List<OrphanedCategoryReferenceItem> = emptyList(),
) {
    val flaggedBalanceAudits: List<AccountBalanceAuditItem>
        get() = balanceAudits.filter { it.hasAnomaly }

    val totalIssueCount: Int
        get() = flaggedBalanceAudits.size +
            interestIssues.size +
            categoryMismatches.size +
            orphanedCategoryReferences.size +
            orphanedRecurringOccurrences.size +
            unpairedCardPayments.size +
            malformedOwedRows.size

    val isHealthy: Boolean
        get() = totalIssueCount == 0
}

data class DataHealthRepairSummary(
    val categoryMismatchesFixed: Int,
    val malformedOwedFixed: Int,
    val orphanedOccurrencesRemoved: Int,
    val cardPaymentsPaired: Int,
    val interestDaysBackfilled: Int,
    val interestDatesAligned: Int,
    val interestAddedPaise: Long,
    val orphanedCategoriesFixed: Int = 0,
) {
    val totalRepairedItems: Int
        get() = categoryMismatchesFixed +
            orphanedCategoriesFixed +
            malformedOwedFixed +
            orphanedOccurrencesRemoved +
            cardPaymentsPaired +
            interestDaysBackfilled +
            interestDatesAligned
}

object DataHealthAuditor {

    fun analyze(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>,
        owed: List<OwedEntity>,
        settlementAllocations: List<SettlementAllocationEntity>,
        cardPayments: List<CardPaymentEntity>,
        recurringTransactions: List<RecurringTransactionEntity>,
        recurringOccurrences: List<RecurringOccurrenceEntity>,
        today: LocalDate = LocalDate.now(),
        fixedDeposits: List<FixedDepositEntity> = emptyList(),
        merchantRules: List<MerchantRuleEntity> = emptyList(),
    ): DataHealthReport {
        val accountMap = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }
        val txMap = transactions.associateBy { it.id }
        val scheduleIds = recurringTransactions.mapTo(HashSet()) { it.id }
        val allSettlementTxIds = settlementAllocations.mapTo(HashSet()) { it.settlementTransactionId }
        val settlementEffects = settlementAllocations.allocationEffectsByTransaction()

        // Check 2: Daily interest continuity across DAILY accounts
        val interestIssues = mutableListOf<InterestContinuityAuditItem>()
        val missingInterestByAccountId = mutableMapOf<Long, Long>()
        for (account in accounts) {
            if (account.isCreditCard) continue
            val isSlice = SavingsInterestCalculator.isSliceSfbAccount(account)
            val freq = if (isSlice) InterestCreditFrequency.DAILY
            else runCatching { InterestCreditFrequency.valueOf(account.interestCreditFrequency) }
                .getOrDefault(InterestCreditFrequency.QUARTERLY)
            val hasRate = account.interestRateBps > 0 || SavingsInterestCalculator.parseRateSchedule(account.interestRateSchedule).isNotEmpty()
            if (!hasRate || freq != InterestCreditFrequency.DAILY) continue

            val preview = FinanceRepository.buildDailyInterestBackfillPreview(
                account = account,
                allTransactions = transactions,
                settlementEffects = settlementEffects,
                today = today,
            )
            if (preview.missingDays.isNotEmpty() || preview.dateShiftedRows.isNotEmpty()) {
                missingInterestByAccountId[account.id] = preview.totalMissingInterestPaise
                interestIssues += InterestContinuityAuditItem(
                    account = account,
                    missingDaysCount = preview.missingDays.size,
                    missingInterestPaise = preview.totalMissingInterestPaise,
                    shiftedDatesCount = preview.dateShiftedRows.size,
                    firstMissingDate = preview.missingDays.firstOrNull()?.accrualDate,
                    lastMissingDate = preview.missingDays.lastOrNull()?.accrualDate,
                    shiftedItems = preview.dateShiftedRows,
                )
            }
        }

        // Check 3: Category direction mismatches
        val categoryMismatches = transactions.mapNotNull { tx ->
            if (tx.type == TransactionType.TRANSFER || tx.categoryId <= 0L) return@mapNotNull null
            val current = categoriesById[tx.categoryId] ?: return@mapNotNull null
            val expectedIncome = tx.type == TransactionType.INCOME
            if (current.isIncomeCategory == expectedIncome) return@mapNotNull null

            val suggested = resolveSuggestedCategoryForDirection(
                currentCategory = current,
                isIncome = expectedIncome,
                allCategories = categories,
            )
            CategoryDirectionMismatchItem(
                transaction = tx,
                currentCategory = current,
                suggestedCategory = suggested,
            )
        }

        // Check 3b: Orphaned category references (missing or soft-deleted categoryId)
        val orphanedCategoryTxs = transactions.mapNotNull { tx ->
            if (tx.type == TransactionType.TRANSFER || tx.categoryId <= 0L) return@mapNotNull null
            if (categoriesById.containsKey(tx.categoryId)) return@mapNotNull null
            OrphanedCategoryReferenceItem(
                entityType = "Transaction",
                description = tx.description,
                orphanedCategoryId = tx.categoryId,
                transaction = tx,
                suggestedCategory = resolveFallbackCategory(
                    isIncome = tx.type == TransactionType.INCOME,
                    allCategories = categories,
                ),
            )
        }
        val orphanedCategoryRules = merchantRules.mapNotNull { rule ->
            if (rule.defaultType == TransactionType.TRANSFER || rule.categoryId <= 0L) return@mapNotNull null
            if (categoriesById.containsKey(rule.categoryId)) return@mapNotNull null
            OrphanedCategoryReferenceItem(
                entityType = "Merchant Rule",
                description = rule.normalizedMerchant,
                orphanedCategoryId = rule.categoryId,
                merchantRule = rule,
                suggestedCategory = resolveFallbackCategory(
                    isIncome = rule.defaultType == TransactionType.INCOME,
                    allCategories = categories,
                ),
            )
        }
        val orphanedCategoryReferences = orphanedCategoryTxs + orphanedCategoryRules

        // Check 4a: Orphaned recurring occurrences
        val orphanedOccurrences = recurringOccurrences.mapNotNull { occ ->
            val missingTx = occ.transactionId !in txMap
            val missingSchedule = occ.scheduleId !in scheduleIds
            if (!missingTx && !missingSchedule) return@mapNotNull null
            val reason = when {
                missingTx && missingSchedule -> "References deleted schedule #${occ.scheduleId} and transaction #${occ.transactionId}"
                missingTx -> "References deleted transaction #${occ.transactionId}"
                else -> "References deleted recurring schedule #${occ.scheduleId}"
            }
            OrphanedRecurringOccurrenceItem(occ, reason)
        }

        // Check 4b: Unpaired cardPayments (missing TRANSFER transaction)
        val transfersByPayment = transactions.asSequence().filter { it.type == TransactionType.TRANSFER }
            .groupBy { Triple(it.accountId, it.destinationAccountId, it.amountPaise) }
        val unpairedCardPaymentDeltaByAccount = mutableMapOf<Long, Long>()
        val unpairedCardPayments = cardPayments.mapNotNull { cp ->
            // Standalone CC statement imports set sourceAccountId = 0L (or legacy == cardAccountId) without a source bank account
            if (cp.sourceAccountId <= 0L || cp.sourceAccountId == cp.cardAccountId) return@mapNotNull null
            val linkedByFk = cp.transactionId?.let { txMap[it] }?.takeIf { it.type == TransactionType.TRANSFER }
            if (linkedByFk != null) return@mapNotNull null

            val candidates = transfersByPayment[Triple(cp.sourceAccountId, cp.cardAccountId, cp.amountPaise)].orEmpty()
            val matchingTransfer = findMatchingTransferForCardPayment(cp, candidates)
            // Flag if card payment has NO matching TRANSFER transaction (or missing FK to an existing one? Flag missing transfer strictly; FKs can silently heal on repair)
            if (matchingTransfer != null) return@mapNotNull null

            unpairedCardPaymentDeltaByAccount[cp.cardAccountId] =
                (unpairedCardPaymentDeltaByAccount[cp.cardAccountId] ?: 0L) + cp.amountPaise
            unpairedCardPaymentDeltaByAccount[cp.sourceAccountId] =
                (unpairedCardPaymentDeltaByAccount[cp.sourceAccountId] ?: 0L) - cp.amountPaise

            UnpairedCardPaymentItem(
                cardPayment = cp,
                sourceAccountName = accountMap[cp.sourceAccountId]?.name ?: "Account #${cp.sourceAccountId}",
                cardAccountName = accountMap[cp.cardAccountId]?.name ?: "Card #${cp.cardAccountId}",
                matchingExistingTransferId = null,
            )
        }

        // Check 4c: Malformed owed / peer settlement rows
        val openKeysAndDirections = owed
            .filter { !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L }
            .map { PersonalLedgerCalculator.normalizePersonKey(it.personName) to it.direction }
            .toHashSet()
        val malformedOwedRows = owed.mapNotNull { entry ->
            val key = PersonalLedgerCalculator.normalizePersonKey(entry.personName)
            val linkedTx = entry.linkedTransactionId?.let { txMap[it] }
            val expectedTxDirection = linkedTx?.let {
                SettlementTransactionMatcher.requiredDirectionForTransactionType(it.type)
            }
            when {
                entry.amountPaise < 0L || entry.repaidAmountPaise < 0L ->
                    MalformedOwedItem(entry, "Negative balance or repaid amount")
                entry.isSettlement && entry.linkedTransactionId != null && entry.amountPaise > 0L &&
                    expectedTxDirection != null && entry.direction != expectedTxDirection ->
                    MalformedOwedItem(entry, "Legacy inverted carry-over settlement row #${entry.linkedTransactionId}")
                entry.isSettlement && entry.amountPaise > 0L && (key to entry.direction) in openKeysAndDirections ->
                    MalformedOwedItem(entry, "Duplicate same-direction settlement row leaving open debt unsettled")
                entry.linkedTransactionId != null && entry.linkedTransactionId !in txMap ->
                    MalformedOwedItem(entry, "References deleted linked transaction #${entry.linkedTransactionId}")
                entry.linkedTransactionId != null && entry.amountPaise > 0L && entry.linkedTransactionId !in allSettlementTxIds &&
                    (key to entry.direction) in openKeysAndDirections ->
                    MalformedOwedItem(entry, "Linked settlement #${entry.linkedTransactionId} not allocated against open debt")
                entry.sourceTransactionId != null && entry.sourceTransactionId !in txMap ->
                    MalformedOwedItem(entry, "References deleted source transaction #${entry.sourceTransactionId}")
                entry.originalAmountPaise > 0L && entry.amountPaise + entry.repaidAmountPaise != entry.originalAmountPaise ->
                    MalformedOwedItem(entry, "Original (${entry.originalAmountPaise}) != remaining (${entry.amountPaise}) + repaid (${entry.repaidAmountPaise})")
                else -> null
            }
        }

        // Check 1: Account balance vs transaction ledger sum (accounting for unlogged FD principal locks & matured existing FDs)
        val balanceAudits = accounts.map { acc ->
            var ledgerNet = 0L
            for (tx in transactions) {
                // Non-cash round-off entries intentionally use accountId = 0L / affectsWalletBalance = false
                // and must never affect account balance audits or trigger missing-account checks.
                if (!tx.affectsWalletBalance || tx.isSettlementRoundoff) continue
                if (tx.walletEffect(settlementEffects[tx.id]) != WalletEffect.CASH) continue

                when (tx.type) {
                    TransactionType.INCOME -> if (tx.accountId == acc.id) {
                        ledgerNet += if (acc.isCreditCard) -tx.amountPaise else tx.amountPaise
                    }
                    TransactionType.EXPENSE -> if (tx.accountId == acc.id) {
                        ledgerNet += if (acc.isCreditCard) tx.amountPaise else -tx.amountPaise
                    }
                    TransactionType.TRANSFER -> {
                        if (tx.accountId == acc.id) {
                            ledgerNet += if (acc.isCreditCard) tx.amountPaise else -tx.amountPaise
                        }
                        if (tx.destinationAccountId == acc.id) {
                            ledgerNet += if (acc.isCreditCard) -tx.amountPaise else tx.amountPaise
                        }
                    }
                }
            }
            val fdPrincipalOutflow = if (acc.isCreditCard) {
                0L
            } else {
                fixedDeposits.sumOf { fd ->
                    if (fd.linkedAccountId != acc.id) 0L
                    else when {
                        // Non-existing ACTIVE FD debits bank balance on creation without a TransactionEntity
                        fd.status == FixedDepositStatus.ACTIVE && !fd.isExisting -> fd.principalPaise
                        // Existing MATURED FD credits full maturityAmountPaise while only interestPaise is in transactions
                        fd.status == FixedDepositStatus.MATURED && fd.isExisting -> -fd.principalPaise
                        else -> 0L
                    }
                }
            }
            val impliedOpening = acc.balancePaise - ledgerNet + fdPrincipalOutflow
            val missingInterest = missingInterestByAccountId[acc.id] ?: 0L
            val unpairedCardDelta = unpairedCardPaymentDeltaByAccount[acc.id] ?: 0L
            val hasNegativeBankOpening = !acc.isCreditCard && impliedOpening < 0L
            val hasAnomaly = missingInterest > 0L || unpairedCardDelta != 0L || hasNegativeBankOpening
            val note = when {
                missingInterest > 0L && unpairedCardDelta != 0L -> "Missing daily interest & unpaired card payment"
                missingInterest > 0L -> "Missing daily interest credits"
                unpairedCardDelta != 0L -> "Unpaired card payment missing transfer entry"
                hasNegativeBankOpening -> "Stored balance is lower than net transaction inflows"
                else -> "Balanced (opening baseline matches ledger)"
            }
            AccountBalanceAuditItem(
                account = acc,
                storedBalancePaise = acc.balancePaise,
                ledgerNetPaise = ledgerNet,
                impliedOpeningPaise = impliedOpening,
                missingInterestPaise = missingInterest,
                unpairedCardPaymentPaise = unpairedCardDelta,
                hasAnomaly = hasAnomaly,
                summaryNote = note,
            )
        }

        return DataHealthReport(
            balanceAudits = balanceAudits,
            interestIssues = interestIssues,
            categoryMismatches = categoryMismatches,
            orphanedRecurringOccurrences = orphanedOccurrences,
            unpairedCardPayments = unpairedCardPayments,
            malformedOwedRows = malformedOwedRows,
            orphanedCategoryReferences = orphanedCategoryReferences,
        )
    }

    internal fun resolveFallbackCategory(
        isIncome: Boolean,
        allCategories: List<CategoryEntity>,
    ): CategoryEntity? {
        val matchingDirection = allCategories.filter { it.isIncomeCategory == isIncome }
        return matchingDirection.firstOrNull { !it.isDisabled && it.isSystemFallback }
            ?: matchingDirection.firstOrNull {
                !it.isDisabled && (
                    if (isIncome) it.name.trim().equals("Transfer", ignoreCase = true) ||
                        it.name.trim().equals("Other income", ignoreCase = true)
                    else it.name.trim().equals("Other", ignoreCase = true)
                    )
            }
            ?: matchingDirection.firstOrNull { !it.isDisabled }
            ?: matchingDirection.firstOrNull()
    }

    internal fun resolveSuggestedCategoryForDirection(
        currentCategory: CategoryEntity,
        isIncome: Boolean,
        allCategories: List<CategoryEntity>,
    ): CategoryEntity? {
        val matchingDirection = allCategories.filter { it.isIncomeCategory == isIncome }
        return matchingDirection.firstOrNull { !it.isDisabled && it.name.equals(currentCategory.name.trim(), ignoreCase = true) }
            ?: matchingDirection.firstOrNull { it.name.equals(currentCategory.name.trim(), ignoreCase = true) }
            ?: matchingDirection.firstOrNull { !it.isDisabled && it.isSystemFallback }
            ?: matchingDirection.firstOrNull { !it.isDisabled }
            ?: matchingDirection.firstOrNull()
    }

    internal fun findMatchingTransferForCardPayment(
        cp: CardPaymentEntity,
        transferTxs: List<TransactionEntity>,
    ): TransactionEntity? = transferTxs.firstOrNull { tx ->
        tx.accountId == cp.sourceAccountId &&
            tx.destinationAccountId == cp.cardAccountId &&
            tx.amountPaise == cp.amountPaise &&
            abs(tx.dateEpochDay - cp.dateEpochDay) <= 1L
    }
}
