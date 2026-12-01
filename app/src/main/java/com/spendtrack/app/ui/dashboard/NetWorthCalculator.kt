package com.spendtrack.app.ui.dashboard

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.MetricTrend
import com.spendtrack.app.ui.ledger.PersonLedgerSummary
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Complete current & historical Net Worth calculation model backing both Dashboard & Breakdown screens. */
data class NetWorthBreakdown(
    val cashAccounts: List<AccountEntity>,
    val cashTotalPaise: Long,
    val activeFixedDeposits: List<FixedDepositEntity>,
    val activeFdPrincipalPaise: Long,
    val owedToMePeople: List<PersonLedgerSummary>,
    val owedToMeTotalPaise: Long,
    val creditCards: List<AccountEntity>,
    val creditCardDuesPaise: Long,
    val includedLoans: List<LoanEntity>,
    val excludedLoans: List<LoanEntity>,
    val loansOutstandingPaise: Long,
    val iOwePeople: List<PersonLedgerSummary>,
    val iOweTotalPaise: Long,
    val totalAssetsPaise: Long,
    val totalLiabilitiesPaise: Long,
    val netWorthPaise: Long,
    val previousNetWorthPaise: Long,
    val netWorthDeltaPaise: Long,
    val comparisonDate: LocalDate,
    val trend: MetricTrend,
)

object NetWorthCalculator {

    fun resolveComparisonDate(
        selectedMonth: YearMonth,
        todayDate: LocalDate = LocalDate.now(),
    ): LocalDate {
        val isCurrentMonth = selectedMonth == YearMonth.from(todayDate)
        return if (isCurrentMonth) {
            todayDate.minusMonths(1)
        } else {
            val prevMonth = selectedMonth.minusMonths(1)
            val day = todayDate.dayOfMonth.coerceAtMost(prevMonth.lengthOfMonth())
            prevMonth.atDay(day)
        }
    }

    /**
     * Rolls current [accounts] back through transactions strictly after [compareCutoffEpoch]
     * to estimate account balances at the end of that day.
     */
    fun reconstructHistoricalAccounts(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        compareCutoffEpoch: Long,
    ): List<AccountEntity> {
        val postComparisonTxns = transactions.filter {
            it.dateEpochDay > compareCutoffEpoch &&
                (!it.isExcludedFromCalculations || it.isLoanRepayment || it.keepInAccountBalance)
        }
        if (postComparisonTxns.isEmpty()) return accounts

        return accounts.map { acc ->
            var historicalBalance = acc.balancePaise
            for (tx in postComparisonTxns) {
                if (acc.isCreditCard) {
                    if (tx.accountId == acc.id) {
                        when (tx.type) {
                            TransactionType.EXPENSE -> historicalBalance -= tx.amountPaise
                            TransactionType.INCOME -> historicalBalance += tx.amountPaise
                            TransactionType.TRANSFER -> historicalBalance -= tx.amountPaise
                        }
                    }
                    if (tx.destinationAccountId == acc.id && tx.type == TransactionType.TRANSFER) {
                        historicalBalance += tx.amountPaise
                    }
                } else {
                    if (tx.accountId == acc.id) {
                        when (tx.type) {
                            TransactionType.EXPENSE -> historicalBalance += tx.amountPaise
                            TransactionType.INCOME -> historicalBalance -= tx.amountPaise
                            TransactionType.TRANSFER -> historicalBalance += tx.amountPaise
                        }
                    }
                    if (tx.destinationAccountId == acc.id && tx.type == TransactionType.TRANSFER) {
                        historicalBalance -= tx.amountPaise
                    }
                }
            }
            acc.copy(balancePaise = historicalBalance)
        }
    }

