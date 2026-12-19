package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.WalletEffect
import com.spendtrack.app.data.local.walletEffect
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.checkedAbsOrNull
import com.spendtrack.app.domain.checkedAddOrNull
import com.spendtrack.app.domain.checkedNegateOrNull
import com.spendtrack.app.ui.charts.CategorySplitItem
import com.spendtrack.app.ui.charts.CategorySplitSide
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

internal const val NON_CASH_ACCOUNT_FILTER_ID = -100L
private const val FALLBACK_EXPENSE_CATEGORY_ID = -1L
private const val FALLBACK_INCOME_CATEGORY_ID = -2L
private val VALID_EPOCH_DAYS = LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay()
private val AMOUNT_INPUT_REGEX = Regex("^\\d+(\\.\\d{1,2})?$")

enum class SpendingKindMode(val label: String) {
    EXPENSE("Expense"),
    INCOME("Income"),
    ALL("All types"),
    TRANSFER("Transfers");

    val primaryChartSide: CategorySplitSide?
        get() = when (this) {
            EXPENSE -> CategorySplitSide.EXPENSES
            INCOME -> CategorySplitSide.INCOME
            ALL, TRANSFER -> null
        }

    fun toLegacyKindFilter(): TransactionKindFilter = when (this) {
        EXPENSE -> TransactionKindFilter.EXPENSE
        INCOME -> TransactionKindFilter.INCOME
        ALL, TRANSFER -> TransactionKindFilter.ALL
    }

    companion object {
        fun fromPersistedString(raw: String?): SpendingKindMode {
            if (raw.isNullOrBlank()) return EXPENSE
            return when (raw.trim().uppercase(Locale.ROOT)) {
                "EXPENSE", "EXPENSES" -> EXPENSE
                "INCOME" -> INCOME
                "TRANSFER", "TRANSFERS" -> TRANSFER
                "ALL" -> ALL
                else -> runCatching { valueOf(raw.trim()) }.getOrDefault(EXPENSE)
            }
        }
    }
}

sealed interface SpendingPeriodFilter {
    data class ChartBucket(
        val period: SpendingChartPeriod,
        val offset: Int = 0,
    ) : SpendingPeriodFilter

    data object AllDates : SpendingPeriodFilter
    data object Last7Days : SpendingPeriodFilter
    data object Last30Days : SpendingPeriodFilter
    data class CustomRange(
        val startEpochDay: Long,
        val endEpochDay: Long,
    ) : SpendingPeriodFilter

    val selectedPresetChip: SpendingChartPeriod?
        get() = (this as? ChartBucket)?.period

    val canStepBackward: Boolean
        get() = this is ChartBucket

    val canStepForward: Boolean
        get() = (this as? ChartBucket)?.let { it.offset < 0 } ?: false

    fun step(delta: Int): SpendingPeriodFilter {
        if (this !is ChartBucket || delta == 0) return this
        val nextOffset = (offset + delta).coerceAtMost(0)
        return copy(offset = nextOffset)
    }

    fun epochRange(today: LocalDate = LocalDate.now()): LongRange? = when (this) {
        is ChartBucket -> {
            val bounds = SpendingChartsCalculator.resolveCategoryDonutPeriodBounds(
                period = period,
                offset = offset,
                today = today,
            )
            bounds.startDate.toEpochDay()..bounds.endDate.toEpochDay()
        }
        AllDates -> null
        Last7Days -> {
            val end = today.toEpochDay()
            val start = (end - 6L).coerceAtLeast(VALID_EPOCH_DAYS.first)
            start..end
        }
        Last30Days -> {
            val end = today.toEpochDay()
            val start = (end - 29L).coerceAtLeast(VALID_EPOCH_DAYS.first)
            start..end
        }
        is CustomRange -> {
            val min = minOf(startEpochDay, endEpochDay)
            val max = maxOf(startEpochDay, endEpochDay)
            min..max
        }
    }

    fun headerTitle(
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): String = when (this) {
        is ChartBucket -> SpendingChartsCalculator.resolveCategoryDonutPeriodBounds(
            period = period,
            offset = offset,
            today = today,
            locale = locale,
        ).headerTitle
        AllDates -> "All Dates"
        Last7Days -> "Last 7 Days"
        Last30Days -> "Last 30 Days"
        is CustomRange -> formatCustomRangeLabel(startEpochDay, endEpochDay, today.year, locale, compact = false)
    }

    fun compactPillLabel(
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): String = when (this) {
        is ChartBucket -> SpendingChartsCalculator.resolveCategoryDonutPeriodBounds(
            period = period,
            offset = offset,
            today = today,
            locale = locale,
        ).compactPillLabel
        AllDates -> "All dates"
        Last7Days -> "Last 7d"
        Last30Days -> "Last 30d"
        is CustomRange -> formatCustomRangeLabel(startEpochDay, endEpochDay, today.year, locale, compact = true)
    }

    fun toTransactionDateFilter(today: LocalDate = LocalDate.now()): TransactionDateFilter = when (this) {
        is ChartBucket -> when {
            period == SpendingChartPeriod.MONTH && offset == 0 -> TransactionDateFilter(DateFilterType.THIS_MONTH)
            else -> {
                val r = epochRange(today)
                if (r != null) TransactionDateFilter(DateFilterType.CUSTOM_RANGE, r.first, r.last)
                else TransactionDateFilter(DateFilterType.ALL_DATES)
            }
        }
        AllDates -> TransactionDateFilter(DateFilterType.ALL_DATES)
        Last7Days -> TransactionDateFilter(DateFilterType.LAST_7_DAYS)
        Last30Days -> TransactionDateFilter(DateFilterType.LAST_30_DAYS)
        is CustomRange -> TransactionDateFilter(DateFilterType.CUSTOM_RANGE, startEpochDay, endEpochDay)
    }

    fun classificationKicker(): String = when (this) {
        is ChartBucket -> when (period) {
            SpendingChartPeriod.MONTH -> if (offset == 0) "CURRENT MONTH" else "HISTORICAL MONTH"
            SpendingChartPeriod.WEEK -> if (offset == 0) "THIS WEEK" else "WEEKLY"
            SpendingChartPeriod.YEAR -> "FINANCIAL YEAR"
        }
        Last7Days, Last30Days -> "ROLLING WINDOW"
        AllDates -> "ALL TIME"
        is CustomRange -> "CUSTOM RANGE"
    }

    fun dateBoundsLabel(
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val range = epochRange(today) ?: return "All recorded dates"
        return formatEpochBoundsLabel(range.first, range.last, locale)
    }

    fun shortChartLabel(
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): String = when (this) {
        is ChartBucket -> when (period) {
            SpendingChartPeriod.MONTH -> {
                val ym = YearMonth.from(today).plusMonths(offset.toLong())
                val mShort = ym.month.getDisplayName(TextStyle.SHORT, locale)
                if (ym.year == today.year) mShort else "$mShort '${(ym.year % 100).toString().padStart(2, '0')}"
            }
            SpendingChartPeriod.WEEK -> if (offset == 0) "Week" else "W${offset}"
            SpendingChartPeriod.YEAR -> {
                val currentFyStart = if (today.monthValue >= 4) today.year else today.year - 1
                val targetFyStart = currentFyStart + offset
                "FY${(targetFyStart % 100).toString().padStart(2, '0')}"
            }
        }
        Last7Days -> "7d"
        Last30Days -> "30d"
        AllDates -> "All"
        is CustomRange -> "Custom"
    }

    fun quickSwitchLabel(
        today: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): String = when (this) {
        is ChartBucket -> when (period) {
            SpendingChartPeriod.MONTH -> if (offset == 0) "This Month" else headerTitle(today, locale)
            SpendingChartPeriod.WEEK -> if (offset == 0) "This Week" else headerTitle(today, locale)
            SpendingChartPeriod.YEAR -> headerTitle(today, locale)
        }
        Last7Days -> "Last 7d"
        Last30Days -> "Last 30d"
        AllDates -> "All Time"
        is CustomRange -> compactPillLabel(today, locale)
    }

    fun toPersistedString(): String = when (this) {
        is ChartBucket -> "BUCKET:${period.name}:$offset"
        AllDates -> "ALL_DATES"
        Last7Days -> "LAST_7_DAYS"
        Last30Days -> "LAST_30_DAYS"
        is CustomRange -> "CUSTOM:$startEpochDay:$endEpochDay"
    }

