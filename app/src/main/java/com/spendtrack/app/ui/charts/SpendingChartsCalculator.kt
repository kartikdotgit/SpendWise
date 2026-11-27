package com.spendtrack.app.ui.charts

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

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
)

data class CategoryDonutData(
    val headerTitle: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val expenseTotalPaise: Long,
    val incomeTotalPaise: Long,
    val expenseSplits: List<CategorySplitItem>,
    val incomeSplits: List<CategorySplitItem>,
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

    private data class CategoryTotalsAccumulator(
        var amountPaise: Long = 0L,
        var count: Int = 0,
        val name: String,
        val colorHex: String?,
    )

    fun computeAnalytics(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        period: SpendingChartPeriod,
        offset: Int,
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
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
        val periodEnd = windows.last().endEpochDay

        // Filter once for the whole active period window, preserving SpendTrack accounting rules.
        val periodTxs = transactions.filter { tx ->
            !tx.isExcludedFromCalculations &&
                tx.type != TransactionType.TRANSFER &&
                tx.dateEpochDay in periodStart..periodEnd
        }

        // First assign deterministic period-level colors ordered by total spend/income descending.
        val periodExpenseTotals = aggregateCategoryTotals(
            transactions = periodTxs,
            categoryMap = categoryMap,
            isIncome = false,
        )
        val periodIncomeTotals = aggregateCategoryTotals(
            transactions = periodTxs,
            categoryMap = categoryMap,
            isIncome = true,
        )

        val expenseColorAssignment = buildColorAssignment(periodExpenseTotals)
        val incomeColorAssignment = buildColorAssignment(periodIncomeTotals)

        val expenseSplits = toSplitItems(periodExpenseTotals, expenseColorAssignment)
        val incomeSplits = toSplitItems(periodIncomeTotals, incomeColorAssignment)

        val buckets = windows.map { window ->
            var expSum = 0L
            var incSum = 0L
            val bucketExpByCat = HashMap<Long, Long>()
            val bucketIncByCat = HashMap<Long, Long>()

            for (tx in periodTxs) {
                if (tx.dateEpochDay !in window.startEpochDay..window.endEpochDay) continue
                when (tx.type) {
                    TransactionType.EXPENSE -> {
                        val amt = (tx.mySharePaise ?: tx.amountPaise).coerceAtLeast(0L)
                        if (amt > 0L) {
                            val resolvedId = resolveCategoryId(tx.categoryId, categoryMap, isIncome = false)
                            expSum += amt
                            bucketExpByCat[resolvedId] = (bucketExpByCat[resolvedId] ?: 0L) + amt
                        }
                    }
                    TransactionType.INCOME -> {
                        if (tx.recordAsIncome && tx.amountPaise > 0L) {
                            val resolvedId = resolveCategoryId(tx.categoryId, categoryMap, isIncome = true)
                            incSum += tx.amountPaise
                            bucketIncByCat[resolvedId] = (bucketIncByCat[resolvedId] ?: 0L) + tx.amountPaise
                        }
                    }
                    TransactionType.TRANSFER -> Unit
                }
            }

            val expenseSegments = buildBucketSegments(
                totalsByCat = bucketExpByCat,
                categoryMap = categoryMap,
                colorAssignment = expenseColorAssignment,
            )
            val incomeSegments = buildBucketSegments(
                totalsByCat = bucketIncByCat,
                categoryMap = categoryMap,
                colorAssignment = incomeColorAssignment,
            )

            SpendingChartBucket(
                label = window.label,
                fullLabel = window.fullLabel,
                startEpochDay = window.startEpochDay,
                endEpochDay = window.endEpochDay,
                expensePaise = expSum,
                incomePaise = incSum,
                isAnchor = window.isAnchor,
                expenseSegments = expenseSegments,
                incomeSegments = incomeSegments,
            )
        }

        val totalExpense = buckets.sumOf { it.expensePaise }
        val avgExpense = if (buckets.isNotEmpty()) totalExpense / buckets.size else 0L
        val peakExpense = buckets.maxOfOrNull { it.expensePaise } ?: 0L
        val totalIncome = buckets.sumOf { it.incomePaise }
        val netCashflow = totalIncome - totalExpense
        val savingsRatePercent = if (totalIncome > 0L) {
            ((netCashflow.toDouble() / totalIncome.toDouble()) * 100.0).roundToInt()
        } else {
            null
        }
        val maxCashflow = max(
            buckets.maxOfOrNull { max(it.expensePaise, it.incomePaise) } ?: 0L,
            1L,
        )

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
            expenseCategorySplits = expenseSplits,
            incomeCategorySplits = incomeSplits,
            expenseColorAssignment = expenseColorAssignment,
            incomeColorAssignment = incomeColorAssignment,
        )
    }

    fun computeCategorySplitsForRange(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        startEpochDay: Long,
        endEpochDay: Long,
        isIncome: Boolean,
        colorAssignment: Map<Long, Int> = emptyMap(),
    ): List<CategorySplitItem> {
        val categoryMap = categories.associateBy { it.id }
        val scoped = transactions.filter { tx ->
            !tx.isExcludedFromCalculations &&
                tx.type != TransactionType.TRANSFER &&
                tx.dateEpochDay in startEpochDay..endEpochDay
        }
        val totals = aggregateCategoryTotals(scoped, categoryMap, isIncome)
        val effectiveColors = if (colorAssignment.isNotEmpty()) colorAssignment else buildColorAssignment(totals)
        return toSplitItems(totals, effectiveColors)
    }

    /**
     * Decoupled timeframe calculation for the Categories donut chart:
     * - WEEK: single Monday-Sunday week (step = 1 week)
     * - MONTH: single calendar month (step = 1 month)
     * - YEAR: single Indian financial year 1 Apr - 31 Mar (step = 1 FY)
     */
    fun computeCategoryDonutData(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        period: SpendingChartPeriod,
        offset: Int,
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): CategoryDonutData {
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

        val startEpoch = startDate.toEpochDay()
        val endEpoch = endDate.toEpochDay()
        val categoryMap = categories.associateBy { it.id }
        val scoped = transactions.filter { tx ->
            !tx.isExcludedFromCalculations &&
                tx.type != TransactionType.TRANSFER &&
                tx.dateEpochDay in startEpoch..endEpoch
        }

        val expenseTotals = aggregateCategoryTotals(scoped, categoryMap, isIncome = false)
        val incomeTotals = aggregateCategoryTotals(scoped, categoryMap, isIncome = true)
        val expenseColors = buildColorAssignment(expenseTotals)
        val incomeColors = buildColorAssignment(incomeTotals)
        val expenseSplits = toSplitItems(expenseTotals, expenseColors)
        val incomeSplits = toSplitItems(incomeTotals, incomeColors)

        return CategoryDonutData(
            headerTitle = headerTitle,
            startEpochDay = startEpoch,
            endEpochDay = endEpoch,
            expenseTotalPaise = expenseSplits.sumOf { it.amountPaise },
            incomeTotalPaise = incomeSplits.sumOf { it.amountPaise },
            expenseSplits = expenseSplits,
            incomeSplits = incomeSplits,
        )
    }

    fun formatPercent(pct: Float): String {
        return when {
            pct >= 99.95f -> "100%"
            pct > 0f && pct < 0.1f -> "<0.1%"
            abs(pct - pct.roundToInt().toFloat()) < 0.05f -> "${pct.roundToInt()}%"
            else -> String.format(Locale.US, "%.1f%%", pct)
        }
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
                val weekRanges = mutableListOf(
                    1 to 7,
                    8 to 14,
                    15 to 21,
                    22 to 28,
                )
                if (daysInMonth > 28) {
                    weekRanges.add(29 to daysInMonth)
                }
                val monthShort = targetYm.month.getDisplayName(TextStyle.SHORT, locale)
                val windows = weekRanges.mapIndexed { idx, (startDay, endDay) ->
                    val wNum = idx + 1
                    val isAnchor = today.year == targetYm.year &&
                        today.month == targetYm.month &&
                        today.dayOfMonth in startDay..endDay
                    BucketWindow(
                        label = "W$wNum",
                        fullLabel = "Week $wNum ($startDay–$endDay $monthShort)",
                        startEpochDay = targetYm.atDay(startDay).toEpochDay(),
                        endEpochDay = targetYm.atDay(endDay).toEpochDay(),
                        isAnchor = isAnchor,
                    )
                }
                val header = targetYm.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
                header to windows
            }

            SpendingChartPeriod.MONTH -> {
                val currentFyStart = if (today.monthValue >= 4) today.year else today.year - 1
                val targetFyStart = currentFyStart + offset
                val targetFyEnd = targetFyStart + 1
                val currentYm = YearMonth.from(today)
                val fullMonthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
                val fyStartYm = YearMonth.of(targetFyStart, 4)
                val windows = (0..11).map { monthOffset ->
                    val ym = fyStartYm.plusMonths(monthOffset.toLong())
                    BucketWindow(
                        label = ym.month.getDisplayName(TextStyle.SHORT, locale),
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
                        fullLabel = "FY $fyStartYear–$end2 (1 Apr $fyStartYear – 31 Mar $fyEndYear)",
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

    private fun aggregateCategoryTotals(
        transactions: List<TransactionEntity>,
        categoryMap: Map<Long, CategoryEntity>,
        isIncome: Boolean,
    ): Map<Long, CategoryTotalsAccumulator> {
        val map = LinkedHashMap<Long, CategoryTotalsAccumulator>()
        for (tx in transactions) {
            val matchesType = if (isIncome) {
                tx.type == TransactionType.INCOME && tx.recordAsIncome
            } else {
                tx.type == TransactionType.EXPENSE
            }
            if (!matchesType) continue

            val amount = if (isIncome) tx.amountPaise else (tx.mySharePaise ?: tx.amountPaise)
            if (amount <= 0L) continue

            val resolvedCat = categoryMap[tx.categoryId]
            val resolvedId = resolveCategoryId(tx.categoryId, categoryMap, isIncome)
            val fallbackName = if (isIncome) "Other income" else "Other"
            val acc = map.getOrPut(resolvedId) {
                CategoryTotalsAccumulator(
                    name = resolvedCat?.name ?: fallbackName,
                    colorHex = resolvedCat?.colorHex,
                )
            }
            acc.amountPaise += amount
            acc.count += 1
        }
        return map
    }

    private fun buildColorAssignment(totals: Map<Long, CategoryTotalsAccumulator>): Map<Long, Int> {
        val sortedIds = totals.entries
            .sortedWith(
                compareByDescending<Map.Entry<Long, CategoryTotalsAccumulator>> { it.value.amountPaise }
                    .thenBy { it.value.name.lowercase(Locale.ROOT) },
            )
            .map { it.key }
        return sortedIds.withIndex().associate { (index, id) -> id to index }
    }

    private fun toSplitItems(
        totals: Map<Long, CategoryTotalsAccumulator>,
        colorAssignment: Map<Long, Int>,
    ): List<CategorySplitItem> {
        val positiveEntries = totals.entries
            .filter { it.value.amountPaise > 0L }
            .sortedWith(
                compareByDescending<Map.Entry<Long, CategoryTotalsAccumulator>> { it.value.amountPaise }
                    .thenBy { it.value.name.lowercase(Locale.ROOT) },
            )
        val total = positiveEntries.sumOf { it.value.amountPaise }
        if (total <= 0L) return emptyList()

        return positiveEntries.mapIndexed { fallbackIdx, (catId, acc) ->
            val pct = (acc.amountPaise.toDouble() / total.toDouble() * 100.0).toFloat()
            CategorySplitItem(
                categoryId = catId,
                name = acc.name,
                amountPaise = acc.amountPaise,
                percentage = pct,
                percentageFormatted = formatPercent(pct),
                transactionCount = acc.count,
                colorIndex = colorAssignment[catId] ?: fallbackIdx,
                colorHex = acc.colorHex,
            )
        }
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
