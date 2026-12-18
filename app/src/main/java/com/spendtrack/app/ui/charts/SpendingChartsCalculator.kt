package com.spendtrack.app.ui.charts

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.domain.checkedAddOrNull
import com.spendtrack.app.domain.checkedSubOrNull
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

enum class SpendingChartMode(val label: String) {
    EXPENSES("Expenses"),
    CATEGORIES("Categories"),
}

enum class SpendingChartPeriod(val label: String) {
    WEEK("Week"),
    MONTH("Month"),
    YEAR("Year"),
}

enum class CategorySplitSide(val label: String) {
    EXPENSES("Expenses"),
    INCOME("Income"),
}

data class CategorySplitItem(
    val categoryId: Long,
    val name: String,
    val amountPaise: Long,
    val percentage: Float,
    val percentageFormatted: String,
    val transactionCount: Int,
    val colorIndex: Int,
    val colorHex: String? = null,
)

data class BucketCategorySegment(
    val categoryId: Long,
    val amountPaise: Long,
    val colorIndex: Int,
    val colorHex: String? = null,
)

data class SpendingChartBucket(
    val label: String,
    val fullLabel: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val expensePaise: Long,
    val incomePaise: Long,
    val isAnchor: Boolean,
    val expenseSegments: List<BucketCategorySegment>,
    val incomeSegments: List<BucketCategorySegment>,
) {
    val netCashflowPaise: Long get() = incomePaise - expensePaise
}

data class SpendingAnalyticsData(
    val headerTitle: String,
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val buckets: List<SpendingChartBucket>,
    val totalExpensePaise: Long,
    val averageExpensePaise: Long,
    val peakExpensePaise: Long,
    val totalIncomePaise: Long,
    val netCashflowPaise: Long,
    val savingsRatePercent: Int?,
    val maxExpenseValue: Long,
    val maxCashflowValue: Long,
    val expenseCategorySplits: List<CategorySplitItem>,
    val incomeCategorySplits: List<CategorySplitItem>,
    val expenseColorAssignment: Map<Long, Int>,
    val incomeColorAssignment: Map<Long, Int>,
    val analyticsUnavailable: Boolean = false,
)

data class CategoryDonutData(
    val headerTitle: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val expenseTotalPaise: Long,
    val incomeTotalPaise: Long,
    val expenseSplits: List<CategorySplitItem>,
    val incomeSplits: List<CategorySplitItem>,
    val compactPillLabel: String = headerTitle,
    val expenseUnavailable: Boolean = false,
    val incomeUnavailable: Boolean = false,
)

object SpendingChartsCalculator {

    private const val FALLBACK_EXPENSE_CATEGORY_ID = -1L
    private const val FALLBACK_INCOME_CATEGORY_ID = -2L

    private data class BucketWindow(
        val label: String,
        val fullLabel: String,
        val startEpochDay: Long,
        val endEpochDay: Long,
        val isAnchor: Boolean,
    )

    internal data class CategoryTotalsAccumulator(
        var amountPaise: Long = 0L,
        var count: Int = 0,
        val name: String,
        val colorHex: String?,
        var overflow: Boolean = false,
    )

    internal data class SplitBuildResult(
        val splits: List<CategorySplitItem>,
        val totalPaise: Long,
        val isUnavailable: Boolean,
    )