    companion object {
        fun default(): SpendingPeriodFilter = ChartBucket(SpendingChartPeriod.MONTH, 0)

        fun fromPersistedString(raw: String?): SpendingPeriodFilter {
            if (raw.isNullOrBlank()) return default()
            val trimmed = raw.trim()
            return when {
                trimmed == "ALL_DATES" -> AllDates
                trimmed == "LAST_7_DAYS" -> Last7Days
                trimmed == "LAST_30_DAYS" -> Last30Days
                trimmed == "THIS_MONTH" -> ChartBucket(SpendingChartPeriod.MONTH, 0)
                trimmed.startsWith("BUCKET:") -> {
                    val parts = trimmed.split(":")
                    val p = parts.getOrNull(1)?.let { name ->
                        runCatching { SpendingChartPeriod.valueOf(name) }.getOrNull()
                    } ?: SpendingChartPeriod.MONTH
                    val off = parts.getOrNull(2)?.toIntOrNull()?.coerceAtMost(0) ?: 0
                    ChartBucket(p, off)
                }
                trimmed.startsWith("CUSTOM:") -> {
                    val parts = trimmed.split(":")
                    val s = parts.getOrNull(1)?.toLongOrNull()
                    val e = parts.getOrNull(2)?.toLongOrNull()
                    if (s != null && e != null && TransactionDateFilter.isValidCustomRange(s, e)) {
                        CustomRange(s, e)
                    } else {
                        default()
                    }
                }
                else -> default()
            }
        }

        fun fromTransactionDateFilter(
            dateFilter: TransactionDateFilter,
            today: LocalDate = LocalDate.now(),
        ): SpendingPeriodFilter = when (dateFilter.type) {
            DateFilterType.ALL_DATES -> AllDates
            DateFilterType.THIS_MONTH -> ChartBucket(SpendingChartPeriod.MONTH, 0)
            DateFilterType.LAST_7_DAYS -> Last7Days
            DateFilterType.LAST_30_DAYS -> Last30Days
            DateFilterType.CUSTOM_RANGE -> {
                val s = dateFilter.customStartDateEpochDay
                val e = dateFilter.customEndDateEpochDay
                if (s != null && e != null && TransactionDateFilter.isValidCustomRange(s, e)) {
                    val currentMonthRange = ChartBucket(SpendingChartPeriod.MONTH, 0).epochRange(today)
                    if (currentMonthRange != null && s == currentMonthRange.first && e == currentMonthRange.last) {
                        ChartBucket(SpendingChartPeriod.MONTH, 0)
                    } else {
                        CustomRange(s, e)
                    }
                } else {
                    default()
                }
            }
        }
    }
}

private fun formatEpochBoundsLabel(
    startEpochDay: Long,
    endEpochDay: Long,
    locale: Locale,
): String {
    if (startEpochDay !in VALID_EPOCH_DAYS || endEpochDay !in VALID_EPOCH_DAYS) return "Custom Range"
    val start = LocalDate.ofEpochDay(startEpochDay)
    val end = LocalDate.ofEpochDay(endEpochDay)
    val sMonth = start.month.getDisplayName(TextStyle.SHORT, locale)
    val eMonth = end.month.getDisplayName(TextStyle.SHORT, locale)
    return if (start.year == end.year) {
        "${start.dayOfMonth} $sMonth – ${end.dayOfMonth} $eMonth ${end.year}"
    } else {
        "${start.dayOfMonth} $sMonth ${start.year} – ${end.dayOfMonth} $eMonth ${end.year}"
    }
}

private fun formatCustomRangeLabel(
    startEpochDay: Long,
    endEpochDay: Long,
    currentYear: Int,
    locale: Locale,
    compact: Boolean,
): String {
    if (startEpochDay !in VALID_EPOCH_DAYS || endEpochDay !in VALID_EPOCH_DAYS) return "Custom Range"
    val start = LocalDate.ofEpochDay(startEpochDay)
    val end = LocalDate.ofEpochDay(endEpochDay)
    val sMonth = start.month.getDisplayName(TextStyle.SHORT, locale)
    val eMonth = end.month.getDisplayName(TextStyle.SHORT, locale)
    return when {
        compact || (start.year == end.year && start.year == currentYear) ->
            "${start.dayOfMonth} $sMonth – ${end.dayOfMonth} $eMonth"
        start.year == end.year ->
            "${start.dayOfMonth} $sMonth – ${end.dayOfMonth} $eMonth ${end.year}"
        else ->
            "${start.dayOfMonth} $sMonth ${start.year} – ${end.dayOfMonth} $eMonth ${end.year}"
    }
}

enum class SpendingAmountPreset(
    val label: String,
    val range: TransactionAmountRange,
) {
    ANY("Any", TransactionAmountRange(null, null)),
    UNDER_100("Under ₹100", TransactionAmountRange(null, 9_999L)),
    BETWEEN_100_500("₹100–₹500", TransactionAmountRange(10_000L, 50_000L)),
    BETWEEN_500_2000("₹500–₹2,000", TransactionAmountRange(50_000L, 2_00_000L)),
    OVER_2000("₹2,000+", TransactionAmountRange(2_00_000L, null));

    companion object {
        fun matchingPreset(range: TransactionAmountRange): SpendingAmountPreset? =
            entries.firstOrNull { it.range == range }
    }
}

data class AmountRangeValidationResult(
    val isValid: Boolean,
    val range: TransactionAmountRange = TransactionAmountRange(),
    val minError: String? = null,
    val maxError: String? = null,
    val rangeError: String? = null,
) {
    val combinedError: String?
        get() = rangeError ?: minError ?: maxError
}

internal const val SLIDER_VISUAL_MAX_PAISE: Long = 10_00_000L

private fun paiseToSliderPos(paise: Long): Float = when {
    paise <= 0L -> 0f
    paise <= 10_000L -> 0.25f * (paise.toFloat() / 10_000f)
    paise <= 50_000L -> 0.25f + 0.25f * ((paise - 10_000L).toFloat() / 40_000f)
    paise <= 2_00_000L -> 0.50f + 0.25f * ((paise - 50_000L).toFloat() / 1_50_000f)
    paise < SLIDER_VISUAL_MAX_PAISE -> 0.75f + 0.25f * ((paise - 2_00_000L).toFloat() / 8_00_000f)
    else -> 1f
}

private fun snapRupees(value: Float, step: Long): Long =
    ((value / step).let { kotlin.math.round(it) }.toLong() * step).coerceAtLeast(0L)

private fun sliderPosToSnappedPaise(pos: Float): Long {
    val clamped = pos.coerceIn(0f, 1f)
    val rupees = when {
        clamped <= 0.005f -> 0L
        clamped <= 0.25f -> snapRupees((clamped / 0.25f) * 100f, 10L)
        clamped <= 0.50f -> 100L + snapRupees(((clamped - 0.25f) / 0.25f) * 400f, 50L)
        clamped <= 0.75f -> 500L + snapRupees(((clamped - 0.50f) / 0.25f) * 1500f, 100L)
        else -> 2000L + snapRupees(((clamped - 0.75f) / 0.25f) * 8000f, 500L)
    }
    return rupees * 100L
}

fun spendingAmountRangeToSliderBounds(range: TransactionAmountRange): ClosedFloatingPointRange<Float> {
    val startPos = range.minimumPaise?.let(::paiseToSliderPos) ?: 0f
    val endPos = range.maximumPaise?.let(::paiseToSliderPos) ?: 1f
    val coercedStart = startPos.coerceIn(0f, 1f)
    val coercedEnd = maxOf(coercedStart, endPos).coerceIn(0f, 1f)
    return coercedStart..coercedEnd
}

fun sliderBoundsToAmountRange(
    startPos: Float,
    endPos: Float,
    previousRange: TransactionAmountRange,
    startMoved: Boolean,
    endMoved: Boolean,
): TransactionAmountRange {
    val coercedStart = startPos.coerceIn(0f, 1f)
    val coercedEnd = maxOf(coercedStart, endPos).coerceIn(0f, 1f)

    var minPaise: Long? = when {
        !startMoved -> previousRange.minimumPaise
        coercedStart <= 0.005f -> null
        coercedStart >= 0.995f && previousRange.minimumPaise != null && previousRange.minimumPaise > SLIDER_VISUAL_MAX_PAISE ->
            previousRange.minimumPaise
        else -> sliderPosToSnappedPaise(coercedStart)
    }

    var maxPaise: Long? = when {
        !endMoved -> previousRange.maximumPaise
        coercedEnd >= 0.995f -> null
        else -> sliderPosToSnappedPaise(coercedEnd)
    }

    if (minPaise != null && maxPaise != null && minPaise > maxPaise) {
        if (startMoved && !endMoved) {
            minPaise = maxPaise
        } else {
            maxPaise = minPaise
        }
    }
    return TransactionAmountRange(minimumPaise = minPaise, maximumPaise = maxPaise)
}

