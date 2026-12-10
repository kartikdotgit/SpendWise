package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.*
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.sync.*
import kotlinx.coroutines.CancellationException
import java.time.LocalDate

/**
 * Collaborator orchestrating database health scanning and one-tap transactional repair.
 */
internal class DataHealthRepairManager(
    private val database: SpendTrackDatabase,
    private val settlementManager: SettlementLedgerManager,
    private val interestEngine: SavingsInterestEngine,
    private val ensurePerson: suspend (String) -> Unit,
    private val normalizePersonName: (String) -> String,
) {

    private data class Snapshot(
        val accounts: List<AccountEntity>,
        val categories: List<CategoryEntity>,
        val transactions: List<TransactionEntity>,
        val owed: List<OwedEntity>,
        val allocations: List<SettlementAllocationEntity>,
        val cardPayments: List<CardPaymentEntity>,
        val fixedDeposits: List<FixedDepositEntity>,
        val recurringSchedules: List<RecurringTransactionEntity>,
        val recurringOccurrences: List<RecurringOccurrenceEntity>,
        val merchantRules: List<MerchantRuleEntity>,
    ) {
        fun analyze(today: LocalDate): DataHealthReport = DataHealthAuditor.analyze(
            accounts = accounts,
            categories = categories,
            transactions = transactions,
            owed = owed,
            settlementAllocations = allocations,
            cardPayments = cardPayments,
            recurringTransactions = recurringSchedules,
            recurringOccurrences = recurringOccurrences,
            today = today,
            fixedDeposits = fixedDeposits,
            merchantRules = merchantRules,
        )
    }

    private suspend fun snapshot() = Snapshot(
        accounts = database.accounts().getAll(),
        categories = database.categories().getAll(),
        transactions = database.transactions().getAll(),
        owed = database.owed().getAll(),
        allocations = database.settlementAllocations().getAll(),
        cardPayments = database.cardPayments().getAll(),
        fixedDeposits = database.fixedDeposits().getAll(),
        recurringSchedules = database.recurringTransactions().getAll(),
        recurringOccurrences = database.recurringOccurrences().getAll(),
        merchantRules = database.merchantRules().getAll(),
    )

    suspend fun auditDataHealth(today: LocalDate = LocalDate.now()): DataHealthReport =
        database.withTransaction { snapshot() }.analyze(today)

    suspend fun repairDataHealth(today: LocalDate = LocalDate.now()): DataHealthRepairSummary = database.withTransaction {
        var categoryFixed = 0
        var orphanedCategoriesFixed = 0
        var malformedOwedFixed = 0
        var orphanedOccurrencesRemoved = 0
        var cardPaymentsPaired = 0
        var interestDaysBackfilled = 0
        var interestDatesAligned = 0
        var interestAddedPaise = 0L

        val snapshot = snapshot()
        val initialReport = snapshot.analyze(today)
        val linkedOwedTxIds = snapshot.owed.mapNotNullTo(HashSet()) { it.linkedTransactionId }

        // 1. Repair category direction mismatches (e.g. 'Return' EXPENSE -> INCOME for INCOME rows)
        val settlementTxIds = snapshot.allocations.mapTo(HashSet()) { it.settlementTransactionId }
        for (mismatch in initialReport.categoryMismatches) {
            val targetCat = mismatch.suggestedCategory ?: continue
            val tx = mismatch.transaction
            val isLinkedPeerSettlement = tx.id in settlementTxIds ||
                tx.id in linkedOwedTxIds ||
                (tx.originalExpenseId != null && !tx.isLoanRepayment && tx.isExcludedFromCalculations)
            val nextRecordAsIncome = when {
                tx.type != TransactionType.INCOME -> tx.recordAsIncome
                isLinkedPeerSettlement -> false
                else -> targetCat.recordAsIncome
            }
            database.updateSyncedTransaction(
                tx.copy(
                    categoryId = targetCat.id,
                    recordAsIncome = nextRecordAsIncome,
                )
            )
            categoryFixed++
        }

        // 1b. Repair orphaned category references on transactions and merchant rules
        val nowTs = System.currentTimeMillis()
        var repairedMerchantRule = false
        for (orphan in initialReport.orphanedCategoryReferences) {
            val targetCat = orphan.suggestedCategory ?: continue
            val tx = orphan.transaction
            val rule = orphan.merchantRule
            if (tx != null) {
                val isLinkedPeerSettlement = tx.id in settlementTxIds ||
                    tx.id in linkedOwedTxIds ||
                    (tx.originalExpenseId != null && !tx.isLoanRepayment && tx.isExcludedFromCalculations)
                val nextRecordAsIncome = when {
                    tx.type != TransactionType.INCOME -> tx.recordAsIncome
                    isLinkedPeerSettlement -> false
                    else -> targetCat.recordAsIncome
                }
                database.updateSyncedTransaction(
                    tx.copy(
                        categoryId = targetCat.id,
                        recordAsIncome = nextRecordAsIncome,
                    )
                )
                orphanedCategoriesFixed++
            } else if (rule != null) {
                database.merchantRules().upsert(
                    rule.copy(
                        categoryId = targetCat.id,
                        lastUpdatedAt = nowTs,
                        updatedAt = nowTs,
                        syncStatus = rule.syncStatus.nextOnLocalUpdate(),
                    )
                )
                repairedMerchantRule = true
                orphanedCategoriesFixed++
            }
        }
        if (repairedMerchantRule) {
            notifySyncMutation(SyncTables.MERCHANT_RULES)
        }

        // 2. Repair malformed owed & legacy duplicate isSettlement rows -> FIFO allocations
        val currentOwed = snapshot.owed
        val currentTxMap = snapshot.transactions.associateBy { it.id }
        val openKeysAndDirections = currentOwed
            .filter { !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L }
            .map { normalizePersonName(it.personName) to it.direction }
            .toHashSet()

        for (entry in currentOwed) {
            val linkedTxId = entry.linkedTransactionId
            val key = normalizePersonName(entry.personName)
            val linkedTx = linkedTxId?.let { currentTxMap[it] }
            val expectedTxDirection = linkedTx?.let {
                SettlementTransactionMatcher.requiredDirectionForTransactionType(it.type)
            }
            val isLegacyInvertedCarryOver = entry.isSettlement &&
                linkedTxId != null &&
                entry.amountPaise > 0L &&
                expectedTxDirection != null &&
                entry.direction != expectedTxDirection
            val isSameDirDuplicate = !isLegacyInvertedCarryOver &&
                entry.isSettlement &&
                entry.amountPaise > 0L &&
                (key to entry.direction) in openKeysAndDirections
            val isUnallocatedLinked = !isLegacyInvertedCarryOver &&
                linkedTxId != null &&
                entry.amountPaise > 0L &&
                linkedTxId !in settlementTxIds &&
                (key to entry.direction) in openKeysAndDirections
            if (isLegacyInvertedCarryOver) {
                val origAmt = if (entry.originalAmountPaise > 0L) {
                    entry.originalAmountPaise
                } else {
                    entry.amountPaise + entry.repaidAmountPaise
                }
                database.updateSyncedOwed(
                    entry.copy(
                        isSettlement = false,
                        linkedTransactionId = null,
                        sourceTransactionId = linkedTx.id,
                        dateEpochDay = linkedTx.dateEpochDay,
                        originalAmountPaise = origAmt,
                        amountPaise = (origAmt - entry.repaidAmountPaise).coerceAtLeast(0L),
                    )
                )
                malformedOwedFixed++
            } else if (isSameDirDuplicate || isUnallocatedLinked) {
                database.smartDeleteOwed(entry)
                if (linkedTx != null) {
                    ensurePerson(entry.personName)
                    val person = database.people().getByNormalizedName(key)
                    if (person != null) {
                        try {
                            settlementManager.linkTransactionToSettlementInternal(linkedTx.id, person.id, excludeFromCalculations = true)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                        }
                    }
                }
                malformedOwedFixed++
            } else if (linkedTxId != null && linkedTxId !in currentTxMap) {
                database.smartDeleteOwed(entry)
                malformedOwedFixed++
            } else {
                var repairedEntry = entry
                var changed = false
                if (repairedEntry.sourceTransactionId != null && repairedEntry.sourceTransactionId !in currentTxMap) {
                    repairedEntry = repairedEntry.copy(sourceTransactionId = null)
                    changed = true
                }
                if (repairedEntry.amountPaise < 0L || repairedEntry.repaidAmountPaise < 0L) {
                    repairedEntry = repairedEntry.copy(
                        amountPaise = repairedEntry.amountPaise.coerceAtLeast(0L),
                        repaidAmountPaise = repairedEntry.repaidAmountPaise.coerceAtLeast(0L),
                    )
                    changed = true
                }
                val orig = repairedEntry.originalAmountPaise
                if (orig > 0L && repairedEntry.amountPaise + repairedEntry.repaidAmountPaise != orig) {
                    val fixedRemaining = (orig - repairedEntry.repaidAmountPaise).coerceAtLeast(0L)
                    repairedEntry = repairedEntry.copy(amountPaise = fixedRemaining)
                    changed = true
                }
                if (changed) {
                    database.updateSyncedOwed(repairedEntry)
                    malformedOwedFixed++
                }
            }
        }

        // 3. Remove orphaned recurringOccurrences pointing to deleted transactions or schedules
        val scheduleIds = snapshot.recurringSchedules.mapTo(HashSet()) { it.id }
        for (occ in snapshot.recurringOccurrences) {
            if (occ.transactionId !in currentTxMap || occ.scheduleId !in scheduleIds) {
                database.smartDeleteRecurringOccurrence(occ)
                orphanedOccurrencesRemoved++
            }
        }

        // 4. Pair existing matching transfers without creating transactions.
        val transferTxs = snapshot.transactions.filter { it.type == TransactionType.TRANSFER }
        val transfersByPayment = transferTxs.groupBy { Triple(it.accountId, it.destinationAccountId, it.amountPaise) }
        val transferIdSet = transferTxs.mapTo(HashSet()) { it.id }
        for (cp in snapshot.cardPayments) {
            if (cp.transactionId != null && cp.transactionId in transferIdSet) continue
            if (cp.sourceAccountId <= 0L || cp.sourceAccountId == cp.cardAccountId) continue
            val candidates = transfersByPayment[Triple(cp.sourceAccountId, cp.cardAccountId, cp.amountPaise)].orEmpty()
            val existingTransfer = DataHealthAuditor.findMatchingTransferForCardPayment(cp, candidates)
            if (existingTransfer != null) {
                database.updateSyncedCardPayment(cp.copy(transactionId = existingTransfer.id))
                cardPaymentsPaired++
            }
        }

        // 5. Heal daily interest gaps & align shifted posting dates
        for (issue in initialReport.interestIssues) {
            val res = interestEngine.recalculateAndBackfillInterestInternal(
                accountId = issue.account.id,
                fixShiftedDates = true,
                today = today,
            )
            interestDaysBackfilled += res.postedCount
            interestDatesAligned += res.fixedDateCount
            interestAddedPaise += res.addedInterestPaise
        }

        DataHealthRepairSummary(
            categoryMismatchesFixed = categoryFixed,
            malformedOwedFixed = malformedOwedFixed,
            orphanedOccurrencesRemoved = orphanedOccurrencesRemoved,
            cardPaymentsPaired = cardPaymentsPaired,
            interestDaysBackfilled = interestDaysBackfilled,
            interestDatesAligned = interestDatesAligned,
            interestAddedPaise = interestAddedPaise,
            orphanedCategoriesFixed = orphanedCategoriesFixed,
        )
    }

    /**
     * Deletes a single stale [CardPaymentEntity] row without modifying account balances or transactions.
     */
    suspend fun deleteUnpairedCardPayment(cardPaymentId: Long): Boolean = database.withTransaction {
        database.smartDeleteCardPaymentById(cardPaymentId)
    }

    /**
     * Explicitly inserts the missing TRANSFER transaction for an unpaired [CardPaymentEntity] and links its FK,
     * without altering stored account balances. Rejects standalone or self-referential payments.
     */
    suspend fun backfillUnpairedCardPayment(cardPaymentId: Long): Long? = database.withTransaction {
        val cp = database.cardPayments().getById(cardPaymentId) ?: return@withTransaction null
        require(cp.sourceAccountId > 0L && cp.sourceAccountId != cp.cardAccountId) {
            "Cannot backfill transfer when source and card accounts are missing or identical"
        }
        val existingLinked = cp.transactionId?.let { database.transactions().getById(it) }
            ?.takeIf { it.type == TransactionType.TRANSFER }
        if (existingLinked != null) return@withTransaction existingLinked.id

        val matching = database.transactions().findCardPaymentTransfers(
            cp.sourceAccountId, cp.cardAccountId, cp.amountPaise,
            startDay = cp.dateEpochDay.coerceAtLeast(Long.MIN_VALUE + 1) - 1,
            endDay = cp.dateEpochDay.coerceAtMost(Long.MAX_VALUE - 1) + 1,
        ).firstOrNull()
        if (matching != null) {
            database.updateSyncedCardPayment(cp.copy(transactionId = matching.id))
            return@withTransaction matching.id
        }

        val cardName = database.accounts().getById(cp.cardAccountId)?.name ?: "Credit Card"
        val newTransferId = database.transactions().insert(
            TransactionEntity(
                dateEpochDay = cp.dateEpochDay,
                description = "Bill Payment: $cardName",
                amountPaise = cp.amountPaise,
                categoryId = 0L,
                accountId = cp.sourceAccountId,
                destinationAccountId = cp.cardAccountId,
                type = TransactionType.TRANSFER,
                isExcludedFromCalculations = false,
            )
        )
        notifySyncMutation(SyncTables.TRANSACTIONS)
        database.updateSyncedCardPayment(cp.copy(transactionId = newTransferId))
        newTransferId
    }
}
