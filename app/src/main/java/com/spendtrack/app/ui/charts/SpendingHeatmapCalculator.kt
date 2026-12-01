package com.spendtrack.app.ui.charts

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.sqrt

/**
 * Semantic state of a single block inside the SpendWise Multi-Column Vertical Block Heatmap.
 */
enum class HeatmapCellStatus {
    /** Out-of-month calendar alignment spacer or non-existent week slot (rendered transparent). */
    SPACER,

    /** Period/date starting strictly after today with no spend yet. */
    FUTURE_UNELAPSED,

    /** Elapsed period/date with ₹0 recorded expenses. */
    ZERO_ELAPSED,

    /** Elapsed (or active) period/date with positive expenses (> ₹0). */
    ACTIVE,
}

data class HeatmapBlockCell(
    val columnIndex: Int,
    val rowIndex: Int,
    val miniLabel: String,
    val fullLabel: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val amountPaise: Long,
    val status: HeatmapCellStatus,
    val normalizedT: Float,
    val tier: Int,
    val hasPeakRim: Boolean,
    val isCurrent: Boolean,
) {
    val isSpacer: Boolean get() = status == HeatmapCellStatus.SPACER
    val isInteractive: Boolean get() = status != HeatmapCellStatus.SPACER
}

data class HeatmapColumn(
    val columnIndex: Int,
    val label: String,
    val fullLabel: String,
    val subtotalPaise: Long,
    val isCurrent: Boolean,
    val cells: List<HeatmapBlockCell>,
)

data class HeatmapCoord(
    val columnIndex: Int,
    val rowIndex: Int,
)

data class SpendingHeatmapData(
    val period: SpendingChartPeriod,
    val headerTitle: String,
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val rowLabels: List<String>,
    val columns: List<HeatmapColumn>,
    val totalExpensePaise: Long,
    val periodMaxPaise: Long,
    val peakCell: HeatmapBlockCell?,
)

data class HeatmapGridGeometry(
    val columnCount: Int,
    val rowCount: Int,
    val density: Float,
    val rowAxisWidthPx: Float,
    val colHeaderHeightPx: Float,
    val gridLeftPx: Float,
    val gridTopPx: Float,
    val colSlotWidthPx: Float,
    val blockWidthPx: Float,
    val blockHeightPx: Float,
    val rowGapPx: Float,
    val cornerRadiusPx: Float,
    val totalHeightPx: Float,
) {
    fun columnCenterX(columnIndex: Int): Float =
        gridLeftPx + columnIndex * colSlotWidthPx + colSlotWidthPx / 2f

    fun blockRect(columnIndex: Int, rowIndex: Int): Rect {
        val slotLeft = gridLeftPx + columnIndex * colSlotWidthPx
        val blockLeft = slotLeft + (colSlotWidthPx - blockWidthPx) / 2f
        val blockTop = gridTopPx + rowIndex * (blockHeightPx + rowGapPx)
        return Rect(
            left = blockLeft,
            top = blockTop,
            right = blockLeft + blockWidthPx,
            bottom = blockTop + blockHeightPx,
        )
    }

    fun columnBandRect(columnIndex: Int): Rect {
        val padX = 3f * density
        val padY = 3f * density
        val slotLeft = gridLeftPx + columnIndex * colSlotWidthPx
        val blockLeft = slotLeft + (colSlotWidthPx - blockWidthPx) / 2f
        val gridHeightPx = rowCount * blockHeightPx + (rowCount - 1).coerceAtLeast(0) * rowGapPx
        return Rect(
            left = blockLeft - padX,
            top = gridTopPx - padY,
            right = blockLeft + blockWidthPx + padX,
            bottom = gridTopPx + gridHeightPx + padY,
        )
    }
}

/**
 * Computes responsive Tall-Portrait rounded rectangle geometry for Week (4–6×7),
 * Month (12×5), and Year (5×12) vertical block grids.
 */
