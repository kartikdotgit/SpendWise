package com.spendtrack.app.importer.matching

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import kotlin.math.abs

object TransferMatcher {
    private val transferCueRegex = Regex(
        """\b(?:transfer|self|own\s*a/?c|internal|sweep|neft|imps|rtgs|card\s*payment|credit\s*card|cc\s*payments?|cc\s*repayments?|ccrepayments?|billdesk|cred|repayment|auto\s*debit|nach)\b""",
        RegexOption.IGNORE_CASE
    )

    private fun isInterestTransaction(tx: NormalizedTransaction): Boolean =
        tx.transactionType == ImporterTransactionType.INTEREST ||
            SavingsInterestCalculator.isAutomatedInterestDescription(tx.rawNarration) ||
            SavingsInterestCalculator.isAutomatedInterestDescription(tx.normalizedMerchant)

    private fun canPairDebitToCredit(
        debitTx: NormalizedTransaction,
        creditTx: NormalizedTransaction,
        accountsById: Map<Long, AccountEntity>,
    ): Boolean {
        val creditAccount = accountsById[creditTx.sourceAccountId]
        val debitAccount = accountsById[debitTx.sourceAccountId]
        if (creditAccount != null) {
            return SliceAccountPolicy.canReceiveTransaction(
                target = creditAccount,
                type = TransactionType.TRANSFER,
                sourceAccount = debitAccount,
            )
        }
        return true
    }

    private fun hasTransferEvidence(tx1: NormalizedTransaction, tx2: NormalizedTransaction): Boolean {
        if (isInterestTransaction(tx1) || isInterestTransaction(tx2)) {
            return false
        }
        val ref1 = tx1.referenceNumber?.trim()?.takeIf { it.isNotBlank() }
        val ref2 = tx2.referenceNumber?.trim()?.takeIf { it.isNotBlank() }
        if (ref1 != null && ref2 != null) {
            val matchesRef = ref1.equals(ref2, ignoreCase = true) ||
                (minOf(ref1.length, ref2.length) >= 6 &&
                    (ref1.contains(ref2, ignoreCase = true) || ref2.contains(ref1, ignoreCase = true)))
            if (!matchesRef) {
                return false
            }
            return true
        }
        if (tx1.transactionType == ImporterTransactionType.TRANSFER ||
            tx1.transactionType == ImporterTransactionType.CARD_PAYMENT ||
            tx2.transactionType == ImporterTransactionType.TRANSFER ||
            tx2.transactionType == ImporterTransactionType.CARD_PAYMENT
        ) {
            return true
        }
        return transferCueRegex.containsMatchIn("${tx1.rawNarration} ${tx1.normalizedMerchant}") ||
            transferCueRegex.containsMatchIn("${tx2.rawNarration} ${tx2.normalizedMerchant}")
    }

    fun matchTransfers(
        transactions: List<NormalizedTransaction>,
        accountsById: Map<Long, AccountEntity> = emptyMap(),
    ): List<NormalizedTransaction> {
        val result = transactions.toMutableList()
        val processedIndices = mutableSetOf<Int>()

        for (i in result.indices) {
            if (i in processedIndices) continue
            val tx1 = result[i]
            if (isInterestTransaction(tx1)) continue

            // Require transfer/payment cues or matching reference before pairing cross-account entries
            val matchIndex = result.indices.firstOrNull { j ->
                val tx2 = result[j]
                j != i && j !in processedIndices &&
                    !isInterestTransaction(tx2) &&
                    tx2.sourceAccountId != tx1.sourceAccountId &&
                    tx2.amountPaise == tx1.amountPaise &&
                    tx2.direction != tx1.direction &&
                    abs(tx2.dateEpochDay - tx1.dateEpochDay) <= 2 &&
                    run {
                        val debitCandidate = if (tx1.direction == Direction.DEBIT) tx1 else tx2
                        val creditCandidate = if (tx1.direction == Direction.CREDIT) tx1 else tx2
                        canPairDebitToCredit(debitCandidate, creditCandidate, accountsById)
                    } &&
                    hasTransferEvidence(tx1, tx2)
            }

            if (matchIndex != null) {
                val tx2 = result[matchIndex]

                val debitTx = if (tx1.direction == Direction.DEBIT) tx1 else tx2
                val creditTx = if (tx1.direction == Direction.CREDIT) tx1 else tx2

                val isCardPayment = creditTx.transactionType == ImporterTransactionType.CARD_PAYMENT ||
                    debitTx.transactionType == ImporterTransactionType.CARD_PAYMENT ||
                    accountsById[creditTx.sourceAccountId]?.isCreditCard == true

                val matchedTransfer = debitTx.copy(
                    transactionType = if (isCardPayment) ImporterTransactionType.CARD_PAYMENT else ImporterTransactionType.TRANSFER,
                    destinationAccountId = creditTx.sourceAccountId
                )

                // Mark creditTx as duplicate or excluded so we don't import it twice
                val excludedCredit = creditTx.copy(
                    status = com.spendtrack.app.importer.model.ImportStatus.EXCLUDED,
                    reviewStatus = com.spendtrack.app.importer.model.ReviewStatus.REMOVED
                )

                result[if (tx1.direction == Direction.DEBIT) i else matchIndex] = matchedTransfer
                result[if (tx1.direction == Direction.CREDIT) i else matchIndex] = excludedCredit
                
                processedIndices.add(i)
                processedIndices.add(matchIndex)
            }
        }
        return result
    }
}
