package com.spendtrack.app.ui.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.domain.checkedAbsOrNull
import com.spendtrack.app.domain.checkedAddOrNull
import com.spendtrack.app.domain.checkedSubOrNull
import com.spendtrack.app.domain.checkedSumOrNull
import com.spendtrack.app.notifications.NotificationDraftRepository
import com.spendtrack.app.ui.DailySpendingSeries
import com.spendtrack.app.ui.MetricTrend
import com.spendtrack.app.ui.computeDailySpendingSeries
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

sealed interface DashboardUiState {
    data object Loading : DashboardUiState

    data class Error(val message: String) : DashboardUiState

    data class Ready(
        val selectedMonth: YearMonth,
        val isCurrentMonth: Boolean,
        val netWorthBreakdown: NetWorthBreakdown,
        val monthSpendingPaise: Long,
        val spendingTrend: MetricTrend,
        val monthIncomePaise: Long,
        val incomeTrend: MetricTrend,
        val availableSavingsPaise: Long,
        val savingsTrend: MetricTrend,
        val cardDuesPaise: Long,
        val cardDuesTrend: MetricTrend,
        val pendingBills: List<PendingBill>,
        val pendingDraftCount: Int,
        val dailySpendingSeries: DailySpendingSeries,
        val allTransactions: List<TransactionEntity>,
        val topBudgets: List<TopBudgetItem>,
        val recentTransactions: List<TransactionEntity>,
        val totalTransactionCount: Int,
        val accounts: List<AccountEntity>,
        val categories: List<CategoryEntity>,
        val accountMap: Map<Long, AccountEntity>,
        val categoryMap: Map<Long, CategoryEntity>,
        val spendingNeedsReview: Boolean = false,
        val incomeNeedsReview: Boolean = false,
        val savingsNeedsReview: Boolean = false,
        val cardDuesNeedsReview: Boolean = false,
        val spendingTrendUnavailable: Boolean = false,
        val incomeTrendUnavailable: Boolean = false,
        val savingsTrendUnavailable: Boolean = false,
        val cardDuesTrendUnavailable: Boolean = false,
        val sourceFixedDeposits: List<FixedDepositEntity> = emptyList(),
        val sourceLoans: List<LoanEntity> = emptyList(),
        val sourceOwed: List<OwedEntity> = emptyList(),
        val sourceAllocations: List<SettlementAllocationEntity> = emptyList(),
        val snapshotRevision: Long = 0L,
        val isAtomicSnapshot: Boolean = false,
    ) : DashboardUiState {
        fun matchesSnapshots(
            targetMonth: YearMonth,
            accountsSnapshot: List<AccountEntity>,
            transactionsSnapshot: List<TransactionEntity>,
            fixedDepositsSnapshot: List<FixedDepositEntity>,
            loansSnapshot: List<LoanEntity>,
            owedSnapshot: List<OwedEntity>,
            allocationsSnapshot: List<SettlementAllocationEntity>,
            expectedRevision: Long? = null,
        ): Boolean =
            selectedMonth == targetMonth &&
                (expectedRevision == null || snapshotRevision == expectedRevision) &&
                accounts == accountsSnapshot &&
                allTransactions == transactionsSnapshot &&
                sourceFixedDeposits == fixedDepositsSnapshot &&
                sourceLoans == loansSnapshot &&
                sourceOwed == owedSnapshot &&
                sourceAllocations == allocationsSnapshot
    }
}

data class DashboardAtomicSnapshot(
    val revision: Long,
    val accounts: List<AccountEntity>,
    val categories: List<CategoryEntity>,
    val transactions: List<TransactionEntity>,
    val budgets: List<BudgetEntity>,
    val fixedDeposits: List<FixedDepositEntity>,
    val loans: List<LoanEntity>,
    val owed: List<OwedEntity>,
    val settlementAllocations: List<SettlementAllocationEntity>,
    val pendingDraftCount: Int,
    val isAtomic: Boolean = true,
)