fun computeHeatmapGridGeometry(
    period: SpendingChartPeriod,
    columnCount: Int,
    rowCount: Int,
    totalWidthPx: Float,
    density: Float,
): HeatmapGridGeometry {
    val safeCols = columnCount.coerceAtLeast(1)
    val safeRows = rowCount.coerceAtLeast(1)
    fun dp(value: Float) = value * density

    val rowAxisWidthPx = dp(20f)
    val rowAxisGapPx = dp(6f)
    val colHeaderHeightPx = dp(20f)
    val colHeaderGapPx = dp(6f)
    val outerMarginPx = dp(5f)

    val gridLeftPx = rowAxisWidthPx + rowAxisGapPx
    val gridTopPx = colHeaderHeightPx + colHeaderGapPx
    val gridAvailWidthPx = (totalWidthPx - gridLeftPx - outerMarginPx).coerceAtLeast(dp(120f))
    val colSlotWidthPx = gridAvailWidthPx / safeCols

    val blockWidthPx: Float
    val blockHeightPx: Float
    val rowGapPx: Float
    val cornerRadiusPx: Float

    when (period) {
        SpendingChartPeriod.WEEK -> {
            blockWidthPx = (colSlotWidthPx - dp(5f)).coerceIn(dp(16f), dp(36f))
            blockHeightPx = (blockWidthPx * 1.28f).coerceAtLeast(blockWidthPx + dp(6f))
            rowGapPx = dp(4f)
            cornerRadiusPx = (blockWidthPx * 0.24f).coerceIn(dp(5f), dp(9f))
        }

        SpendingChartPeriod.MONTH -> {
            blockWidthPx = (colSlotWidthPx - dp(3f)).coerceIn(dp(10f), dp(28f))
            blockHeightPx = (blockWidthPx * 1.62f).coerceIn(dp(28f), dp(45f))
                .coerceAtLeast(blockWidthPx + dp(6f))
            rowGapPx = dp(4f)
            cornerRadiusPx = (blockWidthPx * 0.26f).coerceIn(dp(4.5f), dp(7.5f))
        }

        SpendingChartPeriod.YEAR -> {
            blockWidthPx = (colSlotWidthPx - dp(8f)).coerceIn(dp(16f), dp(26f))
            blockHeightPx = (blockWidthPx * 1.27f).coerceAtLeast(blockWidthPx + dp(5f))
            rowGapPx = dp(3.5f)
            cornerRadiusPx = (blockWidthPx * 0.25f).coerceIn(dp(5f), dp(7f))
        }
    }

    val gridHeightPx = safeRows * blockHeightPx + (safeRows - 1) * rowGapPx
    val totalHeightPx = gridTopPx + gridHeightPx + outerMarginPx

    return HeatmapGridGeometry(
        columnCount = safeCols,
        rowCount = safeRows,
        density = density,
        rowAxisWidthPx = rowAxisWidthPx,
        colHeaderHeightPx = colHeaderHeightPx,
        gridLeftPx = gridLeftPx,
        gridTopPx = gridTopPx,
        colSlotWidthPx = colSlotWidthPx,
        blockWidthPx = blockWidthPx,
        blockHeightPx = blockHeightPx,
        rowGapPx = rowGapPx,
        cornerRadiusPx = cornerRadiusPx,
        totalHeightPx = totalHeightPx,
    )
}

/**
 * Maps a pointer coordinate `(x, y)` inside the heatmap canvas to a non-spacer [HeatmapCoord].
 */