    fun computeAnalytics(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        period: SpendingChartPeriod,
        offset: Int,
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
        includeRoundOffs: Boolean = true,
    ): SpendingAnalyticsData {
        val categoryMap = categories.associateBy { it.id }
        val (headerTitle, windows) = buildWindows(period = period, offset = offset, today = today, locale = locale)

        if (windows.isEmpty()) {
            val todayEpoch = today.toEpochDay()
            return SpendingAnalyticsData(
                headerTitle = headerTitle,
                periodStartEpochDay = todayEpoch,
                periodEndEpochDay = todayEpoch,
                buckets = emptyList(),
                totalExpensePaise = 0L,
                averageExpensePaise = 0L,
                peakExpensePaise = 0L,
                totalIncomePaise = 0L,
                netCashflowPaise = 0L,
                savingsRatePercent = null,
                maxExpenseValue = 1L,
                maxCashflowValue = 1L,
                expenseCategorySplits = emptyList(),
                incomeCategorySplits = emptyList(),
                expenseColorAssignment = emptyMap(),
                incomeColorAssignment = emptyMap(),
            )
        }

        val periodStart = windows.first().startEpochDay
        val periodEnd = maxOf(windows.maxOf { it.endEpochDay }, periodStart)

        val bucketExpSums = LongArray(windows.size)
        val bucketIncSums = LongArray(windows.size)
        val bucketExpByCat = Array(windows.size) { HashMap<Long, Long>() }
        val bucketIncByCat = Array(windows.size) { HashMap<Long, Long>() }
        val periodExpenseTotals = LinkedHashMap<Long, CategoryTotalsAccumulator>()
        val periodIncomeTotals = LinkedHashMap<Long, CategoryTotalsAccumulator>()
        var lastWinIdx = -1
        var anyOverflow = false

        for (tx in transactions) {
            if (tx.isExcludedFromCalculations ||
                (!includeRoundOffs && tx.isSettlementRoundoff) ||
                tx.type == TransactionType.TRANSFER
            ) continue
            val day = tx.dateEpochDay
            if (day !in periodStart..periodEnd) continue

            var winIdx = -1
            if (lastWinIdx >= 0) {
                val cached = windows[lastWinIdx]
                if (day in cached.startEpochDay..cached.endEpochDay) {
                    winIdx = lastWinIdx
                }
            }
            if (winIdx < 0) {
                for (i in windows.indices) {
                    val w = windows[i]
                    if (day in w.startEpochDay..w.endEpochDay) {
                        winIdx = i
                        lastWinIdx = i
                        break
                    }
                }
            }

            when (tx.type) {
                TransactionType.EXPENSE -> {
                    val rawAmt = tx.mySharePaise ?: tx.amountPaise
                    if (rawAmt == Long.MIN_VALUE || tx.amountPaise < 0L) {
                        anyOverflow = true
                        continue
                    }
                    val amt = rawAmt.coerceAtLeast(0L)
                    if (amt > 0L) {
                        val resolvedId = resolveCategoryId(tx.categoryId, categoryMap, isIncome = false)
                        accumulateResolvedCategoryTotal(tx.categoryId, resolvedId, categoryMap, isIncome = false, amount = amt, totals = periodExpenseTotals)
                        if (winIdx >= 0) {
                            val nextSum = checkedAddOrNull(bucketExpSums[winIdx], amt)
                            if (nextSum == null) {
                                anyOverflow = true
                            } else {
                                bucketExpSums[winIdx] = nextSum
                            }
                            val catMap = bucketExpByCat[winIdx]
                            val nextCatSum = checkedAddOrNull(catMap[resolvedId] ?: 0L, amt)
                            if (nextCatSum == null) {
                                anyOverflow = true
                            } else {
                                catMap[resolvedId] = nextCatSum
                            }
                        }
                    }
                }
                TransactionType.INCOME -> {
                    if (tx.recordAsIncome) {
                        if (tx.amountPaise < 0L) {
                            anyOverflow = true
                            continue
                        }
                        if (tx.amountPaise > 0L) {
                            val amt = tx.amountPaise
                            val resolvedId = resolveCategoryId(tx.categoryId, categoryMap, isIncome = true)
                            accumulateResolvedCategoryTotal(tx.categoryId, resolvedId, categoryMap, isIncome = true, amount = amt, totals = periodIncomeTotals)
                            if (winIdx >= 0) {
                                val nextSum = checkedAddOrNull(bucketIncSums[winIdx], amt)
                                if (nextSum == null) {
                                    anyOverflow = true
                                } else {
                                    bucketIncSums[winIdx] = nextSum
                                }
                                val catMap = bucketIncByCat[winIdx]
                                val nextCatSum = checkedAddOrNull(catMap[resolvedId] ?: 0L, amt)
                                if (nextCatSum == null) {
                                    anyOverflow = true
                                } else {
                                    catMap[resolvedId] = nextCatSum
                                }
                            }
                        }
                    }
                }
                TransactionType.TRANSFER -> Unit
            }
        }

        val expenseColorAssignment = buildColorAssignment(periodExpenseTotals)
        val incomeColorAssignment = buildColorAssignment(periodIncomeTotals)

        val expResult = toSplitItemsChecked(periodExpenseTotals, expenseColorAssignment)
        val incResult = toSplitItemsChecked(periodIncomeTotals, incomeColorAssignment)
        val expenseSplits = expResult.splits
        val incomeSplits = incResult.splits

        val buckets = windows.mapIndexed { idx, window ->
            val expenseSegments = buildBucketSegments(
                totalsByCat = bucketExpByCat[idx],
                categoryMap = categoryMap,
                colorAssignment = expenseColorAssignment,
            )
            val incomeSegments = buildBucketSegments(
                totalsByCat = bucketIncByCat[idx],
                categoryMap = categoryMap,
                colorAssignment = incomeColorAssignment,
            )

            SpendingChartBucket(
                label = window.label,
                fullLabel = window.fullLabel,
                startEpochDay = window.startEpochDay,
                endEpochDay = window.endEpochDay,
                expensePaise = bucketExpSums[idx],
                incomePaise = bucketIncSums[idx],
                isAnchor = window.isAnchor,
                expenseSegments = expenseSegments,
                incomeSegments = incomeSegments,
            )
        }

        var checkedTotalExp: Long? = 0L
        var checkedTotalInc: Long? = 0L
        for (b in buckets) {
            checkedTotalExp = checkedTotalExp?.let { checkedAddOrNull(it, b.expensePaise) }
            checkedTotalInc = checkedTotalInc?.let { checkedAddOrNull(it, b.incomePaise) }
        }
        val checkedNetCashflow = if (checkedTotalInc != null && checkedTotalExp != null) {
            checkedSubOrNull(checkedTotalInc, checkedTotalExp)
        } else null
        val isUnavailable = anyOverflow ||
            expResult.isUnavailable ||
            incResult.isUnavailable ||
            checkedTotalExp == null ||
            checkedTotalInc == null ||
            checkedNetCashflow == null

        val totalExpense = checkedTotalExp ?: 0L
        val activeBucketCount = buckets.count { it.startEpochDay <= it.endEpochDay }.coerceAtLeast(1)
        val avgExpense = if (!isUnavailable && buckets.isNotEmpty() && totalExpense > 0L) {
            BigDecimal.valueOf(totalExpense)
                .divide(BigDecimal.valueOf(activeBucketCount.toLong()), 0, RoundingMode.HALF_UP)
                .longValueExact()
        } else {
            0L
        }
        val peakExpense = if (isUnavailable) 0L else (buckets.maxOfOrNull { it.expensePaise } ?: 0L)
        val totalIncome = checkedTotalInc ?: 0L
        val netCashflow = checkedNetCashflow ?: 0L
        val savingsRatePercent = if (!isUnavailable && totalIncome > 0L) {
            ((netCashflow.toDouble() / totalIncome.toDouble()) * 100.0).roundToInt()
        } else {
            null
        }
        val maxCashflow = if (isUnavailable) {
            1L
        } else {
            max(
                buckets.maxOfOrNull { max(it.expensePaise, it.incomePaise) } ?: 0L,
                1L,
            )
        }

        return SpendingAnalyticsData(
            headerTitle = headerTitle,
            periodStartEpochDay = periodStart,
            periodEndEpochDay = periodEnd,
            buckets = buckets,
            totalExpensePaise = totalExpense,
            averageExpensePaise = avgExpense,
            peakExpensePaise = peakExpense,
            totalIncomePaise = totalIncome,
            netCashflowPaise = netCashflow,
            savingsRatePercent = savingsRatePercent,
            maxExpenseValue = max(peakExpense, 1L),
            maxCashflowValue = maxCashflow,
            expenseCategorySplits = if (expResult.isUnavailable || isUnavailable) emptyList() else expenseSplits,
            incomeCategorySplits = if (incResult.isUnavailable || isUnavailable) emptyList() else incomeSplits,
            expenseColorAssignment = expenseColorAssignment,
            incomeColorAssignment = incomeColorAssignment,
            analyticsUnavailable = isUnavailable,
        )
    }

