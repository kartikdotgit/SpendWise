package com.spendtrack.app.ui.dashboard

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.WalletEffect
import com.spendtrack.app.data.local.allocationEffectsByTransaction
import com.spendtrack.app.data.local.walletEffect
import com.spendtrack.app.ui.MetricTrend
import com.spendtrack.app.domain.PersonLedgerSummary
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.checkedAbsOrNull
import com.spendtrack.app.domain.checkedAddOrNull
import com.spendtrack.app.domain.checkedNegateOrNull
import com.spendtrack.app.domain.checkedSubOrNull
import com.spendtrack.app.domain.checkedSumOrNull
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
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
    val cashTotalNeedsReview: Boolean = false,
    val activeFdNeedsReview: Boolean = false,
    val owedToMeNeedsReview: Boolean = false,
    val creditCardDuesNeedsReview: Boolean = false,
    val loansNeedsReview: Boolean = false,
    val iOweNeedsReview: Boolean = false,
    val totalAssetsNeedsReview: Boolean = false,
    val totalLiabilitiesNeedsReview: Boolean = false,
    val previousNetWorthNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
)

object NetWorthCalculator {

    fun resolveComparisonDate(
        selectedMonth: YearMonth,
        todayDate: LocalDate = LocalDate.now(),
    ): LocalDate {
        val isCompletedPastMonth = selectedMonth.isBefore(YearMonth.from(todayDate))
        return if (isCompletedPastMonth) {
            selectedMonth.minusMonths(1).atEndOfMonth()
        } else {
            todayDate.minusMonths(1)
        }
    }

    fun resolveSnapshotDate(
        selectedMonth: YearMonth,
        todayDate: LocalDate = LocalDate.now(),
    ): LocalDate? = if (selectedMonth.isBefore(YearMonth.from(todayDate))) {
        selectedMonth.atEndOfMonth()
    } else {
        null
    }

    /**
     * Rolls current [accounts] back through transactions and FD principal locks/maturities strictly
     * after [compareCutoffEpoch] to estimate account balances at the end of that day.
     */
    internal data class HistoricalAccountsResult(
        val accounts: List<AccountEntity>,
        val needsReview: Boolean,
    )

    internal data class HistoricalPersonSummariesResult(
        val summaries: List<PersonLedgerSummary>,
        val needsReview: Boolean,
    )

    internal data class LoansAtCutoffResult(
        val loans: List<LoanEntity>,
        val totalOutstandingPaise: Long,
        val needsReview: Boolean,
    )

    fun reconstructHistoricalAccounts(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        compareCutoffEpoch: Long,
        settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
        fixedDeposits: List<FixedDepositEntity> = emptyList(),
    ): List<AccountEntity> = reconstructHistoricalAccountsChecked(
        accounts = accounts,
        transactions = transactions,
        compareCutoffEpoch = compareCutoffEpoch,
        settlementAllocations = settlementAllocations,
        fixedDeposits = fixedDeposits,
    ).accounts