fun validateCustomAmountRange(minText: String, maxText: String): AmountRangeValidationResult {
    fun parseInput(raw: String): Pair<Long?, String?> {
        val cleaned = raw.trim().replace(",", "")
        if (cleaned.isEmpty()) return null to null
        if (cleaned.startsWith("-")) return null to "Amount cannot be negative."
        if (!AMOUNT_INPUT_REGEX.matches(cleaned)) return null to "Enter a valid amount (max 2 decimals)."
        val paise = runCatching {
            BigDecimal(cleaned).multiply(BigDecimal(100)).longValueExact()
        }.getOrNull() ?: return null to "Amount is too large."
        return paise to null
    }

    val (minPaise, minError) = parseInput(minText)
    val (maxPaise, maxError) = parseInput(maxText)
    if (minError != null || maxError != null) {
        return AmountRangeValidationResult(
            isValid = false,
            minError = minError,
            maxError = maxError,
        )
    }
    if (minPaise != null && maxPaise != null && minPaise > maxPaise) {
        return AmountRangeValidationResult(
            isValid = false,
            rangeError = "Minimum must not exceed maximum.",
        )
    }
    return AmountRangeValidationResult(
        isValid = true,
        range = TransactionAmountRange(minimumPaise = minPaise, maximumPaise = maxPaise),
    )
}

data class SpendingFilterState(
    val kindMode: SpendingKindMode = SpendingKindMode.EXPENSE,
    val lastChartSide: CategorySplitSide = CategorySplitSide.EXPENSES,
    val period: SpendingPeriodFilter = SpendingPeriodFilter.default(),
    val selectedCategoryId: Long? = null,
    val selectedAccountIds: Set<Long> = emptySet(),
    val amountRange: TransactionAmountRange = TransactionAmountRange(),
    val query: String = "",
    val includeRoundOffs: Boolean = true,
) {
    val activeChartSide: CategorySplitSide
        get() = kindMode.primaryChartSide ?: lastChartSide

    val activeSecondaryFilterCount: Int
        get() = selectedAccountIds.size +
            (if (amountRange.isActive) 1 else 0) +
            (if (kindMode == SpendingKindMode.ALL || kindMode == SpendingKindMode.TRANSFER) 1 else 0) +
            (if (!includeRoundOffs) 1 else 0)

    fun withKindMode(newMode: SpendingKindMode): SpendingFilterState {
        val nextChartSide = newMode.primaryChartSide ?: lastChartSide
        val shouldClearCategory = newMode != kindMode
        return copy(
            kindMode = newMode,
            lastChartSide = nextChartSide,
            selectedCategoryId = if (shouldClearCategory) null else selectedCategoryId,
        )
    }

    fun resetPeriod(): SpendingFilterState = copy(
        period = SpendingPeriodFilter.default(),
    )

    fun resetSecondaryFilters(): SpendingFilterState = copy(
        selectedAccountIds = emptySet(),
        amountRange = TransactionAmountRange(),
    )

    fun clearAllAdditionalFilters(): SpendingFilterState = copy(
        kindMode = if (kindMode == SpendingKindMode.ALL || kindMode == SpendingKindMode.TRANSFER) {
            if (lastChartSide == CategorySplitSide.INCOME) SpendingKindMode.INCOME else SpendingKindMode.EXPENSE
        } else {
            kindMode
        },
        selectedCategoryId = null,
        selectedAccountIds = emptySet(),
        amountRange = TransactionAmountRange(),
        query = "",
        includeRoundOffs = true,
    )
}

sealed interface SpendingActiveChip {
    val id: String
    val label: String

    data class CategoryChip(
        val categoryId: Long,
        override val label: String,
        val colorIndex: Int,
        val colorHex: String?,
    ) : SpendingActiveChip {
        override val id: String = "chip_cat_$categoryId"
    }

    data class AccountChip(
        val accountId: Long,
        override val label: String,
    ) : SpendingActiveChip {
        override val id: String = "chip_acc_$accountId"
    }

    data class AmountChip(
        override val label: String,
        val range: TransactionAmountRange = TransactionAmountRange(),
    ) : SpendingActiveChip {
        override val id: String = "chip_amount"
        fun displayLabel(amountsHidden: Boolean): String =
            if (range.isActive) formatAmountRangeChipLabel(range, amountsHidden) else label
    }

    data class QueryChip(
        val query: String,
        override val label: String,
    ) : SpendingActiveChip {
        override val id: String = "chip_query"
    }

    data class ScopeChip(
        override val label: String,
    ) : SpendingActiveChip {
        override val id: String = "chip_scope"
    }

    data object RoundOffExcludedChip : SpendingActiveChip {
        override val id: String = "chip_no_roundoffs"
        override val label: String = "Excl. round-offs"
    }
}

data class SpendingDateGroup(
    val epochDay: Long,
    val transactions: List<TransactionEntity>,
    val netAmountPaise: Long,
    val transferAmountPaise: Long,
    val isTransferOnly: Boolean,
    val hasExcludedTransactions: Boolean,
    val netUnavailable: Boolean = false,
    val transferUnavailable: Boolean = false,
)

data class PeriodOptionSummary(
    val id: String,
    val label: String,
    val subtitle: String? = null,
    val filter: SpendingPeriodFilter,
    val transactionCount: Int,
    val totalAmountPaise: Long,
    val isSelected: Boolean,
    val totalUnavailable: Boolean = false,
)

internal data class SpendingDerivedPresentation(
    val filterState: SpendingFilterState,
    val resolvedCategoryId: Long?,
    val donutSplits: List<CategorySplitItem>,
    val donutTotalPaise: Long,
    val donutHeaderTitle: String,
    val donutCompactLabel: String,
    val sharedFilteredTransactions: List<TransactionEntity>,
    val finalTransactions: List<TransactionEntity>,
    val dateGroups: List<SpendingDateGroup>,
    val summaryCount: Int,
    val summaryNetPaise: Long,
    val summaryTransferPaise: Long,
    val summaryIsTransferOnly: Boolean,
    val summaryHasExcludedTransactions: Boolean,
    val accountMatchCounts: Map<Long, Int>,
    val expenseScopeCount: Int = 0,
    val hasRoundOffs: Boolean,
    val activeChips: List<SpendingActiveChip>,
    val showClearAllChip: Boolean,
    val walletEffects: Map<Long, WalletEffect> = emptyMap(),
    val summaryTotalsUnavailable: Boolean = false,
    val donutUnavailable: Boolean = false,
    val isComputing: Boolean = false,
)

internal fun computingSpendingPresentation(
    filterState: SpendingFilterState,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
): SpendingDerivedPresentation = SpendingDerivedPresentation(
    filterState = filterState,
    resolvedCategoryId = filterState.selectedCategoryId,
    donutSplits = emptyList(),
    donutTotalPaise = 0L,
    donutHeaderTitle = filterState.period.headerTitle(today, locale),
    donutCompactLabel = filterState.period.compactPillLabel(today, locale),
    sharedFilteredTransactions = emptyList(),
    finalTransactions = emptyList(),
    dateGroups = emptyList(),
    summaryCount = 0,
    summaryNetPaise = 0L,
    summaryTransferPaise = 0L,
    summaryIsTransferOnly = false,
    summaryHasExcludedTransactions = false,
    accountMatchCounts = emptyMap(),
    expenseScopeCount = 0,
    hasRoundOffs = false,
    activeChips = emptyList(),
    showClearAllChip = false,
    walletEffects = emptyMap(),
    isComputing = true,
)