    fun computeCategorySplitsForRange(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        startEpochDay: Long,
        endEpochDay: Long,
        isIncome: Boolean,
        colorAssignment: Map<Long, Int> = emptyMap(),
        includeRoundOffs: Boolean = true,
    ): List<CategorySplitItem> {
        val categoryMap = categories.associateBy { it.id }
        val totals = LinkedHashMap<Long, CategoryTotalsAccumulator>()
        for (tx in transactions) {
            if (tx.isExcludedFromCalculations ||
                (!includeRoundOffs && tx.isSettlementRoundoff) ||
                tx.type == TransactionType.TRANSFER ||
                tx.dateEpochDay !in startEpochDay..endEpochDay
            ) continue
            accumulateTransactionForCategoryTotals(tx, categoryMap, isIncome, totals)
        }
        return toSplitItems(totals, colorAssignment.ifEmpty { null })
    }

    /**
     * Decoupled timeframe calculation for the Categories donut chart:
     * - WEEK: single Monday-Sunday week (step = 1 week)
     * - MONTH: single calendar month (step = 1 month)
     * - YEAR: single Indian financial year 1 Apr - 31 Mar (step = 1 FY)
     */
    internal data class PeriodBounds(
        val headerTitle: String,
        val compactPillLabel: String,
        val startDate: LocalDate,
        val endDate: LocalDate,
    )

    internal fun resolveCategoryDonutPeriodBounds(
        period: SpendingChartPeriod,
        offset: Int,
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): PeriodBounds {
        val (headerTitle, startDate, endDate) = when (period) {
            SpendingChartPeriod.WEEK -> {
                val baseMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val start = baseMonday.plusWeeks(offset.toLong())
                val end = start.plusDays(6)
                val startMonth = start.month.getDisplayName(TextStyle.SHORT, locale)
                val endMonth = end.month.getDisplayName(TextStyle.SHORT, locale)
                val title = if (start.year == end.year) {
                    "${start.dayOfMonth} $startMonth – ${end.dayOfMonth} $endMonth ${end.year}"
                } else {
                    "${start.dayOfMonth} $startMonth ${start.year} – ${end.dayOfMonth} $endMonth ${end.year}"
                }
                Triple(title, start, end)
            }

            SpendingChartPeriod.MONTH -> {
                val targetYm = YearMonth.from(today).plusMonths(offset.toLong())
                val title = targetYm.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
                Triple(title, targetYm.atDay(1), targetYm.atEndOfMonth())
            }

            SpendingChartPeriod.YEAR -> {
                val currentFyStart = if (today.monthValue >= 4) today.year else today.year - 1
                val targetFyStart = currentFyStart + offset
                val targetFyEnd = targetFyStart + 1
                val end2 = (targetFyEnd % 100).toString().padStart(2, '0')
                val title = "FY $targetFyStart-$end2"
                Triple(title, LocalDate.of(targetFyStart, 4, 1), LocalDate.of(targetFyEnd, 3, 31))
            }
        }
        val compactPillLabel = formatCompactCenterPillLabel(
            period = period,
            startDate = startDate,
            endDate = endDate,
            locale = locale,
        )
        return PeriodBounds(
            headerTitle = headerTitle,
            compactPillLabel = compactPillLabel,
            startDate = startDate,
            endDate = endDate,
        )
    }

    fun computeCategoryDonutData(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        period: SpendingChartPeriod,
        offset: Int,
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
        includeRoundOffs: Boolean = true,
    ): CategoryDonutData {
        val bounds = resolveCategoryDonutPeriodBounds(
            period = period,
            offset = offset,
            today = today,
            locale = locale,
        )
        val headerTitle = bounds.headerTitle
        val startDate = bounds.startDate
        val endDate = bounds.endDate
        val compactPillLabel = bounds.compactPillLabel

        val startEpoch = startDate.toEpochDay()
        val endEpoch = endDate.toEpochDay()
        val categoryMap = categories.associateBy { it.id }
        val expenseTotals = LinkedHashMap<Long, CategoryTotalsAccumulator>()
        val incomeTotals = LinkedHashMap<Long, CategoryTotalsAccumulator>()
        for (tx in transactions) {
            if (tx.isExcludedFromCalculations ||
                (!includeRoundOffs && tx.isSettlementRoundoff) ||
                tx.type == TransactionType.TRANSFER ||
                tx.dateEpochDay !in startEpoch..endEpoch
            ) continue
            if (tx.type == TransactionType.EXPENSE) {
                accumulateTransactionForCategoryTotals(tx, categoryMap, isIncome = false, totals = expenseTotals)
            } else if (tx.type == TransactionType.INCOME && tx.recordAsIncome) {
                accumulateTransactionForCategoryTotals(tx, categoryMap, isIncome = true, totals = incomeTotals)
            }
        }
        val expResult = toSplitItemsChecked(expenseTotals, colorAssignment = null)
        val incResult = toSplitItemsChecked(incomeTotals, colorAssignment = null)

        return CategoryDonutData(
            headerTitle = headerTitle,
            startEpochDay = startEpoch,
            endEpochDay = endEpoch,
            expenseTotalPaise = expResult.totalPaise,
            incomeTotalPaise = incResult.totalPaise,
            expenseSplits = expResult.splits,
            incomeSplits = incResult.splits,
            compactPillLabel = compactPillLabel,
            expenseUnavailable = expResult.isUnavailable,
            incomeUnavailable = incResult.isUnavailable,
        )
    }