fun hitTestHeatmapGrid(
    x: Float,
    y: Float,
    geometry: HeatmapGridGeometry,
    columns: List<HeatmapColumn>,
    isDragScrub: Boolean,
): HeatmapCoord? {
    if (columns.isEmpty() || geometry.rowCount <= 0) return null
    val gridRight = geometry.gridLeftPx + geometry.colSlotWidthPx * columns.size
    val gridHeight = geometry.rowCount * geometry.blockHeightPx + (geometry.rowCount - 1) * geometry.rowGapPx
    val gridBottom = geometry.gridTopPx + gridHeight
    val rowStep = (geometry.blockHeightPx + geometry.rowGapPx).coerceAtLeast(1f)

    if (!isDragScrub) {
        val tapPad = 4f * geometry.density
        if (x < geometry.gridLeftPx - tapPad || x > gridRight + tapPad) return null
        if (y < geometry.gridTopPx - tapPad || y > gridBottom + tapPad) return null
    }

    val clampedX = x.coerceIn(geometry.gridLeftPx, (gridRight - 0.5f).coerceAtLeast(geometry.gridLeftPx))
    val clampedY = y.coerceIn(geometry.gridTopPx, (gridBottom - 0.5f).coerceAtLeast(geometry.gridTopPx))

    val colIdx = ((clampedX - geometry.gridLeftPx) / geometry.colSlotWidthPx)
        .toInt()
        .coerceIn(0, columns.lastIndex)
    val cells = columns[colIdx].cells
    if (cells.isEmpty()) return null

    val rowIdx = ((clampedY - geometry.gridTopPx) / rowStep)
        .toInt()
        .coerceIn(0, cells.lastIndex)

    return if (cells[rowIdx].isSpacer) null else HeatmapCoord(colIdx, rowIdx)
}

/**
 * SpendWise Indigo heatmap tokens, 5-tier intensity palette, WCAG luminance ink selection,
 * and Peak Rim Guardrail definitions.
 */
object SpendWiseHeatmapTokens {
    // Theme Tokens (Dark mode exact spec values)
    val CanvasDark = Color(0xFF0E0E12)
    val CardDark = Color(0xFF181920)
    val SecondaryDark = Color(0xFF22242F)
    val ActivePillDark = Color(0xFF374074)
    val PrimaryAccent = Color(0xFFBAC3FF)
    val CardBorderDark = Color(0xFF282B3A)
    val TextPrimaryDark = Color(0xFFF2F4FF)
    val TextSecondaryDark = Color(0xFFA2A8C4)

    // Light-mode adapted surfaces paired with the SpendWise Indigo hue
    val ActivePillLight = Color(0xFFDCE1FF)
    val ActivePillContentLight = Color(0xFF1F2876)
    val PrimaryAccentLight = Color(0xFF4B59C9)

    // 5-Tier Quantized SpendWise Indigo Palette (Light = Less Spent -> Dark = More Spent)
    val IndigoTiers: List<Color> = listOf(
        Color(0xFFE8ECFF), // Tier 1 (Lowest)
        Color(0xFFBAC3FF), // Tier 2
        Color(0xFF808EF7), // Tier 3
        Color(0xFF4B59C9), // Tier 4
        Color(0xFF1F2876), // Tier 5 (Highest)
    )

    // Auto WCAG luminance ink choices
    val InkDark = Color(0xFF121526)
    val InkLight = Color(0xFFF2F4FF)

    // Peak Rim Guardrail (t >= 0.85)
    const val PEAK_RIM_THRESHOLD = 0.85f
    val PeakRimColor = Color(0xFF9BA8FF)
    val PeakGlowColor = Color(0xFF9BA8FF)
    const val PEAK_GLOW_ALPHA = 0.35f

    // Empty state tokens (Dark mode spec + Light mode adaptation)
    val ZeroElapsedFillDark = Color(0xFF1F212C)
    val ZeroElapsedBorderDark = Color(0xFF2B2E3E)
    val FutureUnelapsedFillDark = Color(0xFF13141B)
    val FutureUnelapsedBorderDark = Color(0xFF2C3042)

    val ZeroElapsedFillLight = Color(0xFFECEEF6)
    val ZeroElapsedBorderLight = Color(0xFFD0D5E6)
    val FutureUnelapsedFillLight = Color(0xFFF6F7FB)
    val FutureUnelapsedBorderLight = Color(0xFFC8CEE0)

    // Subtle hairline border for Tier 1 (#E8ECFF) on light cards so low-spend blocks stay crisp
    val Tier1BorderLight = Color(0xFFC7D0F5)

    fun tierColor(tier: Int): Color = IndigoTiers[(tier - 1).coerceIn(0, IndigoTiers.lastIndex)]