internal fun buildSpendingWalletEffects(
    transactions: List<TransactionEntity>,
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    owed: List<OwedEntity> = emptyList(),
    isActive: (() -> Boolean)? = null,
): Map<Long, WalletEffect> {
    if (isActive != null && !isActive()) throw CancellationException("Spending derivation superseded")
    if (transactions.isEmpty()) return emptyMap()
    val allocEffects = if (settlementAllocations.isEmpty()) {
        emptyMap()
    } else {
        HashMap<Long, WalletEffect>(settlementAllocations.size).apply {
            for (idx in settlementAllocations.indices) {
                if (isActive != null && (idx and 255) == 0 && !isActive()) {
                    throw CancellationException("Spending derivation superseded")
                }
                val row = settlementAllocations[idx]
                if (row.deletedAt != null) continue
                val effect = if (row.affectedAccountBalance) WalletEffect.CASH else WalletEffect.NON_CASH
                val prev = this[row.settlementTransactionId]
                this[row.settlementTransactionId] = if (prev == null || prev == effect) effect else WalletEffect.AMBIGUOUS
            }
        }
    }
    val linkedTxIds = if (owed.isEmpty()) emptySet() else HashSet<Long>(owed.size)
    val carrySourceTxIds = if (owed.isEmpty()) emptySet() else HashSet<Long>(owed.size)
    if (owed.isNotEmpty()) {
        for (idx in owed.indices) {
            if (isActive != null && (idx and 255) == 0 && !isActive()) {
                throw CancellationException("Spending derivation superseded")
            }
            val row = owed[idx]
            if (row.deletedAt != null) continue
            row.linkedTransactionId?.let { (linkedTxIds as HashSet<Long>).add(it) }
            row.sourceTransactionId?.let { (carrySourceTxIds as HashSet<Long>).add(it) }
        }
    }
    return buildMap(transactions.size) {
        for (idx in transactions.indices) {
            if (isActive != null && (idx and 255) == 0 && !isActive()) {
                throw CancellationException("Spending derivation superseded")
            }
            val tx = transactions[idx]
            val legacyLinked = tx.id in linkedTxIds || (!tx.isShared && tx.id in carrySourceTxIds)
            put(tx.id, tx.walletEffect(allocEffects[tx.id], legacyLinked = legacyLinked))
        }
    }
}

internal fun resolveSpendingWalletEffect(
    tx: TransactionEntity,
    walletEffects: Map<Long, WalletEffect>?,
): WalletEffect = walletEffects?.get(tx.id) ?: tx.walletEffect(allocation = null)

internal fun transactionMatchesAccountSelection(
    tx: TransactionEntity,
    selectedAccountIds: Set<Long>,
    walletEffects: Map<Long, WalletEffect>? = null,
): Boolean {
    if (selectedAccountIds.isEmpty()) return true
    val effect = resolveSpendingWalletEffect(tx, walletEffects)
    if (effect == WalletEffect.NON_CASH && NON_CASH_ACCOUNT_FILTER_ID in selectedAccountIds) return true
    return tx.accountId in selectedAccountIds ||
        (tx.destinationAccountId != null && tx.destinationAccountId in selectedAccountIds)
}

internal fun transactionMatchesQueryWithMaps(
    tx: TransactionEntity,
    trimmedQuery: String,
    categoryMap: Map<Long, CategoryEntity>,
    accountMap: Map<Long, AccountEntity>,
    walletEffects: Map<Long, WalletEffect>? = null,
): Boolean {
    if (trimmedQuery.isEmpty()) return true
    val effect = resolveSpendingWalletEffect(tx, walletEffects)
    val catName = categoryMap[tx.categoryId]?.name
    val accNames = buildList(3) {
        accountMap[tx.accountId]?.name?.let(::add)
        tx.destinationAccountId?.let { dst -> accountMap[dst]?.name?.let(::add) }
        if (effect == WalletEffect.NON_CASH) {
            add("Non-cash")
        }
    }
    return TransactionDateFilter.matchesTransactionQueryWithMeta(
        t = tx,
        query = trimmedQuery,
        categoryName = catName,
        accountNames = accNames,
        walletEffects = walletEffects,
    )
}

internal fun resolveEffectiveCategoryIdForChart(
    tx: TransactionEntity,
    categoryMap: Map<Long, CategoryEntity>,
): Long {
    if (categoryMap.containsKey(tx.categoryId)) return tx.categoryId
    return if (tx.type == TransactionType.INCOME) FALLBACK_INCOME_CATEGORY_ID else FALLBACK_EXPENSE_CATEGORY_ID
}

internal fun transactionFinancialContributionPaiseOrNull(
    tx: TransactionEntity,
    includeRoundOffs: Boolean,
): Long? {
    if (tx.isExcludedFromCalculations) return 0L
    if (!includeRoundOffs && tx.isSettlementRoundoff) return 0L
    return when (tx.type) {
        TransactionType.EXPENSE -> {
            if (tx.amountPaise < 0L) return null
            val share = tx.mySharePaise ?: tx.amountPaise
            if (share == Long.MIN_VALUE) return null
            checkedNegateOrNull(share.coerceAtLeast(0L))
        }
        TransactionType.INCOME -> {
            if (tx.amountPaise < 0L) return null
            if (tx.recordAsIncome) tx.amountPaise else 0L
        }
        TransactionType.TRANSFER -> {
            if (tx.amountPaise == Long.MIN_VALUE) null else 0L
        }
    }
}

internal fun transactionFinancialContributionPaise(
    tx: TransactionEntity,
    includeRoundOffs: Boolean,
): Long {
    if (tx.isExcludedFromCalculations) return 0L
    if (!includeRoundOffs && tx.isSettlementRoundoff) return 0L
    return when (tx.type) {
        TransactionType.EXPENSE -> -(tx.mySharePaise ?: tx.amountPaise).coerceAtLeast(0L)
        TransactionType.INCOME -> if (tx.recordAsIncome) tx.amountPaise.coerceAtLeast(0L) else 0L
        TransactionType.TRANSFER -> 0L
    }
}

private val DESC_TX_COMPARATOR: Comparator<TransactionEntity> =
    compareByDescending<TransactionEntity> { it.dateEpochDay }.thenByDescending { it.id }

internal fun deriveSpendingPresentation(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    isLoading: Boolean = false,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
    amountsHidden: Boolean = false,
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    owed: List<OwedEntity> = emptyList(),
    walletEffects: Map<Long, WalletEffect>? = null,
): SpendingDerivedPresentation = deriveSpendingPresentationImpl(
    filterState = filterState,
    transactions = transactions,
    categories = categories,
    accounts = accounts,
    isLoading = isLoading,
    today = today,
    locale = locale,
    amountsHidden = amountsHidden,
    resolvedWalletEffects = walletEffects ?: buildSpendingWalletEffects(transactions, settlementAllocations, owed),
    isActive = null,
)

internal fun deriveSpendingPresentationCancellable(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    isLoading: Boolean = false,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
    amountsHidden: Boolean = false,
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    owed: List<OwedEntity> = emptyList(),
    walletEffects: Map<Long, WalletEffect>? = null,
    isActive: () -> Boolean,
): SpendingDerivedPresentation = deriveSpendingPresentationImpl(
    filterState = filterState,
    transactions = transactions,
    categories = categories,
    accounts = accounts,
    isLoading = isLoading,
    today = today,
    locale = locale,
    amountsHidden = amountsHidden,
    resolvedWalletEffects = walletEffects ?: buildSpendingWalletEffects(transactions, settlementAllocations, owed, isActive = isActive),
    isActive = isActive,
)