    /**
     * Compact date pill label for the donut inner ring well, omitting redundant year info
     * already shown in the period header above so week ranges never truncate or ellipsize.
     */
    fun formatCompactCenterPillLabel(
        period: SpendingChartPeriod,
        startDate: LocalDate,
        endDate: LocalDate,
        locale: Locale = Locale.getDefault(),
    ): String = when (period) {
        SpendingChartPeriod.WEEK -> {
            val startMonth = startDate.month.getDisplayName(TextStyle.SHORT, locale)
            val endMonth = endDate.month.getDisplayName(TextStyle.SHORT, locale)
            "${startDate.dayOfMonth} $startMonth – ${endDate.dayOfMonth} $endMonth"
        }

        SpendingChartPeriod.MONTH -> {
            val monthShort = startDate.month.getDisplayName(TextStyle.SHORT, locale)
            "$monthShort ${startDate.year}"
        }

        SpendingChartPeriod.YEAR -> {
            val end2 = (endDate.year % 100).toString().padStart(2, '0')
            "FY ${startDate.year}-$end2"
        }
    }

    fun formatPercent(pct: Float): String {
        return when {
            pct >= 99.95f -> "100%"
            pct > 0f && pct < 0.1f -> "<0.1%"
            abs(pct - pct.roundToInt().toFloat()) < 0.05f -> "${pct.roundToInt()}%"
            else -> String.format(Locale.US, "%.1f%%", pct)
        }
    }

    /**
     * Exact BigDecimal percentage formatting rounded HALF_UP to 1 decimal place.
     * Returns "<0.1%" for strictly positive amounts below 0.05%.
     */
    fun formatPercentExact(amountPaise: Long, totalPaise: Long): String {
        if (amountPaise <= 0L || totalPaise <= 0L) return "0.0%"
        val amt = BigDecimal.valueOf(amountPaise)
        val tot = BigDecimal.valueOf(totalPaise)
        if (amt.multiply(BigDecimal(2000)) < tot) return "<0.1%"
        val rounded = amt.multiply(BigDecimal(100)).divide(tot, 1, RoundingMode.HALF_UP)
        return "${rounded.toPlainString()}%"
    }

    fun formatCompactAxisMoney(paise: Long): String {
        val rupees = paise / 100.0
        return when {
            rupees >= 10_000_000.0 -> {
                val crores = rupees / 10_000_000.0
                if (abs(crores - kotlin.math.round(crores)) < 0.05) {
                    "₹" + String.format(Locale.US, "%.0fCr", kotlin.math.round(crores))
                } else {
                    "₹" + String.format(Locale.US, "%.1fCr", crores)
                }
            }
            rupees >= 100_000.0 -> {
                val lakhs = rupees / 100_000.0
                if (abs(lakhs - kotlin.math.round(lakhs)) < 0.05) {
                    "₹" + String.format(Locale.US, "%.0fL", kotlin.math.round(lakhs))
                } else {
                    "₹" + String.format(Locale.US, "%.1fL", lakhs)
                }
            }
            rupees >= 1_000.0 -> {
                val thousands = rupees / 1_000.0
                if (thousands >= 10.0 || abs(thousands - kotlin.math.round(thousands)) < 0.05) {
                    "₹" + String.format(Locale.US, "%.0fK", kotlin.math.round(thousands))
                } else {
                    "₹" + String.format(Locale.US, "%.1fK", thousands)
                }
            }
            rupees >= 1.0 || rupees == 0.0 -> "₹" + String.format(Locale.US, "%.0f", kotlin.math.round(rupees))
            else -> "₹" + String.format(Locale.US, "%.2f", rupees)
        }
    }

