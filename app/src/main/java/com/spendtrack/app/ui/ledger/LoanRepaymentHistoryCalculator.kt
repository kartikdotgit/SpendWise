package com.spendtrack.app.ui.ledger

import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.TransactionEntity

data class LoanRepaymentRecord(
    val transaction: TransactionEntity,
    val note: String,
)

object LoanRepaymentHistoryCalculator {

    private const val PREFIX = "Loan Repayment:"

    fun repaymentsForLoan(
        loan: LoanEntity,
        transactions: List<TransactionEntity>,
    ): List<LoanRepaymentRecord> {
        val exactPrefix = "$PREFIX ${loan.name}"
        return transactions
            .filter { tx ->
                val isLoanTx = tx.isLoanRepayment || tx.description.startsWith(PREFIX)
                if (!isLoanTx) return@filter false
                if (tx.originalExpenseId != null) {
                    tx.originalExpenseId == loan.id
                } else {
                    tx.description == exactPrefix || tx.description.startsWith("$exactPrefix —")
                }
            }
            .sortedWith(
                compareByDescending<TransactionEntity> { it.dateEpochDay }
                    .thenByDescending { it.id }
            )
            .map { tx ->
                val notePart = tx.description.substringAfter(" — ", "").trim()
                LoanRepaymentRecord(
                    transaction = tx,
                    note = notePart,
                )
            }
    }
}