interface DashboardDataSource {
    val accounts: Flow<List<AccountEntity>>
    val categories: Flow<List<CategoryEntity>>
    val transactions: Flow<List<TransactionEntity>>
    val budgets: Flow<List<BudgetEntity>>
    val fixedDeposits: Flow<List<FixedDepositEntity>>
    val loans: Flow<List<LoanEntity>>
    val owed: Flow<List<OwedEntity>>
    val settlementAllocations: Flow<List<SettlementAllocationEntity>>
        get() = flowOf(emptyList())
    val pendingDraftCount: Flow<Int>
    /** Optional single-transaction snapshot stream guaranteeing all tables belong to one SQLite commit. */
    val atomicSnapshots: Flow<DashboardAtomicSnapshot>?
        get() = null
}

@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryDashboardDataSource(
    private val financeRepository: FinanceRepository,
    private val draftRepository: NotificationDraftRepository,
    private val database: SpendTrackDatabase? = null,
) : DashboardDataSource {
    private val revisionCounter = AtomicLong(0L)

    override val accounts: Flow<List<AccountEntity>> get() = financeRepository.accounts
    override val categories: Flow<List<CategoryEntity>> get() = financeRepository.categories
    override val transactions: Flow<List<TransactionEntity>> get() = financeRepository.transactions
    override val budgets: Flow<List<BudgetEntity>> get() = financeRepository.budgets
    override val fixedDeposits: Flow<List<FixedDepositEntity>> get() = financeRepository.fixedDeposits
    override val loans: Flow<List<LoanEntity>> get() = financeRepository.loans
    override val owed: Flow<List<OwedEntity>> get() = financeRepository.owed
    override val settlementAllocations: Flow<List<SettlementAllocationEntity>> get() = financeRepository.settlementAllocations
    override val pendingDraftCount: Flow<Int> get() = draftRepository.pendingCount

    override val atomicSnapshots: Flow<DashboardAtomicSnapshot>?
        get() = database?.let { db ->
            db.invalidationTracker
                .createFlow(*DASHBOARD_ATOMIC_TABLES, emitInitialState = true)
                .conflate()
                .mapLatest {
                    db.withTransaction {
                        DashboardAtomicSnapshot(
                            revision = revisionCounter.incrementAndGet(),
                            accounts = db.accounts().getAll(),
                            categories = db.categories().getAll(),
                            transactions = db.transactions().getAll(),
                            budgets = db.budgets().getAll(),
                            fixedDeposits = db.fixedDeposits().getAll(),
                            loans = db.loans().getAll(),
                            owed = db.owed().getAll(),
                            settlementAllocations = db.settlementAllocations().getAll(),
                            pendingDraftCount = db.pendingTransactions().getPendingCount(),
                            isAtomic = true,
                        )
                    }
                }
        }

    private companion object {
        val DASHBOARD_ATOMIC_TABLES = arrayOf(
            "accounts",
            "categories",
            "transactions",
            "budgets",
            "fixed_deposits",
            "loans",
            "owed",
            "settlement_allocations",
            "pending_transactions",
        )
    }
}

private data class DashboardCoreSnapshot(
    val accounts: List<AccountEntity>,
    val categories: List<CategoryEntity>,
    val transactions: List<TransactionEntity>,
    val budgets: List<BudgetEntity>,
)