    private fun buildWindows(
        period: SpendingChartPeriod,
        offset: Int,
        today: LocalDate,
        locale: Locale,
    ): Pair<String, List<BucketWindow>> {
        return when (period) {
            SpendingChartPeriod.WEEK -> {
                val targetYm = YearMonth.from(today).plusMonths(offset.toLong())
                val daysInMonth = targetYm.lengthOfMonth()
                val mmmLocale = if (locale.language == Locale.ENGLISH.language) Locale.US else locale
                val monthShort = targetYm.month.getDisplayName(TextStyle.SHORT, mmmLocale)
                val weekRanges: List<Pair<Int, Int>?> = listOf(
                    1 to 7,
                    8 to 14,
                    15 to 21,
                    22 to 28,
                    if (daysInMonth > 28) 29 to daysInMonth else null,
                )
                val monthEndEpoch = targetYm.atEndOfMonth().toEpochDay()
                val windows = weekRanges.mapIndexed { idx, range ->
                    val wNum = idx + 1
                    if (range == null) {
                        BucketWindow(
                            label = "W$wNum",
                            fullLabel = "Week $wNum · $monthShort ${targetYm.year}",
                            startEpochDay = monthEndEpoch + 1L,
                            endEpochDay = monthEndEpoch,
                            isAnchor = false,
                        )
                    } else {
                        val (startDay, endDay) = range
                        val isAnchor = today.year == targetYm.year &&
                            today.month == targetYm.month &&
                            today.dayOfMonth in startDay..endDay
                        val daySpan = if (startDay == endDay) "$startDay" else "$startDay–$endDay"
                        BucketWindow(
                            label = "W$wNum",
                            fullLabel = "Week $wNum ($daySpan $monthShort)",
                            startEpochDay = targetYm.atDay(startDay).toEpochDay(),
                            endEpochDay = targetYm.atDay(endDay).toEpochDay(),
                            isAnchor = isAnchor,
                        )
                    }
                }
                val header = targetYm.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
                header to windows
            }

            SpendingChartPeriod.MONTH -> {
                val currentFyStart = if (today.monthValue >= 4) today.year else today.year - 1
                val targetFyStart = currentFyStart + offset
                val targetFyEnd = targetFyStart + 1
                val currentYm = YearMonth.from(today)
                val mmmLocale = if (locale.language == Locale.ENGLISH.language) Locale.US else locale
                val fullMonthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
                val fyStartYm = YearMonth.of(targetFyStart, 4)
                val windows = (0..11).map { monthOffset ->
                    val ym = fyStartYm.plusMonths(monthOffset.toLong())
                    BucketWindow(
                        label = ym.month.getDisplayName(TextStyle.SHORT, mmmLocale),
                        fullLabel = ym.format(fullMonthFormatter),
                        startEpochDay = ym.atDay(1).toEpochDay(),
                        endEpochDay = ym.atEndOfMonth().toEpochDay(),
                        isAnchor = ym == currentYm,
                    )
                }
                val end2 = (targetFyEnd % 100).toString().padStart(2, '0')
                "FY $targetFyStart-$end2" to windows
            }

            SpendingChartPeriod.YEAR -> {
                val currentFyStart = if (today.monthValue >= 4) today.year else today.year - 1
                val anchorFyStart = currentFyStart + (offset * 5)
                val fyStartYears = (4 downTo 0).map { anchorFyStart - it }
                val windows = fyStartYears.map { fyStartYear ->
                    val fyEndYear = fyStartYear + 1
                    val start2 = (fyStartYear % 100).toString().padStart(2, '0')
                    val end2 = (fyEndYear % 100).toString().padStart(2, '0')
                    BucketWindow(
                        label = "FY $start2-$end2",
                        fullLabel = "FY $fyStartYear-$end2",
                        startEpochDay = LocalDate.of(fyStartYear, 4, 1).toEpochDay(),
                        endEpochDay = LocalDate.of(fyEndYear, 3, 31).toEpochDay(),
                        isAnchor = fyStartYear == currentFyStart,
                    )
                }
                val firstStart = fyStartYears.first()
                val firstEnd2 = ((firstStart + 1) % 100).toString().padStart(2, '0')
                val lastStart = fyStartYears.last()
                val lastEnd2 = ((lastStart + 1) % 100).toString().padStart(2, '0')
                val header = "FY $firstStart-$firstEnd2 to FY $lastStart-$lastEnd2"
                header to windows
            }
        }
    }

    private fun resolveCategoryId(
        rawCategoryId: Long,
        categoryMap: Map<Long, CategoryEntity>,
        isIncome: Boolean,
    ): Long {
        return if (categoryMap.containsKey(rawCategoryId)) {
            rawCategoryId
        } else if (isIncome) {
            FALLBACK_INCOME_CATEGORY_ID
        } else {
            FALLBACK_EXPENSE_CATEGORY_ID
        }
    }

    private fun accumulateResolvedCategoryTotal(
        rawCategoryId: Long,
        resolvedId: Long,
        categoryMap: Map<Long, CategoryEntity>,
        isIncome: Boolean,
        amount: Long,
        totals: MutableMap<Long, CategoryTotalsAccumulator>,
    ) {
        val resolvedCat = categoryMap[rawCategoryId]
        val fallbackName = if (isIncome) "Transfer" else "Other"
        val acc = totals.getOrPut(resolvedId) {
            CategoryTotalsAccumulator(
                name = resolvedCat?.name ?: fallbackName,
                colorHex = resolvedCat?.colorHex,
            )
        }
        val next = checkedAddOrNull(acc.amountPaise, amount)
        if (next == null) {
            acc.overflow = true
        } else {
            acc.amountPaise = next
        }
        acc.count += 1
    }

    internal fun accumulateTransactionForCategoryTotals(
        tx: TransactionEntity,
        categoryMap: Map<Long, CategoryEntity>,
        isIncome: Boolean,
        totals: MutableMap<Long, CategoryTotalsAccumulator>,
    ) {
        val matchesType = if (isIncome) {
            tx.type == TransactionType.INCOME && tx.recordAsIncome
        } else {
            tx.type == TransactionType.EXPENSE
        }
        if (!matchesType) return

        val rawAmount = if (isIncome) tx.amountPaise else (tx.mySharePaise ?: tx.amountPaise)
        if (rawAmount == Long.MIN_VALUE || tx.amountPaise < 0L) {
            val resolvedId = resolveCategoryId(tx.categoryId, categoryMap, isIncome)
            val resolvedCat = categoryMap[tx.categoryId]
            val fallbackName = if (isIncome) "Transfer" else "Other"
            val acc = totals.getOrPut(resolvedId) {
                CategoryTotalsAccumulator(
                    name = resolvedCat?.name ?: fallbackName,
                    colorHex = resolvedCat?.colorHex,
                )
            }
            acc.overflow = true
            acc.count += 1
            return
        }
        if (rawAmount <= 0L) return

        val resolvedId = resolveCategoryId(tx.categoryId, categoryMap, isIncome)
        accumulateResolvedCategoryTotal(tx.categoryId, resolvedId, categoryMap, isIncome, rawAmount, totals)
    }

    internal fun buildColorAssignment(totals: Map<Long, CategoryTotalsAccumulator>): Map<Long, Int> {
        val sortedIds = totals.entries
            .sortedWith(
                compareByDescending<Map.Entry<Long, CategoryTotalsAccumulator>> { it.value.amountPaise }
                    .thenBy { it.value.name.lowercase(Locale.ROOT) },
            )
            .map { it.key }
        return sortedIds.withIndex().associate { (index, id) -> id to index }
    }