private fun deriveSpendingPresentationImpl(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    isLoading: Boolean,
    today: LocalDate,
    locale: Locale,
    amountsHidden: Boolean,
    resolvedWalletEffects: Map<Long, WalletEffect>,
    isActive: (() -> Boolean)?,
): SpendingDerivedPresentation {
    if (isActive != null && !isActive()) throw CancellationException("Spending derivation superseded")

    val categoryMap = categories.associateBy { it.id }
    val accountMap = accounts.associateBy { it.id }
    val periodRange = filterState.period.epochRange(today)
    val trimmedQuery = filterState.query.trim()
    val queryMatcher = if (trimmedQuery.isEmpty()) {
        null
    } else {
        PreparedTransactionQueryMatcher(
            rawQuery = trimmedQuery,
            categoryById = categoryMap,
            accountById = accountMap,
            nonCashOnZeroOrNonPositive = true,
            amountsHidden = amountsHidden,
            walletEffects = resolvedWalletEffects,
        )
    }

    val kindMode = filterState.kindMode
    val chartIsIncome = filterState.activeChartSide == CategorySplitSide.INCOME
    val includeRoundOffsFlag = filterState.includeRoundOffs
    val amountRange = filterState.amountRange
    val selectedAccountIds = filterState.selectedAccountIds

    var hasRoundOffs = false
    var expenseScopeCount = 0
    val accountCounts = PrimitiveLongIntCounterMap()
    val sharedFiltered = ArrayList<TransactionEntity>()
    var isSharedSortedDesc = true
    var prevSharedEpoch = Long.MAX_VALUE
    var prevSharedId = Long.MAX_VALUE
    val donutTotals = LinkedHashMap<Long, SpendingChartsCalculator.CategoryTotalsAccumulator>()

    for (index in transactions.indices) {
        if (isActive != null && (index and 255) == 0 && !isActive()) {
            throw CancellationException("Spending derivation superseded")
        }
        val tx = transactions[index]
        if (tx.isSettlementRoundoff) hasRoundOffs = true
        if (periodRange != null && tx.dateEpochDay !in periodRange) continue
        if (!amountRange.matches(tx.amountPaise)) continue

        val matchesSelectedKind = when (kindMode) {
            SpendingKindMode.EXPENSE -> tx.type == TransactionType.EXPENSE
            SpendingKindMode.INCOME -> tx.type == TransactionType.INCOME
            SpendingKindMode.ALL -> true
            SpendingKindMode.TRANSFER -> tx.type == TransactionType.TRANSFER
        }
        val neededForExpenseCount = kindMode != SpendingKindMode.EXPENSE && tx.type == TransactionType.EXPENSE
        val eligibleForDonut = !tx.isExcludedFromCalculations &&
            (includeRoundOffsFlag || !tx.isSettlementRoundoff) &&
            if (chartIsIncome) {
                tx.type == TransactionType.INCOME && tx.recordAsIncome
            } else {
                tx.type == TransactionType.EXPENSE
            }
        if (!matchesSelectedKind && !neededForExpenseCount && !eligibleForDonut) continue

        if (queryMatcher != null && !queryMatcher.matches(tx)) continue

        val matchesAccount = transactionMatchesAccountSelection(tx, selectedAccountIds, resolvedWalletEffects)

        if (matchesSelectedKind) {
            val effect = resolveSpendingWalletEffect(tx, resolvedWalletEffects)
            if (effect == WalletEffect.NON_CASH) {
                accountCounts.increment(NON_CASH_ACCOUNT_FILTER_ID)
            }
            if (tx.accountId > 0L) {
                accountCounts.increment(tx.accountId)
            }
            val dst = tx.destinationAccountId
            if (dst != null && dst > 0L && dst != tx.accountId) {
                accountCounts.increment(dst)
            }

            if (matchesAccount) {
                val epoch = tx.dateEpochDay
                val id = tx.id
                if (sharedFiltered.isNotEmpty()) {
                    if (epoch > prevSharedEpoch || (epoch == prevSharedEpoch && id > prevSharedId)) {
                        isSharedSortedDesc = false
                    }
                }
                prevSharedEpoch = epoch
                prevSharedId = id
                sharedFiltered.add(tx)
            }
        }

        if (matchesAccount) {
            if (neededForExpenseCount) {
                expenseScopeCount += 1
            }
            if (eligibleForDonut) {
                SpendingChartsCalculator.accumulateTransactionForCategoryTotals(
                    tx = tx,
                    categoryMap = categoryMap,
                    isIncome = chartIsIncome,
                    totals = donutTotals,
                )
            }
        }
    }

    if (isActive != null && !isActive()) throw CancellationException("Spending derivation superseded")

    val effectiveIncludeRoundOffs = if (hasRoundOffs) includeRoundOffsFlag else true
    if (kindMode == SpendingKindMode.EXPENSE) {
        expenseScopeCount = sharedFiltered.size
    }

    val donutSplitResult = SpendingChartsCalculator.toSplitItemsChecked(donutTotals, colorAssignment = null)
    val donutSplits = donutSplitResult.splits
    val donutTotalPaise = donutSplitResult.totalPaise
    val donutUnavailable = donutSplitResult.isUnavailable

    val requestedCatId = filterState.selectedCategoryId
    val resolvedCategoryId = when {
        donutUnavailable -> null
        requestedCatId == null -> null
        isLoading -> requestedCatId
        donutSplits.any { it.categoryId == requestedCatId } -> requestedCatId
        else -> null
    }

    val unorderedOrFiltered = if (resolvedCategoryId == null) {
        sharedFiltered
    } else {
        ArrayList<TransactionEntity>(sharedFiltered.size / 4 + 8).apply {
            for (idx in sharedFiltered.indices) {
                if (isActive != null && (idx and 255) == 0 && !isActive()) {
                    throw CancellationException("Spending derivation superseded")
                }
                val tx = sharedFiltered[idx]
                if (tx.type != TransactionType.TRANSFER &&
                    resolveEffectiveCategoryIdForChart(tx, categoryMap) == resolvedCategoryId
                ) {
                    add(tx)
                }
            }
        }
    }

    if (isActive != null && !isActive()) throw CancellationException("Spending derivation superseded")

    val finalTransactions = if (isSharedSortedDesc) {
        unorderedOrFiltered
    } else {
        unorderedOrFiltered.sortedWith(DESC_TX_COMPARATOR)
    }

    if (isActive != null && !isActive()) throw CancellationException("Spending derivation superseded")

    val dateGroups = ArrayList<SpendingDateGroup>()
    var summaryNet = 0L
    var summaryTransfers = 0L
    var summaryNetUnavailable = false
    var summaryTransferUnavailable = false
    var summaryAllTransfers = finalTransactions.isNotEmpty()
    var summaryHasExcluded = false

    var currentEpoch: Long? = null
    var bucket = ArrayList<TransactionEntity>()
    fun flushBucket(day: Long, items: List<TransactionEntity>) {
        var net = 0L
        var netOverflow = false
        var transfers = 0L
        var transferOverflow = false
        var allTransfers = items.isNotEmpty()
        var hasExcluded = false
        for (item in items) {
            if (item.isExcludedFromCalculations) hasExcluded = true
            if (item.type == TransactionType.TRANSFER) {
                val absTransfer = checkedAbsOrNull(item.amountPaise)
                val nextTransfers = absTransfer?.let { checkedAddOrNull(transfers, it) }
                if (nextTransfers == null) transferOverflow = true else transfers = nextTransfers
            } else {
                allTransfers = false
            }
            val contrib = transactionFinancialContributionPaiseOrNull(item, effectiveIncludeRoundOffs)
            val nextNet = contrib?.let { checkedAddOrNull(net, it) }
            if (nextNet == null) netOverflow = true else net = nextNet
        }
        if (hasExcluded) summaryHasExcluded = true
        if (!allTransfers) summaryAllTransfers = false
        if (transferOverflow) {
            summaryTransferUnavailable = true
        } else {
            val nextSummaryTransfers = checkedAddOrNull(summaryTransfers, transfers)
            if (nextSummaryTransfers == null) summaryTransferUnavailable = true else summaryTransfers = nextSummaryTransfers
        }
        if (netOverflow) {
            summaryNetUnavailable = true
        } else {
            val nextSummaryNet = checkedAddOrNull(summaryNet, net)
            if (nextSummaryNet == null) summaryNetUnavailable = true else summaryNet = nextSummaryNet
        }
        dateGroups.add(
            SpendingDateGroup(
                epochDay = day,
                transactions = items,
                netAmountPaise = if (netOverflow) 0L else net,
                transferAmountPaise = if (transferOverflow) 0L else transfers,
                isTransferOnly = allTransfers,
                hasExcludedTransactions = hasExcluded,
                netUnavailable = netOverflow,
                transferUnavailable = transferOverflow,
            ),
        )
    }
    for (idx in finalTransactions.indices) {
        if (isActive != null && (idx and 255) == 0 && !isActive()) {
            throw CancellationException("Spending derivation superseded")
        }
        val tx = finalTransactions[idx]
        if (currentEpoch != null && tx.dateEpochDay != currentEpoch) {
            flushBucket(currentEpoch, bucket)
            bucket = ArrayList()
        }
        currentEpoch = tx.dateEpochDay
        bucket.add(tx)
    }
    if (currentEpoch != null && bucket.isNotEmpty()) {
        flushBucket(currentEpoch, bucket)
    }
    if (isActive != null && !isActive()) throw CancellationException("Spending derivation superseded")

    val chips = buildList {
        if (resolvedCategoryId != null) {
            val split = donutSplits.firstOrNull { it.categoryId == resolvedCategoryId }
            val fallbackName = categoryMap[resolvedCategoryId]?.name
                ?: if (resolvedCategoryId == FALLBACK_INCOME_CATEGORY_ID) "Transfer" else "Other"
            add(
                SpendingActiveChip.CategoryChip(
                    categoryId = resolvedCategoryId,
                    label = split?.name ?: fallbackName,
                    colorIndex = split?.colorIndex ?: 0,
                    colorHex = split?.colorHex ?: categoryMap[resolvedCategoryId]?.colorHex,
                ),
            )
        }
        for (accId in filterState.selectedAccountIds) {
            val accLabel = if (accId == NON_CASH_ACCOUNT_FILTER_ID) {
                "Non-cash"
            } else {
                accountMap[accId]?.name ?: "Account"
            }
            add(SpendingActiveChip.AccountChip(accId, accLabel))
        }
        if (filterState.amountRange.isActive) {
            add(
                SpendingActiveChip.AmountChip(
                    label = formatAmountRangeChipLabel(filterState.amountRange, amountsHidden = amountsHidden),
                    range = filterState.amountRange,
                )
            )
        }
        if (trimmedQuery.isNotEmpty()) {
            add(SpendingActiveChip.QueryChip(trimmedQuery, "“$trimmedQuery”"))
        }
        if (filterState.kindMode == SpendingKindMode.ALL || filterState.kindMode == SpendingKindMode.TRANSFER) {
            add(SpendingActiveChip.ScopeChip(filterState.kindMode.label))
        }
        if (hasRoundOffs && !effectiveIncludeRoundOffs) {
            add(SpendingActiveChip.RoundOffExcludedChip)
        }
    }

    val summaryTotalsUnavailable = if (summaryAllTransfers) summaryTransferUnavailable else summaryNetUnavailable
    return SpendingDerivedPresentation(
        filterState = filterState.copy(selectedCategoryId = resolvedCategoryId),
        resolvedCategoryId = resolvedCategoryId,
        donutSplits = donutSplits,
        donutTotalPaise = donutTotalPaise,
        donutHeaderTitle = filterState.period.headerTitle(today, locale),
        donutCompactLabel = filterState.period.compactPillLabel(today, locale),
        sharedFilteredTransactions = sharedFiltered,
        finalTransactions = finalTransactions,
        dateGroups = dateGroups,
        summaryCount = finalTransactions.size,
        summaryNetPaise = if (summaryNetUnavailable) 0L else summaryNet,
        summaryTransferPaise = if (summaryTransferUnavailable) 0L else summaryTransfers,
        summaryIsTransferOnly = summaryAllTransfers,
        summaryHasExcludedTransactions = summaryHasExcluded,
        accountMatchCounts = accountCounts.toMap(),
        expenseScopeCount = expenseScopeCount,
        hasRoundOffs = hasRoundOffs,
        activeChips = chips,
        showClearAllChip = chips.size >= 2,
        walletEffects = resolvedWalletEffects,
        summaryTotalsUnavailable = summaryTotalsUnavailable,
        donutUnavailable = donutUnavailable,
    )
}