private data class DashboardExtrasSnapshot(
    val fixedDeposits: List<FixedDepositEntity>,
    val loans: List<LoanEntity>,
    val owed: List<OwedEntity>,
    val settlementAllocations: List<SettlementAllocationEntity>,
    val pendingDraftCount: Int,
)

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    private val dataSource: DashboardDataSource,
    initialMonth: YearMonth = YearMonth.now(),
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _selectedMonth = MutableStateFlow(initialMonth)
    val selectedMonth: StateFlow<YearMonth> = _selectedMonth.asStateFlow()

    private val retryTrigger = MutableStateFlow(0L)
    private val retrying = AtomicBoolean(false)
    private val hasLoadedOnce = AtomicBoolean(false)

    val uiState: StateFlow<DashboardUiState> = retryTrigger
        .flatMapLatest {
            val atomicFlow = dataSource.atomicSnapshots
            val combinedFlow: Flow<DashboardUiState> = if (atomicFlow != null) {
                combine(atomicFlow, _selectedMonth) { snapshot, month ->
                    val ready = buildReadyState(
                        core = DashboardCoreSnapshot(
                            accounts = snapshot.accounts,
                            categories = snapshot.categories,
                            transactions = snapshot.transactions,
                            budgets = snapshot.budgets,
                        ),
                        extras = DashboardExtrasSnapshot(
                            fixedDeposits = snapshot.fixedDeposits,
                            loans = snapshot.loans,
                            owed = snapshot.owed,
                            settlementAllocations = snapshot.settlementAllocations,
                            pendingDraftCount = snapshot.pendingDraftCount,
                        ),
                        selectedMonth = month,
                        todayDate = todayProvider(),
                        snapshotRevision = snapshot.revision,
                        isAtomicSnapshot = snapshot.isAtomic,
                    )
                    retrying.set(false)
                    hasLoadedOnce.set(true)
                    ready
                }
            } else {
                val fallbackRevision = AtomicLong(0L)
                val coreFlow = combine(
                    dataSource.accounts,
                    dataSource.categories,
                    dataSource.transactions,
                    dataSource.budgets,
                    ::DashboardCoreSnapshot,
                )
                val extrasFlow = combine(
                    dataSource.fixedDeposits,
                    dataSource.loans,
                    dataSource.owed,
                    dataSource.settlementAllocations,
                    dataSource.pendingDraftCount,
                    ::DashboardExtrasSnapshot,
                )
                combine(
                    coreFlow,
                    extrasFlow,
                    _selectedMonth,
                ) { core, extras, month ->
                    val ready = buildReadyState(
                        core = core,
                        extras = extras,
                        selectedMonth = month,
                        todayDate = todayProvider(),
                        snapshotRevision = fallbackRevision.incrementAndGet(),
                        isAtomicSnapshot = false,
                    )
                    retrying.set(false)
                    hasLoadedOnce.set(true)
                    ready
                }
            }
            combinedFlow
                .flowOn(computationDispatcher)
                .catch { err ->
                    if (err is kotlin.coroutines.cancellation.CancellationException) throw err
                    retrying.set(false)
                    emit(
                        DashboardUiState.Error(
                            com.spendtrack.app.ui.sanitizeReadErrorMessage(
                                label = "dashboard data",
                                hadPriorData = hasLoadedOnce.get(),
                            )
                        )
                    )
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DashboardUiState.Loading,
        )

    fun retry(): Boolean {
        if (uiState.value !is DashboardUiState.Error) return false
        if (!retrying.compareAndSet(false, true)) return false
        retryTrigger.value += 1L
        return true
    }

    fun selectMonth(month: YearMonth) {
        if (_selectedMonth.value != month) {
            _selectedMonth.value = month
        }
    }

    private fun buildReadyState(
        core: DashboardCoreSnapshot,
        extras: DashboardExtrasSnapshot,
        selectedMonth: YearMonth,
        todayDate: LocalDate,
        snapshotRevision: Long = 0L,
        isAtomicSnapshot: Boolean = false,
    ): DashboardUiState.Ready {
        val accounts = core.accounts
        val categories = core.categories
        val transactions = core.transactions
        val budgets = core.budgets

        val isCurrentMonth = selectedMonth == YearMonth.from(todayDate)
        val isCompletedPastMonth = selectedMonth.isBefore(YearMonth.from(todayDate))
        val startEpoch = selectedMonth.atDay(1).toEpochDay()
        val endEpoch = selectedMonth.atEndOfMonth().toEpochDay()

        val comparisonDate = NetWorthCalculator.resolveComparisonDate(selectedMonth, todayDate)
        val prevMonthEndEpoch = if (isCompletedPastMonth) {
            selectedMonth.minusMonths(1).atEndOfMonth().toEpochDay()
        } else {
            comparisonDate.toEpochDay()
        }
        val prevMonthStartEpoch = comparisonDate.withDayOfMonth(1).toEpochDay()

        var monthSpendingPaise: Long? = 0L
        var monthIncomePaise: Long? = 0L
        var prevSpending: Long? = 0L
        var prevIncome: Long? = 0L
        for (tx in transactions) {
            if (tx.isExcludedFromCalculations) continue
            val day = tx.dateEpochDay
            val inSelectedMonth = day in startEpoch..endEpoch
            val inPrevMonth = day in prevMonthStartEpoch..prevMonthEndEpoch
            if (!inSelectedMonth && !inPrevMonth) continue
            when (tx.type) {
                TransactionType.EXPENSE -> {
                    val amt = tx.mySharePaise ?: tx.amountPaise
                    if (amt < 0L) {
                        if (inSelectedMonth) monthSpendingPaise = null
                        if (inPrevMonth) prevSpending = null
                    } else {
                        if (inSelectedMonth) monthSpendingPaise = monthSpendingPaise?.let { checkedAddOrNull(it, amt) }
                        if (inPrevMonth) prevSpending = prevSpending?.let { checkedAddOrNull(it, amt) }
                    }
                }
                TransactionType.INCOME -> if (tx.recordAsIncome) {
                    if (tx.amountPaise < 0L) {
                        if (inSelectedMonth) monthIncomePaise = null
                        if (inPrevMonth) prevIncome = null
                    } else {
                        if (inSelectedMonth) monthIncomePaise = monthIncomePaise?.let { checkedAddOrNull(it, tx.amountPaise) }
                        if (inPrevMonth) prevIncome = prevIncome?.let { checkedAddOrNull(it, tx.amountPaise) }
                    }
                }
                TransactionType.TRANSFER -> Unit
            }
        }

        val snapshotDate = NetWorthCalculator.resolveSnapshotDate(selectedMonth, todayDate)
        val snapshotResult = if (snapshotDate == null) {
            NetWorthCalculator.HistoricalAccountsResult(accounts, needsReview = false)
        } else {
            NetWorthCalculator.reconstructHistoricalAccountsChecked(
                accounts = accounts,
                transactions = transactions,
                compareCutoffEpoch = snapshotDate.toEpochDay(),
                settlementAllocations = extras.settlementAllocations,
                fixedDeposits = extras.fixedDeposits,
            )
        }
        val snapshotAccounts = snapshotResult.accounts
        val checkedAvailableSavings = if (snapshotResult.needsReview) null else {
            SavingsCalculator.calculateAvailableSavingsPaiseOrNull(snapshotAccounts)
        }
        val checkedCardDues = if (snapshotResult.needsReview) null else {
            checkedSumOrNull(snapshotAccounts.filter { it.isCreditCard }) { it.balancePaise.coerceAtLeast(0L) }
        }

        val historicalResult = NetWorthCalculator.reconstructHistoricalAccountsChecked(
            accounts = accounts,
            transactions = transactions,
            compareCutoffEpoch = comparisonDate.toEpochDay(),
            settlementAllocations = extras.settlementAllocations,
            fixedDeposits = extras.fixedDeposits,
        )
        val historicalAccounts = historicalResult.accounts
        val netWorthBreakdown = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = transactions,
            fixedDeposits = extras.fixedDeposits,
            loans = extras.loans,
            owed = extras.owed,
            selectedMonth = selectedMonth,
            todayDate = todayDate,
            historicalAccountsOverride = historicalAccounts,
            settlementAllocations = extras.settlementAllocations,
            snapshotAccountsOverride = snapshotAccounts,
            historicalAccountsNeedsReview = historicalResult.needsReview,
            snapshotAccountsNeedsReview = snapshotResult.needsReview,
        )

        val checkedPrevSavings = if (historicalResult.needsReview) null else {
            SavingsCalculator.calculateAvailableSavingsPaiseOrNull(historicalAccounts)
        }
        val checkedPrevCards = if (historicalResult.needsReview) null else {
            checkedSumOrNull(historicalAccounts.filter { it.isCreditCard }) { it.balancePaise.coerceAtLeast(0L) }
        }

        fun calcTrendPctOrNull(current: Long?, previous: Long?): Int? {
            if (current == null || previous == null) return null
            if (previous <= 0L) return if (current > 0L) 100 else 0
            val diff = checkedSubOrNull(current, previous)?.let(::checkedAbsOrNull) ?: return null
            return ((diff.toDouble() / previous.toDouble()) * 100).roundToInt().coerceAtMost(999)
        }

        val spendingTrendPct = calcTrendPctOrNull(monthSpendingPaise, prevSpending)
        val incomeTrendPct = calcTrendPctOrNull(monthIncomePaise, prevIncome)
        val savingsTrendPct = calcTrendPctOrNull(checkedAvailableSavings, checkedPrevSavings)
        val cardDuesTrendPct = calcTrendPctOrNull(checkedCardDues, checkedPrevCards)

        val spendingTrend = MetricTrend(
            isPositive = monthSpendingPaise != null && prevSpending != null && monthSpendingPaise <= prevSpending,
            isUp = monthSpendingPaise != null && prevSpending != null && monthSpendingPaise > prevSpending,
            percentage = spendingTrendPct ?: 0,
        )
        val incomeTrend = MetricTrend(
            isPositive = monthIncomePaise != null && prevIncome != null && monthIncomePaise >= prevIncome,
            isUp = monthIncomePaise != null && prevIncome != null && monthIncomePaise >= prevIncome,
            percentage = incomeTrendPct ?: 0,
        )
        val savingsTrend = MetricTrend(
            isPositive = checkedAvailableSavings != null && checkedPrevSavings != null && checkedAvailableSavings >= checkedPrevSavings,
            isUp = checkedAvailableSavings != null && checkedPrevSavings != null && checkedAvailableSavings >= checkedPrevSavings,
            percentage = savingsTrendPct ?: 0,
        )
        val cardDuesTrend = MetricTrend(
            isPositive = checkedCardDues != null && checkedPrevCards != null && checkedCardDues <= checkedPrevCards,
            isUp = checkedCardDues != null && checkedPrevCards != null && checkedCardDues > checkedPrevCards,
            percentage = cardDuesTrendPct ?: 0,
        )

        val pendingBills = CreditCardBillCalculator.calculateAllPendingBills(accounts, transactions, todayDate)
        val dailySpendingSeries = computeDailySpendingSeries(transactions, selectedMonth, todayDate)
        val topBudgets = TopBudgetsCalculator.calculateTopBudgetCategories(
            budgets = budgets,
            categories = categories,
            transactions = transactions,
            monthKey = selectedMonth.toString(),
        )

        return DashboardUiState.Ready(
            selectedMonth = selectedMonth,
            isCurrentMonth = isCurrentMonth,
            netWorthBreakdown = netWorthBreakdown,
            monthSpendingPaise = monthSpendingPaise ?: 0L,
            spendingTrend = spendingTrend,
            monthIncomePaise = monthIncomePaise ?: 0L,
            incomeTrend = incomeTrend,
            availableSavingsPaise = checkedAvailableSavings ?: 0L,
            savingsTrend = savingsTrend,
            cardDuesPaise = checkedCardDues ?: 0L,
            cardDuesTrend = cardDuesTrend,
            pendingBills = pendingBills,
            pendingDraftCount = extras.pendingDraftCount,
            dailySpendingSeries = dailySpendingSeries,
            allTransactions = transactions,
            topBudgets = topBudgets,
            recentTransactions = transactions.take(5),
            totalTransactionCount = transactions.size,
            accounts = accounts,
            categories = categories,
            accountMap = accounts.associateBy { it.id },
            categoryMap = categories.associateBy { it.id },
            spendingNeedsReview = monthSpendingPaise == null,
            incomeNeedsReview = monthIncomePaise == null,
            savingsNeedsReview = checkedAvailableSavings == null,
            cardDuesNeedsReview = checkedCardDues == null,
            spendingTrendUnavailable = spendingTrendPct == null,
            incomeTrendUnavailable = incomeTrendPct == null,
            savingsTrendUnavailable = savingsTrendPct == null,
            cardDuesTrendUnavailable = cardDuesTrendPct == null,
            sourceFixedDeposits = extras.fixedDeposits,
            sourceLoans = extras.loans,
            sourceOwed = extras.owed,
            sourceAllocations = extras.settlementAllocations,
            snapshotRevision = snapshotRevision,
            isAtomicSnapshot = isAtomicSnapshot,
        )
    }

    companion object {
        fun provideFactory(
            context: Context,
            initialMonth: YearMonth = YearMonth.now(),
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val appContext = context.applicationContext
                val database = DatabaseProvider.get(appContext)
                val dataSource = RepositoryDashboardDataSource(
                    financeRepository = FinanceRepository(database),
                    draftRepository = NotificationDraftRepository(appContext, database),
                    database = database,
                )
                return DashboardViewModel(
                    dataSource = dataSource,
                    initialMonth = initialMonth,
                ) as T
            }
        }
    }
}
