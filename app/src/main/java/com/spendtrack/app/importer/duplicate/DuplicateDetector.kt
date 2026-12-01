package com.spendtrack.app.importer.duplicate

import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import kotlin.math.abs

object DuplicateDetector {
    fun flagDuplicates(
        imported: List<NormalizedTransaction>,
        existingTransactions: List<TransactionEntity>
    ): List<NormalizedTransaction> {
        val byAccount = existingTransactions.groupBy { it.accountId }
        val existingInterestByAccountAndAccrual = existingTransactions
            .asSequence()
            .filter {
                it.type == TransactionType.INCOME &&
                    (SavingsInterestCalculator.isAutomatedInterestDescription(it.description) ||
                        it.description.contains("interest", ignoreCase = true))
            }
            .mapNotNull { tx ->
                val accDate = SavingsInterestCalculator.extractAccrualDate(tx, InterestCreditFrequency.DAILY)?.toEpochDay()
                    ?: return@mapNotNull null
                (tx.accountId to accDate) to tx
            }
            .toMap()

        return imported.map { newTx ->
            val interestAccrualEpoch = if (
                newTx.transactionType == ImporterTransactionType.INTEREST ||
                SavingsInterestCalculator.isAutomatedInterestDescription(newTx.rawNarration) ||
                SavingsInterestCalculator.isAutomatedInterestDescription(newTx.normalizedMerchant)
            ) {
                (SavingsInterestCalculator.parseInterestDate(newTx.rawNarration)
                    ?: SavingsInterestCalculator.parseInterestDate(newTx.normalizedMerchant))?.toEpochDay()
            } else null

            if (interestAccrualEpoch != null) {
                val existingInterest = existingInterestByAccountAndAccrual[newTx.sourceAccountId to interestAccrualEpoch]
                if (existingInterest != null) {
                    val deltaMismatch = (newTx.amountPaise - existingInterest.amountPaise).takeIf { it != 0L }
                    return@map newTx.copy(
                        status = ImportStatus.DUPLICATE,
                        interestMismatchPaise = newTx.interestMismatchPaise ?: deltaMismatch,
                    )
                }
            }

            val candidates = byAccount[newTx.sourceAccountId] ?: emptyList()
            var exactMatch = false
            var fuzzyMatch = false

            for (existing in candidates) {
                if (existing.amountPaise == newTx.amountPaise) {
                    val dayDiff = abs(existing.dateEpochDay - newTx.dateEpochDay)
                    if (dayDiff == 0L) {
                        exactMatch = true
                        break
                    } else if (dayDiff == 1L) {
                        fuzzyMatch = true
                    }
                }
            }

            val status = when {
                exactMatch -> ImportStatus.DUPLICATE
                fuzzyMatch -> ImportStatus.POSSIBLE_DUPLICATE
                else -> newTx.status
            }

            newTx.copy(status = status)
        }
    }
}