    internal fun toSplitItems(
        totals: Map<Long, CategoryTotalsAccumulator>,
        colorAssignment: Map<Long, Int>?,
    ): List<CategorySplitItem> = toSplitItemsChecked(totals, colorAssignment).splits

    internal fun toSplitItemsChecked(
        totals: Map<Long, CategoryTotalsAccumulator>,
        colorAssignment: Map<Long, Int>?,
    ): SplitBuildResult {
        if (totals.isEmpty()) return SplitBuildResult(emptyList(), 0L, isUnavailable = false)
        if (totals.values.any { it.overflow }) {
            return SplitBuildResult(emptyList(), 0L, isUnavailable = true)
        }
        val positiveEntries = totals.entries
            .filter { it.value.amountPaise > 0L }
            .sortedWith(
                compareByDescending<Map.Entry<Long, CategoryTotalsAccumulator>> { it.value.amountPaise }
                    .thenBy { it.value.name.lowercase(Locale.ROOT) },
            )
        var total = 0L
        for (entry in positiveEntries) {
            total = checkedAddOrNull(total, entry.value.amountPaise)
                ?: return SplitBuildResult(emptyList(), 0L, isUnavailable = true)
        }
        if (total <= 0L) return SplitBuildResult(emptyList(), 0L, isUnavailable = false)

        val items = positiveEntries.mapIndexed { fallbackIdx, (catId, acc) ->
            val pct = (acc.amountPaise.toDouble() / total.toDouble() * 100.0).toFloat()
            CategorySplitItem(
                categoryId = catId,
                name = acc.name,
                amountPaise = acc.amountPaise,
                percentage = pct,
                percentageFormatted = formatPercentExact(acc.amountPaise, total),
                transactionCount = acc.count,
                colorIndex = colorAssignment?.get(catId) ?: fallbackIdx,
                colorHex = acc.colorHex,
            )
        }
        return SplitBuildResult(items, total, isUnavailable = false)
    }

    private fun buildBucketSegments(
        totalsByCat: Map<Long, Long>,
        categoryMap: Map<Long, CategoryEntity>,
        colorAssignment: Map<Long, Int>,
    ): List<BucketCategorySegment> {
        return totalsByCat.entries
            .filter { it.value > 0L }
            .sortedBy { colorAssignment[it.key] ?: Int.MAX_VALUE }
            .mapIndexed { idx, (catId, amt) ->
                BucketCategorySegment(
                    categoryId = catId,
                    amountPaise = amt,
                    colorIndex = colorAssignment[catId] ?: idx,
                    colorHex = categoryMap[catId]?.colorHex,
                )
            }
    }
}

data class Point2D(val x: Float, val y: Float)

data class DonutSliceArc(
    val item: CategorySplitItem,
    val startDeg: Float,
    val sweepDeg: Float,
) {
    val endDeg: Float get() = startDeg + sweepDeg
    val midAngleDeg: Float get() = startDeg + sweepDeg / 2f
}

data class SquircleSectorGeometry(
    val arc: DonutSliceArc,
    val centerX: Float,
    val centerY: Float,
    val innerRadius: Float,
    val outerRadius: Float,
    val outerStartDeg: Float,
    val outerSweepDeg: Float,
    val innerStartDeg: Float,
    val innerSweepDeg: Float,
    val cornerRadiusPx: Float,
    val outerCornerDeg: Float,
    val innerCornerDeg: Float,
    val pOuterStart: Point2D,
    val pOuterEnd: Point2D,
    val pInnerEnd: Point2D,
    val pInnerStart: Point2D,
    val pStartWallOuter: Point2D,
    val pStartWallInner: Point2D,
    val pEndWallOuter: Point2D,
    val pEndWallInner: Point2D,
    val pOuterArcStart: Point2D,
    val pInnerArcEnd: Point2D,
) {
    val outerEndDeg: Float get() = outerStartDeg + outerSweepDeg
    val innerEndDeg: Float get() = innerStartDeg + innerSweepDeg
    val outerMidSweepDeg: Float get() = (outerSweepDeg - 2f * outerCornerDeg).coerceAtLeast(0.01f)
    val innerMidSweepDeg: Float get() = (innerSweepDeg - 2f * innerCornerDeg).coerceAtLeast(0.01f)
}

sealed interface DonutHitResult {
    data object CenterWell : DonutHitResult
    data class Slice(val categoryId: Long, val index: Int) : DonutHitResult
    data object Outside : DonutHitResult
}

/**
 * Computes contiguous 360° angular slots for Option 1 (Tight Squircle-Corner Arcs).
 *
 * Guarantees every positive slice has a legible angular span (at least enough room for the
 * uniform parallel inner radial gap plus a non-degenerate inner arc) via proportional
 * water-filling trimming without altering exact BigDecimal percentage labels.
 */
