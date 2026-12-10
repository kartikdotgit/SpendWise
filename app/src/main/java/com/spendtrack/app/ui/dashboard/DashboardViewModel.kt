package com.spendtrack.app.ui.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.NotificationDraftRepository
import com.spendtrack.app.ui.DailySpendingSeries
import com.spendtrack.app.ui.MetricTrend
import com.spendtrack.app.ui.computeDailySpendingSeries
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

sealed interface DashboardUiState {
    data object Loading : DashboardUiState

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
    ) : DashboardUiState
}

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
}

class RepositoryDashboardDataSource(
    private val financeRepository: FinanceRepository,
    private val draftRepository: NotificationDraftRepository,
) : DashboardDataSource {
    override val accounts: Flow<List<AccountEntity>> get() = financeRepository.accounts
    override val categories: Flow<List<CategoryEntity>> get() = financeRepository.categories
    override val transactions: Flow<List<TransactionEntity>> get() = financeRepository.transactions
    override val budgets: Flow<List<BudgetEntity>> get() = financeRepository.budgets
    override val fixedDeposits: Flow<List<FixedDepositEntity>> get() = financeRepository.fixedDeposits
    override val loans: Flow<List<LoanEntity>> get() = financeRepository.loans
    override val owed: Flow<List<OwedEntity>> get() = financeRepository.owed
    override val settlementAllocations: Flow<List<SettlementAllocationEntity>> get() = financeRepository.settlementAllocations
    override val pendingDraftCount: Flow<Int> get() = draftRepository.pendingCount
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

class DashboardViewModel(
    dataSource: DashboardDataSource,
    initialMonth: YearMonth = YearMonth.now(),
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _selectedMonth = MutableStateFlow(initialMonth)
    val selectedMonth: StateFlow<YearMonth> = _selectedMonth.asStateFlow()

    private val coreSnapshotFlow: Flow<DashboardCoreSnapshot> = combine(
        dataSource.accounts,
        dataSource.categories,
        dataSource.transactions,
        dataSource.budgets,
        ::DashboardCoreSnapshot,
    )

    private val extrasSnapshotFlow: Flow<DashboardExtrasSnapshot> = combine(
        dataSource.fixedDeposits,
        dataSource.loans,
        dataSource.owed,
        dataSource.settlementAllocations,
        dataSource.pendingDraftCount,
        ::DashboardExtrasSnapshot,
    )

    /**
     * Unified initial hydration gate: remains [DashboardUiState.Loading] until EVERY core
     * Room/repository stream has emitted its first snapshot, then updates in place on all
     * subsequent emissions without ever reverting to [DashboardUiState.Loading].
     */
    val uiState: StateFlow<DashboardUiState> = combine(
        coreSnapshotFlow,
        extrasSnapshotFlow,
        _selectedMonth,
    ) { core, extras, month ->
        buildReadyState(
            core = core,
            extras = extras,
            selectedMonth = month,
            todayDate = todayProvider(),
        )
    }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DashboardUiState.Loading,
        )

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
    ): DashboardUiState.Ready {
        val accounts = core.accounts
        val categories = core.categories
        val transactions = core.transactions
        val budgets = core.budgets

        val isCurrentMonth = selectedMonth == YearMonth.from(todayDate)
        val isCompletedPastMonth = selectedMonth.isBefore(YearMonth.from(todayDate))
        val startEpoch = selectedMonth.atDay(1).toEpochDay()
        val endEpoch = selectedMonth.atEndOfMonth().toEpochDay()

        val inMonth = transactions.filter { it.dateEpochDay in startEpoch..endEpoch }
        val monthSpendingPaise = inMonth
            .filter { it.type == TransactionType.EXPENSE && !it.isExcludedFromCalculations }
            .sumOf { it.mySharePaise ?: it.amountPaise }
        val monthIncomePaise = inMonth
            .filter { it.type == TransactionType.INCOME && !it.isExcludedFromCalculations && it.recordAsIncome }
            .sumOf { it.amountPaise }

        val snapshotDate = NetWorthCalculator.resolveSnapshotDate(selectedMonth, todayDate)
        val snapshotAccounts = if (snapshotDate == null) {
            accounts
        } else {
            NetWorthCalculator.reconstructHistoricalAccounts(
                accounts = accounts,
                transactions = transactions,
                compareCutoffEpoch = snapshotDate.toEpochDay(),
                settlementAllocations = extras.settlementAllocations,
                fixedDeposits = extras.fixedDeposits,
            )
        }
        val availableSavingsPaise = SavingsCalculator.calculateAvailableSavingsPaise(snapshotAccounts)
        val cardDuesPaise = snapshotAccounts.filter { it.isCreditCard }.sumOf { it.balancePaise.coerceAtLeast(0L) }

        val comparisonDate = NetWorthCalculator.resolveComparisonDate(selectedMonth, todayDate)
        val historicalAccounts = NetWorthCalculator.reconstructHistoricalAccounts(
            accounts = accounts,
            transactions = transactions,
            compareCutoffEpoch = comparisonDate.toEpochDay(),
            settlementAllocations = extras.settlementAllocations,
            fixedDeposits = extras.fixedDeposits,
        )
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
        )

        val prevMonthEndEpoch = if (isCompletedPastMonth) {
            selectedMonth.minusMonths(1).atEndOfMonth().toEpochDay()
        } else {
            comparisonDate.toEpochDay()
        }
        val prevMonthStartEpoch = comparisonDate.withDayOfMonth(1).toEpochDay()

        val prevSpending = transactions.filter {
            it.type == TransactionType.EXPENSE &&
                !it.isExcludedFromCalculations &&
                it.dateEpochDay in prevMonthStartEpoch..prevMonthEndEpoch
        }.sumOf { it.mySharePaise ?: it.amountPaise }

        val prevIncome = transactions.filter {
            it.type == TransactionType.INCOME &&
                !it.isExcludedFromCalculations &&
                it.recordAsIncome &&
                it.dateEpochDay in prevMonthStartEpoch..prevMonthEndEpoch
        }.sumOf { it.amountPaise }

        val prevSavings = SavingsCalculator.calculateAvailableSavingsPaise(historicalAccounts)
        val prevCards = historicalAccounts.filter { it.isCreditCard }.sumOf { it.balancePaise.coerceAtLeast(0L) }

        fun calcTrendPct(current: Long, previous: Long): Int {
            if (previous <= 0L) return if (current > 0L) 100 else 0
            val diff = abs(current - previous)
            return ((diff.toDouble() / previous.toDouble()) * 100).roundToInt().coerceAtMost(999)
        }

        val spendingTrend = MetricTrend(
            isPositive = monthSpendingPaise <= prevSpending,
            isUp = monthSpendingPaise > prevSpending,
            percentage = calcTrendPct(monthSpendingPaise, prevSpending),
        )
        val incomeTrend = MetricTrend(
            isPositive = monthIncomePaise >= prevIncome,
            isUp = monthIncomePaise >= prevIncome,
            percentage = calcTrendPct(monthIncomePaise, prevIncome),
        )
        val savingsTrend = MetricTrend(
            isPositive = availableSavingsPaise >= prevSavings,
            isUp = availableSavingsPaise >= prevSavings,
            percentage = calcTrendPct(availableSavingsPaise, prevSavings),
        )
        val cardDuesTrend = MetricTrend(
            isPositive = cardDuesPaise <= prevCards,
            isUp = cardDuesPaise > prevCards,
            percentage = calcTrendPct(cardDuesPaise, prevCards),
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
            monthSpendingPaise = monthSpendingPaise,
            spendingTrend = spendingTrend,
            monthIncomePaise = monthIncomePaise,
            incomeTrend = incomeTrend,
            availableSavingsPaise = availableSavingsPaise,
            savingsTrend = savingsTrend,
            cardDuesPaise = cardDuesPaise,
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
                )
                return DashboardViewModel(
                    dataSource = dataSource,
                    initialMonth = initialMonth,
                ) as T
            }
        }
    }
}