    internal fun reconstructHistoricalAccountsChecked(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        compareCutoffEpoch: Long,
        settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
        fixedDeposits: List<FixedDepositEntity> = emptyList(),
    ): HistoricalAccountsResult {
        val effects = if (settlementAllocations.isEmpty()) emptyMap() else settlementAllocations.allocationEffectsByTransaction()
        val hasPostComparisonFds = fixedDeposits.any {
            (!it.isExisting && it.startDateEpochDay > compareCutoffEpoch) ||
                (it.status == FixedDepositStatus.MATURED && it.maturityDateEpochDay > compareCutoffEpoch)
        }
        if (accounts.isEmpty()) return HistoricalAccountsResult(accounts, needsReview = false)

        val indexByAccountId = HashMap<Long, Int>(accounts.size * 2)
        for (i in accounts.indices) {
            indexByAccountId[accounts[i].id] = i
        }
        // Positive cashDelta follows non-credit-card sign (+exp, -inc, +transferOut, -transferIn); credit cards negate it.
        val cashSignDelta = LongArray(accounts.size)
        var anyPostComparisonTx = false
        var overflowed = false
        for (tx in transactions) {
            if (tx.dateEpochDay <= compareCutoffEpoch || tx.walletEffect(effects[tx.id]) != WalletEffect.CASH) continue
            anyPostComparisonTx = true
            val srcIdx = indexByAccountId[tx.accountId]
            if (srcIdx != null) {
                val delta = when (tx.type) {
                    TransactionType.EXPENSE -> tx.amountPaise
                    TransactionType.INCOME -> checkedNegateOrNull(tx.amountPaise)
                    TransactionType.TRANSFER -> tx.amountPaise
                }
                val next = delta?.let { checkedAddOrNull(cashSignDelta[srcIdx], it) }
                if (next == null) overflowed = true else cashSignDelta[srcIdx] = next
            }
            if (tx.type == TransactionType.TRANSFER) {
                val dstId = tx.destinationAccountId
                val dstIdx = if (dstId != null) indexByAccountId[dstId] else null
                if (dstIdx != null) {
                    val next = checkedSubOrNull(cashSignDelta[dstIdx], tx.amountPaise)
                    if (next == null) overflowed = true else cashSignDelta[dstIdx] = next
                }
            }
        }
        if (!anyPostComparisonTx && !hasPostComparisonFds) {
            return HistoricalAccountsResult(accounts, needsReview = overflowed)
        }

        val reconstructed = accounts.mapIndexed { idx, acc ->
            var accountOverflow = false
            val delta = if (acc.isCreditCard) {
                checkedNegateOrNull(cashSignDelta[idx]) ?: run { accountOverflow = true; 0L }
            } else {
                cashSignDelta[idx]
            }
            var historicalBalance = if (accountOverflow) 0L else {
                checkedAddOrNull(acc.balancePaise, delta) ?: run { accountOverflow = true; 0L }
            }
            if (!acc.isCreditCard && !accountOverflow) {
                for (fd in fixedDeposits) {
                    if (fd.linkedAccountId != acc.id) continue
                    if (!fd.isExisting && fd.startDateEpochDay > compareCutoffEpoch) {
                        historicalBalance = checkedAddOrNull(historicalBalance, fd.principalPaise) ?: run {
                            accountOverflow = true
                            0L
                        }
                    }
                    if (!accountOverflow && fd.status == FixedDepositStatus.MATURED && fd.maturityDateEpochDay > compareCutoffEpoch) {
                        historicalBalance = checkedSubOrNull(historicalBalance, fd.principalPaise) ?: run {
                            accountOverflow = true
                            0L
                        }
                    }
                }
            }
            if (overflowed || accountOverflow) {
                // Recompute this account with arbitrary-precision BigInteger so intermediate cancellations
                // yield exact representable balances while genuinely out-of-range finals fail closed.
                val exact = reconstructAccountExactBigInteger(
                    account = acc,
                    transactions = transactions,
                    effects = effects,
                    fixedDeposits = fixedDeposits,
                    compareCutoffEpoch = compareCutoffEpoch,
                )
                val asLong = exact.takeIf { it >= BIG_LONG_MIN && it <= BIG_LONG_MAX }?.toLong()
                if (asLong == null) {
                    overflowed = true
                    acc.copy(balancePaise = 0L)
                } else {
                    acc.copy(balancePaise = asLong)
                }
            } else {
                acc.copy(balancePaise = historicalBalance)
            }
        }
        if (overflowed) {
            // Re-verify per-account overflow cleanly in case an earlier account triggered the global overflow flag.
            var anyAccountOutOfRange = false
            val verified = accounts.map { acc ->
                val exact = reconstructAccountExactBigInteger(
                    account = acc,
                    transactions = transactions,
                    effects = effects,
                    fixedDeposits = fixedDeposits,
                    compareCutoffEpoch = compareCutoffEpoch,
                )
                val asLong = exact.takeIf { it >= BIG_LONG_MIN && it <= BIG_LONG_MAX }?.toLong()
                if (asLong == null) {
                    anyAccountOutOfRange = true
                    acc.copy(balancePaise = 0L)
                } else {
                    acc.copy(balancePaise = asLong)
                }
            }
            return HistoricalAccountsResult(verified, needsReview = anyAccountOutOfRange)
        }
        return HistoricalAccountsResult(reconstructed, needsReview = false)
    }

