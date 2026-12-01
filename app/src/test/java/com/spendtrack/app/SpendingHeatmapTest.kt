package com.spendtrack.app

import androidx.compose.ui.graphics.Color
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.charts.HeatmapCellStatus
import com.spendtrack.app.ui.charts.HeatmapCoord
import com.spendtrack.app.ui.charts.SpendWiseHeatmapTokens
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingHeatmapCalculator
import com.spendtrack.app.ui.charts.computeHeatmapGridGeometry
import com.spendtrack.app.ui.charts.hitTestHeatmapGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.math.sqrt

class SpendingHeatmapTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath"),
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("$relativePath must exist", file)
        return file!!.readText()
    }

    private fun tx(
        id: Long,
        date: LocalDate,
        amountPaise: Long,
        type: TransactionType = TransactionType.EXPENSE,
        mySharePaise: Long? = null,
        isExcluded: Boolean = false,
        recordAsIncome: Boolean = true,
    ): TransactionEntity = TransactionEntity(
        id = id,
        dateEpochDay = date.toEpochDay(),
        description = "Tx $id",
        amountPaise = amountPaise,
        categoryId = 1L,
        accountId = 1L,
        type = type,
        isShared = mySharePaise != null,
        mySharePaise = mySharePaise,
        isExcludedFromCalculations = isExcluded,
        recordAsIncome = recordAsIncome,
    )

    @Test
    fun testWeekTabCalendarGridAlignmentSpacersAndDynamicWeekColumns() {
        // Dec 2026: Dec 1 is Tue -> 5 Mon-Sun columns (W1-W5)
        // W1 has Mon spacer, Tue Dec 1 .. Sun Dec 6; W5 has Mon Dec 28..Thu Dec 31 + Fri..Sun spacers
        val decToday = LocalDate.of(2026, 12, 1)
        val decHeatmap = SpendingHeatmapCalculator.computeHeatmap(
            transactions = listOf(
                tx(1L, LocalDate.of(2026, 12, 1), 1_500_00L),
            ),
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = decToday,
            locale = Locale.US,
        )

        assertEquals("December 2026", decHeatmap.headerTitle)
        assertEquals(listOf("M", "T", "W", "T", "F", "S", "S"), decHeatmap.rowLabels)
        assertEquals(5, decHeatmap.columns.size)
        assertEquals(listOf("W1", "W2", "W3", "W4", "W5"), decHeatmap.columns.map { it.label })
        decHeatmap.columns.forEach { col -> assertEquals(7, col.cells.size) }

        val w1 = decHeatmap.columns[0]
        assertTrue(w1.cells[0].isSpacer) // Mon Nov 30 spacer
        assertEquals("1", w1.cells[1].miniLabel) // Tue Dec 1
        assertEquals(HeatmapCellStatus.ACTIVE, w1.cells[1].status)
        assertTrue(w1.cells[1].isCurrent)
        assertEquals(HeatmapCellStatus.FUTURE_UNELAPSED, w1.cells[2].status) // Wed Dec 2 (future)

        val w5 = decHeatmap.columns[4]
        assertEquals("31", w5.cells[3].miniLabel) // Thu Dec 31
        assertTrue(w5.cells[4].isSpacer) // Fri Jan 1 spacer
        assertTrue(w5.cells[5].isSpacer)
        assertTrue(w5.cells[6].isSpacer)

        // Nov 2026: Nov 1 is Sun, Nov 30 is Mon -> 6 Mon-Sun columns (W1-W6)
        val novHeatmap = SpendingHeatmapCalculator.computeHeatmap(
            transactions = emptyList(),
            period = SpendingChartPeriod.WEEK,
            offset = -1,
            today = decToday,
            locale = Locale.US,
        )
        assertEquals("November 2026", novHeatmap.headerTitle)
        assertEquals(6, novHeatmap.columns.size)
        assertEquals(listOf("W1", "W2", "W3", "W4", "W5", "W6"), novHeatmap.columns.map { it.label })
        // W1: Mon..Sat spacers, Sun = Nov 1 (elapsed ₹0)
        for (r in 0..5) assertTrue(novHeatmap.columns[0].cells[r].isSpacer)
        assertEquals("1", novHeatmap.columns[0].cells[6].miniLabel)
        assertEquals(HeatmapCellStatus.ZERO_ELAPSED, novHeatmap.columns[0].cells[6].status)
        // W6: Mon = Nov 30, Tue..Sun spacers
        assertEquals("30", novHeatmap.columns[5].cells[0].miniLabel)
        for (r in 1..6) assertTrue(novHeatmap.columns[5].cells[r].isSpacer)

        // Feb 2027: Feb 1 is Mon, Feb 28 is Sun -> 4 Mon-Sun columns (W1-W4) with zero spacers
        val feb2027 = SpendingHeatmapCalculator.computeHeatmap(
            transactions = emptyList(),
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = LocalDate.of(2027, 2, 15),
            locale = Locale.US,
        )
        assertEquals(4, feb2027.columns.size)
        assertTrue(feb2027.columns.flatMap { it.cells }.none { it.isSpacer })
    }

    @Test
    fun testMonthTabIndianFy12ColumnsBy5WeeksEquals60Slots() {
        val today = LocalDate.of(2026, 12, 1)
        val txs = listOf(
            tx(1L, LocalDate.of(2026, 3, 31), 5_000_00L), // FY 25-26, excluded from FY 26-27
            tx(2L, LocalDate.of(2026, 4, 2), 1_000_00L), // Apr W1
            tx(3L, LocalDate.of(2026, 11, 18), 4_000_00L), // Nov W3
            tx(4L, LocalDate.of(2026, 12, 1), 2_000_00L), // Dec W1 (today)
        )

        val heatmap = SpendingHeatmapCalculator.computeHeatmap(
            transactions = txs,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = today,
            locale = Locale.US,
        )

        assertEquals("FY 2026-27", heatmap.headerTitle)
        assertEquals(12, heatmap.columns.size)
        assertEquals(listOf("A", "M", "J", "J", "A", "S", "O", "N", "D", "J", "F", "M"), heatmap.columns.map { it.label })
        assertEquals(listOf("W1", "W2", "W3", "W4", "W5"), heatmap.rowLabels)
        assertEquals(60, heatmap.columns.sumOf { it.cells.size })
        assertEquals(7_000_00L, heatmap.totalExpensePaise)

        // Apr W1
        assertEquals(1_000_00L, heatmap.columns[0].cells[0].amountPaise)
        assertEquals(HeatmapCellStatus.ACTIVE, heatmap.columns[0].cells[0].status)
        // Nov W3
        assertEquals(4_000_00L, heatmap.columns[7].cells[2].amountPaise)
        assertEquals(4_000_00L, heatmap.columns[7].subtotalPaise)
        // Dec W1 is current elapsed (Dec 1..7 includes today Dec 1); Dec W2..W5 are future
        assertEquals(HeatmapCellStatus.ACTIVE, heatmap.columns[8].cells[0].status)
        assertTrue(heatmap.columns[8].cells[0].isCurrent)
        assertEquals(HeatmapCellStatus.FUTURE_UNELAPSED, heatmap.columns[8].cells[1].status)
        // Feb 2027 (non-leap, 28 days) -> W5 (index 4) is transparent spacer
        assertTrue(heatmap.columns[10].cells[4].isSpacer)
    }

    @Test
    fun testYearTabFiveIndianFysBy12MonthsEquals60Blocks() {
        val today = LocalDate.of(2026, 12, 1)
        val txs = listOf(
            tx(1L, LocalDate.of(2022, 4, 15), 2_000_00L), // FY 22-23 Apr
            tx(2L, LocalDate.of(2026, 11, 10), 9_000_00L), // FY 26-27 Nov
        )

        val heatmap = SpendingHeatmapCalculator.computeHeatmap(
            transactions = txs,
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = today,
            locale = Locale.US,
        )

        assertEquals("FY 2022-23 to FY 2026-27", heatmap.headerTitle)
        assertEquals(5, heatmap.columns.size)
        assertEquals(listOf("FY 22-23", "FY 23-24", "FY 24-25", "FY 25-26", "FY 26-27"), heatmap.columns.map { it.label })
        assertEquals(60, heatmap.columns.sumOf { it.cells.size })
        assertEquals("Apr", heatmap.columns[0].cells[0].miniLabel)
        assertEquals("Mar", heatmap.columns[0].cells[11].miniLabel)

        val fy2627 = heatmap.columns[4]
        assertTrue(fy2627.isCurrent)
        assertEquals(HeatmapCellStatus.ACTIVE, fy2627.cells[7].status) // Nov 2026
        assertEquals(HeatmapCellStatus.ZERO_ELAPSED, fy2627.cells[8].status) // Dec 2026 (current month, ₹0)
        assertEquals(HeatmapCellStatus.FUTURE_UNELAPSED, fy2627.cells[9].status) // Jan 2027 (future)
        assertEquals(HeatmapCellStatus.FUTURE_UNELAPSED, fy2627.cells[11].status) // Mar 2027 (future)
    }

    @Test
    fun testSqrtAntiSquash5TierQuantizationAndPeakRimGuardrail() {
        val today = LocalDate.of(2026, 11, 20)
        // periodMax = 10,000 -> test exact sqrt boundaries and extreme outlier
        val txs = listOf(
            tx(1L, LocalDate.of(2026, 11, 1), 10_000_00L), // t = 1.00 -> Tier 5, PeakRim = true
            tx(2L, LocalDate.of(2026, 11, 2), 7_225_00L),  // sqrt(0.7225) = 0.85 -> Tier 5, PeakRim = true
            tx(3L, LocalDate.of(2026, 11, 3), 7_224_00L),  // sqrt(0.7224) < 0.85 -> Tier 5, PeakRim = false
            tx(4L, LocalDate.of(2026, 11, 4), 3_600_00L),  // sqrt(0.36) = 0.60 -> Tier 4
            tx(5L, LocalDate.of(2026, 11, 5), 1_600_00L),  // sqrt(0.16) = 0.40 -> Tier 3
            tx(6L, LocalDate.of(2026, 11, 6), 400_00L),    // sqrt(0.04) = 0.20 -> Tier 2
            tx(7L, LocalDate.of(2026, 11, 7), 10_00L),     // sqrt(0.001) = 0.0316 -> Tier 1 (anti-squashed!)
        )

        val heatmap = SpendingHeatmapCalculator.computeHeatmap(
            transactions = txs,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = today,
            locale = Locale.US,
        )
        val cellsByDay = heatmap.columns.flatMap { it.cells }.filter { !it.isSpacer }.associateBy { it.miniLabel }

        assertEquals(5, cellsByDay["1"]!!.tier)
        assertTrue(cellsByDay["1"]!!.hasPeakRim)
        assertEquals(sqrt(1.0).toFloat(), cellsByDay["1"]!!.normalizedT, 1e-4f)

        assertEquals(5, cellsByDay["2"]!!.tier)
        assertTrue("t == 0.85 must trigger Peak Rim Guardrail", cellsByDay["2"]!!.hasPeakRim)

        assertEquals(5, cellsByDay["3"]!!.tier)
        assertFalse("t < 0.85 must NOT trigger Peak Rim Guardrail", cellsByDay["3"]!!.hasPeakRim)

        assertEquals(4, cellsByDay["4"]!!.tier)
        assertEquals(3, cellsByDay["5"]!!.tier)
        assertEquals(2, cellsByDay["6"]!!.tier)
        assertEquals(1, cellsByDay["7"]!!.tier)

        assertEquals(0, cellsByDay["8"]!!.tier)
        assertEquals(HeatmapCellStatus.ZERO_ELAPSED, cellsByDay["8"]!!.status)
    }

    @Test
    fun testAccountingRulesSharedSharesExcludedTransfersAndIncomeIgnored() {
        val today = LocalDate.of(2026, 11, 20)
        val txs = listOf(
            // Shared expense: total 3,000, my share 1,200
            tx(1L, LocalDate.of(2026, 11, 10), 3_000_00L, TransactionType.EXPENSE, mySharePaise = 1_200_00L),
            // Excluded expense: ignored
            tx(2L, LocalDate.of(2026, 11, 10), 5_000_00L, TransactionType.EXPENSE, isExcluded = true),
            // Income & Transfer: ignored in Expense heatmap
            tx(3L, LocalDate.of(2026, 11, 10), 50_000_00L, TransactionType.INCOME),
            tx(4L, LocalDate.of(2026, 11, 10), 10_000_00L, TransactionType.TRANSFER),
        )

        val heatmap = SpendingHeatmapCalculator.computeHeatmap(
            transactions = txs,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = today,
            locale = Locale.US,
        )

        assertEquals(1_200_00L, heatmap.totalExpensePaise)
        assertEquals(1_200_00L, heatmap.periodMaxPaise)
        val nov10 = heatmap.columns.flatMap { it.cells }.first { it.miniLabel == "10" }
        assertEquals(1_200_00L, nov10.amountPaise)
    }

    @Test
    fun testSpendWiseIndigoPaletteTokensAndWcagLuminanceInk() {
        assertEquals(Color(0xFFE8ECFF), SpendWiseHeatmapTokens.IndigoTiers[0])
        assertEquals(Color(0xFFBAC3FF), SpendWiseHeatmapTokens.IndigoTiers[1])
        assertEquals(Color(0xFF808EF7), SpendWiseHeatmapTokens.IndigoTiers[2])
        assertEquals(Color(0xFF4B59C9), SpendWiseHeatmapTokens.IndigoTiers[3])
        assertEquals(Color(0xFF1F2876), SpendWiseHeatmapTokens.IndigoTiers[4])

        // Light-to-mid Indigo tiers get dark ink (#121526); deep Indigo tiers get light ink (#F2F4FF)
        assertEquals(SpendWiseHeatmapTokens.InkDark, SpendWiseHeatmapTokens.autoWcagInk(SpendWiseHeatmapTokens.IndigoTiers[0]))
        assertEquals(SpendWiseHeatmapTokens.InkDark, SpendWiseHeatmapTokens.autoWcagInk(SpendWiseHeatmapTokens.IndigoTiers[1]))
        assertEquals(SpendWiseHeatmapTokens.InkDark, SpendWiseHeatmapTokens.autoWcagInk(SpendWiseHeatmapTokens.IndigoTiers[2]))
        assertEquals(SpendWiseHeatmapTokens.InkLight, SpendWiseHeatmapTokens.autoWcagInk(SpendWiseHeatmapTokens.IndigoTiers[3]))
        assertEquals(SpendWiseHeatmapTokens.InkLight, SpendWiseHeatmapTokens.autoWcagInk(SpendWiseHeatmapTokens.IndigoTiers[4]))

        // Every tier satisfies >= 4.5:1 WCAG AA contrast
        SpendWiseHeatmapTokens.IndigoTiers.forEach { bg ->
            val ink = SpendWiseHeatmapTokens.autoWcagInk(bg)
            assertTrue(
                "WCAG contrast must be >= 4.5 for $bg",
                SpendWiseHeatmapTokens.wcagContrastRatio(ink, bg) >= 4.5f,
            )
        }

        // Empty-state dark fills choose light ink
        assertEquals(SpendWiseHeatmapTokens.InkLight, SpendWiseHeatmapTokens.autoWcagInk(SpendWiseHeatmapTokens.ZeroElapsedFillDark))
        assertEquals(SpendWiseHeatmapTokens.InkLight, SpendWiseHeatmapTokens.autoWcagInk(SpendWiseHeatmapTokens.FutureUnelapsedFillDark))
    }

    @Test
    fun testTallPortraitBlockGeometryAndTapVsScrubHitTesting() {
        val density = 3f
        val widthsDp = listOf(280f, 330f, 380f, 520f)

        for (period in SpendingChartPeriod.entries) {
            val cols = when (period) {
                SpendingChartPeriod.WEEK -> 6
                SpendingChartPeriod.MONTH -> 12
                SpendingChartPeriod.YEAR -> 5
            }
            val rows = when (period) {
                SpendingChartPeriod.WEEK -> 7
                SpendingChartPeriod.MONTH -> 5
                SpendingChartPeriod.YEAR -> 12
            }
            for (widthDp in widthsDp) {
                val geom = computeHeatmapGridGeometry(
                    period = period,
                    columnCount = cols,
                    rowCount = rows,
                    totalWidthPx = widthDp * density,
                    density = density,
                )
                assertTrue(
                    "Block must be Tall Portrait (height > width) for $period at ${widthDp}dp",
                    geom.blockHeightPx > geom.blockWidthPx,
                )
            }
        }

        val heatmap = SpendingHeatmapCalculator.computeHeatmap(
            transactions = emptyList(),
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = LocalDate.of(2026, 12, 1),
            locale = Locale.US,
        )
        val geom = computeHeatmapGridGeometry(
            period = SpendingChartPeriod.WEEK,
            columnCount = heatmap.columns.size,
            rowCount = 7,
            totalWidthPx = 330f * density,
            density = density,
        )

        // Spacer in W1 row 0 (Mon Nov 30) returns null on tap
        val spacerRect = geom.blockRect(0, 0)
        assertNull(hitTestHeatmapGrid(spacerRect.center.x, spacerRect.center.y, geom, heatmap.columns, isDragScrub = false))

        // Active date Dec 1 in W1 row 1 returns (0, 1)
        val dec1Rect = geom.blockRect(0, 1)
        assertEquals(
            HeatmapCoord(0, 1),
            hitTestHeatmapGrid(dec1Rect.center.x, dec1Rect.center.y, geom, heatmap.columns, isDragScrub = false),
        )

        // Outside grid returns null on tap, clamps on drag-scrub
        assertNull(hitTestHeatmapGrid(0f, 0f, geom, heatmap.columns, isDragScrub = false))
        assertEquals(
            HeatmapCoord(4, 3), // Thu Dec 31 (W5 row 3)
            hitTestHeatmapGrid(
                geom.blockRect(4, 3).center.x,
                geom.blockRect(4, 3).center.y,
                geom,
                heatmap.columns,
                isDragScrub = true,
            ),
        )
    }

    @Test
    fun testHeatmapTokensAndFocusBannerContractsInSource() {
        val calcSource = readMainSource("ui/charts/SpendingHeatmapCalculator.kt")
        val sectionSource = readMainSource("ui/charts/SpendingHeatmapSection.kt")
        val cardSource = readMainSource("ui/charts/SpendingAnalyticsCard.kt")

        // Theme tokens
        assertTrue(calcSource.contains("0xFF0E0E12"))
        assertTrue(calcSource.contains("0xFF181920"))
        assertTrue(calcSource.contains("0xFF22242F"))
        assertTrue(calcSource.contains("0xFF374074"))
        assertTrue(calcSource.contains("0xFFBAC3FF"))

        // Peak rim guardrail & empty state tokens
        assertTrue(calcSource.contains("0xFF9BA8FF"))
        assertTrue(calcSource.contains("0xFF1F212C"))
        assertTrue(calcSource.contains("0xFF2B2E3E"))
        assertTrue(calcSource.contains("0xFF13141B"))
        assertTrue(calcSource.contains("0xFF2C3042"))

        // Focus Banner & drag-scrub interaction
        assertTrue(sectionSource.contains("HeatmapFocusBanner("))
        assertTrue(sectionSource.contains("Subtotal:"))
        assertTrue(sectionSource.contains("share"))
        assertTrue(sectionSource.contains("formatIndianMoney("))
        assertTrue(sectionSource.contains("awaitEachGesture"))
        assertTrue(cardSource.contains("ExpensesHeatmapSection("))
    }
}