    fun tierLabel(cell: HeatmapBlockCell): String = when (cell.status) {
        HeatmapCellStatus.SPACER -> ""
        HeatmapCellStatus.FUTURE_UNELAPSED -> "Future"
        HeatmapCellStatus.ZERO_ELAPSED -> "₹0 Elapsed"
        HeatmapCellStatus.ACTIVE -> when (cell.tier) {
            1 -> "Tier 1 · Low"
            2 -> "Tier 2 · Mild"
            3 -> "Tier 3 · Moderate"
            4 -> "Tier 4 · High"
            else -> "Tier 5 · Peak"
        }
    }

    /**
     * Standard WCAG 2.x contrast ratio `(L1 + 0.05) / (L2 + 0.05)` between two colors.
     */
    fun wcagContrastRatio(first: Color, second: Color): Float {
        val l1 = first.luminance()
        val l2 = second.luminance()
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    /**
     * Chooses between [InkDark] (`#121526`) and [InkLight] (`#F2F4FF`) maximizing WCAG contrast
     * against [background].
     */
    fun autoWcagInk(background: Color): Color {
        return if (wcagContrastRatio(InkDark, background) >= wcagContrastRatio(InkLight, background)) {
            InkDark
        } else {
            InkLight
        }
    }
}

/**
 * Pure calculator for the SpendWise Multi-Column Vertical Block Heatmap across Week, Month, and Year tabs.
 */
object SpendingHeatmapCalculator {

    private data class RawCell(
        val miniLabel: String,
        val fullLabel: String,
        val startEpochDay: Long,
        val endEpochDay: Long,
        val isSpacer: Boolean,
        val isFuture: Boolean,
        val isCurrent: Boolean,
        val amountPaise: Long,
    )

    private data class RawColumn(
        val label: String,
        val fullLabel: String,
        val isCurrent: Boolean,
        val cells: List<RawCell>,
    )

    fun computeHeatmap(
        transactions: List<TransactionEntity>,
        period: SpendingChartPeriod,
        offset: Int,
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): SpendingHeatmapData {
        val (headerTitle, periodStart, periodEnd, rowLabels, rawColumns) = when (period) {
            SpendingChartPeriod.WEEK -> buildWeekTabSpec(transactions, offset, today, locale)
            SpendingChartPeriod.MONTH -> buildMonthTabSpec(transactions, offset, today, locale)
            SpendingChartPeriod.YEAR -> buildYearTabSpec(transactions, offset, today, locale)
        }

        val periodMaxPaise = rawColumns
            .asSequence()
            .flatMap { it.cells.asSequence() }
            .filter { !it.isSpacer }
            .maxOfOrNull { it.amountPaise } ?: 0L

        var totalExpensePaise = 0L
        var peakCell: HeatmapBlockCell? = null

        val columns = rawColumns.mapIndexed { colIdx, rawCol ->
            var colSubtotal = 0L
            val cells = rawCol.cells.mapIndexed { rowIdx, raw ->
                val status = when {
                    raw.isSpacer -> HeatmapCellStatus.SPACER
                    raw.amountPaise > 0L -> HeatmapCellStatus.ACTIVE
                    raw.isFuture -> HeatmapCellStatus.FUTURE_UNELAPSED
                    else -> HeatmapCellStatus.ZERO_ELAPSED
                }

                val normalizedT: Float
                val tier: Int
                val hasPeakRim: Boolean
                if (status == HeatmapCellStatus.ACTIVE && periodMaxPaise > 0L) {
                    val tDouble = sqrt(raw.amountPaise.toDouble() / periodMaxPaise.toDouble()).coerceIn(0.0, 1.0)
                    normalizedT = tDouble.toFloat()
                    tier = ((tDouble * 5.0).toInt() + 1).coerceIn(1, 5)
                    hasPeakRim = normalizedT >= SpendWiseHeatmapTokens.PEAK_RIM_THRESHOLD
                } else {
                    normalizedT = 0f
                    tier = 0
                    hasPeakRim = false
                }

                if (!raw.isSpacer) {
                    colSubtotal += raw.amountPaise
                    totalExpensePaise += raw.amountPaise
                }

                val cell = HeatmapBlockCell(
                    columnIndex = colIdx,
                    rowIndex = rowIdx,
                    miniLabel = raw.miniLabel,
                    fullLabel = raw.fullLabel,
                    startEpochDay = raw.startEpochDay,
                    endEpochDay = raw.endEpochDay,
                    amountPaise = raw.amountPaise,
                    status = status,
                    normalizedT = normalizedT,
                    tier = tier,
                    hasPeakRim = hasPeakRim,
                    isCurrent = raw.isCurrent,
                )

                if (status == HeatmapCellStatus.ACTIVE &&
                    (peakCell == null || cell.amountPaise > peakCell!!.amountPaise)
                ) {
                    peakCell = cell
                }
                cell
            }

            HeatmapColumn(
                columnIndex = colIdx,
                label = rawCol.label,
                fullLabel = rawCol.fullLabel,
                subtotalPaise = colSubtotal,
                isCurrent = rawCol.isCurrent,
                cells = cells,
            )
        }

        return SpendingHeatmapData(
            period = period,
            headerTitle = headerTitle,
            periodStartEpochDay = periodStart.toEpochDay(),
            periodEndEpochDay = periodEnd.toEpochDay(),
            rowLabels = rowLabels,
            columns = columns,
            totalExpensePaise = totalExpensePaise,
            periodMaxPaise = periodMaxPaise,
            peakCell = peakCell,
        )
    }

