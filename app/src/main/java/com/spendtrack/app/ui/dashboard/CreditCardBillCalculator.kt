package com.spendtrack.app.ui.dashboard

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.affectsAccountBalance
import java.time.LocalDate

/**
 * Holds a credit-card account together with its statement-period bill amount.
 * [prevStatementDate] and [currStatementDate] are the two statement generation dates
 * (e.g. 15 Oct and 15 Nov) shown in the UI label. The charge window runs from the day
 * after [prevStatementDate] through [currStatementDate] inclusive.
 */
data class PendingBill(
    val card: AccountEntity,
    val statementAmountPaise: Long,
    val prevStatementDate: LocalDate,
    val currStatementDate: LocalDate,
)

object CreditCardBillCalculator {

    /**
     * Calculates the pending statement bill for a given credit card account.
     * The unpaid statement bill is the card's current balance minus any unbilled
     * charges incurred after the statement generation date.
     */
    fun calculatePendingBill(
        account: AccountEntity,
        transactions: List<TransactionEntity>,
        todayDate: LocalDate = LocalDate.now(),
        settlementTxIds: Set<Long> = emptySet(),
    ): PendingBill? {
        if (!account.isCreditCard || account.balancePaise <= 0L) return null
        val cycleDay = (account.statementCycleDay ?: 1).coerceAtLeast(1)

        val currMonthDay = cycleDay.coerceAtMost(todayDate.lengthOfMonth())
        val currStatementDate = if (todayDate.dayOfMonth >= currMonthDay) {
            todayDate.withDayOfMonth(currMonthDay)
        } else {
            val prevMonth = todayDate.minusMonths(1)
            prevMonth.withDayOfMonth(cycleDay.coerceAtMost(prevMonth.lengthOfMonth()))
        }
        val prevStatementMonth = currStatementDate.minusMonths(1)
        val prevStatementDate = prevStatementMonth.withDayOfMonth(cycleDay.coerceAtMost(prevStatementMonth.lengthOfMonth()))
        val periodEndEpoch = currStatementDate.toEpochDay()

        // Net post-statement charges (expenses & outgoing card transfers minus refunds/cashbacks) on this card.
        // Spends made after the statement date are unbilled and belong to the next cycle.
        val postStatementTxns = transactions.filter { tx ->
            tx.accountId == account.id &&
                tx.dateEpochDay > periodEndEpoch &&
                affectsAccountBalance(tx, settlementTxIds)
        }
        val postStatementCharges = postStatementTxns
            .filter { it.type == TransactionType.EXPENSE || it.type == TransactionType.TRANSFER }
            .sumOf { it.amountPaise }
        val postStatementRefunds = postStatementTxns
            .filter { it.type == TransactionType.INCOME }
            .sumOf { it.amountPaise }
        val netPostStatementSpends = (postStatementCharges - postStatementRefunds).coerceAtLeast(0L)

        // The unpaid statement bill is the card's current balance minus any unbilled
        // charges incurred after the statement generation date.
        val unpaid = (account.balancePaise - netPostStatementSpends).coerceAtLeast(0L)
        return if (unpaid <= 0L) null
        else PendingBill(
            card = account,
            statementAmountPaise = unpaid,
            prevStatementDate = prevStatementDate,
            currStatementDate = currStatementDate,
        )
    }

    /**
     * Calculates pending bills across all credit card accounts.
     */
    fun calculateAllPendingBills(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        todayDate: LocalDate = LocalDate.now(),
        settlementTxIds: Set<Long> = emptySet(),
    ): List<PendingBill> {
        return accounts.mapNotNull { calculatePendingBill(it, transactions, todayDate, settlementTxIds) }
    }
}
