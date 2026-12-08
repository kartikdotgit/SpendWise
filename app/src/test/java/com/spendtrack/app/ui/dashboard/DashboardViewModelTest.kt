package com.spendtrack.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val fixedToday = LocalDate.of(2026, 11, 30)
    private val fixedMonth = YearMonth.of(2026, 11)
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        viewModelStore = ViewModelStore()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
    }

    private class FakeDashboardDataSource : DashboardDataSource {
        val accountsFlow = MutableSharedFlow<List<AccountEntity>>(replay = 1)
        val categoriesFlow = MutableSharedFlow<List<CategoryEntity>>(replay = 1)
        val transactionsFlow = MutableSharedFlow<List<TransactionEntity>>(replay = 1)
        val budgetsFlow = MutableSharedFlow<List<BudgetEntity>>(replay = 1)
        val fixedDepositsFlow = MutableSharedFlow<List<FixedDepositEntity>>(replay = 1)
        val loansFlow = MutableSharedFlow<List<LoanEntity>>(replay = 1)
        val owedFlow = MutableSharedFlow<List<OwedEntity>>(replay = 1)
        val settlementAllocationsFlow = MutableSharedFlow<List<SettlementAllocationEntity>>(replay = 1).apply {
            tryEmit(emptyList())
        }
        val pendingDraftCountFlow = MutableSharedFlow<Int>(replay = 1)

        override val accounts: Flow<List<AccountEntity>> = accountsFlow
        override val categories: Flow<List<CategoryEntity>> = categoriesFlow
        override val transactions: Flow<List<TransactionEntity>> = transactionsFlow
        override val budgets: Flow<List<BudgetEntity>> = budgetsFlow
        override val fixedDeposits: Flow<List<FixedDepositEntity>> = fixedDepositsFlow
        override val loans: Flow<List<LoanEntity>> = loansFlow
        override val owed: Flow<List<OwedEntity>> = owedFlow
        override val settlementAllocations: Flow<List<SettlementAllocationEntity>> = settlementAllocationsFlow
        override val pendingDraftCount: Flow<Int> = pendingDraftCountFlow
    }

    private fun createViewModel(
        dataSource: FakeDashboardDataSource,
        initialMonth: YearMonth = fixedMonth,
    ): DashboardViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DashboardViewModel(
                    dataSource = dataSource,
                    initialMonth = initialMonth,
                    todayProvider = { fixedToday },
                    computationDispatcher = testDispatcher,
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[DashboardViewModel::class.java]
    }

    private fun readProjectFile(relativeToApp: String): String {
        val candidates = listOf(
            File(relativeToApp),
            File("app/$relativeToApp"),
        )
        return candidates.first { it.exists() }.readText()
    }

    @Test
    fun initialUiStateStartsInLoadingWithoutZeroOrEmptyDefaults() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)

        assertEquals(DashboardUiState.Loading, viewModel.uiState.value)

        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()

        assertEquals(listOf(DashboardUiState.Loading), emitted)
        assertTrue(viewModel.uiState.value is DashboardUiState.Loading)
        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun readyEmitsOnlyAfterAllCoreStreamsEmitFirstValues() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)

        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        val bankAccount = AccountEntity(
            id = 1L,
            name = "HDFC Savings",
            balancePaise = 28_345_27L,
            minimumBalancePaise = 5_000_00L,
        )
        val cardAccount = AccountEntity(
            id = 2L,
            name = "Amazon Pay ICICI",
            isCreditCard = true,
            balancePaise = 1_250_00L,
            statementCycleDay = 15,
        )
        val transportCat = CategoryEntity(id = 10L, name = "Transport")
        val salaryCat = CategoryEntity(id = 11L, name = "Salary", isIncomeCategory = true)

        val txExpenseToday = TransactionEntity(
            id = 101L,
            dateEpochDay = fixedToday.toEpochDay(),
            description = "Metro Pass",
            amountPaise = 440_00L,
            categoryId = transportCat.id,
            accountId = bankAccount.id,
            type = TransactionType.EXPENSE,
        )
        val txIncomeMonth = TransactionEntity(
            id = 102L,
            dateEpochDay = fixedToday.withDayOfMonth(5).toEpochDay(),
            description = "Monthly Salary",
            amountPaise = 50_000_00L,
            categoryId = salaryCat.id,
            accountId = bankAccount.id,
            type = TransactionType.INCOME,
            recordAsIncome = true,
        )
        val budget = BudgetEntity(
            id = 1L,
            categoryId = transportCat.id,
            monthKey = fixedMonth.toString(),
            limitPaise = 1_000_00L,
        )

        // Emit 7 of 8 streams one at a time: UI MUST stay in Loading with zero partial frames
        dataSource.accountsFlow.emit(listOf(bankAccount, cardAccount))
        advanceUntilIdle()
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        dataSource.categoriesFlow.emit(listOf(transportCat, salaryCat))
        advanceUntilIdle()
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        dataSource.budgetsFlow.emit(listOf(budget))
        advanceUntilIdle()
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        dataSource.fixedDepositsFlow.emit(emptyList())
        advanceUntilIdle()
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        dataSource.loansFlow.emit(emptyList())
        advanceUntilIdle()
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        dataSource.owedFlow.emit(emptyList())
        advanceUntilIdle()
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        dataSource.pendingDraftCountFlow.emit(2)
        advanceUntilIdle()
        assertEquals(
            "UI must remain Loading until all 8 streams emit; no staggered frames allowed",
            listOf(DashboardUiState.Loading),
            emitted,
        )

        // Emit the 8th and final stream
        dataSource.transactionsFlow.emit(listOf(txExpenseToday, txIncomeMonth))
        advanceUntilIdle()

        assertEquals(2, emitted.size)
        assertEquals(DashboardUiState.Loading, emitted[0])

        val ready = emitted[1] as DashboardUiState.Ready
        assertEquals(27_095_27L, ready.netWorthBreakdown.netWorthPaise)
        assertEquals(440_00L, ready.monthSpendingPaise)
        assertEquals(50_000_00L, ready.monthIncomePaise)
        assertEquals(23_345_27L, ready.availableSavingsPaise)
        assertEquals(1_250_00L, ready.cardDuesPaise)
        assertEquals(2, ready.pendingDraftCount)
        assertEquals(440_00L, ready.dailySpendingSeries.totalPaise)
        assertEquals(440_00L, ready.dailySpendingSeries.values.last())
        assertEquals(1, ready.topBudgets.size)
        assertEquals("Transport", ready.topBudgets.first().categoryName)
        assertEquals("44%", ready.topBudgets.first().utilizationPercentageFormatted)
        assertEquals(2, ready.recentTransactions.size)

        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun readyEmitsOnlyAfterAllStreamsRegardlessOfArrivalOrder() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)
        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()

        // Transactions & budgets arrive BEFORE accounts (reverse order of the staggered bug)
        dataSource.transactionsFlow.emit(
            listOf(
                TransactionEntity(
                    id = 1L,
                    dateEpochDay = fixedToday.toEpochDay(),
                    description = "Coffee",
                    amountPaise = 200_00L,
                    categoryId = 10L,
                    accountId = 1L,
                    type = TransactionType.EXPENSE,
                )
            )
        )
        dataSource.budgetsFlow.emit(listOf(BudgetEntity(id = 1L, categoryId = 10L, monthKey = fixedMonth.toString(), limitPaise = 1_000_00L)))
        dataSource.categoriesFlow.emit(listOf(CategoryEntity(id = 10L, name = "Food")))
        dataSource.fixedDepositsFlow.emit(emptyList())
        dataSource.loansFlow.emit(emptyList())
        dataSource.owedFlow.emit(emptyList())
        dataSource.accountsFlow.emit(listOf(AccountEntity(id = 1L, name = "Cash", balancePaise = 5_000_00L)))
        advanceUntilIdle()

        // Still missing pendingDraftCountFlow -> must remain Loading
        assertEquals(listOf(DashboardUiState.Loading), emitted)

        dataSource.pendingDraftCountFlow.emit(0)
        advanceUntilIdle()

        assertEquals(2, emitted.size)
        val ready = emitted[1] as DashboardUiState.Ready
        assertEquals(5_000_00L, ready.netWorthBreakdown.netWorthPaise)
        assertEquals(200_00L, ready.monthSpendingPaise)
        assertEquals("20%", ready.topBudgets.single().utilizationPercentageFormatted)

        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun genuinelyEmptyDataTransitionsToReadyWithHonestEmptyStates() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)
        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()

        dataSource.accountsFlow.emit(emptyList())
        dataSource.categoriesFlow.emit(emptyList())
        dataSource.transactionsFlow.emit(emptyList())
        dataSource.budgetsFlow.emit(emptyList())
        dataSource.fixedDepositsFlow.emit(emptyList())
        dataSource.loansFlow.emit(emptyList())
        dataSource.owedFlow.emit(emptyList())
        dataSource.pendingDraftCountFlow.emit(0)
        advanceUntilIdle()

        assertEquals(2, emitted.size)
        val ready = emitted[1] as DashboardUiState.Ready
        assertEquals(0L, ready.netWorthBreakdown.netWorthPaise)
        assertEquals(0L, ready.monthSpendingPaise)
        assertEquals(0L, ready.monthIncomePaise)
        assertEquals(0L, ready.availableSavingsPaise)
        assertEquals(0L, ready.cardDuesPaise)
        assertTrue(ready.dailySpendingSeries.values.all { it == 0L })
        assertTrue(ready.topBudgets.isEmpty())
        assertTrue(ready.recentTransactions.isEmpty())
        assertEquals(0, ready.totalTransactionCount)
        assertTrue(ready.pendingBills.isEmpty())
        assertEquals(0, ready.pendingDraftCount)

        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun subsequentUpdatesAndMonthSwitchUpdateInPlaceWithoutRevertingToLoading() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)
        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()

        val account = AccountEntity(id = 1L, name = "Cash", balancePaise = 10_000_00L)
        val foodCat = CategoryEntity(id = 10L, name = "Food")
        val novTx = TransactionEntity(
            id = 1L,
            dateEpochDay = fixedToday.toEpochDay(),
            description = "Dinner",
            amountPaise = 500_00L,
            categoryId = foodCat.id,
            accountId = account.id,
            type = TransactionType.EXPENSE,
        )
        val octTx = TransactionEntity(
            id = 2L,
            dateEpochDay = LocalDate.of(2026, 10, 15).toEpochDay(),
            description = "Oct Groceries",
            amountPaise = 1_200_00L,
            categoryId = foodCat.id,
            accountId = account.id,
            type = TransactionType.EXPENSE,
        )

        dataSource.accountsFlow.emit(listOf(account))
        dataSource.categoriesFlow.emit(listOf(foodCat))
        dataSource.transactionsFlow.emit(listOf(novTx, octTx))
        dataSource.budgetsFlow.emit(emptyList())
        dataSource.fixedDepositsFlow.emit(emptyList())
        dataSource.loansFlow.emit(emptyList())
        dataSource.owedFlow.emit(emptyList())
        dataSource.pendingDraftCountFlow.emit(0)
        advanceUntilIdle()

        assertEquals(2, emitted.size)
        assertTrue(emitted[1] is DashboardUiState.Ready)
        assertEquals(500_00L, (emitted[1] as DashboardUiState.Ready).monthSpendingPaise)

        // 1. Live transaction mutation after Ready
        val extraNovTx = novTx.copy(id = 3L, description = "Snacks", amountPaise = 250_00L)
        dataSource.transactionsFlow.emit(listOf(extraNovTx, novTx, octTx))
        dataSource.accountsFlow.emit(listOf(account.copy(balancePaise = 9_750_00L)))
        advanceUntilIdle()

        // 2. Month switching after Ready
        viewModel.selectMonth(YearMonth.of(2026, 10))
        advanceUntilIdle()

        // Assert UI NEVER reverted back to Loading on any emission after initial hydration
        val postHydrationEmissions = emitted.drop(1)
        assertTrue(postHydrationEmissions.isNotEmpty())
        assertTrue(
            "UI must never revert to Loading after initial Ready emission",
            postHydrationEmissions.all { it is DashboardUiState.Ready },
        )

        val latest = emitted.last() as DashboardUiState.Ready
        assertEquals(YearMonth.of(2026, 10), latest.selectedMonth)
        assertFalse(latest.isCurrentMonth)
        assertEquals(1_200_00L, latest.monthSpendingPaise)
        assertEquals(9_750_00L, latest.netWorthBreakdown.netWorthPaise)

        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun splashThemesAndSkeletonRespectThemeTokensAndReducedMotion() {
        val nightThemes = readProjectFile("src/main/res/values-night/themes.xml")
        val lightThemes = readProjectFile("src/main/res/values/themes.xml")
        val v31NightThemes = readProjectFile("src/main/res/values-night-v31/themes.xml")
        val colorsXml = readProjectFile("src/main/res/values/colors.xml")
        val skeletonSource = readProjectFile("src/main/java/com/spendtrack/app/ui/components/ExpressiveSkeleton.kt")
        val dashboardSkeletonSource = readProjectFile("src/main/java/com/spendtrack/app/ui/dashboard/DashboardSkeleton.kt")

        assertTrue(colorsXml.contains("#000000"))
        assertTrue(lightThemes.contains("windowBackground"))
        assertTrue(nightThemes.contains("Theme.SpendTrack.TrueBlack"))
        assertTrue(v31NightThemes.contains("Theme.SpendTrack.TrueBlack"))

        // Skeleton must strictly use M3 color scheme tokens (zero hardcoded hex colors)
        assertTrue(skeletonSource.contains("surfaceContainerHigh"))
        assertTrue(skeletonSource.contains("surfaceContainerHighest"))
        assertTrue(skeletonSource.contains("surfaceContainerLowest"))
        assertTrue(skeletonSource.contains("primaryContainer"))
        assertTrue(skeletonSource.contains("onPrimaryContainer"))
        assertFalse(skeletonSource.contains("Color(0x"))

        assertTrue(dashboardSkeletonSource.contains("surfaceContainerLow"))
        assertTrue(dashboardSkeletonSource.contains("surfaceContainer"))
        assertTrue(dashboardSkeletonSource.contains("rememberReducedMotionEnabled"))
        assertFalse(dashboardSkeletonSource.contains("Color(0x"))
    }

    @Test
    fun readyReconstructsSavingsTrendUsingSettlementAllocations() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)
        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()

        // Today is 2026-11-30 -> comparison cutoff is 2026-10-30.
        // Bank starts at ₹1,000, receives +₹1,000 FIFO settlement on Nov 10 -> current ₹2,000 -> historical ₹1,000 (+100% savings trend).
        val bank = AccountEntity(id = 1L, name = "Bank", balancePaise = 2_000_00L)
        val settlementTx = TransactionEntity(
            id = 55L,
            dateEpochDay = LocalDate.of(2026, 11, 10).toEpochDay(),
            description = "Yash M.",
            amountPaise = 1_000_00L,
            categoryId = 10L,
            accountId = 1L,
            type = TransactionType.INCOME,
            isExcludedFromCalculations = true,
            keepInAccountBalance = false,
        )
        val alloc = SettlementAllocationEntity(
            id = 1L,
            settlementTransactionId = 55L,
            owedId = 1L,
            appliedPaise = 1_000_00L,
            personName = "Yash M.",
            direction = OwedDirection.OWED_TO_ME,
            dateEpochDay = LocalDate.of(2026, 11, 10).toEpochDay(),
            affectedAccountBalance = true,
        )

        dataSource.accountsFlow.emit(listOf(bank))
        dataSource.categoriesFlow.emit(emptyList())
        dataSource.transactionsFlow.emit(listOf(settlementTx))
        dataSource.budgetsFlow.emit(emptyList())
        dataSource.fixedDepositsFlow.emit(emptyList())
        dataSource.loansFlow.emit(emptyList())
        dataSource.owedFlow.emit(emptyList())
        dataSource.settlementAllocationsFlow.emit(listOf(alloc))
        dataSource.pendingDraftCountFlow.emit(0)
        advanceUntilIdle()

        val ready = emitted.last() as DashboardUiState.Ready
        assertEquals(1_000_00L, ready.netWorthBreakdown.previousNetWorthPaise)
        assertTrue(ready.savingsTrend.isUp)
        assertEquals(100, ready.savingsTrend.percentage)

        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun editTransactionCategory_updatesTopBudgetsWithoutStaleBillsTotal() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)
        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()

        val account = AccountEntity(id = 1L, name = "Bank", balancePaise = 10_000_00L)
        val billsCat = CategoryEntity(id = 1L, name = "Bills")
        val otherCat = CategoryEntity(id = 2L, name = "Other", isSystemFallback = true)
        val billsBudget = BudgetEntity(id = 1L, categoryId = 1L, monthKey = fixedMonth.toString(), limitPaise = 1_000_00L)
        val otherBudget = BudgetEntity(id = 2L, categoryId = 2L, monthKey = fixedMonth.toString(), limitPaise = 1_000_00L)
        val tx = TransactionEntity(
            id = 10L,
            dateEpochDay = fixedToday.toEpochDay(),
            description = "Electric",
            amountPaise = 600_00L,
            categoryId = billsCat.id,
            accountId = account.id,
            type = TransactionType.EXPENSE,
        )

        dataSource.accountsFlow.emit(listOf(account))
        dataSource.categoriesFlow.emit(listOf(billsCat, otherCat))
        dataSource.transactionsFlow.emit(listOf(tx))
        dataSource.budgetsFlow.emit(listOf(billsBudget, otherBudget))
        dataSource.fixedDepositsFlow.emit(emptyList())
        dataSource.loansFlow.emit(emptyList())
        dataSource.owedFlow.emit(emptyList())
        dataSource.pendingDraftCountFlow.emit(0)
        advanceUntilIdle()

        val beforeEdit = emitted.last() as DashboardUiState.Ready
        assertEquals(600_00L, beforeEdit.topBudgets.first { it.categoryId == billsCat.id }.spentPaise)
        assertEquals("60%", beforeEdit.topBudgets.first { it.categoryId == billsCat.id }.utilizationPercentageFormatted)
        assertEquals(0L, beforeEdit.topBudgets.first { it.categoryId == otherCat.id }.spentPaise)

        // Category edit emission -> Bills drops to 0%, Other becomes 60%
        dataSource.transactionsFlow.emit(listOf(tx.copy(categoryId = otherCat.id)))
        advanceUntilIdle()

        val afterEdit = emitted.last() as DashboardUiState.Ready
        assertEquals(0L, afterEdit.topBudgets.first { it.categoryId == billsCat.id }.spentPaise)
        assertEquals("0%", afterEdit.topBudgets.first { it.categoryId == billsCat.id }.utilizationPercentageFormatted)
        assertEquals(600_00L, afterEdit.topBudgets.first { it.categoryId == otherCat.id }.spentPaise)
        assertEquals("60%", afterEdit.topBudgets.first { it.categoryId == otherCat.id }.utilizationPercentageFormatted)
        assertEquals(600_00L, afterEdit.monthSpendingPaise)

        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun deleteBillsTransactionAndReAddUnderOther_recalculatesBudgetsAndDailySeries() = runTest(testDispatcher) {
        val dataSource = FakeDashboardDataSource()
        val viewModel = createViewModel(dataSource)
        val emitted = mutableListOf<DashboardUiState>()
        val job = viewModel.uiState.onEach { emitted.add(it) }.launchIn(this)
        runCurrent()

        val account = AccountEntity(id = 1L, name = "Bank", balancePaise = 10_000_00L)
        val billsCat = CategoryEntity(id = 1L, name = "Bills")
        val otherCat = CategoryEntity(id = 2L, name = "Other", isSystemFallback = true)
        val billsBudget = BudgetEntity(id = 1L, categoryId = 1L, monthKey = fixedMonth.toString(), limitPaise = 1_000_00L)
        val otherBudget = BudgetEntity(id = 2L, categoryId = 2L, monthKey = fixedMonth.toString(), limitPaise = 1_000_00L)
        val billsTx = TransactionEntity(
            id = 20L,
            dateEpochDay = fixedToday.toEpochDay(),
            description = "Water Bill",
            amountPaise = 500_00L,
            categoryId = billsCat.id,
            accountId = account.id,
            type = TransactionType.EXPENSE,
        )

        dataSource.accountsFlow.emit(listOf(account))
        dataSource.categoriesFlow.emit(listOf(billsCat, otherCat))
        dataSource.transactionsFlow.emit(listOf(billsTx))
        dataSource.budgetsFlow.emit(listOf(billsBudget, otherBudget))
        dataSource.fixedDepositsFlow.emit(emptyList())
        dataSource.loansFlow.emit(emptyList())
        dataSource.owedFlow.emit(emptyList())
        dataSource.pendingDraftCountFlow.emit(0)
        advanceUntilIdle()

        val initial = emitted.last() as DashboardUiState.Ready
        assertEquals(500_00L, initial.dailySpendingSeries.totalPaise)
        assertEquals("50%", initial.topBudgets.first { it.categoryId == billsCat.id }.utilizationPercentageFormatted)

        // Step 1: Delete accidental Bills transaction
        dataSource.transactionsFlow.emit(emptyList())
        dataSource.accountsFlow.emit(listOf(account.copy(balancePaise = 10_500_00L)))
        advanceUntilIdle()

        val afterDelete = emitted.last() as DashboardUiState.Ready
        assertEquals(0L, afterDelete.dailySpendingSeries.totalPaise)
        assertEquals(0L, afterDelete.monthSpendingPaise)
        assertEquals("0%", afterDelete.topBudgets.first { it.categoryId == billsCat.id }.utilizationPercentageFormatted)

        // Step 2: Re-add under Other category
        val reAddedTx = billsTx.copy(id = 21L, categoryId = otherCat.id)
        dataSource.transactionsFlow.emit(listOf(reAddedTx))
        dataSource.accountsFlow.emit(listOf(account))
        advanceUntilIdle()

        val afterReAdd = emitted.last() as DashboardUiState.Ready
        assertEquals(500_00L, afterReAdd.dailySpendingSeries.totalPaise)
        assertEquals(500_00L, afterReAdd.monthSpendingPaise)
        assertEquals("0%", afterReAdd.topBudgets.first { it.categoryId == billsCat.id }.utilizationPercentageFormatted)
        assertEquals("50%", afterReAdd.topBudgets.first { it.categoryId == otherCat.id }.utilizationPercentageFormatted)

        job.cancel()
        viewModelStore.clear()
        advanceUntilIdle()
    }
}