    private data class TabBuildSpec(
        val headerTitle: String,
        val periodStart: LocalDate,
        val periodEnd: LocalDate,
        val rowLabels: List<String>,
        val columns: List<RawColumn>,
    )

    private fun aggregateDailyExpenses(
        transactions: List<TransactionEntity>,
        startEpochDay: Long,
        endEpochDay: Long,
    ): Map<Long, Long> {
        val daily = HashMap<Long, Long>()
        for (tx in transactions) {
            if (tx.isExcludedFromCalculations || tx.type != TransactionType.EXPENSE) continue
            if (tx.dateEpochDay !in startEpochDay..endEpochDay) continue
            val amount = (tx.mySharePaise ?: tx.amountPaise).coerceAtLeast(0L)
            if (amount > 0L) {
                daily[tx.dateEpochDay] = (daily[tx.dateEpochDay] ?: 0L) + amount
            }
        }
        return daily
    }

    private fun sumRange(daily: Map<Long, Long>, startEpochDay: Long, endEpochDay: Long): Long {
        var total = 0L
        var day = startEpochDay
        while (day <= endEpochDay) {
            total += daily[day] ?: 0L
            day++
        }
        return total
    }

    /**
     * Week Tab (1 Month): Calendar Grid (Mon–Sun) aligned by real calendar weekday with
     * transparent out-of-month spacers. Produces 4–6 vertical week columns (W1–W5/W6),
     * each stacking 7 vertical day blocks (Mon->Sun top->bottom).
     */
    private fun buildWeekTabSpec(
        transactions: List<TransactionEntity>,
        offset: Int,
        today: LocalDate,
        locale: Locale,
    ): TabBuildSpec {
        val targetYm = YearMonth.from(today).plusMonths(offset.toLong())
        val monthStart = targetYm.atDay(1)
        val monthEnd = targetYm.atEndOfMonth()
        val firstGridMonday = monthStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val lastGridSunday = monthEnd.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        val weekCount = ((lastGridSunday.toEpochDay() - firstGridMonday.toEpochDay() + 1L) / 7L).toInt()

        val daily = aggregateDailyExpenses(transactions, monthStart.toEpochDay(), monthEnd.toEpochDay())
        val monthShort = targetYm.month.getDisplayName(TextStyle.SHORT, locale)
        val dayFormatter = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", locale)
        val header = targetYm.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
        val rowLabels = listOf("M", "T", "W", "T", "F", "S", "S")

        val columns = (0 until weekCount).map { weekIdx ->
            val weekMonday = firstGridMonday.plusWeeks(weekIdx.toLong())
            val cells = (0..6).map { dayOffset ->
                val date = weekMonday.plusDays(dayOffset.toLong())
                val inMonth = YearMonth.from(date) == targetYm
                if (!inMonth) {
                    val epoch = date.toEpochDay()
                    RawCell(
                        miniLabel = "",
                        fullLabel = "",
                        startEpochDay = epoch,
                        endEpochDay = epoch,
                        isSpacer = true,
                        isFuture = false,
                        isCurrent = false,
                        amountPaise = 0L,
                    )
                } else {
                    val epoch = date.toEpochDay()
                    RawCell(
                        miniLabel = date.dayOfMonth.toString(),
                        fullLabel = date.format(dayFormatter),
                        startEpochDay = epoch,
                        endEpochDay = epoch,
                        isSpacer = false,
                        isFuture = date.isAfter(today),
                        isCurrent = date == today,
                        amountPaise = daily[epoch] ?: 0L,
                    )
                }
            }

            val firstInMonth = cells.first { !it.isSpacer }.let { LocalDate.ofEpochDay(it.startEpochDay) }
            val lastInMonth = cells.last { !it.isSpacer }.let { LocalDate.ofEpochDay(it.endEpochDay) }
            val colFullLabel = if (firstInMonth == lastInMonth) {
                "W${weekIdx + 1} · ${firstInMonth.dayOfMonth} $monthShort"
            } else {
                "W${weekIdx + 1} · ${firstInMonth.dayOfMonth}–${lastInMonth.dayOfMonth} $monthShort"
            }

            RawColumn(
                label = "W${weekIdx + 1}",
                fullLabel = colFullLabel,
                isCurrent = cells.any { it.isCurrent },
                cells = cells,
            )
        }

        return TabBuildSpec(
            headerTitle = header,
            periodStart = monthStart,
            periodEnd = monthEnd,
            rowLabels = rowLabels,
            columns = columns,
        )
    }

