package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.sync.*
import kotlinx.coroutines.flow.first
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

    suspend fun auditDataHealth(today: LocalDate = LocalDate.now()): DataHealthReport {
        val accounts = database.accounts().observeAll().first()
        val categories = database.categories().observeAll().first()
        val transactions = database.transactions().observeAll().first()
        val owed = database.owed().observeAll().first()
        val allocations = database.settlementAllocations().getAll()
        val cardPayments = database.cardPayments().observeAll().first()
        val fixedDeposits = database.fixedDeposits().observeAll().first()
        val recurringSchedules = database.recurringTransactions().observeAll().first()
        val recurringOccurrences = database.recurringOccurrences().getAll()
        val merchantRules = runCatching { database.merchantRules().observeAll().first() }.getOrDefault(emptyList())
        return DataHealthAuditor.analyze(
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

    suspend fun repairDataHealth(today: LocalDate = LocalDate.now()): DataHealthRepairSummary = database.withTransaction {
        var categoryFixed = 0
        var orphanedCategoriesFixed = 0
        var malformedOwedFixed = 0
        var orphanedOccurrencesRemoved = 0
        var cardPaymentsPaired = 0
        var interestDaysBackfilled = 0
        var interestDatesAligned = 0
        var interestAddedPaise = 0L

        val initialReport = auditDataHealth(today)

        // 1. Repair category direction mismatches (e.g. 'Return' EXPENSE -> INCOME for INCOME rows)
        val settlementTxIds = database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()
        for (mismatch in initialReport.categoryMismatches) {
            val targetCat = mismatch.suggestedCategory ?: continue
            val tx = mismatch.transaction
            val isLinkedPeerSettlement = tx.id in settlementTxIds ||
                database.owed().getByLinkedTransactionId(tx.id) != null ||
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
                    database.owed().getByLinkedTransactionId(tx.id) != null ||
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
        val currentOwed = database.owed().observeAll().first()
        val currentTxMap = database.transactions().observeAll().first().associateBy { it.id }
        val currentAllocTxIds = database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()
        val openKeysAndDirections = currentOwed
            .filter { !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L }
            .map { normalizePersonName(it.personName) to it.direction }
            .toHashSet()

        for (entry in currentOwed) {
            val linkedTxId = entry.linkedTransactionId
            val key = normalizePersonName(entry.personName)
            val isSameDirDuplicate = entry.isSettlement && entry.amountPaise > 0L && (key to entry.direction) in openKeysAndDirections
            val isUnallocatedLinked = linkedTxId != null &&
                entry.amountPaise > 0L &&
                linkedTxId !in currentAllocTxIds &&
                (key to entry.direction) in openKeysAndDirections
            if (isSameDirDuplicate || isUnallocatedLinked) {
                database.smartDeleteOwed(entry)
                val tx = linkedTxId?.let { currentTxMap[it] }
                if (tx != null) {
                    ensurePerson(entry.personName)
                    val person = database.people().getByNormalizedName(key)
                    if (person != null) {
                        runCatching {
                            settlementManager.linkTransactionToSettlementInternal(tx.id, person.id, excludeFromCalculations = true)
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
        val txIdsAfter = database.transactions().observeAll().first().mapTo(HashSet()) { it.id }
        val scheduleIds = database.recurringTransactions().observeAll().first().mapTo(HashSet()) { it.id }
        for (occ in database.recurringOccurrences().getAll()) {
            if (occ.transactionId !in txIdsAfter) {
                database.smartDeleteRecurringOccurrencesByTransaction(occ.transactionId)
                orphanedOccurrencesRemoved++
            } else if (occ.scheduleId !in scheduleIds) {
                database.smartDeleteRecurringOccurrencesForSchedule(occ.scheduleId)
                orphanedOccurrencesRemoved++
            }
        }

        // 4. Pair cardPayments cleanly: silently heal FKs for existing matching transfers; never auto-backfill truly unmatched rows
        val transferTxs = database.transactions().observeAll().first().filter { it.type == TransactionType.TRANSFER }
        val transferIdSet = transferTxs.mapTo(HashSet()) { it.id }
        for (cp in database.cardPayments().observeAll().first()) {
            if (cp.transactionId != null && cp.transactionId in transferIdSet) continue
            if (cp.sourceAccountId <= 0L || cp.sourceAccountId == cp.cardAccountId) continue
            val existingTransfer = DataHealthAuditor.findMatchingTransferForCardPayment(cp, transferTxs)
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
        val transferTxs = database.transactions().observeAll().first().filter { it.type == TransactionType.TRANSFER }
        val existingLinked = cp.transactionId?.let { id -> transferTxs.firstOrNull { it.id == id } }
        if (existingLinked != null) return@withTransaction existingLinked.id

        val matching = DataHealthAuditor.findMatchingTransferForCardPayment(cp, transferTxs)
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