internal fun formatAmountRangeChipLabel(
    range: TransactionAmountRange,
    amountsHidden: Boolean = false,
): String {
    val min = range.minimumPaise
    val max = range.maximumPaise
    if (amountsHidden) {
        return when {
            min != null && max != null -> "$HIDDEN_AMOUNT_MASK – $HIDDEN_AMOUNT_MASK"
            min != null -> "From $HIDDEN_AMOUNT_MASK"
            max != null -> "Up to $HIDDEN_AMOUNT_MASK"
            else -> "Amount"
        }
    }
    SpendingAmountPreset.matchingPreset(range)?.let { return it.label }
    return when {
        min != null && max != null -> "${com.spendtrack.app.domain.money(min)} – ${com.spendtrack.app.domain.money(max)}"
        min != null -> "From ${com.spendtrack.app.domain.money(min)}"
        max != null -> "Up to ${com.spendtrack.app.domain.money(max)}"
        else -> "Amount"
    }
}

private fun mixLongKeyHash(k: Long): Int =
    (k.toInt() xor (k ushr 32).toInt()) * -1640531527

/** Open-addressed primitive `Long -> Int` counter map to avoid boxing in tight loops. */
private class PrimitiveLongIntCounterMap(initialCapacity: Int = 32) {
    private var keys = LongArray(initialCapacity)
    private var values = IntArray(initialCapacity)
    private var used = BooleanArray(initialCapacity)
    private var size = 0

    fun increment(key: Long) {
        if (size * 2 >= keys.size) rehash()
        val mask = keys.size - 1
        var idx = mixLongKeyHash(key) and mask
        while (used[idx]) {
            if (keys[idx] == key) {
                values[idx] += 1
                return
            }
            idx = (idx + 1) and mask
        }
        used[idx] = true
        keys[idx] = key
        values[idx] = 1
        size += 1
    }

    private fun rehash() {
        val oldKeys = keys
        val oldValues = values
        val oldUsed = used
        val newCap = oldKeys.size * 2
        keys = LongArray(newCap)
        values = IntArray(newCap)
        used = BooleanArray(newCap)
        val mask = newCap - 1
        for (i in oldKeys.indices) {
            if (oldUsed[i]) {
                val k = oldKeys[i]
                var idx = mixLongKeyHash(k) and mask
                while (used[idx]) idx = (idx + 1) and mask
                used[idx] = true
                keys[idx] = k
                values[idx] = oldValues[i]
            }
        }
    }

    fun toMap(): Map<Long, Int> {
        if (size == 0) return emptyMap()
        val out = HashMap<Long, Int>(size * 2)
        for (i in keys.indices) {
            if (used[i]) out[keys[i]] = values[i]
        }
        return out
    }
}

/** Open-addressed primitive table accumulating per-month (`year * 12 + monthIndex`) counts and totals. */
private class PrimitiveMonthAccumTable(initialCapacity: Int = 32) {
    private var keys = LongArray(initialCapacity)
    private var counts = IntArray(initialCapacity)
    private var totals = LongArray(initialCapacity)
    private var overflowed = BooleanArray(initialCapacity)
    private var used = BooleanArray(initialCapacity)
    private var size = 0

    fun add(ymKey: Long, count: Int, total: Long, isOverflow: Boolean) {
        if (size * 2 >= keys.size) rehash()
        val mask = keys.size - 1
        var idx = mixLongKeyHash(ymKey) and mask
        while (used[idx]) {
            if (keys[idx] == ymKey) {
                counts[idx] += count
                if (overflowed[idx] || isOverflow) {
                    overflowed[idx] = true
                    totals[idx] = 0L
                } else {
                    val next = checkedAddOrNull(totals[idx], total)
                    if (next == null) {
                        overflowed[idx] = true
                        totals[idx] = 0L
                    } else {
                        totals[idx] = next
                    }
                }
                return
            }
            idx = (idx + 1) and mask
        }
        used[idx] = true
        keys[idx] = ymKey
        counts[idx] = count
        overflowed[idx] = isOverflow
        totals[idx] = if (isOverflow) 0L else total
        size += 1
    }

    fun findSlot(ymKey: Long): Int {
        val mask = keys.size - 1
        var idx = mixLongKeyHash(ymKey) and mask
        while (used[idx]) {
            if (keys[idx] == ymKey) return idx
            idx = (idx + 1) and mask
        }
        return -1
    }

    fun countAt(slot: Int): Int = counts[slot]
    fun totalAt(slot: Int): Long = totals[slot]
    fun isOverflowAt(slot: Int): Boolean = overflowed[slot]

    private fun rehash() {
        val oldKeys = keys
        val oldCounts = counts
        val oldTotals = totals
        val oldOverflowed = overflowed
        val oldUsed = used
        val newCap = oldKeys.size * 2
        keys = LongArray(newCap)
        counts = IntArray(newCap)
        totals = LongArray(newCap)
        overflowed = BooleanArray(newCap)
        used = BooleanArray(newCap)
        val mask = newCap - 1
        for (i in oldKeys.indices) {
            if (oldUsed[i]) {
                val k = oldKeys[i]
                var idx = mixLongKeyHash(k) and mask
                while (used[idx]) idx = (idx + 1) and mask
                used[idx] = true
                keys[idx] = k
                counts[idx] = oldCounts[i]
                totals[idx] = oldTotals[i]
                overflowed[idx] = oldOverflowed[i]
            }
        }
    }
}

internal fun buildSpendingPeriodOptions(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    owed: List<OwedEntity> = emptyList(),
    walletEffects: Map<Long, WalletEffect>? = null,
    amountsHidden: Boolean = false,
): List<PeriodOptionSummary> = buildSpendingPeriodOptionsImpl(
    filterState = filterState,
    transactions = transactions,
    categories = categories,
    accounts = accounts,
    today = today,
    locale = locale,
    settlementAllocations = settlementAllocations,
    owed = owed,
    walletEffects = walletEffects,
    amountsHidden = amountsHidden,
    isActive = null,
)