fun computeSquircleDonutArcs(
    splits: List<CategorySplitItem>,
    innerRadiusPx: Float,
    gapPx: Float,
    minLegibleSweepDeg: Float = 10.0f,
): List<DonutSliceArc> {
    val positiveSplits = splits.filter { it.amountPaise > 0L }
    if (positiveSplits.isEmpty()) return emptyList()

    if (positiveSplits.size == 1) {
        return listOf(
            DonutSliceArc(
                item = positiveSplits[0],
                startDeg = 0f,
                sweepDeg = 360f,
            ),
        )
    }

    val n = positiveSplits.size
    val twoHalfGapInnerDeg = if (innerRadiusPx > 0f && gapPx > 0f) {
        (2.0 * Math.toDegrees(asin(((gapPx / 2f) / innerRadiusPx).coerceIn(0f, 0.99f).toDouble()))).toFloat()
    } else {
        0f
    }
    val requiredFloor = maxOf(minLegibleSweepDeg.coerceAtLeast(0.5f), twoHalfGapInnerDeg + 1.8f)
    val effectiveFloorDeg = minOf(requiredFloor, 360f / n)

    val totalPaise = positiveSplits.sumOf { it.amountPaise }.coerceAtLeast(1L)
    val sweeps = FloatArray(n) { i ->
        ((positiveSplits[i].amountPaise.toDouble() / totalPaise.toDouble()) * 360.0).toFloat()
    }

    while (true) {
        var deficit = 0f
        var excessPool = 0f
        var hasUnderFloor = false
        for (i in 0 until n) {
            if (sweeps[i] < effectiveFloorDeg - 1e-4f) {
                hasUnderFloor = true
                deficit += (effectiveFloorDeg - sweeps[i])
            } else if (sweeps[i] > effectiveFloorDeg + 1e-4f) {
                excessPool += (sweeps[i] - effectiveFloorDeg)
            }
        }
        if (!hasUnderFloor || excessPool <= 1e-5f) break

        val trimRatio = (deficit / excessPool).coerceIn(0f, 1f)
        for (i in 0 until n) {
            if (sweeps[i] < effectiveFloorDeg) {
                sweeps[i] = effectiveFloorDeg
            } else if (sweeps[i] > effectiveFloorDeg) {
                sweeps[i] -= (sweeps[i] - effectiveFloorDeg) * trimRatio
            }
        }
    }

    var cursor = 0f
    return positiveSplits.mapIndexed { idx, item ->
        val start = cursor
        val sweep = if (idx == positiveSplits.lastIndex) {
            (360f - cursor).coerceAtLeast(0.5f)
        } else {
            sweeps[idx].coerceAtLeast(0.5f)
        }
        cursor += sweep
        DonutSliceArc(
            item = item,
            startDeg = start,
            sweepDeg = sweep,
        )
    }
}

private fun pointOnCircle2D(centerX: Float, centerY: Float, radius: Float, angleDeg: Float): Point2D {
    val rad = Math.toRadians(angleDeg.toDouble())
    return Point2D(
        x = centerX + (radius * cos(rad)).toFloat(),
        y = centerY + (radius * sin(rad)).toFloat(),
    )
}

/**
 * Computes the closed annular sector geometry with parallel uniform [gapPx] radial gaps
 * (`halfGapOuterDeg`, `halfGapInnerDeg`) and all 4 corners softened by [cornerRadiusPx]
 * clamped safely to `<= 42%` of inner arc length and ring thickness.
 *
 * Returns `null` when the slice should be rendered as a complete 360° circle or is not yet wide
 * enough during entrance animation to form a valid non-inverted inner arc.
 */
fun computeSquircleSectorGeometry(
    arc: DonutSliceArc,
    sliceCount: Int,
    centerX: Float,
    centerY: Float,
    innerRadius: Float,
    outerRadius: Float,
    gapPx: Float,
    cornerRadiusPx: Float,
    visibleSlotSweepDeg: Float = arc.sweepDeg,
): SquircleSectorGeometry? {
    if (innerRadius <= 0f || outerRadius <= innerRadius || visibleSlotSweepDeg <= 0.1f) return null
    if (sliceCount <= 1 && visibleSlotSweepDeg >= 359.99f) return null

    val halfGapOuterDeg = if (sliceCount > 1 && outerRadius > 0f && gapPx > 0f) {
        Math.toDegrees(asin(((gapPx / 2f) / outerRadius).coerceIn(0f, 0.99f).toDouble())).toFloat()
    } else {
        0f
    }
    val halfGapInnerDeg = if (sliceCount > 1 && innerRadius > 0f && gapPx > 0f) {
        Math.toDegrees(asin(((gapPx / 2f) / innerRadius).coerceIn(0f, 0.99f).toDouble())).toFloat()
    } else {
        0f
    }

    val slotStartCanvas = -90f + arc.startDeg
    val slotEndCanvas = slotStartCanvas + visibleSlotSweepDeg
    val outerStartDeg = slotStartCanvas + halfGapOuterDeg
    val outerEndDeg = slotEndCanvas - halfGapOuterDeg
    val innerStartDeg = slotStartCanvas + halfGapInnerDeg
    val innerEndDeg = slotEndCanvas - halfGapInnerDeg

    val outerSweepDeg = outerEndDeg - outerStartDeg
    val innerSweepDeg = innerEndDeg - innerStartDeg
    if (innerSweepDeg <= 0.1f || outerSweepDeg <= 0.1f) return null

    val thickness = outerRadius - innerRadius
    val innerArcLen = (innerRadius * Math.toRadians(innerSweepDeg.toDouble())).toFloat()
    val maxCorner = minOf(innerArcLen * 0.42f, thickness * 0.42f).coerceAtLeast(0f)
    val clampedCorner = cornerRadiusPx.coerceIn(0f, maxCorner)

    val outerCornerDeg = Math.toDegrees((clampedCorner / outerRadius).toDouble()).toFloat()
    val innerCornerDeg = Math.toDegrees((clampedCorner / innerRadius).toDouble()).toFloat()

    val pOuterStart = pointOnCircle2D(centerX, centerY, outerRadius, outerStartDeg)
    val pOuterEnd = pointOnCircle2D(centerX, centerY, outerRadius, outerEndDeg)
    val pInnerEnd = pointOnCircle2D(centerX, centerY, innerRadius, innerEndDeg)
    val pInnerStart = pointOnCircle2D(centerX, centerY, innerRadius, innerStartDeg)

    val dxS = pOuterStart.x - pInnerStart.x
    val dyS = pOuterStart.y - pInnerStart.y
    val lenS = hypot(dxS, dyS).coerceAtLeast(1f)
    val uxS = dxS / lenS
    val uyS = dyS / lenS
    val pStartWallOuter = Point2D(pOuterStart.x - uxS * clampedCorner, pOuterStart.y - uyS * clampedCorner)
    val pStartWallInner = Point2D(pInnerStart.x + uxS * clampedCorner, pInnerStart.y + uyS * clampedCorner)

    val dxE = pOuterEnd.x - pInnerEnd.x
    val dyE = pOuterEnd.y - pInnerEnd.y
    val lenE = hypot(dxE, dyE).coerceAtLeast(1f)
    val uxE = dxE / lenE
    val uyE = dyE / lenE
    val pEndWallOuter = Point2D(pOuterEnd.x - uxE * clampedCorner, pOuterEnd.y - uyE * clampedCorner)
    val pEndWallInner = Point2D(pInnerEnd.x + uxE * clampedCorner, pInnerEnd.y + uyE * clampedCorner)

    val pOuterArcStart = pointOnCircle2D(centerX, centerY, outerRadius, outerStartDeg + outerCornerDeg)
    val pInnerArcEnd = pointOnCircle2D(centerX, centerY, innerRadius, innerEndDeg - innerCornerDeg)

    return SquircleSectorGeometry(
        arc = arc,
        centerX = centerX,
        centerY = centerY,
        innerRadius = innerRadius,
        outerRadius = outerRadius,
        outerStartDeg = outerStartDeg,
        outerSweepDeg = outerSweepDeg,
        innerStartDeg = innerStartDeg,
        innerSweepDeg = innerSweepDeg,
        cornerRadiusPx = clampedCorner,
        outerCornerDeg = outerCornerDeg,
        innerCornerDeg = innerCornerDeg,
        pOuterStart = pOuterStart,
        pOuterEnd = pOuterEnd,
        pInnerEnd = pInnerEnd,
        pInnerStart = pInnerStart,
        pStartWallOuter = pStartWallOuter,
        pStartWallInner = pStartWallInner,
        pEndWallOuter = pEndWallOuter,
        pEndWallInner = pEndWallInner,
        pOuterArcStart = pOuterArcStart,
        pInnerArcEnd = pInnerArcEnd,
    )
}