    fun calculate(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        fixedDeposits: List<FixedDepositEntity>,
        loans: List<LoanEntity>,
        owed: List<OwedEntity>,
        selectedMonth: YearMonth,
        todayDate: LocalDate = LocalDate.now(),
        historicalAccountsOverride: List<AccountEntity>? = null,
    ): NetWorthBreakdown {
        val cashAccounts = accounts
            .filterNot { it.isCreditCard }
            .sortedWith(compareByDescending<AccountEntity> { it.balancePaise }.thenBy { it.name.lowercase(Locale.ROOT) })
        val cashTotalPaise = cashAccounts.sumOf { it.balancePaise }

        val activeFds = fixedDeposits
            .filter { it.status == FixedDepositStatus.ACTIVE }
            .sortedByDescending { it.principalPaise }
        val activeFdPrincipalPaise = activeFds.sumOf { it.principalPaise }

        val personSummaries = PersonalLedgerCalculator.consolidateByPerson(owed)
        val owedToMePeople = personSummaries.filter { it.netDirection == OwedDirection.OWED_TO_ME && it.netAmountPaise > 0L }
        val iOwePeople = personSummaries.filter { it.netDirection == OwedDirection.I_OWE && it.netAmountPaise > 0L }
        val owedToMeTotalPaise = owedToMePeople.sumOf { it.netAmountPaise }
        val iOweTotalPaise = iOwePeople.sumOf { it.netAmountPaise }
        val netOwedPaise = owedToMeTotalPaise - iOweTotalPaise

        val creditCards = accounts
            .filter { it.isCreditCard }
            .sortedWith(compareByDescending<AccountEntity> { it.balancePaise }.thenBy { it.name.lowercase(Locale.ROOT) })
        val creditCardDuesPaise = creditCards.sumOf { it.balancePaise.coerceAtLeast(0L) }

        val includedLoans = loans
            .filter { it.includeInNetWorth }
            .sortedByDescending { it.currentOutstandingPaise }
        val excludedLoans = loans
            .filterNot { it.includeInNetWorth }
            .sortedByDescending { it.currentOutstandingPaise }
        val loansOutstandingPaise = includedLoans.sumOf { it.currentOutstandingPaise }

        val totalAssetsPaise = cashTotalPaise + activeFdPrincipalPaise + owedToMeTotalPaise
        val totalLiabilitiesPaise = creditCardDuesPaise + loansOutstandingPaise + iOweTotalPaise
        val netWorthPaise = cashTotalPaise + activeFdPrincipalPaise + netOwedPaise - creditCardDuesPaise - loansOutstandingPaise

        val comparisonDate = resolveComparisonDate(selectedMonth, todayDate)
        val compareCutoffEpoch = comparisonDate.toEpochDay()
        val historicalAccounts = historicalAccountsOverride
            ?: reconstructHistoricalAccounts(accounts, transactions, compareCutoffEpoch)

        val prevCashPaise = historicalAccounts.filterNot { it.isCreditCard }.sumOf { it.balancePaise }
        val prevCardDuesPaise = historicalAccounts.filter { it.isCreditCard }.sumOf { it.balancePaise.coerceAtLeast(0L) }

        val includedLoanIds = includedLoans.mapTo(HashSet()) { it.id }
        val repaidIncludedLoansAfterCutoff = transactions.sumOf { tx ->
            if (tx.dateEpochDay > compareCutoffEpoch &&
                tx.isLoanRepayment &&
                (tx.originalExpenseId == null || includedLoanIds.contains(tx.originalExpenseId))
            ) {
                tx.amountPaise
            } else {
                0L
            }
        }
        val prevLoansPaise = loansOutstandingPaise + repaidIncludedLoansAfterCutoff

        // Reverse ledger increments created by shared expenses after cutoff so full cash rollback
        // doesn't double-count the recoverable portion into Net Worth.
        val sharedOwedCreatedAfterCutoff = transactions.sumOf { tx ->
            if (tx.dateEpochDay <= compareCutoffEpoch ||
                tx.type != TransactionType.EXPENSE ||
                !tx.isShared ||
                tx.isExcludedFromCalculations
            ) {
                0L
            } else {
                estimateNetOwedCreatedBySharedExpense(tx)
            }
        }
        val prevOwedPaise = netOwedPaise - sharedOwedCreatedAfterCutoff

        // Non-existing FD creation and matured FD principal payout cancel 1:1 between cash and active FD principal,
        // while matured FD interest INCOME transactions are already reversed inside historicalAccounts.
        val prevNetWorthPaise = prevCashPaise + activeFdPrincipalPaise + prevOwedPaise - prevCardDuesPaise - prevLoansPaise
        val netWorthDeltaPaise = netWorthPaise - prevNetWorthPaise

        val trendPct = if (prevNetWorthPaise == 0L) {
            if (netWorthPaise == 0L) 0 else 100
        } else {
            ((abs(netWorthDeltaPaise).toDouble() / abs(prevNetWorthPaise).toDouble()) * 100.0)
                .roundToInt()
                .coerceAtMost(999)
        }
        val trend = MetricTrend(
            isPositive = netWorthPaise >= prevNetWorthPaise,
            isUp = netWorthPaise >= prevNetWorthPaise,
            percentage = trendPct
        )

        return NetWorthBreakdown(
            cashAccounts = cashAccounts,
            cashTotalPaise = cashTotalPaise,
            activeFixedDeposits = activeFds,
            activeFdPrincipalPaise = activeFdPrincipalPaise,
            owedToMePeople = owedToMePeople,
            owedToMeTotalPaise = owedToMeTotalPaise,
            creditCards = creditCards,
            creditCardDuesPaise = creditCardDuesPaise,
            includedLoans = includedLoans,
            excludedLoans = excludedLoans,
            loansOutstandingPaise = loansOutstandingPaise,
            iOwePeople = iOwePeople,
            iOweTotalPaise = iOweTotalPaise,
            totalAssetsPaise = totalAssetsPaise,
            totalLiabilitiesPaise = totalLiabilitiesPaise,
            netWorthPaise = netWorthPaise,
            previousNetWorthPaise = prevNetWorthPaise,
            netWorthDeltaPaise = netWorthDeltaPaise,
            comparisonDate = comparisonDate,
            trend = trend,
        )
    }

    private fun estimateNetOwedCreatedBySharedExpense(tx: TransactionEntity): Long {
        val split = SharedExpenseHelper.deserialize(tx.splitDetails)
        if (split != null && split.shares.isNotEmpty()) {
            val payer = split.payer
            val isUserPayer = payer.equals("You", ignoreCase = true) || payer.equals("Me", ignoreCase = true)
            return if (isUserPayer) {
                split.shares.entries.sumOf { (person, share) ->
                    val isSelf = person.equals(payer, ignoreCase = true) ||
                        person.equals("You", ignoreCase = true) ||
                        person.equals("Me", ignoreCase = true)
                    if (!isSelf && share > 0L) share else 0L
                }
            } else {
                val myShare = split.shares["You"] ?: split.shares["Me"] ?: (tx.mySharePaise ?: 0L)
                -myShare.coerceAtLeast(0L)
            }
        }
        return if (tx.sharedWith.isNotBlank()) {
            (tx.amountPaise - (tx.mySharePaise ?: tx.amountPaise)).coerceAtLeast(0L)
        } else {
            0L
        }
    }
}
