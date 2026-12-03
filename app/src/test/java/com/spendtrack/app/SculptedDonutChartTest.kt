package com.spendtrack.app

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.charts.CategorySplitItem
import com.spendtrack.app.ui.charts.DonutHitResult
import com.spendtrack.app.ui.charts.DonutSliceArc
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import com.spendtrack.app.ui.charts.computeSquircleDonutArcs
import com.spendtrack.app.ui.charts.computeSquircleSectorGeometry
import com.spendtrack.app.ui.charts.hitTestDonutRing
import com.spendtrack.app.ui.formatIndianMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class SculptedDonutChartTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath"),
        )
        return candidates.first { it.exists() }.readText()
    }

    private fun split(id: Long, name: String, amountPaise: Long, totalPaise: Long, index: Int): CategorySplitItem {
        val pct = (amountPaise.toDouble() / totalPaise.toDouble() * 100.0).toFloat()
        return CategorySplitItem(
            categoryId = id,
            name = name,
            amountPaise = amountPaise,
            percentage = pct,
            percentageFormatted = SpendingChartsCalculator.formatPercentExact(amountPaise, totalPaise),
            transactionCount = 1,
            colorIndex = index,
        )
    }

    private fun assertZeroSectorOverlapAndUniformParallelGaps(
        arcs: List<DonutSliceArc>,
        innerRadiusPx: Float,
        outerRadiusPx: Float,
        gapPx: Float,
        cornerRadiusPx: Float,
    ) {
        if (arcs.isEmpty()) return
        assertEquals(0f, arcs.first().startDeg, 1e-4f)
        assertEquals(360f, arcs.last().endDeg, 1e-3f)
        assertEquals(360.0, arcs.sumOf { it.sweepDeg.toDouble() }, 1e-2)

        if (arcs.size <= 1) return

        val geoms = arcs.map { arc ->
            val geom = computeSquircleSectorGeometry(
                arc = arc,
                sliceCount = arcs.size,
                centerX = 348f,
                centerY = 348f,
                innerRadius = innerRadiusPx,
                outerRadius = outerRadiusPx,
                gapPx = gapPx,
                cornerRadiusPx = cornerRadiusPx,
            )
            assertNotNull("Sector geometry for '${arc.item.name}' must be valid and non-null", geom)
            geom!!
        }

        for (i in geoms.indices) {
            val current = geoms[i]
            val next = geoms[(i + 1) % geoms.size]

            // Verify positive inner and outer sweeps and strictly positive clamped middle arcs
            assertTrue(current.innerSweepDeg > 0f)
            assertTrue(current.outerSweepDeg > 0f)
            assertTrue(current.innerMidSweepDeg > 0f)
            assertTrue(current.outerMidSweepDeg > 0f)

            // Verify adjacent outer and inner corner vertices maintain the parallel radial gap (never overlap)
            val outerGapDist = hypot(
                next.pOuterStart.x - current.pOuterEnd.x,
                next.pOuterStart.y - current.pOuterEnd.y,
            )
            val innerGapDist = hypot(
                next.pInnerStart.x - current.pInnerEnd.x,
                next.pInnerStart.y - current.pInnerEnd.y,
            )
            assertEquals("Outer radial gap must match gapPx=$gapPx", gapPx, outerGapDist, 0.25f)
            assertEquals("Inner radial gap must match gapPx=$gapPx", gapPx, innerGapDist, 0.25f)
        }
    }

    @Test
    fun testCompactCenterPillFormattingOmitsRedundantYear() {
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false),
        )
        val dec1 = LocalDate.of(2026, 12, 1) // Tuesday -> Week is 30 Nov - 6 Dec 2026

        val currentWeek = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = emptyList(),
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = dec1,
            locale = Locale.US,
        )
        assertEquals("30 Nov – 6 Dec 2026", currentWeek.headerTitle)
        assertEquals("30 Nov – 6 Dec", currentWeek.compactPillLabel)

        val twoWeeksAgo = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = emptyList(),
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = -2,
            today = dec1,
            locale = Locale.US,
        )
        assertEquals("16 Nov – 22 Nov 2026", twoWeeksAgo.headerTitle)
        assertEquals("16 Nov – 22 Nov", twoWeeksAgo.compactPillLabel)

        val monthNov = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = emptyList(),
            categories = categories,
            period = SpendingChartPeriod.MONTH,
            offset = -1,
            today = dec1,
            locale = Locale.US,
        )
        assertEquals("November 2026", monthNov.headerTitle)
        assertEquals("Nov 2026", monthNov.compactPillLabel)

        val yearFy = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = emptyList(),
            categories = categories,
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = dec1,
            locale = Locale.US,
        )
        assertEquals("FY 2026-27", yearFy.headerTitle)
        assertEquals("FY 2026-27", yearFy.compactPillLabel)
    }

    @Test
    fun testZeroOverlapAndParallelGapsAcrossOneThreeFiveAndDenseDatasets() {
        val density = 3f
        val rOuter = 104f * density
        val rInner = 80f * density
        val gapPx = 2.5f * density
        val cornerPx = 5.0f * density

        // 1-slice dataset: seamless 360° ring
        val singleArcs = computeSquircleDonutArcs(
            listOf(split(1L, "Food", 140_00L, 140_00L, 0)),
            innerRadiusPx = rInner,
            gapPx = gapPx,
        )
        assertEquals(1, singleArcs.size)
        assertEquals(360f, singleArcs[0].sweepDeg, 1e-4f)
        assertEquals("100.0%", singleArcs[0].item.percentageFormatted)

        // 3-slice dataset (Investment, Bills, Transport ~3.3%) + 3-slice with tiny <2% tail testing 10° floor
        val threeTotal = 2_015_00L
        val three = listOf(
            split(1L, "Investment", 1_100_00L, threeTotal, 0),
            split(2L, "Bills", 848_50L, threeTotal, 1),
            split(3L, "Transport", 66_50L, threeTotal, 2), // 3.3002% -> "3.3%"
        )
        assertEquals("3.3%", three[2].percentageFormatted)
        val threeArcs = computeSquircleDonutArcs(three, innerRadiusPx = rInner, gapPx = gapPx)
        assertEquals(3, threeArcs.size)
        assertTrue(threeArcs.all { it.sweepDeg >= 10.0f - 1e-3f })
        assertZeroSectorOverlapAndUniformParallelGaps(threeArcs, rInner, rOuter, gapPx, cornerPx)

        val threeTinyTotal = 10_000_00L
        val threeTiny = listOf(
            split(1L, "Investment", 6_000_00L, threeTinyTotal, 0),
            split(2L, "Bills", 3_880_00L, threeTinyTotal, 1),
            split(3L, "Transport", 120_00L, threeTinyTotal, 2), // 1.2% -> boosted to >= 10° floor
        )
        val threeTinyArcs = computeSquircleDonutArcs(threeTiny, innerRadiusPx = rInner, gapPx = gapPx)
        assertEquals(10.0f, threeTinyArcs[2].sweepDeg, 1e-3f)
        assertZeroSectorOverlapAndUniformParallelGaps(threeTinyArcs, rInner, rOuter, gapPx, cornerPx)

        // Exact 5-category breakdown summing to ₹17,919.00 -> 60.8%, 24.1%, 8.3%, 5.5%, 1.2%
        val total = 17_919_00L
        val five = listOf(
            split(1L, "Rent & Home", 10_900_00L, total, 0),
            split(2L, "Food", 4_325_00L, total, 1),
            split(3L, "Shopping", 1_490_00L, total, 2),
            split(4L, "Investment", 989_00L, total, 3),
            split(5L, "Transport", 215_00L, total, 4),
        )
        val fiveArcs = computeSquircleDonutArcs(five, innerRadiusPx = rInner, gapPx = gapPx)
        assertEquals(5, fiveArcs.size)
        assertEquals(10.0f, fiveArcs[4].sweepDeg, 1e-3f)
        assertZeroSectorOverlapAndUniformParallelGaps(fiveArcs, rInner, rOuter, gapPx, cornerPx)

        // 12-category dense breakdown with tiny tail slices
        val twelveAmounts = listOf(500L, 300L, 200L, 100L, 50L, 40L, 30L, 20L, 15L, 10L, 8L, 5L)
        val twelveTotal = twelveAmounts.sum()
        val twelve = twelveAmounts.mapIndexed { idx, amt -> split(idx + 1L, "Cat $idx", amt, twelveTotal, idx) }
        val twelveArcs = computeSquircleDonutArcs(twelve, innerRadiusPx = rInner, gapPx = gapPx)
        assertEquals(12, twelveArcs.size)
        assertTrue(twelveArcs.all { it.sweepDeg >= 10.0f - 1e-3f })
        assertZeroSectorOverlapAndUniformParallelGaps(twelveArcs, rInner, rOuter, gapPx, cornerPx)
    }

    @Test
    fun testSmallSliceLegibilityClampedSquircleCornersAndExactBigDecimalPercentages() {
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Rent & Home", isIncomeCategory = false),
            CategoryEntity(id = 2L, name = "Food", isIncomeCategory = false),
            CategoryEntity(id = 3L, name = "Shopping", isIncomeCategory = false),
            CategoryEntity(id = 4L, name = "Investment", isIncomeCategory = false),
            CategoryEntity(id = 5L, name = "Transport", isIncomeCategory = false),
        )
        val today = LocalDate.of(2026, 11, 18)
        val txs = listOf(
            TransactionEntity(id = 1L, dateEpochDay = today.toEpochDay(), description = "Rent", amountPaise = 10_900_00L, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
            TransactionEntity(id = 2L, dateEpochDay = today.toEpochDay(), description = "Food", amountPaise = 4_325_00L, categoryId = 2L, accountId = 1L, type = TransactionType.EXPENSE),
            TransactionEntity(id = 3L, dateEpochDay = today.toEpochDay(), description = "Shop", amountPaise = 1_490_00L, categoryId = 3L, accountId = 1L, type = TransactionType.EXPENSE),
            TransactionEntity(id = 4L, dateEpochDay = today.toEpochDay(), description = "SIP", amountPaise = 989_00L, categoryId = 4L, accountId = 1L, type = TransactionType.EXPENSE),
            TransactionEntity(id = 5L, dateEpochDay = today.toEpochDay(), description = "Metro", amountPaise = 215_00L, categoryId = 5L, accountId = 1L, type = TransactionType.EXPENSE),
        )

        val donutData = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = txs,
            categories = categories,
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = today,
            locale = Locale.US,
        )
        assertEquals("FY 2026-27", donutData.headerTitle)
        assertEquals("FY 2026-27", donutData.compactPillLabel)
        assertEquals(17_919_00L, donutData.expenseTotalPaise)
        assertEquals("60.8%", donutData.expenseSplits[0].percentageFormatted)
        assertEquals("24.1%", donutData.expenseSplits[1].percentageFormatted)
        assertEquals("8.3%", donutData.expenseSplits[2].percentageFormatted)
        assertEquals("5.5%", donutData.expenseSplits[3].percentageFormatted)
        assertEquals("1.2%", donutData.expenseSplits[4].percentageFormatted)

        // Exact BigDecimal HALF_UP rounding checks
        assertEquals("12.5%", SpendingChartsCalculator.formatPercentExact(1245_00L, 10_000_00L))
        assertEquals("12.4%", SpendingChartsCalculator.formatPercentExact(1244_00L, 10_000_00L))
        assertEquals("<0.1%", SpendingChartsCalculator.formatPercentExact(1_00L, 10_000_00L))
        assertEquals("0.1%", SpendingChartsCalculator.formatPercentExact(5_00L, 10_000_00L))
        assertEquals("100.0%", SpendingChartsCalculator.formatPercentExact(100_00L, 100_00L))

        val rInner = 80f
        val rOuter = 104f
        val gap = 2.5f
        val corner = 5.0f

        val arcs = computeSquircleDonutArcs(donutData.expenseSplits, innerRadiusPx = rInner, gapPx = gap)
        val investmentGeom = computeSquircleSectorGeometry(arcs[3], arcs.size, 0f, 0f, rInner, rOuter, gap, corner)!!
        val transportGeom = computeSquircleSectorGeometry(arcs[4], arcs.size, 0f, 0f, rInner, rOuter, gap, corner)!!

        // Investment 5.5% receives full 5.0dp corner radius
        assertEquals(5.0f, investmentGeom.cornerRadiusPx, 0.01f)

        // Transport 1.2% is boosted to >= 10° sweep and renders as a non-degenerate rounded-corner wedge clamped <= 42%
        val transportInnerArcLen = (rInner * Math.toRadians(transportGeom.innerSweepDeg.toDouble())).toFloat()
        assertTrue("Transport sweep must meet >= 10° floor", arcs[4].sweepDeg >= 10.0f - 1e-3f)
        assertTrue("Transport inner arc ($transportInnerArcLen dp) must remain positive and legible (> 10 dp)", transportInnerArcLen > 10.0f)
        assertTrue("Transport corner (${transportGeom.cornerRadiusPx}) must be clamped <= 42% of inner arc length", transportGeom.cornerRadiusPx <= transportInnerArcLen * 0.42f + 0.001f)
        assertTrue("Transport corner (${transportGeom.cornerRadiusPx}) must be clamped <= 42% of ring thickness", transportGeom.cornerRadiusPx <= 24f * 0.42f + 0.001f)
        assertTrue("Transport inner mid sweep must stay positive", transportGeom.innerMidSweepDeg > 0f)
        assertTrue("Transport outer mid sweep must stay positive", transportGeom.outerMidSweepDeg > 0f)

        // Even an ultra-tiny 0.1% slice produces a valid 10° squircle sector while keeping its BigDecimal label
        val tinyTotal = 10_000_00L
        val tinyArcs = computeSquircleDonutArcs(
            listOf(split(1L, "Rent", 9_990_00L, tinyTotal, 0), split(2L, "Tiny", 10_00L, tinyTotal, 1)),
            innerRadiusPx = rInner,
            gapPx = gap,
        )
        assertEquals("0.1%", tinyArcs[1].item.percentageFormatted)
        assertEquals(10.0f, tinyArcs[1].sweepDeg, 1e-3f)
        assertZeroSectorOverlapAndUniformParallelGaps(tinyArcs, rInner, rOuter, gap, corner)
    }

    @Test
    fun testZeroExpenseEmptyStateAndPolarHitTesting() {
        val today = LocalDate.of(2026, 11, 18)
        val categories = listOf(CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false))

        val emptyData = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = emptyList(),
            categories = categories,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = today,
            locale = Locale.US,
        )
        assertEquals(0L, emptyData.expenseTotalPaise)
        assertTrue(emptyData.expenseSplits.isEmpty())
        assertTrue(computeSquircleDonutArcs(emptyData.expenseSplits, innerRadiusPx = 240f, gapPx = 9f).isEmpty())
        assertEquals("₹0.00", formatIndianMoney(emptyData.expenseTotalPaise))

        val center = 348f
        val rInner = 240f
        val rOuter = 312f
        val rMid = (rInner + rOuter) / 2f
        val innerBound = 228f
        val outerBound = 348f
        val total = 17_919_00L
        val arcs = computeSquircleDonutArcs(
            splits = listOf(
                split(10L, "Rent & Home", 10_900_00L, total, 0),
                split(20L, "Food", 4_325_00L, total, 1),
                split(30L, "Shopping", 1_490_00L, total, 2),
                split(40L, "Investment", 989_00L, total, 3),
                split(50L, "Transport", 215_00L, total, 4),
            ),
            innerRadiusPx = rInner,
            gapPx = 9f,
        )

        assertEquals(DonutHitResult.CenterWell, hitTestDonutRing(center, center, center, center, innerBound, outerBound, arcs))
        assertEquals(DonutHitResult.Outside, hitTestDonutRing(0f, 0f, center, center, innerBound, outerBound, arcs))

        arcs.forEachIndexed { idx, arc ->
            val midRad = Math.toRadians((-90f + arc.midAngleDeg).toDouble())
            val tapX = (center + rMid * cos(midRad)).toFloat()
            val tapY = (center + rMid * sin(midRad)).toFloat()
            assertEquals(DonutHitResult.Slice(arc.item.categoryId, idx), hitTestDonutRing(tapX, tapY, center, center, innerBound, outerBound, arcs))
        }
    }

    @Test
    fun testOption1TightSquircleArcsUiAndCleanModeContracts() {
        val cardSource = readMainSource("ui/charts/SpendingAnalyticsCard.kt")
        val appSource = readMainSource("ui/screens/SpendingScreen.kt")

        // Option 1 + Expressive polish: Tight Squircle-Corner Arcs (24.dp thickness, 2.5.dp chord gap, 5.dp squircle corner, sculpted well + radial halo)
        assertFalse(cardSource.contains("StrokeCap.Round"))
        assertTrue(cardSource.contains("computeSquircleDonutArcs("))
        assertTrue(cardSource.contains("computeSquircleSectorGeometry("))
        assertTrue(cardSource.contains("buildSquircleSectorPath("))
        assertTrue(cardSource.contains("ringThicknessDp = 24.dp"))
        assertTrue(cardSource.contains("radialGapDp = 2.5.dp"))
        assertTrue(cardSource.contains("cornerRadiusDp = 5.dp"))
        assertTrue(cardSource.contains("quadraticTo("))
        assertTrue(cardSource.contains("Brush.radialGradient("))
        assertTrue(cardSource.contains("surfaceContainerLow"))
        assertTrue(cardSource.contains("outlineVariant"))

        // Bidirectional polar hit-testing, center morph, selective dimming, crisp low-bounce 1.035f spring scale, compact pill, haptics
        assertTrue(cardSource.contains("pointerInput(Unit)"))
        assertTrue(cardSource.contains("hitTestDonutRing("))
        assertTrue(cardSource.contains("dampingRatio = 0.85f"))
        assertTrue(cardSource.contains("stiffness = 550f"))
        assertFalse(cardSource.contains("DampingRatioMediumBouncy"))
        assertTrue(cardSource.contains("1.035f"))
        assertTrue(cardSource.contains("0.38f"))
        assertTrue(cardSource.contains("HapticFeedbackType.TextHandleMove"))
        assertTrue(cardSource.contains("DonutCenterMorph"))
        assertTrue(cardSource.contains("of total"))
        assertTrue(cardSource.contains("compactScopeLabel"))
        assertTrue(cardSource.contains("softWrap = false"))
        assertTrue(cardSource.contains("reducedFadeTransition()"))
        assertTrue(cardSource.contains("drawRoundRect("))
        assertFalse(cardSource.contains(".fillMaxWidth(animatedFraction)"))

        // Zero transaction counts anywhere
        assertFalse(cardSource.contains("1 transaction"))
        assertFalse(cardSource.contains("transactionCount} transaction"))
        assertFalse(cardSource.contains("item.transactionCount"))
        assertFalse(cardSource.contains("transactionCount}"))

        // Clean sculpted category rows (0.11f fill, 1.5.dp @ 0.38f border, 5.dp progress bar) and bottom nav clearance
        assertTrue(cardSource.contains("alpha = 0.11f"))
        assertTrue(cardSource.contains("width = 1.5.dp"))
        assertTrue(cardSource.contains(".height(5.dp)"))
        assertTrue(appSource.contains("120.dp"))
        assertTrue(appSource.contains(".navigationBarsPadding()"))
    }
}
