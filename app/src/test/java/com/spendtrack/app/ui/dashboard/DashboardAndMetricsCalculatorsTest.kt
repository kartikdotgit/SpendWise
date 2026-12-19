package com.spendtrack.app.ui.dashboard

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SplitDetails
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.ReadHealthState
import com.spendtrack.app.ui.ResilientReadStream
import com.spendtrack.app.ui.computeDailySpendingSeries
import com.spendtrack.app.ui.resolveLinkedSettlementPersonByTxId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.math.BigInteger
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardAndMetricsCalculatorsTest {

    private var mainOverridden = false

    @After
    fun tearDown() {
        if (mainOverridden) {
            Dispatchers.resetMain()
            mainOverridden = false
        }
    }

    @Test
    fun creditCardBillCalculator_handlesCycleBoundariesPostStatementSpendsAndSettlementIds() {
        val checking = TestFixtures.account(id = 1L, name = "Checking", isCreditCard = false, balancePaise = 25_000_00L)
        assertNull(CreditCardBillCalculator.calculatePendingBill(checking, emptyList(), TestFixtures.FIXED_TODAY))

        val paidOffCard = TestFixtures.account(id = 2L, name = "Zero Card", isCreditCard = true, balancePaise = 0L)
        assertNull(CreditCardBillCalculator.calculatePendingBill(paidOffCard, emptyList(), TestFixtures.FIXED_TODAY))

        // Today = 2026-12-08, cycleDay = 15 -> currStatement = 2026-11-15, prevStatement = 2026-10-15
        val card15 = TestFixtures.account(
            id = 3L,
            name = "Coral",
            isCreditCard = true,
            balancePaise = 18_000_00L,
            statementCycleDay = 15,
        )
        val afterStmtDay = LocalDate.of(2026, 11, 20).toEpochDay()
        val afterStmtDay2 = LocalDate.of(2026, 12, 1).toEpochDay()
        val beforeStmtDay = LocalDate.of(2026, 11, 10).toEpochDay()

        val txns = listOf(
            // Billed (on or before 2026-11-15) -> NOT subtracted from statement bill
            TestFixtures.tx(id = 10L, accountId = 3L, type = TransactionType.EXPENSE, amountPaise = 10_000_00L, dateEpochDay = beforeStmtDay),
            // Unbilled post-statement charge -> subtracted (6,000)
            TestFixtures.tx(id = 11L, accountId = 3L, type = TransactionType.EXPENSE, amountPaise = 6_000_00L, dateEpochDay = afterStmtDay),
            // Unbilled post-statement refund -> reduces net post-statement spend by 1,500 (net unbilled = 4,500)
            TestFixtures.tx(id = 12L, accountId = 3L, type = TransactionType.INCOME, amountPaise = 1_500_00L, dateEpochDay = afterStmtDay2),
            // Excluded post-statement tx NOT in settlementTxIds -> ignored
            TestFixtures.tx(
                id = 13L,
                accountId = 3L,
                type = TransactionType.EXPENSE,
                amountPaise = 2_000_00L,
                dateEpochDay = afterStmtDay2,
                isExcludedFromCalculations = true,
            ),
            // Excluded post-statement tx whose id IS in settlementTxIds -> counted (+500 net unbilled -> total unbilled 5,000)
            TestFixtures.tx(
                id = 14L,
                accountId = 3L,
                type = TransactionType.EXPENSE,
                amountPaise = 500_00L,
                dateEpochDay = afterStmtDay2,
                isExcludedFromCalculations = true,
            ),
        )

        val bill = CreditCardBillCalculator.calculatePendingBill(
            account = card15,
            transactions = txns,
            todayDate = TestFixtures.FIXED_TODAY,
            settlementTxIds = setOf(14L),
        )
        assertNotNull(bill)
        assertEquals(LocalDate.of(2026, 10, 15), bill!!.prevStatementDate)
        assertEquals(LocalDate.of(2026, 11, 15), bill.currStatementDate)
        assertEquals(13_000_00L, bill.statementAmountPaise)

        // End-of-month clamping (cycleDay = 31 on 2026-03-10 -> 2026-02-28 / 2026-01-31)
        val card31 = TestFixtures.account(
            id = 4L,
            name = "Apex",
            isCreditCard = true,
            balancePaise = 5_000_00L,
            statementCycleDay = 31,
        )
        val marchBill = CreditCardBillCalculator.calculatePendingBill(
            account = card31,
            transactions = emptyList(),
            todayDate = LocalDate.of(2026, 3, 10),
        )!!
        assertEquals(LocalDate.of(2026, 1, 31), marchBill.prevStatementDate)
        assertEquals(LocalDate.of(2026, 2, 28), marchBill.currStatementDate)

        // All balance is post-statement spend -> unpaid = 0 -> returns null
        val fullyUnbilledCard = card31.copy(id = 5L, balancePaise = 2_000_00L)
        val unbilledOnlyTx = TestFixtures.tx(
            id = 20L,
            accountId = 5L,
            type = TransactionType.EXPENSE,
            amountPaise = 2_500_00L,
            dateEpochDay = LocalDate.of(2026, 3, 5).toEpochDay(),
        )
        assertNull(
            CreditCardBillCalculator.calculatePendingBill(
                fullyUnbilledCard,
                listOf(unbilledOnlyTx),
                todayDate = LocalDate.of(2026, 3, 10),
            )
        )

        val allBills = CreditCardBillCalculator.calculateAllPendingBills(
            accounts = listOf(checking, paidOffCard, card31, fullyUnbilledCard),
            transactions = listOf(unbilledOnlyTx),
            todayDate = LocalDate.of(2026, 3, 10),
        )
        assertEquals(listOf(4L), allBills.map { it.card.id })
    }

    @Test
    fun creditCardUsageAndSavingsCalculators_enforceThirtyPercentThresholdAndMinBalanceFloor() {
        val noLimit = CreditCardUsageCalculator.calculate(usedPaise = 5_000L, limitPaise = 0L)
        assertFalse(noLimit.hasConfiguredLimit)
        assertFalse(noLimit.isOverRecommended)
        assertEquals(0f, noLimit.progress, 0.0001f)

        val exactThirty = CreditCardUsageCalculator.calculate(usedPaise = 30_000L, limitPaise = 100_000L)
        assertTrue(exactThirty.hasConfiguredLimit)
        assertEquals(30_000L, exactThirty.recommendedLimitPaise)
        assertEquals(30, exactThirty.utilizationPercentRounded)
        assertFalse(exactThirty.isOverRecommended)
        assertEquals(0.30f, exactThirty.progress, 0.0001f)

        val onePaiseOver = CreditCardUsageCalculator.calculate(usedPaise = 30_001L, limitPaise = 100_000L)
        assertTrue(onePaiseOver.isOverRecommended)

        val overLimit = CreditCardUsageCalculator.calculate(usedPaise = 150_000L, limitPaise = 100_000L)
        assertEquals(1.0f, overLimit.progress, 0.0001f)
        assertEquals(150, overLimit.utilizationPercentRounded)

        val accounts = listOf(
            TestFixtures.account(id = 1L, name = "Bank A", balancePaise = 50_000_00L, minimumBalancePaise = 10_000_00L),
            // Below minimum balance -> contributes 0, must NOT subtract from Bank A
            TestFixtures.account(id = 2L, name = "Bank B", balancePaise = 2_000_00L, minimumBalancePaise = 5_000_00L),
            TestFixtures.account(id = 3L, name = "CC 1", isCreditCard = true, balancePaise = 25_000_00L, creditLimitPaise = 100_000_00L),
            // Negative balance (overpaid credit card) clamped to 0 for combined used
            TestFixtures.account(id = 4L, name = "CC 2", isCreditCard = true, balancePaise = -5_000_00L, creditLimitPaise = 50_000_00L),
        )

        assertEquals(40_000_00L, SavingsCalculator.calculateAvailableSavingsPaise(accounts))

        val combined = CreditCardUsageCalculator.calculateCombined(accounts)
        assertEquals(2, combined.cardCount)
        assertEquals(25_000_00L, combined.usedPaise)
        assertEquals(150_000_00L, combined.limitPaise)
        assertFalse(combined.isOverRecommended)

        val single = CreditCardUsageCalculator.calculateForCard(accounts[2])
        assertEquals(1, single.cardCount)
        assertEquals(25_000_00L, single.usedPaise)
        assertEquals(100_000_00L, single.limitPaise)
    }

    @Test
    fun topBudgetsCalculator_ranksByUtilizationSpentAndNameWithSharedAndExcludedHandling() {
        val month = "2026-12"
        val inMonthDay = LocalDate.of(2026, 12, 5).toEpochDay()
        val prevMonthDay = LocalDate.of(2026, 11, 25).toEpochDay()

        val categories = listOf(
            CategoryEntity(id = 1L, name = "Dining"),
            CategoryEntity(id = 2L, name = "Groceries"),
            CategoryEntity(id = 3L, name = "AlphaTie"),
            CategoryEntity(id = 4L, name = "BetaTie"),
            CategoryEntity(id = 5L, name = "ZeroLimit"),
        )
        val budgets = listOf(
            BudgetEntity(id = 1L, categoryId = 1L, monthKey = month, limitPaise = 1_000_00L),
            BudgetEntity(id = 2L, categoryId = 2L, monthKey = month, limitPaise = 2_000_00L),
            BudgetEntity(id = 3L, categoryId = 3L, monthKey = month, limitPaise = 500_00L),
            BudgetEntity(id = 4L, categoryId = 4L, monthKey = month, limitPaise = 500_00L),
            BudgetEntity(id = 5L, categoryId = 5L, monthKey = month, limitPaise = 0L),
            BudgetEntity(id = 6L, categoryId = 99L, monthKey = month, limitPaise = 500_00L), // missing category
        )
        val txns = listOf(
            // Category 1 (Dining): 1,200 myShare -> 120%
            TestFixtures.tx(
                id = 1L,
                categoryId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 2_400_00L,
                isShared = true,
                mySharePaise = 1_200_00L,
                dateEpochDay = inMonthDay,
            ),
            // Excluded -> ignored
            TestFixtures.tx(
                id = 2L,
                categoryId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 500_00L,
                dateEpochDay = inMonthDay,
                isExcludedFromCalculations = true,
            ),
            // Previous month -> ignored
            TestFixtures.tx(id = 3L, categoryId = 2L, type = TransactionType.EXPENSE, amountPaise = 5_000_00L, dateEpochDay = prevMonthDay),
            // Category 2 (Groceries): 1,000 / 2,000 -> 50% (higher spent than AlphaTie/BetaTie which are also 50%)
            TestFixtures.tx(id = 4L, categoryId = 2L, type = TransactionType.EXPENSE, amountPaise = 1_000_00L, dateEpochDay = inMonthDay),
            // Category 4 (BetaTie): 250 / 500 -> 50%
            TestFixtures.tx(id = 5L, categoryId = 4L, type = TransactionType.EXPENSE, amountPaise = 250_00L, dateEpochDay = inMonthDay),
            // Category 3 (AlphaTie): 250 / 500 -> 50% (alphabetical tie-breaker beats BetaTie)
            TestFixtures.tx(id = 6L, categoryId = 3L, type = TransactionType.EXPENSE, amountPaise = 250_00L, dateEpochDay = inMonthDay),
            // Income in Dining -> ignored
            TestFixtures.tx(id = 7L, categoryId = 1L, type = TransactionType.INCOME, amountPaise = 300_00L, dateEpochDay = inMonthDay),
        )

        assertEquals(1_200_00L, TopBudgetsCalculator.calculateCategorySpendingPaise(txns, 1L, month))

        val top3 = TopBudgetsCalculator.calculateTopBudgetCategories(budgets, categories, txns, monthKey = month, limit = 3)
        assertEquals(listOf("Dining", "Groceries", "AlphaTie"), top3.map { it.categoryName })
        assertEquals("120%", top3[0].utilizationPercentageFormatted)
        assertEquals(1.0f, top3[0].visualProgress, 0.0001f)
        assertEquals(1.2, top3[0].utilization, 0.0001)
        assertEquals("₹2,450", TopBudgetsCalculator.formatCompactMoney(2_450_00L))
        assertEquals("₹2,450.50", TopBudgetsCalculator.formatCompactMoney(2_450_50L))
    }

    @Test
    fun netWorthCalculator_computesAssetsLiabilitiesAndHistoricalRollbackContinuously() {
        val today = LocalDate.of(2026, 3, 31)
        // Current month -> comparison = 2026-02-28
        assertEquals(LocalDate.of(2026, 2, 28), NetWorthCalculator.resolveComparisonDate(YearMonth.of(2026, 3), today))
        // Past selected month with 28-day prev month clamping
        assertEquals(LocalDate.of(2026, 2, 28), NetWorthCalculator.resolveComparisonDate(YearMonth.of(2026, 3), LocalDate.of(2026, 5, 31)))

        val afterCutoff = LocalDate.of(2026, 3, 10).toEpochDay()
        val beforeCutoff = LocalDate.of(2026, 2, 15).toEpochDay()

        val splitJson = SharedExpenseHelper.serialize(
            SplitDetails(payer = "You", shares = mapOf("You" to 400_00L, "Rohan" to 600_00L))
        )

        val accounts = listOf(
            // Current cash = 90,000 (started with 100k before cutoff: spent 1,000 shared + 10,000 FD lock + 5,000 loan EMI + 1,000 CC pay; received +6,000 salary + 1,000 settlement? Let's make exact consistent ledger)
            TestFixtures.account(id = 1L, name = "HDFC", balancePaise = 90_000_00L, minimumBalancePaise = 10_000_00L),
            // Card due = 4,000 (had 5,000 before cutoff, received 1,000 transfer repayment after cutoff)
            TestFixtures.account(id = 2L, name = "Coral", isCreditCard = true, balancePaise = 4_000_00L),
            // Overpaid card (-500) must contribute 0 liability
            TestFixtures.account(id = 3L, name = "Apex", isCreditCard = true, balancePaise = -500_00L),
        )
        val fds = listOf(
            // New FD created after cutoff from HDFC -> zero net-worth change by itself
            FixedDepositEntity(
                id = 1L,
                name = "New FD",
                linkedAccountId = 1L,
                principalPaise = 10_000_00L,
                interestRateBps = 700,
                startDateEpochDay = afterCutoff,
                maturityDateEpochDay = LocalDate.of(2027, 3, 10).toEpochDay(),
                maturityAmountPaise = 10_700_00L,
                status = FixedDepositStatus.ACTIVE,
                isExisting = false,
            ),
            // Matured after cutoff (was active on 2026-02-28)
            FixedDepositEntity(
                id = 2L,
                name = "Old FD",
                linkedAccountId = 1L,
                principalPaise = 2_000_00L,
                interestRateBps = 650,
                startDateEpochDay = beforeCutoff,
                maturityDateEpochDay = afterCutoff,
                maturityAmountPaise = 2_100_00L,
                status = FixedDepositStatus.MATURED,
            ),
        )
        val loans = listOf(
            LoanEntity(
                id = 10L,
                name = "Bike Loan",
                originalPrincipalPaise = 50_000_00L,
                currentOutstandingPaise = 20_000_00L,
                interestRateBps = 900,
                emiPaise = 5_000_00L,
                nextDueEpochDay = LocalDate.of(2026, 4, 10).toEpochDay(),
                remainingTenureMonths = 4,
                principalPaidPaise = 30_000_00L,
                interestPaidPaise = 2_000_00L,
                includeInNetWorth = true,
            ),
            LoanEntity(
                id = 11L,
                name = "Excluded Education Loan",
                originalPrincipalPaise = 100_000_00L,
                currentOutstandingPaise = 80_000_00L,
                interestRateBps = 800,
                emiPaise = 3_000_00L,
                nextDueEpochDay = LocalDate.of(2026, 4, 10).toEpochDay(),
                remainingTenureMonths = 24,
                principalPaidPaise = 20_000_00L,
                interestPaidPaise = 5_000_00L,
                includeInNetWorth = false,
            ),
        )
        val owed = listOf(
            // Rohan owed 600 from shared expense after cutoff + 1,000 pre-cutoff
            OwedEntity(id = 1L, personName = "Rohan", amountPaise = 1_600_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = afterCutoff),
            // Real in-place IOU reduction: Meera originally owed 500 pre-cutoff, settled 300 via allocation -> 200 remaining
            OwedEntity(
                id = 2L,
                personName = "Meera",
                amountPaise = 200_00L,
                originalAmountPaise = 500_00L,
                repaidAmountPaise = 300_00L,
                direction = OwedDirection.I_OWE,
                dateEpochDay = beforeCutoff,
            ),
        )
        val txns = listOf(
            // Shared expense: paid 1,000 out of HDFC, myShare = 400 -> recoverable 600 added to Rohan
            TestFixtures.tx(
                id = 101L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 1_000_00L,
                isShared = true,
                mySharePaise = 400_00L,
                sharedWith = "Rohan",
                splitDetails = splitJson,
                dateEpochDay = afterCutoff,
            ),
            // Transfer from HDFC to Coral (card bill payment 1,000)
            TestFixtures.tx(
                id = 102L,
                accountId = 1L,
                destinationAccountId = 2L,
                type = TransactionType.TRANSFER,
                amountPaise = 1_000_00L,
                dateEpochDay = afterCutoff,
            ),
            // Loan EMI 5,000 against included loan 10
            TestFixtures.tx(
                id = 103L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 5_000_00L,
                dateEpochDay = afterCutoff,
                isLoanRepayment = true,
                originalExpenseId = 10L,
                isExcludedFromCalculations = true,
            ),
            // Excluded settlement tx whose allocation says affectedAccountBalance=true (-300 cash)
            TestFixtures.tx(
                id = 104L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 300_00L,
                dateEpochDay = afterCutoff,
                isExcludedFromCalculations = true,
            ),
            // Salary +15,000
            TestFixtures.tx(
                id = 105L,
                accountId = 1L,
                type = TransactionType.INCOME,
                amountPaise = 15_000_00L,
                dateEpochDay = afterCutoff,
            ),
        )
        val allocations = listOf(
            SettlementAllocationEntity(
                id = 1L,
                settlementTransactionId = 104L,
                owedId = 2L,
                appliedPaise = 300_00L,
                personName = "Meera",
                direction = OwedDirection.I_OWE,
                dateEpochDay = afterCutoff,
                affectedAccountBalance = true,
            ),
        )

        val nw = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = txns,
            fixedDeposits = fds,
            loans = loans,
            owed = owed,
            selectedMonth = YearMonth.of(2026, 3),
            todayDate = today,
            settlementAllocations = allocations,
        )

        // Current assets: 90k cash (minBalance NOT subtracted) + 10k active FD + 1,600 owedToMe = 101,600
        assertEquals(90_000_00L, nw.cashTotalPaise)
        assertEquals(10_000_00L, nw.activeFdPrincipalPaise)
        assertEquals(1_600_00L, nw.owedToMeTotalPaise)
        assertEquals(101_600_00L, nw.totalAssetsPaise)

        // Current liabilities: 4,000 card dues (overpaid ignored) + 20k included loan + 200 net I owe Meera = 24,200
        assertEquals(4_000_00L, nw.creditCardDuesPaise)
        assertEquals(20_000_00L, nw.loansOutstandingPaise)
        assertEquals(listOf(10L), nw.includedLoans.map { it.id })
        assertEquals(listOf(11L), nw.excludedLoans.map { it.id })
        assertEquals(200_00L, nw.iOweTotalPaise)
        assertEquals(24_200_00L, nw.totalLiabilitiesPaise)
        assertEquals(77_400_00L, nw.netWorthPaise)

        // Historical reconstruction check:
        // prevCash = 90k + 1k (shared exp) + 1k (transfer out) + 5k (EMI) + 300 (settlement) - 15k (salary) + 10k (new FD) - 2k (matured FD) = 90,300
        // prevCardDue = 4k + 1k (transfer in) = 5,000
        // prevFd = 10k - 10k + 2k = 2,000
        // prevLoans = 20k + 5k = 25,000
        // prevOwed = 1,400 (netOwed) - 600 (shared created) + (-300 settled I_OWE) = 500 (1,000 owed by Rohan - 500 owed to Meera)
        // prevNetWorth = 90,300 + 2,000 + 500 - 5,000 - 25,000 = 62,800
        // delta = 77,400 - 62,800 = +14,600 (which equals +15,000 salary - 400 personal share of shared expense!)
        assertEquals(62_800_00L, nw.previousNetWorthPaise)
        assertEquals(14_600_00L, nw.netWorthDeltaPaise)
        assertTrue(nw.trend.isPositive)
        assertTrue(nw.trend.isUp)
        assertEquals(23, nw.trend.percentage)
    }

    @Test
    fun dashboardViewModel_hydratesFromFlowsReactivelyAndSwitchesMonthsDeterministically() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true

        val dec5 = LocalDate.of(2026, 12, 5).toEpochDay()
        val dec8 = TestFixtures.FIXED_EPOCH_DAY
        val nov5 = LocalDate.of(2026, 11, 5).toEpochDay()
        val nov20 = LocalDate.of(2026, 11, 20).toEpochDay()

        val foodCat = CategoryEntity(id = 1L, name = "Food")
        val salaryCat = CategoryEntity(id = 2L, name = "Salary", isIncomeCategory = true)
        val bank = TestFixtures.account(id = 1L, name = "HDFC", balancePaise = 50_000_00L, minimumBalancePaise = 5_000_00L)
        val card = TestFixtures.account(id = 2L, name = "Coral", isCreditCard = true, balancePaise = 3_000_00L, statementCycleDay = 1)

        val initialTxns = listOf(
            TestFixtures.tx(id = 1L, accountId = 1L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 1_000_00L, isShared = true, mySharePaise = 600_00L, dateEpochDay = dec5),
            TestFixtures.tx(id = 2L, accountId = 1L, categoryId = 2L, type = TransactionType.INCOME, amountPaise = 20_000_00L, recordAsIncome = true, dateEpochDay = dec8),
            // Non-income credit -> ignored in monthIncomePaise
            TestFixtures.tx(id = 3L, accountId = 1L, categoryId = 2L, type = TransactionType.INCOME, amountPaise = 4_000_00L, recordAsIncome = false, dateEpochDay = dec8),
            // Previous month up to comparison cutoff (nov 8) and after nov 8 (nov 20)
            TestFixtures.tx(id = 4L, accountId = 1L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 400_00L, dateEpochDay = nov5),
            TestFixtures.tx(id = 5L, accountId = 1L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 2_000_00L, dateEpochDay = nov20),
            TestFixtures.tx(id = 6L, accountId = 1L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 100_00L, dateEpochDay = nov5),
        )

        val dataSource = FakeDashboardDataSource(
            accountsFlow = MutableStateFlow(listOf(bank, card)),
            categoriesFlow = MutableStateFlow(listOf(foodCat, salaryCat)),
            transactionsFlow = MutableStateFlow(initialTxns),
            budgetsFlow = MutableStateFlow(listOf(BudgetEntity(id = 1L, categoryId = 1L, monthKey = "2026-12", limitPaise = 1_000_00L))),
            pendingDraftCountFlow = MutableStateFlow(2),
        )

        val vm = DashboardViewModel(
            dataSource = dataSource,
            initialMonth = YearMonth.of(2026, 12),
            todayProvider = { TestFixtures.FIXED_TODAY },
            computationDispatcher = dispatcher,
        )

        assertTrue(vm.uiState.value is DashboardUiState.Loading)
        advanceUntilIdle()

        val decState = vm.uiState.value as DashboardUiState.Ready
        assertTrue(decState.isCurrentMonth)
        assertEquals(600_00L, decState.monthSpendingPaise)
        assertEquals(20_000_00L, decState.monthIncomePaise)
        assertEquals(45_000_00L, decState.availableSavingsPaise)
        assertEquals(3_000_00L, decState.cardDuesPaise)
        assertEquals(2, decState.pendingDraftCount)
        assertEquals(5, decState.recentTransactions.size)
        assertEquals(6, decState.totalTransactionCount)
        // Prev spending window for current month 2026-12 stops at comparisonDate 2026-11-08 -> 400 + 100 = 500
        assertEquals(20, decState.spendingTrend.percentage)
        assertTrue(decState.spendingTrend.isUp)
        assertFalse(decState.spendingTrend.isPositive)
        assertEquals(1, decState.topBudgets.size)
        assertEquals(600_00L, decState.topBudgets[0].spentPaise)
        assertEquals(1, decState.pendingBills.size)

        // Reactive update: bump pendingDraftCount
        dataSource.pendingDraftCountFlow.value = 5
        advanceUntilIdle()
        assertEquals(5, (vm.uiState.value as DashboardUiState.Ready).pendingDraftCount)

        // Select previous completed month (2026-11): includes both nov5 and nov20 expenses (2,500)
        // and reconstructs Nov 30 closing savings (50,000 - 20,000 - 4,000 + 1,000 - 5,000 minBal = 22,000)
        vm.selectMonth(YearMonth.of(2026, 11))
        advanceUntilIdle()
        val novState = vm.uiState.value as DashboardUiState.Ready
        assertEquals(YearMonth.of(2026, 11), novState.selectedMonth)
        assertFalse(novState.isCurrentMonth)
        assertEquals(2_500_00L, novState.monthSpendingPaise)
        assertEquals(22_000_00L, novState.availableSavingsPaise)
        assertEquals(3_000_00L, novState.cardDuesPaise)
    }

    @Test
    fun netWorthCalculator_andDashboardViewModel_reconstructPastMonthClosingBalancesAcrossAllMetrics() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true

        // Today is Dec 10; user inspects completed month Nov 2026 (closing Nov 30 vs Oct 31)
        val today = LocalDate.of(2026, 12, 10)
        val oct20 = LocalDate.of(2026, 10, 20).toEpochDay()
        val nov15 = LocalDate.of(2026, 11, 15).toEpochDay()
        val nov25 = LocalDate.of(2026, 11, 25).toEpochDay()
        val dec5 = LocalDate.of(2026, 12, 5).toEpochDay()

        assertEquals(
            LocalDate.of(2026, 10, 31),
            NetWorthCalculator.resolveComparisonDate(YearMonth.of(2026, 11), today),
        )
        assertEquals(
            LocalDate.of(2026, 11, 30),
            NetWorthCalculator.resolveSnapshotDate(YearMonth.of(2026, 11), today),
        )
        assertNull(NetWorthCalculator.resolveSnapshotDate(YearMonth.of(2026, 12), today))

        // Live balances on Dec 10:
        // Bank = 80,000 (min 10,000 -> live savings = 70,000)
        // Card = 4,000
        // Dec 5 activity:
        //   - Salary +25,000 into Bank
        //   - Card expense +2,000 on Card
        //   - Excluded settlement +5,000 into Bank settling 3,000 OWED_TO_ME (in-place) + 2,000 I_OWE carry-over
        //   - New active FD 10,000 from Bank
        //   - Loan EMI 3,000 from Bank on Loan(live=12,000)
        // Nov activity (on or before Nov 30, after Oct 31):
        //   - Nov 15: Salary +15,000 into Bank
        //   - Nov 25: Card payment Transfer 3,000 (Bank -> Card)
        val bank = TestFixtures.account(id = 1L, name = "HDFC", balancePaise = 80_000_00L, minimumBalancePaise = 10_000_00L)
        val card = TestFixtures.account(id = 2L, name = "Coral", isCreditCard = true, balancePaise = 4_000_00L)
        val fds = listOf(
            FixedDepositEntity(
                id = 1L,
                name = "Dec FD",
                linkedAccountId = 1L,
                principalPaise = 10_000_00L,
                interestRateBps = 700,
                startDateEpochDay = dec5,
                maturityDateEpochDay = LocalDate.of(2027, 12, 5).toEpochDay(),
                maturityAmountPaise = 10_700_00L,
                status = FixedDepositStatus.ACTIVE,
                isExisting = false,
            ),
        )
        val loans = listOf(
            LoanEntity(
                id = 10L,
                name = "Car Loan",
                originalPrincipalPaise = 50_000_00L,
                currentOutstandingPaise = 12_000_00L,
                interestRateBps = 900,
                emiPaise = 3_000_00L,
                nextDueEpochDay = LocalDate.of(2027, 1, 5).toEpochDay(),
                remainingTenureMonths = 4,
                principalPaidPaise = 38_000_00L,
                interestPaidPaise = 1_000_00L,
                includeInNetWorth = true,
            ),
        )
        // In-place settled IOU (originally 3,000 owed by Kabir) + 2,000 plain carry-over I_OWE from Dec 5 settlement tx #203
        val owed = listOf(
            OwedEntity(
                id = 1L,
                personName = "Kabir",
                amountPaise = 0L,
                originalAmountPaise = 3_000_00L,
                repaidAmountPaise = 3_000_00L,
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = oct20,
            ),
            OwedEntity(
                id = 2L,
                personName = "Kabir",
                amountPaise = 2_000_00L,
                originalAmountPaise = 2_000_00L,
                repaidAmountPaise = 0L,
                direction = OwedDirection.I_OWE,
                sourceTransactionId = 203L,
                isSettlement = false,
                linkedTransactionId = null,
                dateEpochDay = dec5,
            ),
        )
        val allocations = listOf(
            SettlementAllocationEntity(
                id = 1L,
                settlementTransactionId = 203L,
                owedId = 1L,
                appliedPaise = 3_000_00L,
                personName = "Kabir",
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = dec5,
                affectedAccountBalance = true,
            ),
        )
        val txns = listOf(
            TestFixtures.tx(id = 101L, accountId = 1L, type = TransactionType.INCOME, amountPaise = 15_000_00L, recordAsIncome = true, dateEpochDay = nov15),
            TestFixtures.tx(id = 102L, accountId = 1L, destinationAccountId = 2L, type = TransactionType.TRANSFER, amountPaise = 3_000_00L, dateEpochDay = nov25),
            TestFixtures.tx(id = 201L, accountId = 1L, type = TransactionType.INCOME, amountPaise = 25_000_00L, recordAsIncome = true, dateEpochDay = dec5),
            TestFixtures.tx(id = 202L, accountId = 2L, type = TransactionType.EXPENSE, amountPaise = 2_000_00L, dateEpochDay = dec5),
            TestFixtures.tx(id = 203L, accountId = 1L, type = TransactionType.INCOME, amountPaise = 5_000_00L, isExcludedFromCalculations = true, dateEpochDay = dec5),
            TestFixtures.tx(id = 204L, accountId = 1L, type = TransactionType.EXPENSE, amountPaise = 3_000_00L, isLoanRepayment = true, originalExpenseId = 10L, isExcludedFromCalculations = true, dateEpochDay = dec5),
        )

        val novNw = NetWorthCalculator.calculate(
            accounts = listOf(bank, card),
            transactions = txns,
            fixedDeposits = fds,
            loans = loans,
            owed = owed,
            selectedMonth = YearMonth.of(2026, 11),
            todayDate = today,
            settlementAllocations = allocations,
        )
        val octNw = NetWorthCalculator.calculate(
            accounts = listOf(bank, card),
            transactions = txns,
            fixedDeposits = fds,
            loans = loans,
            owed = owed,
            selectedMonth = YearMonth.of(2026, 10),
            todayDate = today,
            settlementAllocations = allocations,
        )

        // Nov 30 closing state:
        // Bank = 80k - 25k (Dec salary) - 5k (Dec settlement) + 10k (Dec FD) + 3k (Dec EMI) = 63,000
        // Card = 4k - 2k (Dec card expense) = 2,000
        // FD = 0 (Dec FD not started yet)
        // Loan = 12k + 3k = 15,000
        // Owed = +3,000 OWED_TO_ME (Dec settlement + carry-over rolled back)
        // Nov 30 Net Worth = 63,000 + 0 + 3,000 - 2,000 - 15,000 = 49,000
        assertEquals(63_000_00L, novNw.cashTotalPaise)
        assertEquals(2_000_00L, novNw.creditCardDuesPaise)
        assertEquals(0L, novNw.activeFdPrincipalPaise)
        assertEquals(15_000_00L, novNw.loansOutstandingPaise)
        assertEquals(3_000_00L, novNw.owedToMeTotalPaise)
        assertEquals(0L, novNw.iOweTotalPaise)
        assertEquals(49_000_00L, novNw.netWorthPaise)
        assertEquals(LocalDate.of(2026, 10, 31), novNw.comparisonDate)
        // Oct 31 closing state matches novNw.previousNetWorthPaise identically:
        // Bank = 63,000 - 15,000 + 3,000 = 51,000; Card = 2,000 + 3,000 = 5,000; Owed = +3,000; Loan = 15,000 -> 34,000
        assertEquals(34_000_00L, octNw.netWorthPaise)
        assertEquals(octNw.netWorthPaise, novNw.previousNetWorthPaise)
        assertEquals(15_000_00L, novNw.netWorthDeltaPaise) // +15,000 Nov salary

        val dataSource = FakeDashboardDataSource(
            accountsFlow = MutableStateFlow(listOf(bank, card)),
            categoriesFlow = MutableStateFlow(listOf(CategoryEntity(id = 1L, name = "Food"))),
            transactionsFlow = MutableStateFlow(txns),
            budgetsFlow = MutableStateFlow(emptyList()),
            fixedDepositsFlow = MutableStateFlow(fds),
            loansFlow = MutableStateFlow(loans),
            owedFlow = MutableStateFlow(owed),
            settlementAllocationsFlow = MutableStateFlow(allocations),
        )
        val vm = DashboardViewModel(
            dataSource = dataSource,
            initialMonth = YearMonth.of(2026, 11),
            todayProvider = { today },
            computationDispatcher = dispatcher,
        )
        advanceUntilIdle()
        val ready = vm.uiState.value as DashboardUiState.Ready
        assertEquals(53_000_00L, ready.availableSavingsPaise) // Nov 30 Bank 63k - 10k minBalance (NOT live 70k)
        assertEquals(2_000_00L, ready.cardDuesPaise) // Nov 30 Card 2k (NOT live 4k)
        assertEquals(49_000_00L, ready.netWorthBreakdown.netWorthPaise)
        // Savings trend vs Oct 31 (51k - 10k = 41k -> 53k, +12k / 41k = +29%)
        assertTrue(ready.savingsTrend.isUp)
        assertEquals(29, ready.savingsTrend.percentage)
        // Card dues trend vs Oct 31 (5k -> 2k, -60%, positive)
        assertFalse(ready.cardDuesTrend.isUp)
        assertTrue(ready.cardDuesTrend.isPositive)
        assertEquals(60, ready.cardDuesTrend.percentage)
    }

    @Test
    fun computeDailySpendingSeries_buildsExactTrailingSevenDayWindowAndValues() {
        val today = LocalDate.of(2026, 12, 17)
        val dec11 = LocalDate.of(2026, 12, 11).toEpochDay()
        val dec16 = LocalDate.of(2026, 12, 16).toEpochDay()
        val dec17 = today.toEpochDay()
        val dec10 = LocalDate.of(2026, 12, 10).toEpochDay()

        val txns = listOf(
            TestFixtures.tx(id = 1L, type = TransactionType.EXPENSE, amountPaise = 500_00L, dateEpochDay = dec11),
            TestFixtures.tx(
                id = 2L,
                type = TransactionType.EXPENSE,
                amountPaise = 1_000_00L,
                isShared = true,
                mySharePaise = 400_00L,
                dateEpochDay = dec16,
            ),
            TestFixtures.tx(
                id = 3L,
                type = TransactionType.EXPENSE,
                amountPaise = 999_00L,
                dateEpochDay = dec16,
                isExcludedFromCalculations = true,
            ),
            TestFixtures.tx(id = 4L, type = TransactionType.INCOME, amountPaise = 5_000_00L, dateEpochDay = dec17),
            TestFixtures.tx(id = 5L, type = TransactionType.EXPENSE, amountPaise = 300_00L, dateEpochDay = dec10),
        )

        val currentSeries = computeDailySpendingSeries(txns, YearMonth.of(2026, 12), today = today)
        assertTrue(currentSeries.isCurrentMonth)
        assertFalse(currentSeries.isFutureMonth)
        assertEquals(7, currentSeries.dates.size)
        assertEquals(LocalDate.of(2026, 12, 11), currentSeries.dates.first())
        assertEquals(LocalDate.of(2026, 12, 17), currentSeries.dates.last())
        assertEquals(listOf(500_00L, 0L, 0L, 0L, 0L, 400_00L, 0L), currentSeries.values)
        assertEquals(900_00L, currentSeries.totalPaise)

        val pastSeries = computeDailySpendingSeries(txns, YearMonth.of(2026, 11), today = today)
        assertFalse(pastSeries.isCurrentMonth)
        assertEquals(LocalDate.of(2026, 11, 24), pastSeries.dates.first())
        assertEquals(LocalDate.of(2026, 11, 30), pastSeries.dates.last())

        val futureSeries = computeDailySpendingSeries(txns, YearMonth.of(2027, 1), today = today)
        assertTrue(futureSeries.isFutureMonth)
        assertTrue(futureSeries.dates.isEmpty())
    }

    @Test
    fun normalizePersonKey_and_resolveLinkedSettlementPersonByTxId_preserveExactParity() {
        assertEquals("rohan sharma", PersonalLedgerCalculator.normalizePersonKey("  Rohan\t \n  Sharma "))
        assertEquals("meera", PersonalLedgerCalculator.normalizePersonKey("Meera"))
        assertEquals("", PersonalLedgerCalculator.normalizePersonKey("   \t "))

        val day = TestFixtures.FIXED_TODAY.toEpochDay()
        val people = listOf(
            PersonEntity(id = 1L, name = "Rohan Sharma", normalizedName = "rohan sharma"),
            PersonEntity(id = 2L, name = "Deleted Person", normalizedName = "deleted person", deletedAt = day),
        )
        val owed = listOf(
            // Direct linked settlement row
            OwedEntity(id = 10L, personName = "Priya", amountPaise = 500_00L, direction = OwedDirection.OWED_TO_ME, isSettlement = true, linkedTransactionId = 100L),
            // Legacy Tier 1 settled source IOU
            OwedEntity(id = 11L, personName = "Anand", amountPaise = 0L, originalAmountPaise = 800_00L, repaidAmountPaise = 800_00L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 50L),
            // Renamed person IOU whose allocation still carries stale old name
            OwedEntity(id = 14L, personName = "Anand Current", amountPaise = 0L, originalAmountPaise = 200_00L, repaidAmountPaise = 200_00L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 51L),
            // Legacy Tier 2 settled IOU
            OwedEntity(id = 12L, personName = "Rohan Sharma", amountPaise = 0L, originalAmountPaise = 300_00L, repaidAmountPaise = 300_00L, direction = OwedDirection.I_OWE),
            // Soft-deleted row must be ignored
            OwedEntity(id = 13L, personName = "Ghost", amountPaise = 100_00L, direction = OwedDirection.OWED_TO_ME, isSettlement = true, linkedTransactionId = 105L, deletedAt = day),
        )
        val allocations = listOf(
            SettlementAllocationEntity(id = 1L, settlementTransactionId = 101L, owedId = 11L, personName = "Anand", appliedPaise = 400_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day),
            // Unresolvable active allocation with blank name blocks legacy fallback resolution for tx 106
            SettlementAllocationEntity(id = 2L, settlementTransactionId = 106L, owedId = 999L, personName = "   ", appliedPaise = 100_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day),
            // FIN-03: active OwedEntity.personName takes precedence over stale copied allocation personName
            SettlementAllocationEntity(id = 3L, settlementTransactionId = 107L, owedId = 14L, personName = "Anand Old", appliedPaise = 200_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day),
        )
        val txs = listOf(
            TestFixtures.tx(id = 100L, type = TransactionType.INCOME, amountPaise = 500_00L, dateEpochDay = day, isExcludedFromCalculations = true),
            TestFixtures.tx(id = 101L, type = TransactionType.INCOME, amountPaise = 400_00L, dateEpochDay = day, isExcludedFromCalculations = true, settlementGroupId = "grp_1"),
            // Round-off paired via settlementGroupId
            TestFixtures.tx(id = 102L, type = TransactionType.EXPENSE, amountPaise = 50_00L, dateEpochDay = day, isExcludedFromCalculations = true, isSettlementRoundoff = true, settlementGroupId = "grp_1"),
            // Tier 1 fallback by originalExpenseId = 50L
            TestFixtures.tx(id = 103L, type = TransactionType.INCOME, amountPaise = 800_00L, description = "Settlement from Anand: Lunch", dateEpochDay = day, originalExpenseId = 50L, isExcludedFromCalculations = true),
            // Tier 2 fallback by Net Settlement prefix
            TestFixtures.tx(id = 104L, type = TransactionType.EXPENSE, amountPaise = 300_00L, description = "Net Settlement to Rohan   Sharma: Trip", dateEpochDay = day, isExcludedFromCalculations = true),
            // Soft-deleted linked row + non-excluded tx must remain unresolved
            TestFixtures.tx(id = 105L, type = TransactionType.INCOME, amountPaise = 100_00L, dateEpochDay = day, isExcludedFromCalculations = true),
            TestFixtures.tx(id = 106L, type = TransactionType.INCOME, amountPaise = 100_00L, description = "Payment from Anand", dateEpochDay = day, originalExpenseId = 50L, isExcludedFromCalculations = true),
            TestFixtures.tx(id = 107L, type = TransactionType.INCOME, amountPaise = 200_00L, dateEpochDay = day, isExcludedFromCalculations = true),
        )

        val resolved = resolveLinkedSettlementPersonByTxId(owed, allocations, txs, people)
        assertEquals("Priya", resolved[100L])
        assertEquals("Anand", resolved[101L])
        assertEquals("Anand", resolved[102L])
        assertEquals("Anand", resolved[103L])
        assertEquals("Rohan Sharma", resolved[104L])
        assertNull(resolved[105L])
        assertNull(resolved[106L])
        assertEquals("Anand Current", resolved[107L])
    }

    @Test
    fun netWorthCalculator_carryOverSourceTxLookupAndMultiTxRollback_remainsExact() {
        val today = LocalDate.of(2026, 12, 18)
        val dec15 = LocalDate.of(2026, 12, 15).toEpochDay()
        val dec01 = LocalDate.of(2026, 12, 1).toEpochDay()
        val accounts = listOf(
            TestFixtures.account(id = 1L, name = "Checking", isCreditCard = false, balancePaise = 50_000_00L),
            TestFixtures.account(id = 2L, name = "Card", isCreditCard = true, balancePaise = 10_000_00L),
        )
        val splitJson = SharedExpenseHelper.serialize(
            SplitDetails(payer = "You", participants = listOf("You", "Rohan"), shares = mapOf("You" to 1_000_00L, "Rohan" to 1_000_00L))
        )
        val txns = listOf(
            // Dec 01 shared expense whose carry-over IOU is allocated -> must look up tx #1's dateEpochDay (dec01 > cutoff Nov 18)
            TestFixtures.tx(id = 1L, accountId = 1L, type = TransactionType.EXPENSE, amountPaise = 2_000_00L, mySharePaise = 1_000_00L, isShared = true, splitDetails = splitJson, dateEpochDay = dec01),
            // Dec 15 expense on checking + transfer to card
            TestFixtures.tx(id = 2L, accountId = 2L, type = TransactionType.EXPENSE, amountPaise = 3_000_00L, dateEpochDay = dec15),
            TestFixtures.tx(id = 3L, accountId = 1L, destinationAccountId = 2L, type = TransactionType.TRANSFER, amountPaise = 1_000_00L, dateEpochDay = dec15),
        )
        val owed = listOf(
            OwedEntity(id = 10L, personName = "Rohan", amountPaise = 600_00L, originalAmountPaise = 1_000_00L, repaidAmountPaise = 400_00L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 1L, dateEpochDay = null),
        )
        val allocs = listOf(
            SettlementAllocationEntity(id = 1L, settlementTransactionId = 1L, owedId = 10L, personName = "Rohan", appliedPaise = 400_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = dec15),
        )
        val nw = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = txns,
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = owed,
            selectedMonth = YearMonth.of(2026, 12),
            todayDate = today,
            settlementAllocations = allocs,
        )
        // Current: Checking 50k + Rohan owed 600 - Card 10k = 40,600
        assertEquals(40_600_00L, nw.netWorthPaise)
        // Rollback to Nov 18 (compareCutoffEpoch): checking rolls back tx#1(+2000) + tx#3(+1000) = 53,000; card rolls back tx#2(-3000) + tx#3(+1000) = 8,000; owed rolls back created(1000) & alloc(400) -> 0
        assertEquals(53_000_00L - 8_000_00L, nw.previousNetWorthPaise)
    }

    private class FakeDashboardDataSource(
        val accountsFlow: MutableStateFlow<List<AccountEntity>>,
        val categoriesFlow: MutableStateFlow<List<CategoryEntity>>,
        val transactionsFlow: MutableStateFlow<List<TransactionEntity>>,
        val budgetsFlow: MutableStateFlow<List<BudgetEntity>>,
        val fixedDepositsFlow: MutableStateFlow<List<FixedDepositEntity>> = MutableStateFlow(emptyList()),
        val loansFlow: MutableStateFlow<List<LoanEntity>> = MutableStateFlow(emptyList()),
        val owedFlow: MutableStateFlow<List<OwedEntity>> = MutableStateFlow(emptyList()),
        val settlementAllocationsFlow: MutableStateFlow<List<SettlementAllocationEntity>> = MutableStateFlow(emptyList()),
        val pendingDraftCountFlow: MutableStateFlow<Int> = MutableStateFlow(0),
    ) : DashboardDataSource {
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

    @Test
    fun personalLedgerAndNetWorth_overflowPropagatesUnavailableWithBigIntegerOracle() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true

        // Cross-person overflow: Ava = Long.MAX_VALUE, Bea = 2L -> BigInteger total = MAX + 2 -> null / needsReview
        val crossPersonOwed = listOf(
            OwedEntity(id = 1L, personName = "Ava", amountPaise = Long.MAX_VALUE, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "Bea", amountPaise = 2L, direction = OwedDirection.OWED_TO_ME),
        )
        val crossOracle = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.valueOf(2L))
        assertTrue(crossOracle > BigInteger.valueOf(Long.MAX_VALUE))

        val crossSummaries = PersonalLedgerCalculator.forDisplay(crossPersonOwed)
        assertTrue(crossSummaries.none { it.needsReview })
        assertNull(PersonalLedgerCalculator.calculateTotalsOrNull(crossSummaries))

        // Valid pair at exact Long.MAX_VALUE boundary remains valid
        val exactSummaries = PersonalLedgerCalculator.forDisplay(
            listOf(
                OwedEntity(id = 10L, personName = "Ava", amountPaise = Long.MAX_VALUE - 5L, direction = OwedDirection.OWED_TO_ME),
                OwedEntity(id = 11L, personName = "Bea", amountPaise = 5L, direction = OwedDirection.OWED_TO_ME),
            ),
        )
        assertEquals(Long.MAX_VALUE to 0L, PersonalLedgerCalculator.calculateTotalsOrNull(exactSummaries))

        // Single-person overflow (owedToMe MAX + 2) -> PersonLedgerSummary.needsReview = true & calculateTotalsOrNull = null
        val singlePersonOwed = listOf(
            OwedEntity(id = 3L, personName = "Cy", amountPaise = Long.MAX_VALUE, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 4L, personName = "Cy", amountPaise = 2L, direction = OwedDirection.OWED_TO_ME),
        )
        val cySummary = PersonalLedgerCalculator.forDisplay(singlePersonOwed).single()
        assertTrue(cySummary.needsReview)
        assertNull(PersonalLedgerCalculator.calculateTotalsOrNull(listOf(cySummary)))

        // NetWorth propagation on cash MAX + 2 and cross-person MAX + 2
        val today = LocalDate.of(2026, 12, 18)
        val overflowAccounts = listOf(
            TestFixtures.account(id = 1L, name = "A", balancePaise = Long.MAX_VALUE),
            TestFixtures.account(id = 2L, name = "B", balancePaise = 2L),
        )
        val nwOverflow = NetWorthCalculator.calculate(
            accounts = overflowAccounts,
            transactions = emptyList(),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = crossPersonOwed,
            selectedMonth = YearMonth.of(2026, 12),
            todayDate = today,
        )
        assertTrue(nwOverflow.cashTotalNeedsReview)
        assertTrue(nwOverflow.owedToMeNeedsReview)
        assertTrue(nwOverflow.needsReview)

        // Net liability overflow beyond Long.MIN_VALUE boundary
        val minBoundaryNw = NetWorthCalculator.calculate(
            accounts = listOf(TestFixtures.account(id = 1L, name = "DebtAcc", isCreditCard = true, balancePaise = Long.MAX_VALUE)),
            transactions = emptyList(),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = listOf(OwedEntity(id = 5L, personName = "Dan", amountPaise = 2L, direction = OwedDirection.I_OWE)),
            selectedMonth = YearMonth.of(2026, 12),
            todayDate = today,
        )
        assertTrue(minBoundaryNw.totalLiabilitiesNeedsReview)
        assertTrue(minBoundaryNw.needsReview)

        // Exact valid limit Long.MAX_VALUE must remain valid and exact
        val exactValidNw = NetWorthCalculator.calculate(
            accounts = listOf(TestFixtures.account(id = 1L, name = "ValidMax", balancePaise = Long.MAX_VALUE)),
            transactions = emptyList(),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = emptyList(),
            selectedMonth = YearMonth.of(2026, 12),
            todayDate = today,
        )
        assertFalse(exactValidNw.needsReview)
        assertEquals(Long.MAX_VALUE, exactValidNw.cashTotalPaise)
        assertEquals(Long.MAX_VALUE, exactValidNw.netWorthPaise)

        // DashboardViewModel propagates needsReview and hides invalid trends/totals
        val vm = DashboardViewModel(
            dataSource = FakeDashboardDataSource(
                accountsFlow = MutableStateFlow(overflowAccounts),
                categoriesFlow = MutableStateFlow(emptyList()),
                transactionsFlow = MutableStateFlow(
                    listOf(
                        TestFixtures.tx(id = 100L, accountId = 1L, type = TransactionType.EXPENSE, amountPaise = Long.MAX_VALUE, dateEpochDay = today.toEpochDay()),
                        TestFixtures.tx(id = 101L, accountId = 1L, type = TransactionType.EXPENSE, amountPaise = 2L, dateEpochDay = today.toEpochDay()),
                    ),
                ),
                budgetsFlow = MutableStateFlow(emptyList()),
                owedFlow = MutableStateFlow(crossPersonOwed),
            ),
            initialMonth = YearMonth.of(2026, 12),
            todayProvider = { today },
            computationDispatcher = dispatcher,
        )
        dispatcher.scheduler.advanceUntilIdle()
        val ready = vm.uiState.value as DashboardUiState.Ready
        assertTrue(ready.netWorthBreakdown.needsReview)
        assertTrue(ready.spendingNeedsReview)
        assertTrue(ready.savingsNeedsReview)
        assertTrue(ready.spendingTrendUnavailable)
        assertTrue(ready.dailySpendingSeries.isUnavailable)
    }

    @Test
    fun a5_resilientReadStream_sanitizesErrors_coalescesRetries_andRecovers() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var attempt = 0
        val streamScope = kotlinx.coroutines.CoroutineScope(dispatcher + kotlinx.coroutines.SupervisorJob())
        val stream = ResilientReadStream(
            label = "transactions",
            initialValue = null as List<TransactionEntity>?,
            scope = streamScope,
        ) {
            attempt += 1
            flow {
                when (attempt) {
                    1 -> throw IllegalStateException("SECRET_DB_AMOUNT_99999")
                    2 -> {
                        emit(listOf(TestFixtures.tx(id = 1L, amountPaise = 500L)))
                        throw IllegalStateException("SECRET_REFRESH_FAIL")
                    }
                    else -> emit(listOf(TestFixtures.tx(id = 2L, amountPaise = 700L)))
                }
            }
        }
        val collectJob = launch(dispatcher) { stream.state.collect {} }
        testScheduler.advanceUntilIdle()

        // Cold failure: error is generic/sanitized, no data fabricated, health == ERROR
        assertEquals(ReadHealthState.ERROR, stream.currentHealth())
        val coldError = stream.errorMessage.value
        assertNotNull(coldError)
        assertFalse(coldError!!.contains("SECRET"))
        assertNull(stream.state.value)

        // First retry transitions to resubscription; duplicate retry while pending is coalesced
        assertTrue(stream.retry())
        assertFalse(stream.retry())
        dispatcher.scheduler.advanceUntilIdle()

        // Attempt 2 emitted data then failed -> preserves last data, generic refresh error
        assertEquals(listOf(1L), stream.state.value?.map { it.id })
        assertEquals(ReadHealthState.ERROR, stream.currentHealth())
        val lateError = stream.errorMessage.value
        assertNotNull(lateError)
        assertTrue(lateError!!.contains("refresh", ignoreCase = true))
        assertFalse(lateError.contains("SECRET"))

        // Second retry recovers cleanly to READY
        assertTrue(stream.retry())
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(ReadHealthState.READY, stream.currentHealth())
        assertNull(stream.errorMessage.value)
        assertEquals(listOf(2L), stream.state.value?.map { it.id })
        assertFalse(stream.retry())
        collectJob.cancel()
        streamScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun a5_dashboardViewModel_handlesErrorRetry_andVerifiesSnapshotCoherence() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true
        val today = LocalDate.of(2026, 12, 18)
        var failNext = true
        val accounts = listOf(TestFixtures.account(id = 1L, name = "HDFC", balancePaise = 10_000L))
        val txDec = listOf(TestFixtures.tx(id = 1L, accountId = 1L, amountPaise = 500L, dateEpochDay = today.toEpochDay()))
        val fds = emptyList<FixedDepositEntity>()
        val loans = emptyList<LoanEntity>()
        val owed = emptyList<OwedEntity>()
        val allocs = emptyList<SettlementAllocationEntity>()

        val vm = DashboardViewModel(
            dataSource = object : DashboardDataSource {
                override val accounts: Flow<List<AccountEntity>> = flow {
                    if (failNext) throw RuntimeException("RAW_SQL_LEAK_₹12345")
                    emit(accounts)
                }
                override val categories: Flow<List<CategoryEntity>> = MutableStateFlow(emptyList())
                override val transactions: Flow<List<TransactionEntity>> = MutableStateFlow(txDec)
                override val budgets: Flow<List<BudgetEntity>> = MutableStateFlow(emptyList())
                override val fixedDeposits: Flow<List<FixedDepositEntity>> = MutableStateFlow(fds)
                override val loans: Flow<List<LoanEntity>> = MutableStateFlow(loans)
                override val owed: Flow<List<OwedEntity>> = MutableStateFlow(owed)
                override val settlementAllocations: Flow<List<SettlementAllocationEntity>> = MutableStateFlow(allocs)
                override val pendingDraftCount: Flow<Int> = MutableStateFlow(0)
            },
            initialMonth = YearMonth.of(2026, 12),
            todayProvider = { today },
            computationDispatcher = dispatcher,
        )
        dispatcher.scheduler.advanceUntilIdle()

        val errState = vm.uiState.value as DashboardUiState.Error
        assertFalse(errState.message.contains("RAW_SQL_LEAK"))
        assertFalse(errState.message.contains("12345"))

        failNext = false
        assertTrue(vm.retry())
        assertFalse(vm.retry())
        dispatcher.scheduler.advanceUntilIdle()

        val ready = vm.uiState.value as DashboardUiState.Ready
        assertTrue(
            ready.matchesSnapshots(
                targetMonth = YearMonth.of(2026, 12),
                accountsSnapshot = accounts,
                transactionsSnapshot = txDec,
                fixedDepositsSnapshot = fds,
                loansSnapshot = loans,
                owedSnapshot = owed,
                allocationsSnapshot = allocs,
            ),
        )
        assertFalse(
            ready.matchesSnapshots(
                targetMonth = YearMonth.of(2026, 11),
                accountsSnapshot = accounts,
                transactionsSnapshot = txDec,
                fixedDepositsSnapshot = fds,
                loansSnapshot = loans,
                owedSnapshot = owed,
                allocationsSnapshot = allocs,
            ),
        )
        assertFalse(
            ready.matchesSnapshots(
                targetMonth = YearMonth.of(2026, 12),
                accountsSnapshot = accounts,
                transactionsSnapshot = txDec + TestFixtures.tx(id = 2L, accountId = 1L, amountPaise = 200L, dateEpochDay = today.toEpochDay()),
                fixedDepositsSnapshot = fds,
                loansSnapshot = loans,
                owedSnapshot = owed,
                allocationsSnapshot = allocs,
            ),
        )
    }

    @Test
    fun a5_resilientReadStream_propagatesCancellationException() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val streamScope = kotlinx.coroutines.CoroutineScope(dispatcher + kotlinx.coroutines.SupervisorJob())
        var sourceInvoked = false
        val stream = ResilientReadStream<List<TransactionEntity>?>(
            label = "transactions",
            initialValue = null,
            scope = streamScope,
        ) {
            sourceInvoked = true
            flow { throw CancellationException("cancelled") }
        }
        val collectJob = launch(dispatcher) { stream.state.collect {} }
        testScheduler.advanceUntilIdle()
        assertTrue(sourceInvoked)
        assertNull(stream.errorMessage.value)
        assertEquals(ReadHealthState.LOADING, stream.currentHealth())
        collectJob.cancel()
        streamScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun f04_historicalOverflowPropagatesThroughDashboardOverride_andIntermediateCancellationIsExact() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true
        val today = LocalDate.of(2026, 12, 18)
        val pastMonth = YearMonth.from(today).minusMonths(1)
        val postCutoffDay = pastMonth.atEndOfMonth().plusDays(1).toEpochDay()

        // 1. Final unrepresentable historical balance: MAX bank + post-cutoff 1-paise expense = MAX + 1
        val maxBank = listOf(TestFixtures.account(id = 1L, name = "MaxBank", balancePaise = Long.MAX_VALUE))
        val exp1 = listOf(TestFixtures.tx(id = 1L, accountId = 1L, type = TransactionType.EXPENSE, amountPaise = 1L, dateEpochDay = postCutoffDay))
        val computedOverflow = NetWorthCalculator.reconstructHistoricalAccountsChecked(
            maxBank, exp1, pastMonth.atEndOfMonth().toEpochDay()
        )
        assertTrue(computedOverflow.needsReview)
        val withOverride = NetWorthCalculator.calculate(
            accounts = maxBank,
            transactions = exp1,
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = emptyList(),
            selectedMonth = pastMonth,
            todayDate = today,
            historicalAccountsOverride = computedOverflow.accounts,
            snapshotAccountsOverride = computedOverflow.accounts,
            historicalAccountsNeedsReview = computedOverflow.needsReview,
            snapshotAccountsNeedsReview = computedOverflow.needsReview,
        )
        assertTrue(withOverride.needsReview)
        assertTrue(withOverride.cashTotalNeedsReview)
        assertTrue(withOverride.previousNetWorthNeedsReview)

        // DashboardViewModel must also propagate needsReview instead of emitting trusted zero
        val vm = DashboardViewModel(
            dataSource = FakeDashboardDataSource(
                accountsFlow = MutableStateFlow(maxBank),
                categoriesFlow = MutableStateFlow(emptyList()),
                transactionsFlow = MutableStateFlow(exp1),
                budgetsFlow = MutableStateFlow(emptyList()),
            ),
            initialMonth = pastMonth,
            todayProvider = { today },
            computationDispatcher = dispatcher,
        )
        dispatcher.scheduler.advanceUntilIdle()
        val readyOverflow = vm.uiState.value as DashboardUiState.Ready
        assertTrue(readyOverflow.savingsNeedsReview)
        assertTrue(readyOverflow.netWorthBreakdown.needsReview)
        assertTrue(readyOverflow.netWorthBreakdown.cashTotalNeedsReview)
        assertTrue(readyOverflow.netWorthBreakdown.previousNetWorthNeedsReview)

        // 2. Intermediate overflow that cancels back to representable Long.MAX_VALUE (bank, card, transfer)
        val cancelingTxs = listOf(
            TestFixtures.tx(id = 10L, accountId = 1L, type = TransactionType.EXPENSE, amountPaise = 5L, dateEpochDay = postCutoffDay),
            TestFixtures.tx(id = 11L, accountId = 1L, type = TransactionType.INCOME, amountPaise = 5L, dateEpochDay = postCutoffDay),
        )
        val exactCanceled = NetWorthCalculator.reconstructHistoricalAccountsChecked(
            maxBank, cancelingTxs, pastMonth.atEndOfMonth().toEpochDay()
        )
        assertFalse(exactCanceled.needsReview)
        assertEquals(Long.MAX_VALUE, exactCanceled.accounts.single().balancePaise)

        // 3. Multiple accounts: bank + credit card sign conventions + historical transfer
        val multiAccounts = listOf(
            TestFixtures.account(id = 1L, name = "Bank", balancePaise = 9_000L),
            TestFixtures.account(id = 2L, name = "Card", balancePaise = 1_000L, isCreditCard = true),
        )
        val transfer = TestFixtures.tx(
            id = 20L, accountId = 1L, destinationAccountId = 2L,
            type = TransactionType.TRANSFER, amountPaise = 2_000L, dateEpochDay = postCutoffDay,
        )
        val multiReconstructed = NetWorthCalculator.reconstructHistoricalAccountsChecked(
            multiAccounts, listOf(transfer), pastMonth.atEndOfMonth().toEpochDay()
        )
        assertFalse(multiReconstructed.needsReview)
        assertEquals(11_000L, multiReconstructed.accounts.first { it.id == 1L }.balancePaise)
        assertEquals(3_000L, multiReconstructed.accounts.first { it.id == 2L }.balancePaise)

        // 4. Long.MIN_VALUE card negation boundary: card = -10, post-cutoff expense = Long.MAX_VALUE + 1 -> exact BigInteger check
        val minBoundaryCard = listOf(TestFixtures.account(id = 2L, name = "Card", balancePaise = -10L, isCreditCard = true))
        val minBoundaryIncome = listOf(
            TestFixtures.tx(id = 30L, accountId = 2L, type = TransactionType.INCOME, amountPaise = Long.MAX_VALUE, dateEpochDay = postCutoffDay),
            TestFixtures.tx(id = 31L, accountId = 2L, type = TransactionType.INCOME, amountPaise = 1L, dateEpochDay = postCutoffDay),
        )
        val cardReconstructed = NetWorthCalculator.reconstructHistoricalAccountsChecked(
            minBoundaryCard, minBoundaryIncome, pastMonth.atEndOfMonth().toEpochDay()
        )
        // Reversing post-cutoff card INCOME adds (MAX + 1) to -10 = 9223372036854775798 (exact Long!)
        val expectedCardBig = BigInteger.valueOf(-10L).add(BigInteger.valueOf(Long.MAX_VALUE)).add(BigInteger.ONE)
        assertFalse(cardReconstructed.needsReview)
        assertEquals(expectedCardBig.toLong(), cardReconstructed.accounts.single().balancePaise)

        // 5. Ordinary valid financial history with non-cash settlement allocation skipped in cash reconstruction
        val bankAndTx = listOf(TestFixtures.tx(id = 40L, accountId = 1L, type = TransactionType.INCOME, amountPaise = 500L, dateEpochDay = postCutoffDay, isExcludedFromCalculations = true, keepInAccountBalance = true))
        val nonCashAlloc = listOf(
            SettlementAllocationEntity(id = 1L, settlementTransactionId = 40L, owedId = 1L, appliedPaise = 500L, personName = "A", direction = OwedDirection.OWED_TO_ME, dateEpochDay = postCutoffDay, affectedAccountBalance = false)
        )
        val nonCashReconstructed = NetWorthCalculator.reconstructHistoricalAccountsChecked(
            listOf(TestFixtures.account(id = 1L, name = "Bank", balancePaise = 9_000L)),
            bankAndTx, pastMonth.atEndOfMonth().toEpochDay(), settlementAllocations = nonCashAlloc,
        )
        assertFalse(nonCashReconstructed.needsReview)
        assertEquals(9_000L, nonCashReconstructed.accounts.single().balancePaise)
    }

    @Test
    fun f09_resilientReadStream_keepsErrorDuringPendingRetry_andCatchesSynchronousFactoryThrow() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val errors = mutableListOf<String>()
        val scope = kotlinx.coroutines.CoroutineScope(
            dispatcher + kotlinx.coroutines.SupervisorJob() +
                kotlinx.coroutines.CoroutineExceptionHandler { _, e -> errors += e.javaClass.simpleName }
        )

        // 1. Delayed retry must NOT clear error / report READY before fresh data arrives
        var starts = 0
        val delayed = ResilientReadStream("items", 0, scope, kotlinx.coroutines.flow.SharingStarted.Eagerly) {
            flow {
                starts += 1
                if (starts == 1) {
                    emit(42)
                    error("SECRET_FAIL")
                } else {
                    kotlinx.coroutines.delay(1_000L)
                    emit(84)
                }
            }
        }
        testScheduler.runCurrent()
        assertEquals(ReadHealthState.ERROR, delayed.currentHealth())
        assertEquals(42, delayed.state.value)
        assertTrue(delayed.retry())
        assertFalse(delayed.retry())
        testScheduler.runCurrent()
        assertEquals(ReadHealthState.ERROR, delayed.currentHealth())
        assertNotNull(delayed.errorMessage.value)
        assertTrue(delayed.isRetrying.value)
        assertEquals(42, delayed.state.value)
        testScheduler.advanceTimeBy(1_001L)
        testScheduler.runCurrent()
        assertEquals(ReadHealthState.READY, delayed.currentHealth())
        assertNull(delayed.errorMessage.value)
        assertFalse(delayed.isRetrying.value)
        assertEquals(84, delayed.state.value)

        // 2. Synchronous throw from sourceFactory must enter ERROR state and remain retryable
        var shouldThrow = true
        val syncFail = ResilientReadStream("sync", 0, scope, kotlinx.coroutines.flow.SharingStarted.Eagerly) {
            if (shouldThrow) throw IllegalStateException("SECRET_FACTORY_THROW")
            kotlinx.coroutines.flow.flowOf(99)
        }
        testScheduler.runCurrent()
        assertTrue("Factory throw must not escape to exception handler: $errors", errors.isEmpty())
        assertEquals(ReadHealthState.ERROR, syncFail.currentHealth())
        assertNotNull(syncFail.errorMessage.value)
        assertFalse(syncFail.errorMessage.value!!.contains("SECRET"))
        shouldThrow = false
        assertTrue(syncFail.retry())
        testScheduler.runCurrent()
        assertEquals(ReadHealthState.READY, syncFail.currentHealth())
        assertEquals(99, syncFail.state.value)
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun f14_dashboardAtomicSnapshot_preventsMixedBankAndHistoryRevisions_andRejectsMismatchedSnapshots() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true
        val today = LocalDate.of(2026, 12, 18)
        val pastMonth = YearMonth.from(today).minusMonths(1)
        val postCutoffDay = pastMonth.atEndOfMonth().plusDays(1).toEpochDay()

        val baseTx = listOf(TestFixtures.tx(id = 1L, accountId = 1L, amountPaise = 1L, dateEpochDay = postCutoffDay))
        val debitTx = TestFixtures.tx(id = 2L, accountId = 1L, type = TransactionType.EXPENSE, amountPaise = 500L, dateEpochDay = postCutoffDay)

        val staggeredAccounts = MutableStateFlow(listOf(TestFixtures.account(id = 1L, balancePaise = 9_999L)))
        val staggeredTxs = MutableStateFlow(baseTx)
        val atomicFlow = MutableStateFlow(
            DashboardAtomicSnapshot(
                revision = 1L,
                accounts = listOf(TestFixtures.account(id = 1L, balancePaise = 9_999L)),
                categories = emptyList(),
                transactions = baseTx,
                budgets = emptyList(),
                fixedDeposits = emptyList(),
                loans = emptyList(),
                owed = emptyList(),
                settlementAllocations = emptyList(),
                pendingDraftCount = 0,
                isAtomic = true,
            ),
        )
        val vm = DashboardViewModel(
            dataSource = object : DashboardDataSource {
                override val accounts: Flow<List<AccountEntity>> = staggeredAccounts
                override val categories: Flow<List<CategoryEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
                override val transactions: Flow<List<TransactionEntity>> = staggeredTxs
                override val budgets: Flow<List<BudgetEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
                override val fixedDeposits: Flow<List<FixedDepositEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
                override val loans: Flow<List<LoanEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
                override val owed: Flow<List<OwedEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
                override val pendingDraftCount: Flow<Int> = kotlinx.coroutines.flow.flowOf(0)
                override val atomicSnapshots: Flow<DashboardAtomicSnapshot> = atomicFlow
            },
            initialMonth = pastMonth,
            todayProvider = { today },
            computationDispatcher = dispatcher,
        )
        testScheduler.runCurrent()
        val rev1 = vm.uiState.value as DashboardUiState.Ready
        assertTrue(rev1.isAtomicSnapshot)
        assertEquals(1L, rev1.snapshotRevision)
        assertEquals(10_000L, rev1.netWorthBreakdown.netWorthPaise)

        // Staggered bank-only mutation on separate table flows MUST NOT perturb atomic Dashboard state!
        staggeredAccounts.value = listOf(TestFixtures.account(id = 1L, balancePaise = 9_499L))
        testScheduler.runCurrent()
        val stillRev1 = vm.uiState.value as DashboardUiState.Ready
        assertEquals(1L, stillRev1.snapshotRevision)
        assertEquals(10_000L, stillRev1.netWorthBreakdown.netWorthPaise)

        // Publishing the committed atomic revision (bank + debit together) transitions cleanly to 10,000.
        staggeredTxs.value = baseTx + debitTx
        atomicFlow.value = atomicFlow.value.copy(
            revision = 2L,
            accounts = listOf(TestFixtures.account(id = 1L, balancePaise = 9_499L)),
            transactions = baseTx + debitTx,
        )
        testScheduler.runCurrent()
        val rev2 = vm.uiState.value as DashboardUiState.Ready
        assertTrue(rev2.isAtomicSnapshot)
        assertEquals(2L, rev2.snapshotRevision)
        assertEquals(10_000L, rev2.netWorthBreakdown.netWorthPaise)
        assertFalse(
            rev2.matchesSnapshots(
                targetMonth = pastMonth,
                accountsSnapshot = rev2.accounts,
                transactionsSnapshot = rev2.allTransactions,
                fixedDepositsSnapshot = emptyList(),
                loansSnapshot = emptyList(),
                owedSnapshot = emptyList(),
                allocationsSnapshot = emptyList(),
                expectedRevision = 1L,
            ),
        )
        // Same-size replacement with changed balance on unchanged ID fails matchesSnapshots
        assertFalse(
            rev2.matchesSnapshots(
                targetMonth = pastMonth,
                accountsSnapshot = listOf(TestFixtures.account(id = 1L, balancePaise = 9_000L)),
                transactionsSnapshot = rev2.allTransactions,
                fixedDepositsSnapshot = emptyList(),
                loansSnapshot = emptyList(),
                owedSnapshot = emptyList(),
                allocationsSnapshot = emptyList(),
                expectedRevision = 2L,
            ),
        )
    }
}
