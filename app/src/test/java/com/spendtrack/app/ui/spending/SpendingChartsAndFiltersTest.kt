package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SplitDetails
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.charts.CategoryDonutData
import com.spendtrack.app.ui.charts.CategorySplitItem
import com.spendtrack.app.ui.charts.DonutHitResult
import com.spendtrack.app.ui.charts.DonutSliceArc
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import com.spendtrack.app.ui.charts.computeSquircleDonutArcs
import com.spendtrack.app.ui.charts.computeSquircleSectorGeometry
import com.spendtrack.app.ui.charts.hitTestDonutRing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class SpendingChartsAndFiltersTest {

    @Test
    fun transactionDateFilter_handlesExtremeEpochDaysWithoutSkippingOtherSearchFields() {
        for (epochDay in listOf(Long.MIN_VALUE, Long.MAX_VALUE)) {
            val tx = TestFixtures.tx(id = 1L, dateEpochDay = epochDay, description = "Morning purchase", type = TransactionType.EXPENSE)
            assertFalse(TransactionDateFilter.matchesTransactionQuery(tx, "December"))
            assertTrue(TransactionDateFilter.matchesTransactionQuery(tx, "expense"))
        }
        val extremeRange = TransactionDateFilter(DateFilterType.CUSTOM_RANGE, Long.MIN_VALUE, Long.MAX_VALUE)
        assertEquals("Custom Range", extremeRange.label())
        assertFalse(TransactionDateFilter.isValidCustomRange(Long.MIN_VALUE, Long.MAX_VALUE))
        val earliest = LocalDate.MIN.toEpochDay()
        assertEquals(earliest..earliest, TransactionDateFilter(DateFilterType.LAST_30_DAYS).dateRangeEpochDays(LocalDate.MIN))
    }

    @Test
    fun transactionDateFilter_evaluatesAllPresetsCustomRangesAndQueryMatching() {
        val today = LocalDate.of(2026, 12, 8)
        val dec1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val dec8 = today.toEpochDay()
        val dec2 = LocalDate.of(2026, 12, 2).toEpochDay()
        val nov9 = LocalDate.of(2026, 11, 9).toEpochDay()
        val nov8 = LocalDate.of(2026, 11, 8).toEpochDay()

        assertTrue(TransactionDateFilter(DateFilterType.ALL_DATES).matches(nov8, today))
        assertTrue(TransactionDateFilter(DateFilterType.THIS_MONTH).matches(dec1, today))
        assertFalse(TransactionDateFilter(DateFilterType.THIS_MONTH).matches(nov9, today))
        assertTrue(TransactionDateFilter(DateFilterType.LAST_7_DAYS).matches(dec2, today))
        assertFalse(TransactionDateFilter(DateFilterType.LAST_7_DAYS).matches(dec1, today))
        assertTrue(TransactionDateFilter(DateFilterType.LAST_30_DAYS).matches(nov9, today))
        assertFalse(TransactionDateFilter(DateFilterType.LAST_30_DAYS).matches(nov8, today))

        // Open-ended custom ranges & validation
        assertFalse(TransactionDateFilter.isValidCustomRange(dec8, dec1))
        assertTrue(TransactionDateFilter.isValidCustomRange(dec1, dec8))
        val openEnd = TransactionDateFilter(DateFilterType.CUSTOM_RANGE, customStartDateEpochDay = dec2, customEndDateEpochDay = null)
        assertTrue(openEnd.matches(dec8, today))
        assertFalse(openEnd.matches(dec1, today))
        val bounded = TransactionDateFilter(DateFilterType.CUSTOM_RANGE, customStartDateEpochDay = dec1, customEndDateEpochDay = dec8)
        assertEquals(dec1..dec8, bounded.dateRangeEpochDays(today))
        assertTrue(bounded.label(today).contains("1"))

        val range = TransactionAmountRange(minimumPaise = 100_00L, maximumPaise = 500_00L)
        assertTrue(range.isActive)
        assertTrue(range.matches(100_00L))
        assertFalse(range.matches(99_99L))
        assertFalse(range.matches(500_01L))

        val splitJson = SharedExpenseHelper.serialize(
            SplitDetails(
                payer = "Priya",
                participants = listOf("Priya", "Kartik", "Ananya"),
                shares = mapOf("Priya" to 300_00L, "Ananya" to 400_00L),
            ),
        )
        val sharedTx = TestFixtures.tx(
            id = 1L,
            description = "Dinner at Bistro",
            amountPaise = 1_234_50L,
            isShared = true,
            mySharePaise = 534_50L,
            sharedWith = "Ananya",
            splitDetails = splitJson,
            dateEpochDay = dec8,
        )
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, ""))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "bistro"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "1234.50"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "534.50"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "Priya"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "Kartik"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "08/12/2026"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "Tuesday"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "shared"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(sharedTx, "expe"))
        assertFalse(TransactionDateFilter.matchesTransactionQuery(sharedTx, "exp")) // < 4 chars prefix ignored
        assertFalse(TransactionDateFilter.matchesTransactionQuery(sharedTx, "nonexistent"))

        val roundoffTx = TestFixtures.tx(id = 2L, isSettlementRoundoff = true, description = "Roundoff")
        val loanTx = TestFixtures.tx(id = 3L, isLoanRepayment = true, description = "EMI")
        assertTrue(TransactionDateFilter.matchesTransactionQuery(roundoffTx, "write-off"))
        assertTrue(TransactionDateFilter.matchesTransactionQuery(loanTx, "repayment"))
    }

    @Test
    fun transactionDateFilter_filtersTransactionsForListAndChartAccordingToExclusionAndRoundoffRules() {
        val today = LocalDate.of(2026, 12, 8)
        val day = today.toEpochDay()
        val foodCat = 10L
        val otherCat = 20L

        val txns = listOf(
            TestFixtures.tx(id = 1L, accountId = 1L, categoryId = foodCat, type = TransactionType.EXPENSE, amountPaise = 200_00L, dateEpochDay = day),
            TestFixtures.tx(id = 2L, accountId = 2L, destinationAccountId = 1L, categoryId = otherCat, type = TransactionType.TRANSFER, amountPaise = 500_00L, dateEpochDay = day),
            TestFixtures.tx(id = 3L, accountId = 1L, categoryId = foodCat, type = TransactionType.EXPENSE, amountPaise = 100_00L, isExcludedFromCalculations = true, dateEpochDay = day),
            TestFixtures.tx(id = 4L, accountId = 1L, categoryId = foodCat, type = TransactionType.EXPENSE, amountPaise = 50_00L, isSettlementRoundoff = true, dateEpochDay = day),
            TestFixtures.tx(id = 5L, accountId = 1L, categoryId = foodCat, type = TransactionType.INCOME, amountPaise = 900_00L, dateEpochDay = day),
        )

        // List filter excludes TRANSFER when categoryFilter != null, and includes excluded txs
        val listFiltered = TransactionDateFilter.filterTransactions(
            transactions = txns,
            categoryFilter = foodCat,
            dateFilter = TransactionDateFilter(DateFilterType.THIS_MONTH),
            today = today,
            accountFilter = 1L,
            kindFilter = TransactionKindFilter.ALL,
        )
        assertEquals(listOf(1L, 3L, 4L, 5L), listFiltered.map { it.id })

        // With categoryFilter = null, TRANSFER matching destinationAccountId == 1L IS included
        val allForAccount = TransactionDateFilter.filterTransactions(
            transactions = txns,
            categoryFilter = null,
            dateFilter = TransactionDateFilter(DateFilterType.THIS_MONTH),
            today = today,
            accountFilter = 1L,
            kindFilter = TransactionKindFilter.ALL,
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), allForAccount.map { it.id })

        // Chart filter strips excluded, strips roundoffs when includeRoundOffs = false, filters kind
        val chartFiltered = TransactionDateFilter.filterForChart(
            transactions = txns,
            categoryFilter = foodCat,
            dateFilter = TransactionDateFilter(DateFilterType.THIS_MONTH),
            today = today,
            accountFilter = 1L,
            kindFilter = TransactionKindFilter.EXPENSE,
            includeRoundOffs = false,
        )
        assertEquals(listOf(1L), chartFiltered.map { it.id })
    }

    @Test
    fun spendingChartsCalculator_computesWeekMonthYearAnalyticsAndSplitsAccurately() {
        val today = LocalDate.of(2026, 12, 8) // FY 2026-27 (Apr 2026..Mar 2027), W2 of Dec 2026
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Food", colorHex = "#FF0000"),
            CategoryEntity(id = 2L, name = "Travel", colorHex = "#00FF00"),
            CategoryEntity(id = 3L, name = "Salary", isIncomeCategory = true, colorHex = "#0000FF"),
        )
        val dec2 = LocalDate.of(2026, 12, 2).toEpochDay() // W1
        val dec8 = today.toEpochDay() // W2 (anchor)
        val dec30 = LocalDate.of(2026, 12, 30).toEpochDay() // W5

        val txns = listOf(
            // Food shared expense -> uses myShare 600
            TestFixtures.tx(id = 1L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 1_200_00L, isShared = true, mySharePaise = 600_00L, dateEpochDay = dec2),
            // Travel expense 400
            TestFixtures.tx(id = 2L, categoryId = 2L, type = TransactionType.EXPENSE, amountPaise = 400_00L, dateEpochDay = dec8),
            // Missing category expense 100 in W5 -> fallback "Other" (-1L)
            TestFixtures.tx(id = 3L, categoryId = 999L, type = TransactionType.EXPENSE, amountPaise = 100_00L, dateEpochDay = dec30),
            // Excluded -> ignored
            TestFixtures.tx(id = 4L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 9_999_00L, isExcludedFromCalculations = true, dateEpochDay = dec8),
            // Roundoff -> ignored when includeRoundOffs = false
            TestFixtures.tx(id = 5L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 50_00L, isSettlementRoundoff = true, dateEpochDay = dec8),
            // Salary income -> recordAsIncome = true
            TestFixtures.tx(id = 6L, categoryId = 3L, type = TransactionType.INCOME, amountPaise = 2_000_00L, recordAsIncome = true, dateEpochDay = dec2),
            // Non-income credit -> ignored
            TestFixtures.tx(id = 7L, categoryId = 3L, type = TransactionType.INCOME, amountPaise = 500_00L, recordAsIncome = false, dateEpochDay = dec8),
            // Transfer -> ignored
            TestFixtures.tx(id = 8L, categoryId = 1L, type = TransactionType.TRANSFER, amountPaise = 300_00L, dateEpochDay = dec8),
        )

        val weekAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = txns,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = today,
            locale = Locale.US,
            includeRoundOffs = false,
        )
        assertEquals("December 2026", weekAnalytics.headerTitle)
        assertEquals(5, weekAnalytics.buckets.size)
        assertTrue(weekAnalytics.buckets[1].isAnchor) // Dec 8 falls in W2 (8..14)
        assertEquals(1_100_00L, weekAnalytics.totalExpensePaise)
        assertEquals(220_00L, weekAnalytics.averageExpensePaise) // 110000 / 5
        assertEquals(600_00L, weekAnalytics.peakExpensePaise)
        assertEquals(2_000_00L, weekAnalytics.totalIncomePaise)
        assertEquals(900_00L, weekAnalytics.netCashflowPaise)
        assertEquals(45, weekAnalytics.savingsRatePercent)
        assertEquals(listOf("Food", "Travel", "Other"), weekAnalytics.expenseCategorySplits.map { it.name })
        assertEquals(0, weekAnalytics.expenseColorAssignment[1L])

        // February non-leap year 2026 -> W5 empty sentinel window (start > end), weekly average divides by 4 active weeks
        val febTxns = listOf(
            TestFixtures.tx(id = 10L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 4_000_00L, dateEpochDay = LocalDate.of(2026, 2, 2).toEpochDay()),
            TestFixtures.tx(id = 11L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 6_000_00L, dateEpochDay = LocalDate.of(2026, 2, 18).toEpochDay()),
        )
        val febAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = febTxns,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = LocalDate.of(2026, 2, 10),
            locale = Locale.US,
        )
        assertTrue(febAnalytics.buckets[4].startEpochDay > febAnalytics.buckets[4].endEpochDay)
        assertEquals(10_000_00L, febAnalytics.totalExpensePaise)
        assertEquals(2_500_00L, febAnalytics.averageExpensePaise) // 10,000 / 4 active weeks (NOT / 5 = 2,000)

        // MONTH -> 12 buckets (Apr..Mar) for Indian FY
        val monthAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = txns,
            categories = categories,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = today,
            locale = Locale.US,
            includeRoundOffs = false,
        )
        assertEquals("FY 2026-27", monthAnalytics.headerTitle)
        assertEquals(12, monthAnalytics.buckets.size)
        assertEquals("Apr", monthAnalytics.buckets.first().label)
        assertTrue(monthAnalytics.buckets[8].isAnchor) // Dec = index 8 (Apr=0 .. Dec=8)

        // YEAR -> 5 FY sliding buckets
        val yearAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = txns,
            categories = categories,
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = today,
            locale = Locale.US,
        )
        assertEquals("FY 2022-23 to FY 2026-27", yearAnalytics.headerTitle)
        assertEquals(5, yearAnalytics.buckets.size)
        assertTrue(yearAnalytics.buckets.last().isAnchor)

        // Range splits
        val splits = SpendingChartsCalculator.computeCategorySplitsForRange(
            transactions = txns,
            categories = categories,
            startEpochDay = dec2,
            endEpochDay = dec8,
            isIncome = false,
            includeRoundOffs = false,
        )
        assertEquals(listOf("Food", "Travel"), splits.map { it.name })
    }

    @Test
    fun spendingChartsCalculator_formatsDonutDataPercentagesCompactMoneyAndGeometryHitTesting() {
        val today = LocalDate.of(2026, 12, 8) // Tuesday
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Food"),
            CategoryEntity(id = 2L, name = "Tiny"),
        )
        val mondayDec7 = LocalDate.of(2026, 12, 7).toEpochDay()
        val txns = listOf(
            TestFixtures.tx(id = 1L, categoryId = 1L, type = TransactionType.EXPENSE, amountPaise = 99_960L, dateEpochDay = mondayDec7),
            TestFixtures.tx(id = 2L, categoryId = 2L, type = TransactionType.EXPENSE, amountPaise = 40L, dateEpochDay = mondayDec7),
        )

        val donut: CategoryDonutData = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txns,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = today,
            locale = Locale.US,
        )
        assertEquals("7 Dec – 13 Dec 2026", donut.headerTitle)
        assertEquals("7 Dec – 13 Dec", donut.compactPillLabel)
        assertEquals(100_000L, donut.expenseTotalPaise)
        // 40 / 100_000 = 0.04% -> "<0.1%"
        assertEquals("<0.1%", donut.expenseSplits[1].percentageFormatted)

        val fyDonut = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txns,
            categories = categories,
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = LocalDate.of(2026, 2, 10), // Jan-Mar -> FY 2025-26
            locale = Locale.US,
        )
        assertEquals("FY 2025-26", fyDonut.headerTitle)
        assertEquals("FY 2025-26", fyDonut.compactPillLabel)

        // Percent and compact money formatting
        assertEquals("100%", SpendingChartsCalculator.formatPercent(99.96f))
        assertEquals("<0.1%", SpendingChartsCalculator.formatPercent(0.05f))
        assertEquals("25%", SpendingChartsCalculator.formatPercent(25.02f))
        assertEquals("12.3%", SpendingChartsCalculator.formatPercent(12.34f))
        assertEquals("0.0%", SpendingChartsCalculator.formatPercentExact(0L, 100L))
        assertEquals("₹2Cr", SpendingChartsCalculator.formatCompactAxisMoney(2_00_00_000_00L))
        assertEquals("₹1.5L", SpendingChartsCalculator.formatCompactAxisMoney(1_50_000_00L))
        assertEquals("₹2.5K", SpendingChartsCalculator.formatCompactAxisMoney(2_500_00L))
        assertEquals("₹15K", SpendingChartsCalculator.formatCompactAxisMoney(15_000_00L))
        assertEquals("₹500", SpendingChartsCalculator.formatCompactAxisMoney(500_00L))
        assertEquals("₹0.50", SpendingChartsCalculator.formatCompactAxisMoney(50L))

        // Squircle arcs water-filling & hit testing
        val tinyAndHuge = listOf(
            CategorySplitItem(1L, "Food", 99_960L, 99.96f, "100.0%", 1, 0),
            CategorySplitItem(2L, "Tiny", 40L, 0.04f, "<0.1%", 1, 1),
        )
        val arcs: List<DonutSliceArc> = computeSquircleDonutArcs(
            splits = tinyAndHuge,
            innerRadiusPx = 100f,
            gapPx = 8f,
            minLegibleSweepDeg = 12f,
        )
        assertEquals(2, arcs.size)
        assertTrue(arcs[1].sweepDeg >= 11.9f) // boosted to legible floor
        assertEquals(360f, arcs.sumOf { it.sweepDeg.toDouble() }.toFloat(), 0.01f)

        val sector = computeSquircleSectorGeometry(
            arc = arcs[0],
            sliceCount = arcs.size,
            centerX = 200f,
            centerY = 200f,
            innerRadius = 100f,
            outerRadius = 160f,
            gapPx = 8f,
            cornerRadiusPx = 12f,
        )
        assertNotNull(sector)
        assertTrue(sector!!.innerSweepDeg > 0f && sector.outerSweepDeg > 0f)
        // Single-slice full 360 renders as full circle (null sector geometry)
        assertNull(
            computeSquircleSectorGeometry(
                arc = DonutSliceArc(tinyAndHuge[0], 0f, 360f),
                sliceCount = 1,
                centerX = 200f,
                centerY = 200f,
                innerRadius = 100f,
                outerRadius = 160f,
                gapPx = 8f,
                cornerRadiusPx = 12f,
            )
        )

        // Hit testing: center well, outside, top-right slice (12 o'clock = 0 deg -> first slice)
        assertEquals(DonutHitResult.CenterWell, hitTestDonutRing(200f, 200f, 200f, 200f, 100f, 160f, arcs))
        assertEquals(DonutHitResult.Outside, hitTestDonutRing(400f, 400f, 200f, 200f, 100f, 160f, arcs))
        // Right side (+130x from center) -> raw atan2=0 deg -> +90 deg = 90 deg -> in first slice [0..348)
        assertEquals(DonutHitResult.Slice(categoryId = 1L, index = 0), hitTestDonutRing(330f, 200f, 200f, 200f, 100f, 160f, arcs))
        // 11:55 position (slightly left of top: dx=-5, dy=-130 -> angle ~ 357.8 deg) -> falls in second slice [348..360)
        assertEquals(DonutHitResult.Slice(categoryId = 2L, index = 1), hitTestDonutRing(195f, 70f, 200f, 200f, 100f, 160f, arcs))

        // Slightly inside dominant neighbor boundary (344 deg -> 4 deg outside Tiny's 12 deg arc, within 5 deg slop) -> captures Tiny
        val rad344 = Math.toRadians(344.0 - 90.0)
        val slopTapX = 200f + 130f * kotlin.math.cos(rad344).toFloat()
        val slopTapY = 200f + 130f * kotlin.math.sin(rad344).toFloat()
        assertEquals(DonutHitResult.Slice(categoryId = 2L, index = 1), hitTestDonutRing(slopTapX, slopTapY, 200f, 200f, 100f, 160f, arcs))

        // Far inside dominant slice (240 deg) -> resolves reliably to dominant slice
        val rad240 = Math.toRadians(240.0 - 90.0)
        val dominantTapX = 200f + 130f * kotlin.math.cos(rad240).toFloat()
        val dominantTapY = 200f + 130f * kotlin.math.sin(rad240).toFloat()
        assertEquals(DonutHitResult.Slice(categoryId = 1L, index = 0), hitTestDonutRing(dominantTapX, dominantTapY, 200f, 200f, 100f, 160f, arcs))
    }

    @Test
    fun hitTestDonutRing_adjacentTinySlices_resolveDeterministicallyAndCenterResets() {
        val arcs = listOf(
            DonutSliceArc(CategorySplitItem(1L, "Rent", 9500L, 95f, "95%", 1, 0), startDeg = 0f, sweepDeg = 340f),
            DonutSliceArc(CategorySplitItem(2L, "Books", 250L, 2.5f, "2.5%", 1, 1), startDeg = 340f, sweepDeg = 10f),
            DonutSliceArc(CategorySplitItem(3L, "Fees", 250L, 2.5f, "2.5%", 1, 2), startDeg = 350f, sweepDeg = 10f),
        )
        fun tapAt(angleDeg: Double, radius: Float = 130f): DonutHitResult {
            val rad = Math.toRadians(angleDeg - 90.0)
            return hitTestDonutRing(
                tapX = 200f + radius * kotlin.math.cos(rad).toFloat(),
                tapY = 200f + radius * kotlin.math.sin(rad).toFloat(),
                centerX = 200f,
                centerY = 200f,
                innerRadiusPx = 100f,
                outerRadiusPx = 160f,
                arcs = arcs,
            )
        }

        // Direct hit inside each adjacent tiny slice stays unambiguous
        assertEquals(DonutHitResult.Slice(2L, 1), tapAt(344.0))
        assertEquals(DonutHitResult.Slice(3L, 2), tapAt(356.0))
        // Tapping just outside Rent->Books boundary within slop (336 deg = 4 deg before 340) captures Books
        assertEquals(DonutHitResult.Slice(2L, 1), tapAt(336.0))
        // Tapping center always resets regardless of tiny slices
        assertEquals(DonutHitResult.CenterWell, tapAt(344.0, radius = 40f))
    }

    @Test
    fun donutInspection_keepsExactSharesAndReachesEveryCategoryAcrossTheSeam() {
        val day = LocalDate.of(2026, 12, 14)
        val categories = (1L..40L).map { CategoryEntity(id = it, name = "Category $it") }
        val transactions = categories.map {
            TestFixtures.tx(
                id = it.id, categoryId = it.id, type = TransactionType.EXPENSE,
                amountPaise = if (it.id == 1L) 999_961L else 1L,
                dateEpochDay = day.toEpochDay(),
            )
        }
        val chart = SpendingChartsCalculator.computeCategoryDonutData(
            transactions, categories, SpendingChartPeriod.MONTH, 0, day, Locale.US,
        )
        assertEquals(1_000_000L, chart.expenseTotalPaise)
        assertEquals(40, chart.expenseSplits.size)
        val arcs = computeSquircleDonutArcs(chart.expenseSplits, innerRadiusPx = 80f, gapPx = 2.5f)
        assertEquals(40, arcs.size)
        fun hit(deg: Float): DonutHitResult {
            val angle = Math.toRadians(deg.toDouble() - 90)
            return hitTestDonutRing(
                90f * kotlin.math.cos(angle).toFloat(), 90f * kotlin.math.sin(angle).toFloat(),
                0f, 0f, 80f, 101f, arcs,
            )
        }
        arcs.forEachIndexed { i, arc ->
            assertEquals(DonutHitResult.Slice(arc.item.categoryId, i), hit(arc.midAngleDeg))
            assertEquals(if (i == 0) "100.0%" else "<0.1%", arc.item.percentageFormatted)
            assertEquals(if (i == 0) 999_961L else 1L, arc.item.amountPaise)
        }
        assertEquals(DonutHitResult.Slice(arcs.last().item.categoryId, 39), hit(359.9f))
        assertEquals(DonutHitResult.Slice(1L, 0), hit(0.1f))
    }
}
