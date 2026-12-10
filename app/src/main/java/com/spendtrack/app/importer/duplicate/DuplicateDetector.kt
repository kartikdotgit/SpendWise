package com.spendtrack.app.importer.duplicate

import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import kotlin.math.abs

object DuplicateDetector {
    fun flagDuplicates(
        imported: List<NormalizedTransaction>,
        existingTransactions: List<TransactionEntity>
    ): List<NormalizedTransaction> {
        val candidateIndicesByAccount = mutableMapOf<Long, MutableList<Int>>()
        val existingInterestByAccountAndAccrual = mutableMapOf<Pair<Long, Long>, Int>()

        existingTransactions.forEachIndexed { idx, tx ->
            candidateIndicesByAccount.getOrPut(tx.accountId) { mutableListOf() }.add(idx)
            if (tx.type == TransactionType.TRANSFER) {
                val dstId = tx.destinationAccountId
                if (dstId != null && dstId > 0L && dstId != tx.accountId) {
                    candidateIndicesByAccount.getOrPut(dstId) { mutableListOf() }.add(idx)
                }
            }
            if (tx.type == TransactionType.INCOME &&
                (SavingsInterestCalculator.isAutomatedInterestDescription(tx.description) ||
                    tx.description.contains("interest", ignoreCase = true))
            ) {
                val accDate = SavingsInterestCalculator.extractAccrualDate(tx, InterestCreditFrequency.DAILY)?.toEpochDay()
                if (accDate != null) {
                    existingInterestByAccountAndAccrual.putIfAbsent(tx.accountId to accDate, idx)
                }
            }
        }

        val results = imported.toMutableList()
        val matched = BooleanArray(imported.size)
        val consumedIndices = HashSet<Int>()

        fun findMatchIndex(
            newTx: NormalizedTransaction,
            requiredDayDiff: Long,
            consumedIndices: Set<Int>,
        ): Int? {
            val indices = candidateIndicesByAccount[newTx.sourceAccountId] ?: return null
            var fallbackMatch: Int? = null
            for (idx in indices) {
                if (idx in consumedIndices) continue
                val existing = existingTransactions[idx]
                if (existing.amountPaise != newTx.amountPaise) continue
                if (abs(existing.dateEpochDay - newTx.dateEpochDay) != requiredDayDiff) continue
                if (!matchesExistingDirectionAndType(newTx, existing)) continue

                val descMatches = existing.description.equals(newTx.normalizedMerchant, ignoreCase = true) ||
                    existing.description.equals(newTx.rawNarration, ignoreCase = true)
                if (descMatches) return idx
                if (fallbackMatch == null) fallbackMatch = idx
            }
            return fallbackMatch
        }

        // Pass 1: Interest accrual duplicates and exact same-day (dayDiff == 0) matches 1-to-1
        for (i in imported.indices) {
            val newTx = imported[i]
            val interestAccrualEpoch = if (
                newTx.transactionType == ImporterTransactionType.INTEREST ||
                SavingsInterestCalculator.isAutomatedInterestDescription(newTx.rawNarration) ||
                SavingsInterestCalculator.isAutomatedInterestDescription(newTx.normalizedMerchant)
            ) {
                (SavingsInterestCalculator.parseInterestDate(newTx.rawNarration)
                    ?: SavingsInterestCalculator.parseInterestDate(newTx.normalizedMerchant))?.toEpochDay()
            } else null

            if (interestAccrualEpoch != null) {
                val existingIdx = existingInterestByAccountAndAccrual[newTx.sourceAccountId to interestAccrualEpoch]
                if (existingIdx != null && existingIdx !in consumedIndices &&
                    matchesExistingDirectionAndType(newTx, existingTransactions[existingIdx])) {
                    val existingInterest = existingTransactions[existingIdx]
                    val deltaMismatch = (newTx.amountPaise - existingInterest.amountPaise).takeIf { it != 0L }
                    consumedIndices.add(existingIdx)
                    results[i] = newTx.copy(
                        status = ImportStatus.DUPLICATE,
                        interestMismatchPaise = newTx.interestMismatchPaise ?: deltaMismatch,
                    )
                    matched[i] = true
                    continue
                }
            }

            val exactIdx = findMatchIndex(newTx, requiredDayDiff = 0L, consumedIndices = consumedIndices)
            if (exactIdx != null) {
                consumedIndices.add(exactIdx)
                results[i] = newTx.copy(status = ImportStatus.DUPLICATE)
                matched[i] = true
            }
        }

        // Exact matches take priority; each DB row may be consumed only once across both passes.
        for (i in imported.indices) {
            if (matched[i]) continue
            val newTx = imported[i]
            val fuzzyIdx = findMatchIndex(newTx, requiredDayDiff = 1L, consumedIndices = consumedIndices)
            if (fuzzyIdx != null) {
                consumedIndices.add(fuzzyIdx)
                results[i] = newTx.copy(status = ImportStatus.POSSIBLE_DUPLICATE)
            }
        }

        return results
    }