    private val BIG_LONG_MIN: BigInteger = BigInteger.valueOf(Long.MIN_VALUE)
    private val BIG_LONG_MAX: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)

    private fun reconstructAccountExactBigInteger(
        account: AccountEntity,
        transactions: List<TransactionEntity>,
        effects: Map<Long, WalletEffect>,
        fixedDeposits: List<FixedDepositEntity>,
        compareCutoffEpoch: Long,
    ): BigInteger {
        var cashDelta = BigInteger.ZERO
        for (tx in transactions) {
            if (tx.dateEpochDay <= compareCutoffEpoch || tx.walletEffect(effects[tx.id]) != WalletEffect.CASH) continue
            val amt = BigInteger.valueOf(tx.amountPaise)
            if (tx.accountId == account.id) {
                cashDelta = when (tx.type) {
                    TransactionType.EXPENSE -> cashDelta.add(amt)
                    TransactionType.INCOME -> cashDelta.subtract(amt)
                    TransactionType.TRANSFER -> cashDelta.add(amt)
                }
            }
            if (tx.type == TransactionType.TRANSFER && tx.destinationAccountId == account.id) {
                cashDelta = cashDelta.subtract(amt)
            }
        }
        val signedDelta = if (account.isCreditCard) cashDelta.negate() else cashDelta
        var total = BigInteger.valueOf(account.balancePaise).add(signedDelta)
        if (!account.isCreditCard) {
            for (fd in fixedDeposits) {
                if (fd.linkedAccountId != account.id) continue
                val principal = BigInteger.valueOf(fd.principalPaise)
                if (!fd.isExisting && fd.startDateEpochDay > compareCutoffEpoch) {
                    total = total.add(principal)
                }
                if (fd.status == FixedDepositStatus.MATURED && fd.maturityDateEpochDay > compareCutoffEpoch) {
                    total = total.subtract(principal)
                }
            }
        }
        return total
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
        settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
        snapshotAccountsOverride: List<AccountEntity>? = null,
        historicalAccountsNeedsReview: Boolean = false,
        snapshotAccountsNeedsReview: Boolean = false,
    ): NetWorthBreakdown {
        val snapshotDate = resolveSnapshotDate(selectedMonth, todayDate)
        val snapshotCutoffEpoch = snapshotDate?.toEpochDay()
        val snapshotAccountsResult = when {
            snapshotCutoffEpoch == null -> HistoricalAccountsResult(accounts, needsReview = false)
            snapshotAccountsOverride != null -> HistoricalAccountsResult(snapshotAccountsOverride, needsReview = snapshotAccountsNeedsReview)
            else -> reconstructHistoricalAccountsChecked(
                accounts = accounts,
                transactions = transactions,
                compareCutoffEpoch = snapshotCutoffEpoch,
                settlementAllocations = settlementAllocations,
                fixedDeposits = fixedDeposits,
            )
        }
        val snapshotAccounts = snapshotAccountsResult.accounts

        val cashAccounts = snapshotAccounts
            .filterNot { it.isCreditCard }
            .sortedWith(compareByDescending<AccountEntity> { it.balancePaise }.thenBy { it.name.lowercase(Locale.ROOT) })
        val checkedCashTotal = checkedSumOrNull(cashAccounts) { it.balancePaise }
        val cashTotalNeedsReview = snapshotAccountsResult.needsReview || checkedCashTotal == null
        val cashTotalPaise = checkedCashTotal ?: 0L

        val activeFds = if (snapshotCutoffEpoch == null) {
            fixedDeposits
                .filter { it.status == FixedDepositStatus.ACTIVE }
                .sortedByDescending { it.principalPaise }
        } else {
            reconstructActiveFixedDepositsAtCutoff(fixedDeposits, snapshotCutoffEpoch)
        }
        val checkedFdTotal = checkedSumOrNull(activeFds) { it.principalPaise }
        val activeFdNeedsReview = checkedFdTotal == null
        val activeFdPrincipalPaise = checkedFdTotal ?: 0L

        val livePersonSummaries = PersonalLedgerCalculator.forDisplay(owed, settlementAllocations, transactions)
        val personSummaryResult = if (snapshotCutoffEpoch == null) {
            HistoricalPersonSummariesResult(
                summaries = livePersonSummaries,
                needsReview = livePersonSummaries.any { it.needsReview },
            )
        } else {
            reconstructPersonSummariesAtCutoffChecked(
                liveSummaries = livePersonSummaries,
                transactions = transactions,
                owed = owed,
                settlementAllocations = settlementAllocations,
                cutoffEpoch = snapshotCutoffEpoch,
            )
        }
        val personSummaries = personSummaryResult.summaries
        val reviewSummaries = personSummaries.filter { it.needsReview }
        val owedToMePeople = personSummaries.filter { !it.needsReview && it.netDirection == OwedDirection.OWED_TO_ME && it.netAmountPaise > 0L }
        val iOwePeople = personSummaries.filter { !it.needsReview && it.netDirection == OwedDirection.I_OWE && it.netAmountPaise > 0L }
        val checkedOwedToMeTotal = checkedSumOrNull(owedToMePeople) { it.netAmountPaise }
        val checkedIOweTotal = checkedSumOrNull(iOwePeople) { it.netAmountPaise }
        val reviewTouchesOwedToMe = reviewSummaries.any { summary ->
            summary.entries.isEmpty() || summary.entries.any { it.direction == OwedDirection.OWED_TO_ME }
        }
        val reviewTouchesIOwe = reviewSummaries.any { summary ->
            summary.entries.isEmpty() || summary.entries.any { it.direction == OwedDirection.I_OWE }
        }
        val owedToMeNeedsReview = checkedOwedToMeTotal == null || reviewTouchesOwedToMe
        val iOweNeedsReview = checkedIOweTotal == null || reviewTouchesIOwe
        val owedToMeTotalPaise = if (owedToMeNeedsReview) 0L else checkedOwedToMeTotal
        val iOweTotalPaise = if (iOweNeedsReview) 0L else checkedIOweTotal
        val anyOwedNeedsReview = personSummaryResult.needsReview || owedToMeNeedsReview || iOweNeedsReview

        val creditCards = snapshotAccounts
            .filter { it.isCreditCard }
            .sortedWith(compareByDescending<AccountEntity> { it.balancePaise }.thenBy { it.name.lowercase(Locale.ROOT) })
        val checkedCardDues = checkedSumOrNull(creditCards) { it.balancePaise.coerceAtLeast(0L) }
        val creditCardDuesNeedsReview = snapshotAccountsResult.needsReview || checkedCardDues == null
        val creditCardDuesPaise = checkedCardDues ?: 0L

        val rawIncludedLoans = loans.filter { it.includeInNetWorth }
        val excludedLoans = loans
            .filterNot { it.includeInNetWorth }
            .sortedByDescending { it.currentOutstandingPaise }
        val loansResult = if (snapshotCutoffEpoch == null) {
            val sorted = rawIncludedLoans.sortedByDescending { it.currentOutstandingPaise }
            val checkedTotal = checkedSumOrNull(sorted) { it.currentOutstandingPaise }
            LoansAtCutoffResult(sorted, checkedTotal ?: 0L, needsReview = checkedTotal == null)
        } else {
            reconstructLoansAtCutoffChecked(rawIncludedLoans, transactions, snapshotCutoffEpoch)
        }
        val includedLoans = loansResult.loans
        val loansNeedsReview = loansResult.needsReview
        val loansOutstandingPaise = loansResult.totalOutstandingPaise

        val checkedAssets = if (cashTotalNeedsReview || activeFdNeedsReview || owedToMeNeedsReview) {
            null
        } else {
            checkedAddOrNull(cashTotalPaise, activeFdPrincipalPaise)?.let { checkedAddOrNull(it, owedToMeTotalPaise) }
        }
        val totalAssetsNeedsReview = checkedAssets == null
        val totalAssetsPaise = checkedAssets ?: 0L

        val checkedLiabilities = if (creditCardDuesNeedsReview || loansNeedsReview || iOweNeedsReview) {
            null
        } else {
            checkedAddOrNull(creditCardDuesPaise, loansOutstandingPaise)?.let { checkedAddOrNull(it, iOweTotalPaise) }
        }
        val totalLiabilitiesNeedsReview = checkedLiabilities == null
        val totalLiabilitiesPaise = checkedLiabilities ?: 0L

        val checkedNetWorth = if (totalAssetsNeedsReview || totalLiabilitiesNeedsReview || anyOwedNeedsReview) {
            null
        } else {
            checkedSubOrNull(totalAssetsPaise, totalLiabilitiesPaise)
        }
        val overallNeedsReview = totalAssetsNeedsReview || totalLiabilitiesNeedsReview || anyOwedNeedsReview || checkedNetWorth == null
        val netWorthPaise = checkedNetWorth ?: 0L

        val comparisonDate = resolveComparisonDate(selectedMonth, todayDate)
        val compareCutoffEpoch = comparisonDate.toEpochDay()
        val historicalResult = if (historicalAccountsOverride != null) {
            HistoricalAccountsResult(historicalAccountsOverride, needsReview = historicalAccountsNeedsReview)
        } else {
            reconstructHistoricalAccountsChecked(
                accounts = accounts,
                transactions = transactions,
                compareCutoffEpoch = compareCutoffEpoch,
                settlementAllocations = settlementAllocations,
                fixedDeposits = fixedDeposits,
            )
        }
        val historicalAccounts = historicalResult.accounts

        val checkedPrevCash = checkedSumOrNull(historicalAccounts.filterNot { it.isCreditCard }) { it.balancePaise }
        val checkedPrevCardDues = checkedSumOrNull(historicalAccounts.filter { it.isCreditCard }) { it.balancePaise.coerceAtLeast(0L) }
        val prevLoansResult = reconstructLoansAtCutoffChecked(rawIncludedLoans, transactions, compareCutoffEpoch)
        val checkedLiveNetOwed = if (livePersonSummaries.any { it.needsReview }) {
            null
        } else {
            var sum = 0L
            var ok = true
            for (item in livePersonSummaries) {
                val next = checkedAddOrNull(sum, item.netSignedPaise)
                if (next == null) {
                    ok = false
                    break
                }
                sum = next
            }
            if (ok) sum else null
        }
        val checkedPrevOwed = checkedLiveNetOwed?.let { liveNet ->
            reconstructNetOwedAtCutoffOrNull(
                liveNetOwedPaise = liveNet,
                transactions = transactions,
                owed = owed,
                settlementAllocations = settlementAllocations,
                cutoffEpoch = compareCutoffEpoch,
            )
        }
        val checkedPrevFd = checkedSumOrNull(reconstructActiveFixedDepositsAtCutoff(fixedDeposits, compareCutoffEpoch)) {
            it.principalPaise
        }?.coerceAtLeast(0L)

        val checkedPrevNetWorth = if (
            historicalResult.needsReview ||
            checkedPrevCash == null ||
            checkedPrevCardDues == null ||
            prevLoansResult.needsReview ||
            checkedPrevOwed == null ||
            checkedPrevFd == null
        ) {
            null
        } else {
            checkedAddOrNull(checkedPrevCash, checkedPrevFd)
                ?.let { checkedAddOrNull(it, checkedPrevOwed) }
                ?.let { checkedSubOrNull(it, checkedPrevCardDues) }
                ?.let { checkedSubOrNull(it, prevLoansResult.totalOutstandingPaise) }
        }
        val checkedDelta = if (!overallNeedsReview && checkedPrevNetWorth != null) {
            checkedSubOrNull(netWorthPaise, checkedPrevNetWorth)
        } else {
            null
        }
        val absPrev = checkedPrevNetWorth?.let { checkedAbsOrNull(it) }
        val absDelta = checkedDelta?.let { checkedAbsOrNull(it) }
        val previousNetWorthNeedsReview = checkedPrevNetWorth == null || absPrev == null ||
            (!overallNeedsReview && (checkedDelta == null || absDelta == null))
        val prevNetWorthPaise = checkedPrevNetWorth ?: 0L
        val netWorthDeltaPaise = checkedDelta ?: 0L

        val trendPct = if (previousNetWorthNeedsReview || overallNeedsReview || absDelta == null) {
            0
        } else if (prevNetWorthPaise == 0L) {
            if (netWorthPaise == 0L) 0 else 100
        } else {
            ((absDelta.toDouble() / absPrev.toDouble()) * 100.0)
                .roundToInt()
                .coerceAtMost(999)
        }
        val trend = MetricTrend(
            isPositive = !overallNeedsReview && !previousNetWorthNeedsReview && netWorthPaise >= prevNetWorthPaise,
            isUp = !overallNeedsReview && !previousNetWorthNeedsReview && netWorthPaise >= prevNetWorthPaise,
            percentage = trendPct,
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
            cashTotalNeedsReview = cashTotalNeedsReview,
            activeFdNeedsReview = activeFdNeedsReview,
            owedToMeNeedsReview = owedToMeNeedsReview,
            creditCardDuesNeedsReview = creditCardDuesNeedsReview,
            loansNeedsReview = loansNeedsReview,
            iOweNeedsReview = iOweNeedsReview,
            totalAssetsNeedsReview = totalAssetsNeedsReview,
            totalLiabilitiesNeedsReview = totalLiabilitiesNeedsReview,
            previousNetWorthNeedsReview = previousNetWorthNeedsReview,
            needsReview = overallNeedsReview,
        )
    }

    private fun reconstructActiveFixedDepositsAtCutoff(
        fixedDeposits: List<FixedDepositEntity>,
        cutoffEpoch: Long,
    ): List<FixedDepositEntity> = fixedDeposits
        .filter { fd ->
            when (fd.status) {
                FixedDepositStatus.ACTIVE -> fd.isExisting || fd.startDateEpochDay <= cutoffEpoch
                FixedDepositStatus.MATURED -> fd.startDateEpochDay <= cutoffEpoch && fd.maturityDateEpochDay > cutoffEpoch
            }
        }
        .sortedByDescending { it.principalPaise }

    private fun reconstructLoansAtCutoffChecked(
        rawIncludedLoans: List<LoanEntity>,
        transactions: List<TransactionEntity>,
        cutoffEpoch: Long,
    ): LoansAtCutoffResult {
        val includedIds = rawIncludedLoans.mapTo(HashSet()) { it.id }
        val postRepaidByLoan = HashMap<Long, Long>()
        var unattributedRepaid = 0L
        var overflowed = false
        for (tx in transactions) {
            if (tx.dateEpochDay > cutoffEpoch && tx.isLoanRepayment) {
                val loanId = tx.originalExpenseId
                if (loanId == null) {
                    val next = checkedAddOrNull(unattributedRepaid, tx.amountPaise)
                    if (next == null) overflowed = true else unattributedRepaid = next
                } else if (loanId in includedIds) {
                    val next = checkedAddOrNull(postRepaidByLoan[loanId] ?: 0L, tx.amountPaise)
                    if (next == null) overflowed = true else postRepaidByLoan[loanId] = next
                }
            }
        }
        val adjustedLoans = rawIncludedLoans
            .map { loan ->
                val repaidAfter = postRepaidByLoan[loan.id] ?: 0L
                if (repaidAfter == 0L) {
                    loan
                } else {
                    val adjustedOutstanding = checkedAddOrNull(loan.currentOutstandingPaise, repaidAfter)
                    if (adjustedOutstanding == null) {
                        overflowed = true
                        loan
                    } else {
                        loan.copy(currentOutstandingPaise = adjustedOutstanding)
                    }
                }
            }
            .sortedByDescending { it.currentOutstandingPaise }
        val checkedSum = if (overflowed) null else {
            checkedSumOrNull(adjustedLoans) { it.currentOutstandingPaise }
                ?.let { checkedAddOrNull(it, unattributedRepaid) }
        }
        return LoansAtCutoffResult(
            loans = adjustedLoans,
            totalOutstandingPaise = checkedSum ?: 0L,
            needsReview = overflowed || checkedSum == null,
        )
    }

    private fun collectNeededOriginTxIds(owed: List<OwedEntity>): Set<Long> {
        if (owed.isEmpty()) return emptySet()
        var needed: HashSet<Long>? = null
        for (entry in owed) {
            entry.linkedTransactionId?.let { (needed ?: HashSet<Long>().also { needed = it }).add(it) }
            entry.sourceTransactionId?.let { (needed ?: HashSet<Long>().also { needed = it }).add(it) }
        }
        return needed ?: emptySet()
    }

    // Reverse creation at the origin date, including a fully consumed legacy carry.
    // Subsequent repayments are reversed independently by their allocation dates.
    private fun carryOrigin(
        entry: OwedEntity,
        originTxMap: Map<Long, TransactionEntity>,
        allocatedTxIds: Set<Long>,
    ): Long? {
        val id = entry.linkedTransactionId ?: entry.sourceTransactionId ?: return null
        val origin = originTxMap[id]
        if (!PersonalLedgerCalculator.isPrincipal(entry, origin)) return null
        if (id in allocatedTxIds) return id
        return id.takeIf {
            origin != null && !origin.isShared && origin.amountPaise == entry.originalAmountPaise &&
                ((origin.type == TransactionType.INCOME && entry.direction == OwedDirection.I_OWE) ||
                    (origin.type == TransactionType.EXPENSE && entry.direction == OwedDirection.OWED_TO_ME))
        }
    }

    private fun reconstructNetOwedAtCutoffOrNull(
        liveNetOwedPaise: Long,
        transactions: List<TransactionEntity>,
        owed: List<OwedEntity>,
        settlementAllocations: List<SettlementAllocationEntity>,
        cutoffEpoch: Long,
    ): Long? {
        val allocatedTxIds = if (settlementAllocations.isEmpty()) {
            emptySet()
        } else {
            settlementAllocations.mapTo(HashSet(settlementAllocations.size * 2)) { it.settlementTransactionId }
        }
        val neededOriginTxIds = collectNeededOriginTxIds(owed)
        val originTxById = if (neededOriginTxIds.isEmpty()) null else HashMap<Long, TransactionEntity>(neededOriginTxIds.size * 2)

        var sharedOwedCreatedAfterCutoff = 0L
        for (tx in transactions) {
            if (originTxById != null && tx.id in neededOriginTxIds) {
                originTxById[tx.id] = tx
            }
            if (tx.dateEpochDay > cutoffEpoch &&
                tx.type == TransactionType.EXPENSE &&
                tx.isShared &&
                !tx.isExcludedFromCalculations &&
                tx.id !in allocatedTxIds
            ) {
                val est = estimateNetOwedCreatedBySharedExpenseOrNull(tx) ?: return null
                sharedOwedCreatedAfterCutoff = checkedAddOrNull(sharedOwedCreatedAfterCutoff, est) ?: return null
            }
        }
        val originTxMap = originTxById ?: emptyMap()
        val carryOverOwedCreatedAfterCutoff = checkedSumOrNull(owed) { entry ->
            val srcId = carryOrigin(entry, originTxMap, allocatedTxIds)
            if (srcId == null) {
                0L
            } else {
                val effectiveEpoch = originTxMap[srcId]?.dateEpochDay ?: entry.dateEpochDay ?: 0L
                if (effectiveEpoch <= cutoffEpoch) {
                    0L
                } else {
                    val createdPaise = if (entry.originalAmountPaise > 0L) {
                        entry.originalAmountPaise
                    } else {
                        checkedAddOrNull(entry.amountPaise, entry.repaidAmountPaise) ?: return null
                    }
                    when (entry.direction) {
                        OwedDirection.OWED_TO_ME -> createdPaise
                        OwedDirection.I_OWE -> checkedNegateOrNull(createdPaise) ?: return null
                    }
                }
            }
        } ?: return null
        val allocatedSettlementsAfterCutoff = checkedSumOrNull(settlementAllocations) { alloc ->
            if (alloc.dateEpochDay <= cutoffEpoch) {
                0L
            } else when (alloc.direction) {
                OwedDirection.OWED_TO_ME -> alloc.appliedPaise
                OwedDirection.I_OWE -> checkedNegateOrNull(alloc.appliedPaise) ?: return null
            }
        } ?: return null
        val legacyLinkedSettlementsAfterCutoff = checkedSumOrNull(owed) { entry ->
            val linkedTxId = entry.linkedTransactionId
            if (!entry.isSettlement || linkedTxId == null || linkedTxId in allocatedTxIds ||
                PersonalLedgerCalculator.isPrincipal(entry, originTxMap[linkedTxId]) || (entry.dateEpochDay ?: 0L) <= cutoffEpoch) {
                0L
            } else when (entry.direction) {
                OwedDirection.OWED_TO_ME -> entry.amountPaise
                OwedDirection.I_OWE -> checkedNegateOrNull(entry.amountPaise) ?: return null
            }
        } ?: return null
        return checkedSubOrNull(liveNetOwedPaise, sharedOwedCreatedAfterCutoff)
            ?.let { checkedSubOrNull(it, carryOverOwedCreatedAfterCutoff) }
            ?.let { checkedAddOrNull(it, allocatedSettlementsAfterCutoff) }
            ?.let { checkedAddOrNull(it, legacyLinkedSettlementsAfterCutoff) }
    }

    private fun reconstructPersonSummariesAtCutoffChecked(
        liveSummaries: List<PersonLedgerSummary>,
        transactions: List<TransactionEntity>,
        owed: List<OwedEntity>,
        settlementAllocations: List<SettlementAllocationEntity>,
        cutoffEpoch: Long,
    ): HistoricalPersonSummariesResult {
        val allocatedTxIds = if (settlementAllocations.isEmpty()) {
            emptySet()
        } else {
            settlementAllocations.mapTo(HashSet(settlementAllocations.size * 2)) { it.settlementTransactionId }
        }
        val neededOriginTxIds = collectNeededOriginTxIds(owed)
        val originTxById = if (neededOriginTxIds.isEmpty()) null else HashMap<Long, TransactionEntity>(neededOriginTxIds.size * 2)
        val deltaByKey = HashMap<String, Long>()
        val overflowKeys = HashSet<String>()
        val displayNameByKey = HashMap<String, String>()

        fun addDelta(rawName: String, delta: Long) {
            if (delta == 0L) return
            val clean = rawName.trim()
            val key = PersonalLedgerCalculator.normalizePersonKey(clean)
            if (key.isBlank()) return
            displayNameByKey.putIfAbsent(key, clean)
            if (key in overflowKeys) return
            val next = checkedAddOrNull(deltaByKey[key] ?: 0L, delta)
            if (next == null) overflowKeys += key else deltaByKey[key] = next
        }

        for (tx in transactions) {
            if (originTxById != null && tx.id in neededOriginTxIds) {
                originTxById[tx.id] = tx
            }
            if (tx.dateEpochDay <= cutoffEpoch ||
                tx.type != TransactionType.EXPENSE ||
                !tx.isShared ||
                tx.isExcludedFromCalculations ||
                tx.id in allocatedTxIds
            ) continue
            addSharedExpensePersonDeltas(tx) { personName, createdDelta ->
                val neg = checkedNegateOrNull(createdDelta)
                if (neg == null) {
                    val key = PersonalLedgerCalculator.normalizePersonKey(personName)
                    if (key.isNotBlank()) overflowKeys += key
                } else {
                    addDelta(personName, neg)
                }
            }
        }
        val originTxMap = originTxById ?: emptyMap()
        for (entry in owed) {
            val srcId = carryOrigin(entry, originTxMap, allocatedTxIds) ?: continue
            val effectiveEpoch = originTxMap[srcId]?.dateEpochDay ?: entry.dateEpochDay ?: 0L
            if (effectiveEpoch <= cutoffEpoch) continue
            val createdPaise = if (entry.originalAmountPaise > 0L) {
                entry.originalAmountPaise
            } else {
                checkedAddOrNull(entry.amountPaise, entry.repaidAmountPaise)
                    ?: run {
                        val key = PersonalLedgerCalculator.normalizePersonKey(entry.personName)
                        if (key.isNotBlank()) overflowKeys += key
                        continue
                    }
            }
            val createdDelta = if (entry.direction == OwedDirection.OWED_TO_ME) createdPaise else {
                checkedNegateOrNull(createdPaise) ?: run {
                    val key = PersonalLedgerCalculator.normalizePersonKey(entry.personName)
                    if (key.isNotBlank()) overflowKeys += key
                    continue
                }
            }
            val neg = checkedNegateOrNull(createdDelta)
            if (neg == null) {
                val key = PersonalLedgerCalculator.normalizePersonKey(entry.personName)
                if (key.isNotBlank()) overflowKeys += key
            } else {
                addDelta(entry.personName, neg)
            }
        }
        val owedById = if (settlementAllocations.isEmpty()) emptyMap() else owed.associateBy { it.id }
        for (alloc in settlementAllocations) {
            if (alloc.dateEpochDay <= cutoffEpoch) continue
            val settledDelta = if (alloc.direction == OwedDirection.OWED_TO_ME) alloc.appliedPaise else {
                checkedNegateOrNull(alloc.appliedPaise) ?: run {
                    val counterpartyName = owedById[alloc.owedId]?.personName?.takeIf { it.isNotBlank() } ?: alloc.personName
                    val key = PersonalLedgerCalculator.normalizePersonKey(counterpartyName)
                    if (key.isNotBlank()) overflowKeys += key
                    continue
                }
            }
            val counterpartyName = owedById[alloc.owedId]?.personName?.takeIf { it.isNotBlank() } ?: alloc.personName
            addDelta(counterpartyName, settledDelta)
        }
        for (entry in owed) {
            val linkedTxId = entry.linkedTransactionId
            if (!entry.isSettlement || linkedTxId == null || linkedTxId in allocatedTxIds ||
                PersonalLedgerCalculator.isPrincipal(entry, originTxMap[linkedTxId]) || (entry.dateEpochDay ?: 0L) <= cutoffEpoch) continue
            val settledDelta = if (entry.direction == OwedDirection.OWED_TO_ME) entry.amountPaise else {
                checkedNegateOrNull(entry.amountPaise) ?: run {
                    val key = PersonalLedgerCalculator.normalizePersonKey(entry.personName)
                    if (key.isNotBlank()) overflowKeys += key
                    continue
                }
            }
            addDelta(entry.personName, settledDelta)
        }

        val liveByKey = liveSummaries.associateBy { it.normalizedName }
        val allKeys = LinkedHashSet<String>().apply {
            addAll(liveByKey.keys)
            addAll(deltaByKey.keys)
            addAll(overflowKeys)
        }
        var anyNeedsReview = false
        val mapped = allKeys.map { key ->
            val live = liveByKey[key]
            if (live?.needsReview == true || key in overflowKeys) {
                anyNeedsReview = true
                live?.copy(netSignedPaise = 0L, netDirection = null, netAmountPaise = 0L, needsReview = true)
                    ?: PersonLedgerSummary(
                        normalizedName = key,
                        displayName = displayNameByKey[key] ?: "Unknown",
                        netSignedPaise = 0L,
                        netDirection = null,
                        netAmountPaise = 0L,
                        entries = emptyList(),
                        pendingEntryCount = 0,
                        settledEntryCount = 0,
                        needsReview = true,
                    )
            } else {
                val historicalNet = checkedAddOrNull(live?.netSignedPaise ?: 0L, deltaByKey[key] ?: 0L)
                val absHist = historicalNet?.let { checkedAbsOrNull(it) }
                if (historicalNet == null || absHist == null) {
                    anyNeedsReview = true
                    live?.copy(netSignedPaise = 0L, netDirection = null, netAmountPaise = 0L, needsReview = true)
                        ?: PersonLedgerSummary(
                            normalizedName = key,
                            displayName = displayNameByKey[key] ?: "Unknown",
                            netSignedPaise = 0L,
                            netDirection = null,
                            netAmountPaise = 0L,
                            entries = emptyList(),
                            pendingEntryCount = 0,
                            settledEntryCount = 0,
                            needsReview = true,
                        )
                } else {
                    val direction = when {
                        historicalNet > 0L -> OwedDirection.OWED_TO_ME
                        historicalNet < 0L -> OwedDirection.I_OWE
                        else -> null
                    }
                    live?.copy(
                        netSignedPaise = historicalNet,
                        netDirection = direction,
                        netAmountPaise = absHist,
                    ) ?: PersonLedgerSummary(
                        normalizedName = key,
                        displayName = displayNameByKey[key] ?: "Unknown",
                        netSignedPaise = historicalNet,
                        netDirection = direction,
                        netAmountPaise = absHist,
                        entries = emptyList(),
                        pendingEntryCount = 0,
                        settledEntryCount = 0,
                    )
                }
            }
        }.sortedWith(
            compareByDescending<PersonLedgerSummary> { it.needsReview || it.netAmountPaise > 0L || it.canSquareOff }
                .thenByDescending { it.netAmountPaise }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        )
        return HistoricalPersonSummariesResult(mapped, needsReview = anyNeedsReview)
    }

    private inline fun addSharedExpensePersonDeltas(
        tx: TransactionEntity,
        onPersonDelta: (String, Long) -> Unit,
    ) {
        val split = SharedExpenseHelper.deserialize(tx.splitDetails)
        if (split != null && split.shares.isNotEmpty()) {
            val payer = split.payer
            val isUserPayer = payer.equals("You", ignoreCase = true) || payer.equals("Me", ignoreCase = true)
            if (isUserPayer) {
                split.shares.forEach { (person, share) ->
                    val isSelf = person.equals(payer, ignoreCase = true) ||
                        person.equals("You", ignoreCase = true) ||
                        person.equals("Me", ignoreCase = true)
                    if (!isSelf && share > 0L) {
                        onPersonDelta(person, share)
                    }
                }
            } else {
                val myShare = (split.shares["You"] ?: split.shares["Me"] ?: (tx.mySharePaise ?: 0L)).coerceAtLeast(0L)
                if (myShare > 0L) {
                    val neg = checkedNegateOrNull(myShare) ?: Long.MIN_VALUE
                    onPersonDelta(payer, neg)
                }
            }
            return
        }
        val myShare = (tx.mySharePaise ?: tx.amountPaise)
        val recoverable = (checkedSubOrNull(tx.amountPaise, myShare) ?: 0L).coerceAtLeast(0L)
        if (recoverable > 0L && tx.sharedWith.isNotBlank()) {
            val names = tx.sharedWith.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (names.isNotEmpty()) {
                val base = recoverable / names.size
                var remainder = recoverable % names.size
                for (name in names) {
                    val share = base + if (remainder > 0L) {
                        remainder--
                        1L
                    } else 0L
                    onPersonDelta(name, share)
                }
            }
        }
    }

    private fun estimateNetOwedCreatedBySharedExpenseOrNull(tx: TransactionEntity): Long? {
        var total: Long? = 0L
        addSharedExpensePersonDeltas(tx) { _, delta ->
            total = if (delta == Long.MIN_VALUE) null else total?.let { checkedAddOrNull(it, delta) }
        }
        return total
    }
}