    /**
     * Month Tab (1 Indian FY Apr–Mar): 12 vertical month columns (A M J J A S O N D J F M),
     * each stacking 5 vertical week blocks (W1–W5) = 60 blocks.
     * In non-leap February (28 days), W5 is a transparent spacer to keep the 5-row structure exact.
     */
    private fun buildMonthTabSpec(
        transactions: List<TransactionEntity>,
        offset: Int,
        today: LocalDate,
        locale: Locale,
    ): TabBuildSpec {
        val currentFyStart = if (today.monthValue >= 4) today.year else today.year - 1
        val targetFyStart = currentFyStart + offset
        val targetFyEnd = targetFyStart + 1
        val end2 = (targetFyEnd % 100).toString().padStart(2, '0')
        val header = "FY $targetFyStart-$end2"

        val periodStart = LocalDate.of(targetFyStart, 4, 1)
        val periodEnd = LocalDate.of(targetFyEnd, 3, 31)
        val daily = aggregateDailyExpenses(transactions, periodStart.toEpochDay(), periodEnd.toEpochDay())

        val fyStartYm = YearMonth.of(targetFyStart, 4)
        val currentYm = YearMonth.from(today)
        val fullMonthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
        val rowLabels = listOf("W1", "W2", "W3", "W4", "W5")

        val columns = (0..11).map { monthOffset ->
            val ym = fyStartYm.plusMonths(monthOffset.toLong())
            val daysInMonth = ym.lengthOfMonth()
            val monthShort = ym.month.getDisplayName(TextStyle.SHORT, locale)
            val monthInitial = ym.month.getDisplayName(TextStyle.NARROW, locale)

            val ranges: List<Pair<Int, Int>?> = listOf(
                1 to 7,
                8 to 14,
                15 to 21,
                22 to 28,
                if (daysInMonth > 28) 29 to daysInMonth else null,
            )

            val cells = ranges.mapIndexed { weekIdx, range ->
                if (range == null) {
                    val monthEndEpoch = ym.atEndOfMonth().toEpochDay()
                    RawCell(
                        miniLabel = "",
                        fullLabel = "",
                        startEpochDay = monthEndEpoch,
                        endEpochDay = monthEndEpoch,
                        isSpacer = true,
                        isFuture = false,
                        isCurrent = false,
                        amountPaise = 0L,
                    )
                } else {
                    val (startDay, endDay) = range
                    val startDate = ym.atDay(startDay)
                    val endDate = ym.atDay(endDay)
                    val startEpoch = startDate.toEpochDay()
                    val endEpoch = endDate.toEpochDay()
                    val rangeText = if (startDay == endDay) "$startDay" else "$startDay–$endDay"
                    RawCell(
                        miniLabel = "W${weekIdx + 1}",
                        fullLabel = "W${weekIdx + 1} · $rangeText $monthShort ${ym.year}",
                        startEpochDay = startEpoch,
                        endEpochDay = endEpoch,
                        isSpacer = false,
                        isFuture = startDate.isAfter(today),
                        isCurrent = !today.isBefore(startDate) && !today.isAfter(endDate),
                        amountPaise = sumRange(daily, startEpoch, endEpoch),
                    )
                }
            }

            RawColumn(
                label = monthInitial,
                fullLabel = ym.format(fullMonthFormatter),
                isCurrent = ym == currentYm,
                cells = cells,
            )
        }

        return TabBuildSpec(
            headerTitle = header,
            periodStart = periodStart,
            periodEnd = periodEnd,
            rowLabels = rowLabels,
            columns = columns,
        )
    }