private const val TINY_SLICE_SLOP_THRESHOLD_DEG = 22f
private const val MAX_TINY_SLICE_SLOP_DEG = 7f

private fun shortestCircularDistanceDeg(aDeg: Float, bDeg: Float): Float {
    val diff = ((aDeg - bDeg) % 360f + 360f) % 360f
    return if (diff > 180f) 360f - diff else diff
}

private fun distanceToArcEdgeDeg(angleDeg: Float, arc: DonutSliceArc): Float {
    val normStart = ((arc.startDeg % 360f) + 360f) % 360f
    val rel = ((angleDeg - normStart) % 360f + 360f) % 360f
    if (rel <= arc.sweepDeg) return 0f
    return minOf(
        shortestCircularDistanceDeg(angleDeg, arc.startDeg),
        shortestCircularDistanceDeg(angleDeg, arc.endDeg),
    )
}

/**
 * Polar coordinate hit-testing (`atan2` + radial ring bounds) returning [DonutHitResult.CenterWell]
 * inside [innerRadiusPx], [DonutHitResult.Slice] inside the ring band, or [DonutHitResult.Outside].
 *
 * Small visual arcs (`sweepDeg < 22°`) receive expanded angular hit-slop up to 7° so tiny slices
 * next to dominant categories can still be tapped reliably without distorting rendered proportions.
 */
fun hitTestDonutRing(
    tapX: Float,
    tapY: Float,
    centerX: Float,
    centerY: Float,
    innerRadiusPx: Float,
    outerRadiusPx: Float,
    arcs: List<DonutSliceArc>,
): DonutHitResult {
    val dx = tapX - centerX
    val dy = tapY - centerY
    val dist = hypot(dx, dy)
    if (dist < innerRadiusPx) return DonutHitResult.CenterWell
    if (dist > outerRadiusPx || arcs.isEmpty()) return DonutHitResult.Outside

    val rawDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
    val angleDeg = ((rawDeg % 360f) + 360f) % 360f

    val directIdx = arcs.indexOfFirst { angleDeg >= it.startDeg && angleDeg < it.endDeg }
    if (directIdx >= 0 && arcs[directIdx].sweepDeg < TINY_SLICE_SLOP_THRESHOLD_DEG) {
        return DonutHitResult.Slice(categoryId = arcs[directIdx].item.categoryId, index = directIdx)
    }

    val smallSlopHitIdx = arcs.indices
        .filter { idx ->
            val arc = arcs[idx]
            if (arc.sweepDeg >= TINY_SLICE_SLOP_THRESHOLD_DEG) return@filter false
            val slopDeg = ((TINY_SLICE_SLOP_THRESHOLD_DEG - arc.sweepDeg) * 0.5f)
                .coerceIn(0f, MAX_TINY_SLICE_SLOP_DEG)
            distanceToArcEdgeDeg(angleDeg, arc) <= slopDeg
        }
        .minWithOrNull(
            compareBy<Int> { distanceToArcEdgeDeg(angleDeg, arcs[it]) }
                .thenBy { shortestCircularDistanceDeg(angleDeg, arcs[it].midAngleDeg) }
                .thenBy { it },
        )
    if (smallSlopHitIdx != null) {
        return DonutHitResult.Slice(
            categoryId = arcs[smallSlopHitIdx].item.categoryId,
            index = smallSlopHitIdx,
        )
    }

    if (directIdx >= 0) {
        return DonutHitResult.Slice(categoryId = arcs[directIdx].item.categoryId, index = directIdx)
    }

    val nearestIdx = arcs.indices.minWithOrNull(
        compareBy<Int> { distanceToArcEdgeDeg(angleDeg, arcs[it]) }
            .thenBy { shortestCircularDistanceDeg(angleDeg, arcs[it].midAngleDeg) }
            .thenBy { it },
    ) ?: return DonutHitResult.Outside
    return DonutHitResult.Slice(categoryId = arcs[nearestIdx].item.categoryId, index = nearestIdx)
}