internal fun buildSpendingPeriodOptionsCancellable(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    owed: List<OwedEntity> = emptyList(),
    walletEffects: Map<Long, WalletEffect>? = null,
    amountsHidden: Boolean = false,
    isActive: () -> Boolean,
): List<PeriodOptionSummary> = buildSpendingPeriodOptionsImpl(
    filterState = filterState,
    transactions = transactions,
    categories = categories,
    accounts = accounts,
    today = today,
    locale = locale,
    settlementAllocations = settlementAllocations,
    owed = owed,
    walletEffects = walletEffects,
    amountsHidden = amountsHidden,
    isActive = isActive,
)

private fun buildSpendingPeriodOptionsImpl(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    today: LocalDate,
    locale: Locale,
    settlementAllocations: List<SettlementAllocationEntity>,
    owed: List<OwedEntity>,
    walletEffects: Map<Long, WalletEffect>?,
    amountsHidden: Boolean,
    isActive: (() -> Boolean)?,
): List<PeriodOptionSummary> {
    if (isActive != null && !isActive()) throw CancellationException("Spending period options superseded")
    val resolvedWalletEffects = walletEffects ?: buildSpendingWalletEffects(
        transactions = transactions,
        settlementAllocations = settlementAllocations,
        owed = owed,
        isActive = isActive,
    )
    val categoryMap = categories.associateBy { it.id }
    val accountMap = accounts.associateBy { it.id }
    val trimmedQuery = filterState.query.trim()
    val queryMatcher = if (trimmedQuery.isEmpty()) {
        null
    } else {
        PreparedTransactionQueryMatcher(
            rawQuery = trimmedQuery,
            categoryById = categoryMap,
            accountById = accountMap,
            nonCashOnZeroOrNonPositive = true,
            amountsHidden = amountsHidden,
            walletEffects = resolvedWalletEffects,
        )
    }
    val includeRoundOffs = filterState.includeRoundOffs
    val kindMode = filterState.kindMode
    val amountRange = filterState.amountRange
    val selectedAccountIds = filterState.selectedAccountIds

    val currentMonthYm = YearMonth.from(today)
    val currentMonthYmKey = currentMonthYm.year.toLong() * 12L + (currentMonthYm.monthValue - 1).toLong()
    val currentMonthStartEpoch = currentMonthYm.atDay(1).toEpochDay()

    val currentMonthFilter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, 0)
    val currentWeekFilter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.WEEK, 0)
    val currentYearFilter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.YEAR, 0)
    val curMonthRange = currentMonthFilter.epochRange(today)
    val curMonthStart = curMonthRange?.first ?: 1L
    val curMonthEnd = curMonthRange?.last ?: 0L
    val last7Range = SpendingPeriodFilter.Last7Days.epochRange(today)
    val last7Start = last7Range?.first ?: 1L
    val last7End = last7Range?.last ?: 0L
    val last30Range = SpendingPeriodFilter.Last30Days.epochRange(today)
    val last30Start = last30Range?.first ?: 1L
    val last30End = last30Range?.last ?: 0L
    val thisWeekRange = currentWeekFilter.epochRange(today)
    val thisWeekStart = thisWeekRange?.first ?: 1L
    val thisWeekEnd = thisWeekRange?.last ?: 0L
    val thisYearRange = currentYearFilter.epochRange(today)
    val thisYearStart = thisYearRange?.first ?: 1L
    val thisYearEnd = thisYearRange?.last ?: 0L

    val activePeriod = filterState.period
    val activePeriodRange = activePeriod.epochRange(today)
    val trackCustomActive = activePeriod is SpendingPeriodFilter.CustomRange ||
        (activePeriod is SpendingPeriodFilter.ChartBucket &&
            (activePeriod.period != SpendingChartPeriod.MONTH || activePeriod.offset > 0 || activePeriod.offset < -12) &&
            activePeriod != currentMonthFilter &&
            activePeriod != currentWeekFilter &&
            activePeriod != currentYearFilter)
    val activeStart = if (trackCustomActive && activePeriodRange != null) activePeriodRange.first else 1L
    val activeEnd = if (trackCustomActive && activePeriodRange != null) activePeriodRange.last else 0L

    var curMonthCount = 0; var curMonthTotal = 0L; var curMonthOverflow = false
    var last7Count = 0; var last7Total = 0L; var last7Overflow = false
    var last30Count = 0; var last30Total = 0L; var last30Overflow = false
    var thisWeekCount = 0; var thisWeekTotal = 0L; var thisWeekOverflow = false
    var thisYearCount = 0; var thisYearTotal = 0L; var thisYearOverflow = false
    var activeCount = 0; var activeTotal = 0L; var activeOverflow = false
    var totalMatchingCount = 0; var totalMatchingSum = 0L; var totalMatchingOverflow = false

    val topHistYms = LongArray(12)
    var topHistSize = 0
    var topHistMin = Long.MAX_VALUE

    var cachedHistStart = 1L
    var cachedHistEnd = 0L
    var cachedHistYmKey = Long.MIN_VALUE

    val monthAccumTable = PrimitiveMonthAccumTable(initialCapacity = 32)
    var batchYmKey = Long.MIN_VALUE
    var batchYmCount = 0
    var batchYmTotal = 0L
    var batchYmOverflow = false

    for (index in transactions.indices) {
        if (isActive != null && (index and 255) == 0 && !isActive()) {
            throw CancellationException("Spending period options superseded")
        }
        val tx = transactions[index]
        val day = tx.dateEpochDay
        var txHistYmKey = Long.MIN_VALUE
        if (day < currentMonthStartEpoch && day in VALID_EPOCH_DAYS) {
            if (day !in cachedHistStart..cachedHistEnd) {
                val ld = LocalDate.ofEpochDay(day)
                cachedHistStart = ld.withDayOfMonth(1).toEpochDay()
                cachedHistEnd = ld.withDayOfMonth(ld.lengthOfMonth()).toEpochDay()
                cachedHistYmKey = ld.year.toLong() * 12L + (ld.monthValue - 1).toLong()
            }
            txHistYmKey = cachedHistYmKey
            if (txHistYmKey < currentMonthYmKey && !(topHistSize == 12 && txHistYmKey <= topHistMin)) {
                var dup = false
                for (i in 0 until topHistSize) {
                    if (topHistYms[i] == txHistYmKey) {
                        dup = true
                        break
                    }
                }
                if (!dup) {
                    if (topHistSize < 12) {
                        topHistYms[topHistSize] = txHistYmKey
                        topHistSize += 1
                        if (txHistYmKey < topHistMin) topHistMin = txHistYmKey
                    } else {
                        var minIdx = 0
                        for (i in 1 until 12) {
                            if (topHistYms[i] < topHistYms[minIdx]) minIdx = i
                        }
                        topHistYms[minIdx] = txHistYmKey
                        var newMin = topHistYms[0]
                        for (i in 1 until 12) {
                            if (topHistYms[i] < newMin) newMin = topHistYms[i]
                        }
                        topHistMin = newMin
                    }
                }
            }
        }

        val matchesType = when (kindMode) {
            SpendingKindMode.EXPENSE -> tx.type == TransactionType.EXPENSE
            SpendingKindMode.INCOME -> tx.type == TransactionType.INCOME
            SpendingKindMode.ALL -> true
            SpendingKindMode.TRANSFER -> tx.type == TransactionType.TRANSFER
        }
        if (!matchesType) continue
        if (!amountRange.matches(tx.amountPaise)) continue
        if (!transactionMatchesAccountSelection(tx, selectedAccountIds, resolvedWalletEffects)) continue
        if (queryMatcher != null && !queryMatcher.matches(tx)) continue

        val contrib: Long? = when (kindMode) {
            SpendingKindMode.EXPENSE -> {
                if (!tx.isExcludedFromCalculations && (includeRoundOffs || !tx.isSettlementRoundoff)) {
                    val share = tx.mySharePaise ?: tx.amountPaise
                    if (tx.amountPaise < 0L || share == Long.MIN_VALUE) null else share.coerceAtLeast(0L)
                } else 0L
            }
            SpendingKindMode.INCOME -> {
                if (!tx.isExcludedFromCalculations && (includeRoundOffs || !tx.isSettlementRoundoff) && tx.recordAsIncome) {
                    if (tx.amountPaise < 0L) null else tx.amountPaise.coerceAtLeast(0L)
                } else 0L
            }
            SpendingKindMode.TRANSFER -> checkedAbsOrNull(tx.amountPaise)
            SpendingKindMode.ALL -> transactionFinancialContributionPaiseOrNull(tx, includeRoundOffs)
        }

        totalMatchingCount += 1
        if (contrib == null) {
            totalMatchingOverflow = true
        } else if (!totalMatchingOverflow) {
            val next = checkedAddOrNull(totalMatchingSum, contrib)
            if (next == null) totalMatchingOverflow = true else totalMatchingSum = next
        }

        if (day in curMonthStart..curMonthEnd) {
            curMonthCount++
            if (contrib == null) curMonthOverflow = true else if (!curMonthOverflow) {
                val next = checkedAddOrNull(curMonthTotal, contrib)
                if (next == null) curMonthOverflow = true else curMonthTotal = next
            }
        }
        if (day in last7Start..last7End) {
            last7Count++
            if (contrib == null) last7Overflow = true else if (!last7Overflow) {
                val next = checkedAddOrNull(last7Total, contrib)
                if (next == null) last7Overflow = true else last7Total = next
            }
        }
        if (day in last30Start..last30End) {
            last30Count++
            if (contrib == null) last30Overflow = true else if (!last30Overflow) {
                val next = checkedAddOrNull(last30Total, contrib)
                if (next == null) last30Overflow = true else last30Total = next
            }
        }
        if (day in thisWeekStart..thisWeekEnd) {
            thisWeekCount++
            if (contrib == null) thisWeekOverflow = true else if (!thisWeekOverflow) {
                val next = checkedAddOrNull(thisWeekTotal, contrib)
                if (next == null) thisWeekOverflow = true else thisWeekTotal = next
            }
        }
        if (day in thisYearStart..thisYearEnd) {
            thisYearCount++
            if (contrib == null) thisYearOverflow = true else if (!thisYearOverflow) {
                val next = checkedAddOrNull(thisYearTotal, contrib)
                if (next == null) thisYearOverflow = true else thisYearTotal = next
            }
        }
        if (trackCustomActive && (activePeriodRange == null || day in activeStart..activeEnd)) {
            activeCount++
            if (contrib == null) activeOverflow = true else if (!activeOverflow) {
                val next = checkedAddOrNull(activeTotal, contrib)
                if (next == null) activeOverflow = true else activeTotal = next
            }
        }
        if (txHistYmKey != Long.MIN_VALUE) {
            if (txHistYmKey == batchYmKey) {
                batchYmCount += 1
                if (contrib == null) {
                    batchYmOverflow = true
                } else if (!batchYmOverflow) {
                    val next = checkedAddOrNull(batchYmTotal, contrib)
                    if (next == null) batchYmOverflow = true else batchYmTotal = next
                }
            } else {
                if (batchYmCount > 0) {
                    monthAccumTable.add(batchYmKey, batchYmCount, batchYmTotal, batchYmOverflow)
                }
                batchYmKey = txHistYmKey
                batchYmCount = 1
                batchYmOverflow = contrib == null
                batchYmTotal = contrib ?: 0L
            }
        }
    }
    if (batchYmCount > 0) {
        monthAccumTable.add(batchYmKey, batchYmCount, batchYmTotal, batchYmOverflow)
    }
    if (isActive != null && !isActive()) throw CancellationException("Spending period options superseded")

    // Sort topHistYms[0 until topHistSize] descending via insertion sort.
    for (i in 1 until topHistSize) {
        val v = topHistYms[i]
        var j = i - 1
        while (j >= 0 && topHistYms[j] < v) {
            topHistYms[j + 1] = topHistYms[j]
            j--
        }
        topHistYms[j + 1] = v
    }

    val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    val result = ArrayList<PeriodOptionSummary>(topHistSize + 7)
    var nextId = 0

    fun appendOption(
        label: String,
        subtitle: String?,
        periodFilter: SpendingPeriodFilter,
        count: Int,
        total: Long,
        totalUnavailable: Boolean,
        insertAt: Int = -1,
    ) {
        val item = PeriodOptionSummary(
            id = "period_${nextId}_${periodFilter.toPersistedString()}",
            label = label,
            subtitle = subtitle,
            filter = periodFilter,
            transactionCount = count,
            totalAmountPaise = if (totalUnavailable) 0L else total,
            isSelected = activePeriod == periodFilter,
            totalUnavailable = totalUnavailable,
        )
        nextId += 1
        if (insertAt >= 0) result.add(insertAt, item) else result.add(item)
    }

    appendOption(currentMonthFilter.headerTitle(today, locale), "This month", currentMonthFilter, curMonthCount, curMonthTotal, curMonthOverflow)
    appendOption("Last 7 Days", "7 days to today", SpendingPeriodFilter.Last7Days, last7Count, last7Total, last7Overflow)
    appendOption("Last 30 Days", "Rolling 30 days", SpendingPeriodFilter.Last30Days, last30Count, last30Total, last30Overflow)
    appendOption("This Week", currentWeekFilter.headerTitle(today, locale), currentWeekFilter, thisWeekCount, thisWeekTotal, thisWeekOverflow)
    appendOption(currentYearFilter.headerTitle(today, locale), "Financial year", currentYearFilter, thisYearCount, thisYearTotal, thisYearOverflow)

    var activeInPresets = activePeriod == currentMonthFilter ||
        activePeriod == SpendingPeriodFilter.Last7Days ||
        activePeriod == SpendingPeriodFilter.Last30Days ||
        activePeriod == currentWeekFilter ||
        activePeriod == currentYearFilter ||
        activePeriod == SpendingPeriodFilter.AllDates

    for (i in 0 until topHistSize) {
        val ymKey = topHistYms[i]
        val ym = YearMonth.of(ymKey.floorDiv(12).toInt(), ymKey.mod(12) + 1)
        val offset = ((ym.year - currentMonthYm.year) * 12) + (ym.monthValue - currentMonthYm.monthValue)
        val filter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, offset)
        if (filter == activePeriod) activeInPresets = true
        val slot = monthAccumTable.findSlot(ymKey)
        val c = if (slot >= 0) monthAccumTable.countAt(slot) else 0
        val t = if (slot >= 0) monthAccumTable.totalAt(slot) else 0L
        val ovf = slot >= 0 && monthAccumTable.isOverflowAt(slot)
        appendOption(ym.format(monthFormatter), "Monthly", filter, c, t, ovf)
    }

    appendOption("All Dates", "Complete history", SpendingPeriodFilter.AllDates, totalMatchingCount, totalMatchingSum, totalMatchingOverflow)

    if (!activeInPresets) {
        if (activePeriod is SpendingPeriodFilter.ChartBucket) {
            val activeSub = when (activePeriod.period) {
                SpendingChartPeriod.WEEK -> "Weekly"
                SpendingChartPeriod.MONTH -> "Monthly"
                SpendingChartPeriod.YEAR -> "Financial year"
            }
            val (c, t, ovf) = if (trackCustomActive) {
                Triple(activeCount, if (activeOverflow) 0L else activeTotal, activeOverflow)
            } else {
                val activeYm = currentMonthYm.plusMonths(activePeriod.offset.toLong())
                val activeYmKey = activeYm.year.toLong() * 12L + (activeYm.monthValue - 1).toLong()
                val slot = monthAccumTable.findSlot(activeYmKey)
                if (slot >= 0) {
                    val slotOvf = monthAccumTable.isOverflowAt(slot)
                    Triple(monthAccumTable.countAt(slot), if (slotOvf) 0L else monthAccumTable.totalAt(slot), slotOvf)
                } else {
                    Triple(0, 0L, false)
                }
            }
            // Match historical ID indexing order where CustomRange/activeBucket was inserted before mapping indices
            result.add(1, PeriodOptionSummary(
                id = "period_active_${activePeriod.toPersistedString()}",
                label = activePeriod.headerTitle(today, locale),
                subtitle = activeSub,
                filter = activePeriod,
                transactionCount = c,
                totalAmountPaise = t,
                isSelected = true,
                totalUnavailable = ovf,
            ))
        } else if (activePeriod is SpendingPeriodFilter.CustomRange) {
            result.add(0, PeriodOptionSummary(
                id = "period_active_${activePeriod.toPersistedString()}",
                label = activePeriod.headerTitle(today, locale),
                subtitle = "Custom range",
                filter = activePeriod,
                transactionCount = activeCount,
                totalAmountPaise = if (activeOverflow) 0L else activeTotal,
                isSelected = true,
                totalUnavailable = activeOverflow,
            ))
        }
    }
    return result
}