    private fun matchesExistingDirectionAndType(
        newTx: NormalizedTransaction,
        existing: TransactionEntity,
    ): Boolean {
        val newIsCredit = newTx.direction == Direction.CREDIT
        if (newTx.transactionType in setOf(ImporterTransactionType.INCOME, ImporterTransactionType.REFUND, ImporterTransactionType.INTEREST) && !newIsCredit) return false
        if (newTx.transactionType in setOf(ImporterTransactionType.EXPENSE, ImporterTransactionType.INVESTMENT, ImporterTransactionType.FEE, ImporterTransactionType.CASH_WITHDRAWAL) && newIsCredit) return false
        if (existing.type != TransactionType.TRANSFER && existing.destinationAccountId != newTx.destinationAccountId) return false

        return when (newTx.transactionType) {
            ImporterTransactionType.TRANSFER -> {
                val newDst = newTx.destinationAccountId?.takeIf { it > 0L }
                if (newDst != null) {
                    !newIsCredit && existing.type == TransactionType.TRANSFER &&
                        existing.accountId == newTx.sourceAccountId &&
                        existing.destinationAccountId == newDst
                } else if (newIsCredit) {
                    (existing.type == TransactionType.INCOME && existing.accountId == newTx.sourceAccountId) ||
                        (existing.type == TransactionType.TRANSFER &&
                            (existing.destinationAccountId == newTx.sourceAccountId ||
                                (existing.accountId == newTx.sourceAccountId && existing.destinationAccountId == null)))
                } else {
                    (existing.type == TransactionType.EXPENSE && existing.accountId == newTx.sourceAccountId) ||
                        (existing.type == TransactionType.TRANSFER && existing.accountId == newTx.sourceAccountId)
                }
            }
            ImporterTransactionType.CARD_PAYMENT -> {
                val newDst = newTx.destinationAccountId?.takeIf { it > 0L }
                if (newDst != null) {
                    !newIsCredit && existing.type == TransactionType.TRANSFER &&
                        existing.accountId == newTx.sourceAccountId &&
                        existing.destinationAccountId == newDst
                } else {
                    (existing.type == TransactionType.INCOME && existing.accountId == newTx.sourceAccountId) ||
                        (existing.type == TransactionType.TRANSFER && existing.destinationAccountId == newTx.sourceAccountId)
                }
            }
            ImporterTransactionType.INCOME,
            ImporterTransactionType.REFUND,
            ImporterTransactionType.INTEREST -> {
                existing.type == TransactionType.INCOME && existing.accountId == newTx.sourceAccountId
            }
            ImporterTransactionType.EXPENSE,
            ImporterTransactionType.INVESTMENT,
            ImporterTransactionType.FEE,
            ImporterTransactionType.CASH_WITHDRAWAL -> {
                existing.type == TransactionType.EXPENSE && existing.accountId == newTx.sourceAccountId
            }
            ImporterTransactionType.UNKNOWN -> {
                if (newIsCredit) {
                    (existing.type == TransactionType.INCOME && existing.accountId == newTx.sourceAccountId) ||
                        (existing.type == TransactionType.TRANSFER && existing.destinationAccountId == newTx.sourceAccountId)
                } else {
                    (existing.type == TransactionType.EXPENSE && existing.accountId == newTx.sourceAccountId) ||
                        (existing.type == TransactionType.TRANSFER && existing.accountId == newTx.sourceAccountId)
                }
            }
        }
    }
}