    /**
     * Year Tab (5 Indian FYs): 5 vertical FY columns (e.g. FY 22-23 to FY 26-27),
     * each stacking 12 vertical month blocks (Apr–Mar) = 60 blocks.
     */
    private fun buildYearTabSpec(
        transactions: List<TransactionEntity>,
        offset: Int,
        today: LocalDate,
        locale: Locale,
    ): TabBuildSpec {
        val currentFyStart = if (today.monthValue >= 4) today.year else today.year - 1
        val anchorFyStart = currentFyStart + (offset * 5)
        val fyStartYears = (4 downTo 0).map { anchorFyStart - it }

        val firstStart = fyStartYears.first()
        val firstEnd2 = ((firstStart + 1) % 100).toString().padStart(2, '0')
        val lastStart = fyStartYears.last()
        val lastEnd2 = ((lastStart + 1) % 100).toString().padStart(2, '0')
        val header = "FY $firstStart-$firstEnd2 to FY $lastStart-$lastEnd2"

        val periodStart = LocalDate.of(firstStart, 4, 1)
        val periodEnd = LocalDate.of(lastStart + 1, 3, 31)
        val daily = aggregateDailyExpenses(transactions, periodStart.toEpochDay(), periodEnd.toEpochDay())

        val currentYm = YearMonth.from(today)
        val fullMonthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
        val fyBase = YearMonth.of(firstStart, 4)
        val rowLabels = (0..11).map { fyBase.plusMonths(it.toLong()).month.getDisplayName(TextStyle.NARROW, locale) }

        val columns = fyStartYears.map { fyStartYear ->
            val fyEndYear = fyStartYear + 1
            val start2 = (fyStartYear % 100).toString().padStart(2, '0')
            val end2 = (fyEndYear % 100).toString().padStart(2, '0')
            val colShortLabel = "FY $start2-$end2"
            val colFullLabel = "FY $fyStartYear-$end2"
            val fyStartYm = YearMonth.of(fyStartYear, 4)

            val cells = (0..11).map { monthOffset ->
                val ym = fyStartYm.plusMonths(monthOffset.toLong())
                val startDate = ym.atDay(1)
                val endDate = ym.atEndOfMonth()
                val startEpoch = startDate.toEpochDay()
                val endEpoch = endDate.toEpochDay()
                val monthShort = ym.month.getDisplayName(TextStyle.SHORT, locale)
                RawCell(
                    miniLabel = monthShort,
                    fullLabel = "${ym.format(fullMonthFormatter)} · $colShortLabel",
                    startEpochDay = startEpoch,
                    endEpochDay = endEpoch,
                    isSpacer = false,
                    isFuture = startDate.isAfter(today),
                    isCurrent = ym == currentYm,
                    amountPaise = sumRange(daily, startEpoch, endEpoch),
                )
            }

            RawColumn(
                label = colShortLabel,
                fullLabel = colFullLabel,
                isCurrent = fyStartYear == currentFyStart,
                cells = cells,
            )
        }

        return TabBuildSpec(
            headerTitle = header,
            periodStart = periodStart,
            periodEnd = periodEnd,
            rowLabels = rowLabels,
            columns = columns,
        )
    }
}
