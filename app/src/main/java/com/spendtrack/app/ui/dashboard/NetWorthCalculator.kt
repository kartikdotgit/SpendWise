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
    fun reconstructHistoricalAccounts(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        compareCutoffEpoch: Long,
        settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
        fixedDeposits: List<FixedDepositEntity> = emptyList(),
    ): List<AccountEntity> {
        val effects = if (settlementAllocations.isEmpty()) emptyMap() else settlementAllocations.allocationEffectsByTransaction()
        val hasPostComparisonFds = fixedDeposits.any {
            (!it.isExisting && it.startDateEpochDay > compareCutoffEpoch) ||
                (it.status == FixedDepositStatus.MATURED && it.maturityDateEpochDay > compareCutoffEpoch)
        }
        if (accounts.isEmpty()) return accounts

        val indexByAccountId = HashMap<Long, Int>(accounts.size * 2)
        for (i in accounts.indices) {
            indexByAccountId[accounts[i].id] = i
        }
        // Positive cashDelta follows non-credit-card sign (+exp, -inc, +transferOut, -transferIn); credit cards negate it.
        val cashSignDelta = LongArray(accounts.size)
        var anyPostComparisonTx = false
        for (tx in transactions) {
            if (tx.dateEpochDay <= compareCutoffEpoch || tx.walletEffect(effects[tx.id]) != WalletEffect.CASH) continue
            anyPostComparisonTx = true
            val srcIdx = indexByAccountId[tx.accountId]
            if (srcIdx != null) {
                cashSignDelta[srcIdx] += when (tx.type) {
                    TransactionType.EXPENSE -> tx.amountPaise
                    TransactionType.INCOME -> -tx.amountPaise
                    TransactionType.TRANSFER -> tx.amountPaise
                }
            }
            if (tx.type == TransactionType.TRANSFER) {
                val dstId = tx.destinationAccountId
                val dstIdx = if (dstId != null) indexByAccountId[dstId] else null
                if (dstIdx != null) {
                    cashSignDelta[dstIdx] -= tx.amountPaise
                }
            }
        }
        if (!anyPostComparisonTx && !hasPostComparisonFds) return accounts

        return accounts.mapIndexed { idx, acc ->
            var historicalBalance = acc.balancePaise + if (acc.isCreditCard) -cashSignDelta[idx] else cashSignDelta[idx]
            if (!acc.isCreditCard) {
                for (fd in fixedDeposits) {
                    if (fd.linkedAccountId != acc.id) continue
                    if (!fd.isExisting && fd.startDateEpochDay > compareCutoffEpoch) {
                        historicalBalance += fd.principalPaise
                    }
                    if (fd.status == FixedDepositStatus.MATURED && fd.maturityDateEpochDay > compareCutoffEpoch) {
                        historicalBalance -= fd.principalPaise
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
        settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
        snapshotAccountsOverride: List<AccountEntity>? = null,
    ): NetWorthBreakdown {
        val snapshotDate = resolveSnapshotDate(selectedMonth, todayDate)
        val snapshotCutoffEpoch = snapshotDate?.toEpochDay()
        val snapshotAccounts = when {
            snapshotCutoffEpoch == null -> accounts
            snapshotAccountsOverride != null -> snapshotAccountsOverride
            else -> reconstructHistoricalAccounts(
                accounts = accounts,
                transactions = transactions,
                compareCutoffEpoch = snapshotCutoffEpoch,
                settlementAllocations = settlementAllocations,
                fixedDeposits = fixedDeposits,
            )
        }

        val cashAccounts = snapshotAccounts
            .filterNot { it.isCreditCard }
            .sortedWith(compareByDescending<AccountEntity> { it.balancePaise }.thenBy { it.name.lowercase(Locale.ROOT) })
        val cashTotalPaise = cashAccounts.sumOf { it.balancePaise }

        val activeFds = if (snapshotCutoffEpoch == null) {
            fixedDeposits
                .filter { it.status == FixedDepositStatus.ACTIVE }
                .sortedByDescending { it.principalPaise }
        } else {
            reconstructActiveFixedDepositsAtCutoff(fixedDeposits, snapshotCutoffEpoch)
        }
        val activeFdPrincipalPaise = activeFds.sumOf { it.principalPaise }

        val livePersonSummaries = PersonalLedgerCalculator.forDisplay(owed, settlementAllocations, transactions)
        val personSummaries = if (snapshotCutoffEpoch == null) {
            livePersonSummaries
        } else {
            reconstructPersonSummariesAtCutoff(
                liveSummaries = livePersonSummaries,
                transactions = transactions,
                owed = owed,
                settlementAllocations = settlementAllocations,
                cutoffEpoch = snapshotCutoffEpoch,
            )
        }
        val owedToMePeople = personSummaries.filter { it.netDirection == OwedDirection.OWED_TO_ME && it.netAmountPaise > 0L }
        val iOwePeople = personSummaries.filter { it.netDirection == OwedDirection.I_OWE && it.netAmountPaise > 0L }
        val owedToMeTotalPaise = owedToMePeople.sumOf { it.netAmountPaise }
        val iOweTotalPaise = iOwePeople.sumOf { it.netAmountPaise }
        val netOwedPaise = owedToMeTotalPaise - iOweTotalPaise

        val creditCards = snapshotAccounts
            .filter { it.isCreditCard }
            .sortedWith(compareByDescending<AccountEntity> { it.balancePaise }.thenBy { it.name.lowercase(Locale.ROOT) })
        val creditCardDuesPaise = creditCards.sumOf { it.balancePaise.coerceAtLeast(0L) }

        val rawIncludedLoans = loans.filter { it.includeInNetWorth }
        val excludedLoans = loans
            .filterNot { it.includeInNetWorth }
            .sortedByDescending { it.currentOutstandingPaise }
        val (includedLoans, loansOutstandingPaise) = if (snapshotCutoffEpoch == null) {
            val sorted = rawIncludedLoans.sortedByDescending { it.currentOutstandingPaise }
            sorted to sorted.sumOf { it.currentOutstandingPaise }
        } else {
            reconstructLoansAtCutoff(rawIncludedLoans, transactions, snapshotCutoffEpoch)
        }

        val totalAssetsPaise = cashTotalPaise + activeFdPrincipalPaise + owedToMeTotalPaise
        val totalLiabilitiesPaise = creditCardDuesPaise + loansOutstandingPaise + iOweTotalPaise
        val netWorthPaise = cashTotalPaise + activeFdPrincipalPaise + netOwedPaise - creditCardDuesPaise - loansOutstandingPaise

        val comparisonDate = resolveComparisonDate(selectedMonth, todayDate)
        val compareCutoffEpoch = comparisonDate.toEpochDay()
        val historicalAccounts = historicalAccountsOverride
            ?: reconstructHistoricalAccounts(
                accounts = accounts,
                transactions = transactions,
                compareCutoffEpoch = compareCutoffEpoch,
                settlementAllocations = settlementAllocations,
                fixedDeposits = fixedDeposits,
            )

        val prevCashPaise = historicalAccounts.filterNot { it.isCreditCard }.sumOf { it.balancePaise }
        val prevCardDuesPaise = historicalAccounts.filter { it.isCreditCard }.sumOf { it.balancePaise.coerceAtLeast(0L) }

        val (_, prevLoansPaise) = reconstructLoansAtCutoff(rawIncludedLoans, transactions, compareCutoffEpoch)

        val liveNetOwedPaise = livePersonSummaries.sumOf { it.netSignedPaise }
        val prevOwedPaise = reconstructNetOwedAtCutoff(
            liveNetOwedPaise = liveNetOwedPaise,
            transactions = transactions,
            owed = owed,
            settlementAllocations = settlementAllocations,
            cutoffEpoch = compareCutoffEpoch,
        )

        val prevFdPrincipalPaise = reconstructActiveFixedDepositsAtCutoff(fixedDeposits, compareCutoffEpoch)
            .sumOf { it.principalPaise }
            .coerceAtLeast(0L)
        val prevNetWorthPaise = prevCashPaise + prevFdPrincipalPaise + prevOwedPaise - prevCardDuesPaise - prevLoansPaise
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

    private fun reconstructLoansAtCutoff(
        rawIncludedLoans: List<LoanEntity>,
        transactions: List<TransactionEntity>,
        cutoffEpoch: Long,
    ): Pair<List<LoanEntity>, Long> {
        val includedIds = rawIncludedLoans.mapTo(HashSet()) { it.id }
        val postRepaidByLoan = HashMap<Long, Long>()
        var unattributedRepaid = 0L
        for (tx in transactions) {
            if (tx.dateEpochDay > cutoffEpoch && tx.isLoanRepayment) {
                val loanId = tx.originalExpenseId
                if (loanId == null) {
                    unattributedRepaid += tx.amountPaise
                } else if (loanId in includedIds) {
                    postRepaidByLoan[loanId] = (postRepaidByLoan[loanId] ?: 0L) + tx.amountPaise
                }
            }
        }
        val adjustedLoans = rawIncludedLoans
            .map { loan ->
                val repaidAfter = postRepaidByLoan[loan.id] ?: 0L
                if (repaidAfter == 0L) loan else loan.copy(currentOutstandingPaise = loan.currentOutstandingPaise + repaidAfter)
            }
            .sortedByDescending { it.currentOutstandingPaise }
        return adjustedLoans to (adjustedLoans.sumOf { it.currentOutstandingPaise } + unattributedRepaid)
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

    private fun reconstructNetOwedAtCutoff(
        liveNetOwedPaise: Long,
        transactions: List<TransactionEntity>,
        owed: List<OwedEntity>,
        settlementAllocations: List<SettlementAllocationEntity>,
        cutoffEpoch: Long,
    ): Long {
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
                sharedOwedCreatedAfterCutoff += estimateNetOwedCreatedBySharedExpense(tx)
            }
        }
        val originTxMap = originTxById ?: emptyMap()
        val carryOverOwedCreatedAfterCutoff = owed.sumOf { entry ->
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
                        entry.amountPaise + entry.repaidAmountPaise
                    }
                    when (entry.direction) {
                        OwedDirection.OWED_TO_ME -> createdPaise
                        OwedDirection.I_OWE -> -createdPaise
                    }
                }
            }
        }
        val allocatedSettlementsAfterCutoff = settlementAllocations.sumOf { alloc ->
            if (alloc.dateEpochDay <= cutoffEpoch) {
                0L
            } else when (alloc.direction) {
                OwedDirection.OWED_TO_ME -> alloc.appliedPaise
                OwedDirection.I_OWE -> -alloc.appliedPaise
            }
        }
        val legacyLinkedSettlementsAfterCutoff = owed.sumOf { entry ->
            val linkedTxId = entry.linkedTransactionId
            if (!entry.isSettlement || linkedTxId == null || linkedTxId in allocatedTxIds ||
                PersonalLedgerCalculator.isPrincipal(entry, originTxMap[linkedTxId]) || (entry.dateEpochDay ?: 0L) <= cutoffEpoch) {
                0L
            } else when (entry.direction) {
                OwedDirection.OWED_TO_ME -> entry.amountPaise
                OwedDirection.I_OWE -> -entry.amountPaise
            }
        }
        return liveNetOwedPaise - sharedOwedCreatedAfterCutoff - carryOverOwedCreatedAfterCutoff +
            allocatedSettlementsAfterCutoff + legacyLinkedSettlementsAfterCutoff
    }

    private fun reconstructPersonSummariesAtCutoff(
        liveSummaries: List<PersonLedgerSummary>,
        transactions: List<TransactionEntity>,
        owed: List<OwedEntity>,
        settlementAllocations: List<SettlementAllocationEntity>,
        cutoffEpoch: Long,
    ): List<PersonLedgerSummary> {
        val allocatedTxIds = if (settlementAllocations.isEmpty()) {
            emptySet()
        } else {
            settlementAllocations.mapTo(HashSet(settlementAllocations.size * 2)) { it.settlementTransactionId }
        }
        val neededOriginTxIds = collectNeededOriginTxIds(owed)
        val originTxById = if (neededOriginTxIds.isEmpty()) null else HashMap<Long, TransactionEntity>(neededOriginTxIds.size * 2)
        val deltaByKey = HashMap<String, Long>()
        val displayNameByKey = HashMap<String, String>()

        fun addDelta(rawName: String, delta: Long) {
            if (delta == 0L) return
            val clean = rawName.trim()
            val key = PersonalLedgerCalculator.normalizePersonKey(clean)
            if (key.isBlank()) return
            displayNameByKey.putIfAbsent(key, clean)
            deltaByKey[key] = (deltaByKey[key] ?: 0L) + delta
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
                addDelta(personName, -createdDelta)
            }
        }
        val originTxMap = originTxById ?: emptyMap()
        for (entry in owed) {
            val srcId = carryOrigin(entry, originTxMap, allocatedTxIds) ?: continue
            val effectiveEpoch = originTxMap[srcId]?.dateEpochDay ?: entry.dateEpochDay ?: 0L
            if (effectiveEpoch <= cutoffEpoch) continue
            val createdPaise = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise + entry.repaidAmountPaise
            val createdDelta = if (entry.direction == OwedDirection.OWED_TO_ME) createdPaise else -createdPaise
            addDelta(entry.personName, -createdDelta)
        }
        val owedById = if (settlementAllocations.isEmpty()) emptyMap() else owed.associateBy { it.id }
        for (alloc in settlementAllocations) {
            if (alloc.dateEpochDay <= cutoffEpoch) continue
            val settledDelta = if (alloc.direction == OwedDirection.OWED_TO_ME) alloc.appliedPaise else -alloc.appliedPaise
            val counterpartyName = owedById[alloc.owedId]?.personName?.takeIf { it.isNotBlank() } ?: alloc.personName
            addDelta(counterpartyName, settledDelta)
        }
        for (entry in owed) {
            val linkedTxId = entry.linkedTransactionId
            if (!entry.isSettlement || linkedTxId == null || linkedTxId in allocatedTxIds ||
                PersonalLedgerCalculator.isPrincipal(entry, originTxMap[linkedTxId]) || (entry.dateEpochDay ?: 0L) <= cutoffEpoch) continue
            val settledDelta = if (entry.direction == OwedDirection.OWED_TO_ME) entry.amountPaise else -entry.amountPaise
            addDelta(entry.personName, settledDelta)
        }

        val liveByKey = liveSummaries.associateBy { it.normalizedName }
        val allKeys = LinkedHashSet<String>().apply {
            addAll(liveByKey.keys)
            addAll(deltaByKey.keys)
        }
        return allKeys.map { key ->
            val live = liveByKey[key]
            val historicalNet = (live?.netSignedPaise ?: 0L) + (deltaByKey[key] ?: 0L)
            val direction = when {
                historicalNet > 0L -> OwedDirection.OWED_TO_ME
                historicalNet < 0L -> OwedDirection.I_OWE
                else -> null
            }
            if (live != null) {
                live.copy(
                    netSignedPaise = historicalNet,
                    netDirection = direction,
                    netAmountPaise = abs(historicalNet),
                )
            } else {
                PersonLedgerSummary(
                    normalizedName = key,
                    displayName = displayNameByKey[key] ?: "Unknown",
                    netSignedPaise = historicalNet,
                    netDirection = direction,
                    netAmountPaise = abs(historicalNet),
                    entries = emptyList(),
                    pendingEntryCount = 0,
                    settledEntryCount = 0,
                )
            }
        }.sortedWith(
            compareByDescending<PersonLedgerSummary> { it.netAmountPaise > 0L || it.canSquareOff }
                .thenByDescending { it.netAmountPaise }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        )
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
                    onPersonDelta(payer, -myShare)
                }
            }
            return
        }
        val recoverable = (tx.amountPaise - (tx.mySharePaise ?: tx.amountPaise)).coerceAtLeast(0L)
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

    private fun estimateNetOwedCreatedBySharedExpense(tx: TransactionEntity): Long {
        var total = 0L
        addSharedExpensePersonDeltas(tx) { _, delta -> total += delta }
        return total
    }
}
