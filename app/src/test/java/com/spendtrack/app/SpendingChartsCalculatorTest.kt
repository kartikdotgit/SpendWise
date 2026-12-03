package com.spendtrack.app

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Locale

class SpendingChartsCalculatorTest {

    private val refToday = LocalDate.of(2026, 11, 18)

    private val foodCat = CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false)
    private val transportCat = CategoryEntity(id = 2L, name = "Transport", isIncomeCategory = false)
    private val shoppingCat = CategoryEntity(id = 3L, name = "Shopping", isIncomeCategory = false)
    private val salaryCat = CategoryEntity(id = 10L, name = "Salary", isIncomeCategory = true, recordAsIncome = true)
    private val freelanceCat = CategoryEntity(id = 11L, name = "Freelance", isIncomeCategory = true, recordAsIncome = true)
    private val refundCat = CategoryEntity(id = 12L, name = "Refunds", isIncomeCategory = true, recordAsIncome = false)

    private val categories = listOf(foodCat, transportCat, shoppingCat, salaryCat, freelanceCat, refundCat)

    private fun tx(
        id: Long,
        date: LocalDate,
        amountPaise: Long,
        categoryId: Long,
        type: TransactionType = TransactionType.EXPENSE,
        mySharePaise: Long? = null,
        isExcluded: Boolean = false,
        recordAsIncome: Boolean = true,
    ): TransactionEntity {
        return TransactionEntity(
            id = id,
            dateEpochDay = date.toEpochDay(),
            description = "Tx $id",
            amountPaise = amountPaise,
            categoryId = categoryId,
            accountId = 1L,
            type = type,
            isShared = mySharePaise != null,
            mySharePaise = mySharePaise,
            isExcludedFromCalculations = isExcluded,
            recordAsIncome = recordAsIncome,
        )
    }

    @Test
    fun testExpensesAndCategorySplitsAcrossWeekBuckets() {
        val transactions = listOf(
            // W1 (Nov 1-7): Food 300, Transport 100
            tx(1L, LocalDate.of(2026, 11, 2), 300_00L, foodCat.id),
            tx(2L, LocalDate.of(2026, 11, 5), 100_00L, transportCat.id),
            // W2 (Nov 8-14): Shopping 500, Food 100
            tx(3L, LocalDate.of(2026, 11, 10), 500_00L, shoppingCat.id),
            tx(4L, LocalDate.of(2026, 11, 12), 100_00L, foodCat.id),
            // W3 (Nov 15-21): Food 200
            tx(5L, LocalDate.of(2026, 11, 18), 200_00L, foodCat.id),
        )

        val analytics = SpendingChartsCalculator.computeAnalytics(
            transactions = transactions,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = refToday,
            locale = Locale.US,
        )

        // November has 30 days -> 5 weeks
        assertEquals(5, analytics.buckets.size)
        assertEquals(1200_00L, analytics.totalExpensePaise)
        assertEquals(600_00L, analytics.peakExpensePaise) // W2
        assertEquals(240_00L, analytics.averageExpensePaise) // 1200 / 5

        // Verify stacked segments inside W1 and W2 sum exactly to bucket expense
        val w1 = analytics.buckets[0]
        assertEquals(400_00L, w1.expensePaise)
        assertEquals(400_00L, w1.expenseSegments.sumOf { it.amountPaise })

        val w2 = analytics.buckets[1]
        assertEquals(600_00L, w2.expensePaise)
        assertEquals(600_00L, w2.expenseSegments.sumOf { it.amountPaise })

        // Verify W3 is current anchor
        assertTrue(analytics.buckets[2].isAnchor)
        assertFalse(analytics.buckets[0].isAnchor)

        // Full month category splits sorted descending: Food (600 = 50%), Shopping (500 = 41.7%), Transport (100 = 8.3%)
        assertEquals(3, analytics.expenseCategorySplits.size)
        assertEquals("Food", analytics.expenseCategorySplits[0].name)
        assertEquals(600_00L, analytics.expenseCategorySplits[0].amountPaise)
        assertEquals(3, analytics.expenseCategorySplits[0].transactionCount)
    }

    @Test
    fun testCategorySplitsCountAndColorConsistencyWhenScopedToBucket() {
        val transactions = listOf(
            // Period totals: Food = 600 (#0), Shopping = 500 (#1), Transport = 100 (#2)
            tx(1L, LocalDate.of(2026, 11, 2), 400_00L, foodCat.id),
            tx(2L, LocalDate.of(2026, 11, 10), 500_00L, shoppingCat.id),
            tx(3L, LocalDate.of(2026, 11, 11), 200_00L, foodCat.id),
            tx(4L, LocalDate.of(2026, 11, 12), 100_00L, transportCat.id),
        )

        val analytics = SpendingChartsCalculator.computeAnalytics(
            transactions = transactions,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = refToday,
            locale = Locale.US,
        )

        assertEquals(2, analytics.expenseCategorySplits.first { it.categoryId == foodCat.id }.transactionCount)
        val periodFoodColor = analytics.expenseCategorySplits.first { it.categoryId == foodCat.id }.colorIndex
        val periodShoppingColor = analytics.expenseCategorySplits.first { it.categoryId == shoppingCat.id }.colorIndex
        assertEquals(0, periodFoodColor)
        assertEquals(1, periodShoppingColor)

        // Scope to W2 (Nov 8-14) where Shopping (500) ranks above Food (200)
        val w2 = analytics.buckets[1]
        val w2Splits = SpendingChartsCalculator.computeCategorySplitsForRange(
            transactions = transactions,
            categories = categories,
            startEpochDay = w2.startEpochDay,
            endEpochDay = w2.endEpochDay,
            isIncome = false,
            colorAssignment = analytics.expenseColorAssignment,
        )

        assertEquals(3, w2Splits.size)
        assertEquals(shoppingCat.id, w2Splits[0].categoryId) // #1 in W2
        assertEquals(foodCat.id, w2Splits[1].categoryId)     // #2 in W2
        // Colors MUST stay identical to the period-level color assignment!
        assertEquals(periodShoppingColor, w2Splits[0].colorIndex)
        assertEquals(periodFoodColor, w2Splits[1].colorIndex)
    }

    @Test
    fun testCashflowAccountingExcludesTransfersExcludedAndNonIncomeRefunds() {
        val transactions = listOf(
            // Income: Salary 50,000 + Freelance 10,000
            tx(1L, LocalDate.of(2026, 11, 1), 50_000_00L, salaryCat.id, TransactionType.INCOME, recordAsIncome = true),
            tx(2L, LocalDate.of(2026, 11, 9), 10_000_00L, freelanceCat.id, TransactionType.INCOME, recordAsIncome = true),
            // Return/refund with recordAsIncome = false must NOT count in Cashflow Inflow
            tx(3L, LocalDate.of(2026, 11, 10), 5_000_00L, refundCat.id, TransactionType.INCOME, recordAsIncome = false),
            // Excluded income must NOT count
            tx(4L, LocalDate.of(2026, 11, 11), 20_000_00L, salaryCat.id, TransactionType.INCOME, isExcluded = true, recordAsIncome = true),
            // Transfer must NOT count in either inflow or outflow
            tx(5L, LocalDate.of(2026, 11, 12), 15_000_00L, 0L, TransactionType.TRANSFER),
            // Shared expense: total 3,000, my share 1,200
            tx(6L, LocalDate.of(2026, 11, 12), 3_000_00L, foodCat.id, TransactionType.EXPENSE, mySharePaise = 1_200_00L),
            // Normal expense 8,800
            tx(7L, LocalDate.of(2026, 11, 15), 8_800_00L, shoppingCat.id, TransactionType.EXPENSE),
            // Excluded expense 4,000 must NOT count
            tx(8L, LocalDate.of(2026, 11, 16), 4_000_00L, transportCat.id, TransactionType.EXPENSE, isExcluded = true),
        )

        val analytics = SpendingChartsCalculator.computeAnalytics(
            transactions = transactions,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = refToday,
            locale = Locale.US,
        )

        assertEquals(60_000_00L, analytics.totalIncomePaise)
        assertEquals(10_000_00L, analytics.totalExpensePaise)
        assertEquals(50_000_00L, analytics.netCashflowPaise)
        assertEquals(83, analytics.savingsRatePercent)

        // Income category split must contain Salary (50K) and Freelance (10K), NOT Refunds or excluded Salary
        assertEquals(2, analytics.incomeCategorySplits.size)
        assertEquals("Salary", analytics.incomeCategorySplits[0].name)
        assertEquals(50_000_00L, analytics.incomeCategorySplits[0].amountPaise)
        assertEquals("Freelance", analytics.incomeCategorySplits[1].name)
        assertEquals(10_000_00L, analytics.incomeCategorySplits[1].amountPaise)

        // Expense category split must contain Shopping (8.8K) and Food (1.2K), NOT excluded Transport
        assertEquals(2, analytics.expenseCategorySplits.size)
        assertEquals("Shopping", analytics.expenseCategorySplits[0].name)
        assertEquals(8_800_00L, analytics.expenseCategorySplits[0].amountPaise)
        assertEquals("Food", analytics.expenseCategorySplits[1].name)
        assertEquals(1_200_00L, analytics.expenseCategorySplits[1].amountPaise)
    }

    @Test
    fun testCashflowNegativeNetAndYearIndianFinancialYearBoundaries() {
        val transactions = listOf(
            // FY 25-26 ends on 31 Mar 2026
            tx(1L, LocalDate.of(2026, 3, 31), 2_000_00L, foodCat.id, TransactionType.EXPENSE),
            // FY 26-27 starts on 1 Apr 2026
            tx(2L, LocalDate.of(2026, 4, 1), 5_000_00L, shoppingCat.id, TransactionType.EXPENSE),
            tx(3L, LocalDate.of(2026, 5, 1), 3_000_00L, salaryCat.id, TransactionType.INCOME),
        )

        val analytics = SpendingChartsCalculator.computeAnalytics(
            transactions = transactions,
            categories = categories,
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = refToday,
            locale = Locale.US,
        )

        assertEquals(5, analytics.buckets.size)
        val fy2526 = analytics.buckets[3]
        val fy2627 = analytics.buckets[4]
        assertEquals("FY 25-26", fy2526.label)
        assertEquals(2_000_00L, fy2526.expensePaise)
        assertEquals(0L, fy2526.incomePaise)
        assertEquals(-2_000_00L, fy2526.netCashflowPaise)

        assertEquals("FY 26-27", fy2627.label)
        assertTrue(fy2627.isAnchor)
        assertEquals(5_000_00L, fy2627.expensePaise)
        assertEquals(3_000_00L, fy2627.incomePaise)
        assertEquals(-2_000_00L, fy2627.netCashflowPaise)

        assertEquals(-4_000_00L, analytics.netCashflowPaise)
        assertEquals(-133, analytics.savingsRatePercent)
    }

    @Test
    fun testMonthModeOffsetAndLeapFebruaryWeekCount() {
        val feb2024Today = LocalDate.of(2024, 2, 15)
        val febAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = emptyList(),
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = feb2024Today,
            locale = Locale.US,
        )
        // 2024 is leap year -> 29 days -> 5 weeks
        assertEquals(5, febAnalytics.buckets.size)
        assertEquals(1L, febAnalytics.maxExpenseValue)
        assertEquals(1L, febAnalytics.maxCashflowValue)
        assertNull(febAnalytics.savingsRatePercent)

        // Month mode with offset = -1 checks previous financial year (FY 2025-26: Apr 2025 – Mar 2026)
        val txs = listOf(
            tx(1L, LocalDate.of(2025, 1, 15), 1_000_00L, foodCat.id), // belongs to FY 2024-25
            tx(2L, LocalDate.of(2025, 4, 10), 2_000_00L, foodCat.id), // Apr 2025 -> FY 2025-26 bucket 0
            tx(3L, LocalDate.of(2026, 1, 15), 9_000_00L, foodCat.id), // Jan 2026 -> FY 2025-26 bucket 9
        )
        val prevFy = SpendingChartsCalculator.computeAnalytics(
            transactions = txs,
            categories = categories,
            period = SpendingChartPeriod.MONTH,
            offset = -1,
            today = refToday,
            locale = Locale.US,
        )
        assertEquals("FY 2025-26", prevFy.headerTitle)
        assertEquals(12, prevFy.buckets.size)
        assertEquals("Apr", prevFy.buckets.first().label)
        assertEquals("Mar", prevFy.buckets.last().label)
        assertEquals(11_000_00L, prevFy.totalExpensePaise)
        assertEquals(2_000_00L, prevFy.buckets[0].expensePaise)
        assertEquals(9_000_00L, prevFy.buckets[9].expensePaise)

        // Current FY 2026-27 (refToday = 2026-11-18) anchors November (bucket index 7)
        val currentFy = SpendingChartsCalculator.computeAnalytics(
            transactions = txs,
            categories = categories,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = refToday,
            locale = Locale.US,
        )
        assertEquals("FY 2026-27", currentFy.headerTitle)
        assertEquals("Apr", currentFy.buckets[0].label)
        assertEquals("Mar", currentFy.buckets[11].label)
        assertTrue(currentFy.buckets[7].isAnchor) // Nov
    }

    @Test
    fun testFormattingHelpersAndUnknownCategoryFallback() {
        assertEquals("100%", SpendingChartsCalculator.formatPercent(100f))
        assertEquals("45%", SpendingChartsCalculator.formatPercent(45.0f))
        assertEquals("12.4%", SpendingChartsCalculator.formatPercent(12.42f))
        assertEquals("<0.1%", SpendingChartsCalculator.formatPercent(0.04f))

        assertEquals("₹0", SpendingChartsCalculator.formatCompactAxisMoney(0L))
        assertEquals("₹500", SpendingChartsCalculator.formatCompactAxisMoney(500_00L))
        assertEquals("₹2.5K", SpendingChartsCalculator.formatCompactAxisMoney(2_500_00L))
        assertEquals("₹15K", SpendingChartsCalculator.formatCompactAxisMoney(15_000_00L))
        assertEquals("₹1.5L", SpendingChartsCalculator.formatCompactAxisMoney(150_000_00L))
        assertEquals("₹1.2Cr", SpendingChartsCalculator.formatCompactAxisMoney(12_000_000_00L))

        val orphanTxs = listOf(
            tx(1L, LocalDate.of(2026, 11, 5), 450_00L, 999L, TransactionType.EXPENSE),
            tx(2L, LocalDate.of(2026, 11, 5), 1_500_00L, 888L, TransactionType.INCOME),
        )
        val analytics = SpendingChartsCalculator.computeAnalytics(
            transactions = orphanTxs,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = refToday,
            locale = Locale.US,
        )
        assertEquals("Other", analytics.expenseCategorySplits.single().name)
        assertEquals("Other income", analytics.incomeCategorySplits.single().name)
    }

    @Test
    fun testSpendingScreenUsesExpressiveAnalyticsCardWithEmilMotion() {
        val appCandidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/SpendingScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/SpendingScreen.kt"),
        )
        val cardCandidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/charts/SpendingAnalyticsCard.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/charts/SpendingAnalyticsCard.kt"),
        )
        val appSource = appCandidates.first { it.exists() }.readText()
        val cardSource = cardCandidates.first { it.exists() }.readText()

        assertTrue(
            "Spending screen must display SpendingAnalyticsCard",
            appSource.contains("SpendingAnalyticsCard("),
        )
        assertTrue(
            "Charts must use Material 3 Expressive FilledTonalToggleButton & connected shapes",
            cardSource.contains("FilledTonalToggleButton") &&
                cardSource.contains("ButtonGroupDefaults.connectedLeadingButtonShapes()") &&
                cardSource.contains("ButtonGroupDefaults.connectedTrailingButtonShapes()"),
        )
        assertTrue(
            "Charts must use MaterialTheme.shapes.extraExtraLarge and motionScheme",
            cardSource.contains("MaterialTheme.shapes.extraExtraLarge") &&
                cardSource.contains("MaterialTheme.motionScheme"),
        )
        assertTrue(
            "Charts must apply Emil motion tokens and tactile pressScale",
            cardSource.contains("SpendTrackMotion.EaseOut") &&
                cardSource.contains("pressScale(") &&
                cardSource.contains("ChartAnimationState.shouldAnimate"),
        )
        assertFalse(
            "Charts must never animate from scale(0)",
            cardSource.contains("initialScale = 0f") || cardSource.contains("targetScale = 0f"),
        )
        assertFalse(
            "Cashflow chart section must be replaced with Category Breakdown donut",
            cardSource.contains("CashflowChartSection"),
        )
        assertTrue(
            "Categories tab must render interactive donut chart and Expense/Income bottom toggle",
            cardSource.contains("CategoryBreakdownDonutSection(") &&
                cardSource.contains("\"Category Breakdown\"") &&
                cardSource.contains("CategorySplitSide.entries") &&
                cardSource.contains("detectTapGestures") &&
                cardSource.contains("computeCategoryDonutData(") &&
                cardSource.contains("categoryPeriodName") &&
                cardSource.contains("categoryOffset"),
        )
    }

    @Test
    fun testDecoupledCategoryDonutFilteringForSingleWeekMonthAndFinancialYear() {
        val today = LocalDate.of(2026, 11, 26) // Thursday -> week is Mon 23 Nov - Sun 29 Nov 2026
        val txs = listOf(
            // Current week (23-29 Nov 2026)
            tx(1L, LocalDate.of(2026, 11, 24), 500_00L, foodCat.id, TransactionType.EXPENSE),
            tx(2L, LocalDate.of(2026, 11, 26), 10_000_00L, salaryCat.id, TransactionType.INCOME),
            // Previous week in same month (16-22 Nov 2026)
            tx(3L, LocalDate.of(2026, 11, 18), 800_00L, shoppingCat.id, TransactionType.EXPENSE),
            tx(4L, LocalDate.of(2026, 11, 19), 5_000_00L, freelanceCat.id, TransactionType.INCOME),
            // Previous month (Oct 2026, within FY 2026-27)
            tx(5L, LocalDate.of(2026, 10, 12), 1_200_00L, transportCat.id, TransactionType.EXPENSE),
            // Previous FY (FY 2025-26)
            tx(6L, LocalDate.of(2026, 2, 10), 2_000_00L, foodCat.id, TransactionType.EXPENSE),
        )

        // 1. WEEK: only 23 Nov - 29 Nov 2026, steps by 1 week
        val week0 = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txs, categories = categories, period = SpendingChartPeriod.WEEK, offset = 0, today = today, locale = Locale.US
        )
        assertEquals("23 Nov – 29 Nov 2026", week0.headerTitle)
        assertEquals(500_00L, week0.expenseTotalPaise)
        assertEquals(10_000_00L, week0.incomeTotalPaise)
        assertEquals(1, week0.expenseSplits.size)

        val weekPrev = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txs, categories = categories, period = SpendingChartPeriod.WEEK, offset = -1, today = today, locale = Locale.US
        )
        assertEquals("16 Nov – 22 Nov 2026", weekPrev.headerTitle)
        assertEquals(800_00L, weekPrev.expenseTotalPaise)
        assertEquals(5_000_00L, weekPrev.incomeTotalPaise)

        // Cross-year week formatting
        val newYearWeek = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = emptyList(), categories = categories, period = SpendingChartPeriod.WEEK, offset = 0,
            today = LocalDate.of(2026, 12, 30), locale = Locale.US
        )
        assertEquals("28 Dec 2026 – 3 Jan 2027", newYearWeek.headerTitle)

        // 2. MONTH: single month (Nov 2026 -> 500 + 800 = 1,300), steps by 1 month
        val month0 = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txs, categories = categories, period = SpendingChartPeriod.MONTH, offset = 0, today = today, locale = Locale.US
        )
        assertEquals("November 2026", month0.headerTitle)
        assertEquals(1_300_00L, month0.expenseTotalPaise)
        assertEquals(15_000_00L, month0.incomeTotalPaise)

        val monthPrev = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txs, categories = categories, period = SpendingChartPeriod.MONTH, offset = -1, today = today, locale = Locale.US
        )
        assertEquals("October 2026", monthPrev.headerTitle)
        assertEquals(1_200_00L, monthPrev.expenseTotalPaise)
        assertEquals(0L, monthPrev.incomeTotalPaise)

        // 3. YEAR: single financial year (FY 2026-27 -> 500 + 800 + 1,200 = 2,500), steps by 1 FY
        val year0 = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txs, categories = categories, period = SpendingChartPeriod.YEAR, offset = 0, today = today, locale = Locale.US
        )
        assertEquals("FY 2026-27", year0.headerTitle)
        assertEquals(2_500_00L, year0.expenseTotalPaise)
        assertEquals(15_000_00L, year0.incomeTotalPaise)

        val yearPrev = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txs, categories = categories, period = SpendingChartPeriod.YEAR, offset = -1, today = today, locale = Locale.US
        )
        assertEquals("FY 2025-26", yearPrev.headerTitle)
        assertEquals(2_000_00L, yearPrev.expenseTotalPaise)
    }

    @Test
    fun testLineAreaAnalyticsW1ToW5Sparse1DecAndNonLeapFeb() {
        // 1. Sparse 1 Dec 2026: W1 = ₹140.00, W2..W5 = ₹0
        val dec1 = LocalDate.of(2026, 12, 1)
        val decAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = listOf(
                tx(1L, dec1, 140_00L, foodCat.id, TransactionType.EXPENSE),
                tx(2L, dec1, 5_000_00L, salaryCat.id, TransactionType.INCOME),
                tx(3L, dec1, 2_000_00L, 0L, TransactionType.TRANSFER),
                tx(4L, dec1, 800_00L, foodCat.id, TransactionType.EXPENSE, isExcluded = true),
            ),
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = dec1,
            locale = Locale.US,
        )

        assertEquals("December 2026", decAnalytics.headerTitle)
        assertEquals(listOf("W1", "W2", "W3", "W4", "W5"), decAnalytics.buckets.map { it.label })
        assertEquals(140_00L, decAnalytics.totalExpensePaise)
        assertEquals(140_00L, decAnalytics.peakExpensePaise)
        assertEquals(28_00L, decAnalytics.averageExpensePaise) // 14000 / 5
        assertTrue(decAnalytics.buckets[0].isAnchor)
        assertEquals(listOf(140_00L, 0L, 0L, 0L, 0L), decAnalytics.buckets.map { it.expensePaise })

        // 2. Non-leap Feb 2027 (28 days) emits W1-W5 with W5 safely empty (no double-counting)
        val feb2027 = LocalDate.of(2027, 2, 28)
        val febAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = listOf(
                tx(1L, LocalDate.of(2027, 2, 2), 250_00L, foodCat.id),
                tx(2L, LocalDate.of(2027, 2, 28), 300_00L, shoppingCat.id),
            ),
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = feb2027,
            locale = Locale.US,
        )
        assertEquals("February 2027", febAnalytics.headerTitle)
        assertEquals(listOf("W1", "W2", "W3", "W4", "W5"), febAnalytics.buckets.map { it.label })
        assertEquals(listOf(250_00L, 0L, 0L, 300_00L, 0L), febAnalytics.buckets.map { it.expensePaise })
        assertEquals(550_00L, febAnalytics.totalExpensePaise)
        assertTrue(febAnalytics.buckets[3].isAnchor)
    }

    @Test
    fun testLineAreaMonthMmmIndianFyOrderAndFiveFyLabelsAcrossLocales() {
        val dec1 = LocalDate.of(2026, 12, 1)
        val txs = listOf(
            tx(1L, LocalDate.of(2022, 4, 1), 120_000_00L, foodCat.id),
            tx(2L, LocalDate.of(2026, 3, 31), 150_000_00L, shoppingCat.id),
            tx(3L, LocalDate.of(2026, 9, 15), 25_000_00L, transportCat.id),
            tx(4L, LocalDate.of(2026, 12, 1), 15_000_00L, foodCat.id),
        )

        // Verify strict 3-letter MMM Apr-Mar labels even under Locale.UK (where September often returns "Sept")
        listOf(Locale.US, Locale.UK).forEach { loc ->
            val monthFy = SpendingChartsCalculator.computeAnalytics(
                transactions = txs,
                categories = categories,
                period = SpendingChartPeriod.MONTH,
                offset = 0,
                today = dec1,
                locale = loc,
            )
            assertEquals("FY 2026-27", monthFy.headerTitle)
            assertEquals(
                listOf("Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec", "Jan", "Feb", "Mar"),
                monthFy.buckets.map { it.label },
            )
            assertEquals(40_000_00L, monthFy.totalExpensePaise)
            assertEquals(25_000_00L, monthFy.buckets[5].expensePaise) // Sep 2026
            assertEquals(15_000_00L, monthFy.buckets[8].expensePaise) // Dec 2026
            assertTrue(monthFy.buckets[8].isAnchor)
        }

        // Verify Year mode labels ("FY 22-23" .. "FY 26-27") and 5-FY header
        val year5Fy = SpendingChartsCalculator.computeAnalytics(
            transactions = txs,
            categories = categories,
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = dec1,
            locale = Locale.US,
        )
        assertEquals("FY 2022-23 to FY 2026-27", year5Fy.headerTitle)
        assertEquals(
            listOf("FY 22-23", "FY 23-24", "FY 24-25", "FY 25-26", "FY 26-27"),
            year5Fy.buckets.map { it.label },
        )
        assertEquals(
            listOf("FY 2022-23", "FY 2023-24", "FY 2024-25", "FY 2025-26", "FY 2026-27"),
            year5Fy.buckets.map { it.fullLabel },
        )
        assertTrue(year5Fy.buckets.none { it.fullLabel.contains("(") || it.fullLabel.contains("Apr") || it.fullLabel.contains("Mar") })
        assertTrue(year5Fy.buckets[4].isAnchor)
        assertEquals(150_000_00L, year5Fy.buckets[3].expensePaise)
        assertEquals(40_000_00L, year5Fy.buckets[4].expensePaise)
    }

    @Test
    fun testUnifiedLineAreaChartRestorationAndPlainXAxisContracts() {
        fun readMain(relPath: String): String = listOf(
            File("src/main/java/com/spendtrack/app/$relPath"),
            File("app/src/main/java/com/spendtrack/app/$relPath"),
        ).first { it.exists() }.readText()

        val lineSupport = readMain("ui/charts/LineAreaChartSupport.kt")
        val financeCharts = readMain("ui/FinanceCharts.kt")
        val analyticsCard = readMain("ui/charts/SpendingAnalyticsCard.kt")

        // Unified smooth cubic Line-Area chart used across both Dashboard and Spending -> Expenses
        assertTrue(lineSupport.contains("fun SmoothLineAreaChart("))
        assertTrue(lineSupport.contains("buildLineAreaPaths("))
        assertTrue(lineSupport.contains("drawLineAreaSeries("))
        assertTrue(financeCharts.contains("SmoothLineAreaChart("))
        assertTrue(financeCharts.contains("\"Trailing 7 Days Spending\""))
        assertTrue(analyticsCard.contains("SmoothLineAreaChart("))
        assertTrue(analyticsCard.contains("selectedBucket.fullLabel"))

        // Plain, unboxed X-axis labels with zero circular/pill backdrops or Pace clutter
        assertFalse(lineSupport.contains("surfaceContainerHighest"))
        assertFalse(lineSupport.contains("SelectedOnlyXAxisRow"))
        assertFalse(lineSupport.contains("Over pace"))
        assertFalse(analyticsCard.contains("SpendingExpenseBarChart"))
        assertFalse(analyticsCard.contains("BudgetPace"))
    }
}
