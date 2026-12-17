package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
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
    ) : SpendingActiveChip {
        override val id: String = "chip_amount"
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
)

data class PeriodOptionSummary(
    val id: String,
    val label: String,
    val subtitle: String? = null,
    val filter: SpendingPeriodFilter,
    val transactionCount: Int,
    val totalAmountPaise: Long,
    val isSelected: Boolean,
)

data class SpendingDerivedPresentation(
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
)

internal fun transactionMatchesAccountSelection(
    tx: TransactionEntity,
    selectedAccountIds: Set<Long>,
): Boolean {
    if (selectedAccountIds.isEmpty()) return true
    val isNonCash = tx.isSettlementRoundoff || !tx.affectsWalletBalance || tx.accountId <= 0L
    if (isNonCash && NON_CASH_ACCOUNT_FILTER_ID in selectedAccountIds) return true
    return tx.accountId in selectedAccountIds ||
        (tx.destinationAccountId != null && tx.destinationAccountId in selectedAccountIds)
}

internal fun transactionMatchesQueryWithMaps(
    tx: TransactionEntity,
    trimmedQuery: String,
    categoryMap: Map<Long, CategoryEntity>,
    accountMap: Map<Long, AccountEntity>,
): Boolean {
    if (trimmedQuery.isEmpty()) return true
    val catName = categoryMap[tx.categoryId]?.name
    val accNames = buildList(3) {
        accountMap[tx.accountId]?.name?.let(::add)
        tx.destinationAccountId?.let { dst -> accountMap[dst]?.name?.let(::add) }
        if (tx.isSettlementRoundoff || !tx.affectsWalletBalance || tx.accountId <= 0L) {
            add("Non-cash")
        }
    }
    return TransactionDateFilter.matchesTransactionQueryWithMeta(
        t = tx,
        query = trimmedQuery,
        categoryName = catName,
        accountNames = accNames,
    )
}

internal fun resolveEffectiveCategoryIdForChart(
    tx: TransactionEntity,
    categoryMap: Map<Long, CategoryEntity>,
): Long {
    if (categoryMap.containsKey(tx.categoryId)) return tx.categoryId
    return if (tx.type == TransactionType.INCOME) FALLBACK_INCOME_CATEGORY_ID else FALLBACK_EXPENSE_CATEGORY_ID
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

fun deriveSpendingPresentation(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    isLoading: Boolean = false,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
): SpendingDerivedPresentation {
    val categoryMap = categories.associateBy { it.id }
    val accountMap = accounts.associateBy { it.id }
    val periodRange = filterState.period.epochRange(today)
    val trimmedQuery = filterState.query.trim()
    val hasRoundOffs = transactions.any { it.isSettlementRoundoff }
    val effectiveIncludeRoundOffs = if (hasRoundOffs) filterState.includeRoundOffs else true

    // Base matches before account and category selection (tracks period, search, amount, kindMode)
    val baseBeforeAccount = transactions.filter { tx ->
        val matchesType = when (filterState.kindMode) {
            SpendingKindMode.EXPENSE -> tx.type == TransactionType.EXPENSE
            SpendingKindMode.INCOME -> tx.type == TransactionType.INCOME
            SpendingKindMode.ALL -> true
            SpendingKindMode.TRANSFER -> tx.type == TransactionType.TRANSFER
        }
        if (!matchesType) return@filter false
        if (periodRange != null && tx.dateEpochDay !in periodRange) return@filter false
        if (!filterState.amountRange.matches(tx.amountPaise)) return@filter false
        transactionMatchesQueryWithMaps(tx, trimmedQuery, categoryMap, accountMap)
    }

    val accountCounts = HashMap<Long, Int>()
    for (tx in baseBeforeAccount) {
        val isNonCash = tx.isSettlementRoundoff || !tx.affectsWalletBalance || tx.accountId <= 0L
        if (isNonCash) {
            accountCounts[NON_CASH_ACCOUNT_FILTER_ID] = (accountCounts[NON_CASH_ACCOUNT_FILTER_ID] ?: 0) + 1
        }
        if (tx.accountId > 0L) {
            accountCounts[tx.accountId] = (accountCounts[tx.accountId] ?: 0) + 1
        }
        val dst = tx.destinationAccountId
        if (dst != null && dst > 0L && dst != tx.accountId) {
            accountCounts[dst] = (accountCounts[dst] ?: 0) + 1
        }
    }

    val sharedFiltered = baseBeforeAccount.filter { tx ->
        transactionMatchesAccountSelection(tx, filterState.selectedAccountIds)
    }
    val expenseScopeCount = if (filterState.kindMode == SpendingKindMode.EXPENSE) {
        sharedFiltered.size
    } else {
        transactions.count { tx ->
            tx.type == TransactionType.EXPENSE &&
                (periodRange == null || tx.dateEpochDay in periodRange) &&
                filterState.amountRange.matches(tx.amountPaise) &&
                transactionMatchesAccountSelection(tx, filterState.selectedAccountIds) &&
                transactionMatchesQueryWithMaps(tx, trimmedQuery, categoryMap, accountMap)
        }
    }

    val donutInput = if (filterState.kindMode == SpendingKindMode.EXPENSE || filterState.kindMode == SpendingKindMode.INCOME) {
        sharedFiltered
    } else {
        // When secondary scope ALL/TRANSFER is active, derive the chart from shared period/search/amount/account
        // filters without blocking Expense/Income rows or mixing Transfers into category slices.
        transactions.filter { tx ->
            tx.type != TransactionType.TRANSFER &&
                (periodRange == null || tx.dateEpochDay in periodRange) &&
                filterState.amountRange.matches(tx.amountPaise) &&
                transactionMatchesAccountSelection(tx, filterState.selectedAccountIds) &&
                transactionMatchesQueryWithMaps(tx, trimmedQuery, categoryMap, accountMap)
        }
    }

    val startEpoch = periodRange?.first ?: Long.MIN_VALUE
    val endEpoch = periodRange?.last ?: Long.MAX_VALUE
    val chartIsIncome = filterState.activeChartSide == CategorySplitSide.INCOME
    val donutSplits = SpendingChartsCalculator.computeCategorySplitsForRange(
        transactions = donutInput,
        categories = categories,
        startEpochDay = startEpoch,
        endEpochDay = endEpoch,
        isIncome = chartIsIncome,
        includeRoundOffs = effectiveIncludeRoundOffs,
    )
    val donutTotalPaise = donutSplits.sumOf { it.amountPaise }

    val requestedCatId = filterState.selectedCategoryId
    val resolvedCategoryId = when {
        requestedCatId == null -> null
        isLoading -> requestedCatId
        donutSplits.any { it.categoryId == requestedCatId } -> requestedCatId
        else -> null
    }

    val categoryFiltered = if (resolvedCategoryId == null) {
        sharedFiltered
    } else {
        sharedFiltered.filter { tx ->
            tx.type != TransactionType.TRANSFER &&
                resolveEffectiveCategoryIdForChart(tx, categoryMap) == resolvedCategoryId
        }
    }

    val finalTransactions = categoryFiltered.sortedWith(
        compareByDescending<TransactionEntity> { it.dateEpochDay }
            .thenByDescending { it.id },
    )

    val dateGroups = ArrayList<SpendingDateGroup>()
    var currentEpoch: Long? = null
    var bucket = ArrayList<TransactionEntity>()
    fun flushBucket(day: Long, items: List<TransactionEntity>) {
        var net = 0L
        var transfers = 0L
        var allTransfers = items.isNotEmpty()
        var hasExcluded = false
        for (item in items) {
            if (item.isExcludedFromCalculations) hasExcluded = true
            if (item.type == TransactionType.TRANSFER) {
                transfers += abs(item.amountPaise)
            } else {
                allTransfers = false
            }
            net += transactionFinancialContributionPaise(item, effectiveIncludeRoundOffs)
        }
        dateGroups.add(
            SpendingDateGroup(
                epochDay = day,
                transactions = items,
                netAmountPaise = net,
                transferAmountPaise = transfers,
                isTransferOnly = allTransfers,
                hasExcludedTransactions = hasExcluded,
            ),
        )
    }
    for (tx in finalTransactions) {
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

    var summaryNet = 0L
    var summaryTransfers = 0L
    var summaryAllTransfers = finalTransactions.isNotEmpty()
    var summaryHasExcluded = false
    for (tx in finalTransactions) {
        if (tx.isExcludedFromCalculations) summaryHasExcluded = true
        if (tx.type == TransactionType.TRANSFER) {
            summaryTransfers += abs(tx.amountPaise)
        } else {
            summaryAllTransfers = false
        }
        summaryNet += transactionFinancialContributionPaise(tx, effectiveIncludeRoundOffs)
    }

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
            add(SpendingActiveChip.AmountChip(formatAmountRangeChipLabel(filterState.amountRange)))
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
        summaryNetPaise = summaryNet,
        summaryTransferPaise = summaryTransfers,
        summaryIsTransferOnly = summaryAllTransfers,
        summaryHasExcludedTransactions = summaryHasExcluded,
        accountMatchCounts = accountCounts,
        expenseScopeCount = expenseScopeCount,
        hasRoundOffs = hasRoundOffs,
        activeChips = chips,
        showClearAllChip = chips.size >= 2,
    )
}

internal fun formatAmountRangeChipLabel(range: TransactionAmountRange): String {
    SpendingAmountPreset.matchingPreset(range)?.let { return it.label }
    val min = range.minimumPaise
    val max = range.maximumPaise
    return when {
        min != null && max != null -> "${com.spendtrack.app.domain.money(min)} – ${com.spendtrack.app.domain.money(max)}"
        min != null -> "From ${com.spendtrack.app.domain.money(min)}"
        max != null -> "Up to ${com.spendtrack.app.domain.money(max)}"
        else -> "Amount"
    }
}

fun buildSpendingPeriodOptions(
    filterState: SpendingFilterState,
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
): List<PeriodOptionSummary> {
    val categoryMap = categories.associateBy { it.id }
    val accountMap = accounts.associateBy { it.id }
    val trimmedQuery = filterState.query.trim()
    val hasRoundOffs = transactions.any { it.isSettlementRoundoff }
    val effectiveIncludeRoundOffs = if (hasRoundOffs) filterState.includeRoundOffs else true

    // Apply all active non-period filters so each period summary stays truthful to the current view.
    val prePeriodScoped = transactions.filter { tx ->
        val matchesType = when (filterState.kindMode) {
            SpendingKindMode.EXPENSE -> tx.type == TransactionType.EXPENSE
            SpendingKindMode.INCOME -> tx.type == TransactionType.INCOME
            SpendingKindMode.ALL -> true
            SpendingKindMode.TRANSFER -> tx.type == TransactionType.TRANSFER
        }
        if (!matchesType) return@filter false
        if (!filterState.amountRange.matches(tx.amountPaise)) return@filter false
        if (!transactionMatchesAccountSelection(tx, filterState.selectedAccountIds)) return@filter false
        transactionMatchesQueryWithMaps(tx, trimmedQuery, categoryMap, accountMap)
    }

    fun summarizeFor(optionFilter: SpendingPeriodFilter): Pair<Int, Long> {
        val range = optionFilter.epochRange(today)
        var count = 0
        var total = 0L
        for (tx in prePeriodScoped) {
            if (range != null && tx.dateEpochDay !in range) continue
            count += 1
            total += when (filterState.kindMode) {
                SpendingKindMode.EXPENSE -> {
                    if (!tx.isExcludedFromCalculations && (effectiveIncludeRoundOffs || !tx.isSettlementRoundoff)) {
                        (tx.mySharePaise ?: tx.amountPaise).coerceAtLeast(0L)
                    } else 0L
                }
                SpendingKindMode.INCOME -> {
                    if (!tx.isExcludedFromCalculations && (effectiveIncludeRoundOffs || !tx.isSettlementRoundoff) && tx.recordAsIncome) {
                        tx.amountPaise.coerceAtLeast(0L)
                    } else 0L
                }
                SpendingKindMode.TRANSFER -> abs(tx.amountPaise)
                SpendingKindMode.ALL -> transactionFinancialContributionPaise(tx, effectiveIncludeRoundOffs)
            }
        }
        return count to total
    }

    val currentMonthYm = YearMonth.from(today)
    val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    val currentMonthFilter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, 0)
    val currentWeekFilter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.WEEK, 0)
    val currentYearFilter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.YEAR, 0)

    val presets = mutableListOf<Triple<String, String?, SpendingPeriodFilter>>(
        Triple(currentMonthFilter.headerTitle(today, locale), "This month", currentMonthFilter),
        Triple("Last 7 Days", currentWeekFilter.headerTitle(today, locale).let { "7 days to today" }, SpendingPeriodFilter.Last7Days),
        Triple("Last 30 Days", "Rolling 30 days", SpendingPeriodFilter.Last30Days),
        Triple("This Week", currentWeekFilter.headerTitle(today, locale), currentWeekFilter),
        Triple(currentYearFilter.headerTitle(today, locale), "Financial year", currentYearFilter),
    )

    // Dynamically generate recent historical months present in transactions (no hardcoded dates).
    val historicalMonths = transactions.asSequence()
        .mapNotNull { tx ->
            if (tx.dateEpochDay in VALID_EPOCH_DAYS) {
                YearMonth.from(LocalDate.ofEpochDay(tx.dateEpochDay))
            } else {
                null
            }
        }
        .filter { it < currentMonthYm }
        .distinct()
        .sortedDescending()
        .take(12)
        .toList()

    historicalMonths.forEach { ym ->
        val offset = ((ym.year - currentMonthYm.year) * 12) + (ym.monthValue - currentMonthYm.monthValue)
        val filter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, offset)
        presets.add(Triple(ym.format(monthFormatter), "Monthly", filter))
    }

    presets.add(Triple("All Dates", "Complete history", SpendingPeriodFilter.AllDates))

    val activePeriod = filterState.period
    if (activePeriod is SpendingPeriodFilter.ChartBucket && presets.none { it.third == activePeriod }) {
        val activeSub = when (activePeriod.period) {
            SpendingChartPeriod.WEEK -> "Weekly"
            SpendingChartPeriod.MONTH -> "Monthly"
            SpendingChartPeriod.YEAR -> "Financial year"
        }
        presets.add(1, Triple(activePeriod.headerTitle(today, locale), activeSub, activePeriod))
    } else if (activePeriod is SpendingPeriodFilter.CustomRange) {
        presets.add(0, Triple(activePeriod.headerTitle(today, locale), "Custom range", activePeriod))
    }

    return presets.mapIndexed { idx, (label, subtitle, periodFilter) ->
        val (count, total) = summarizeFor(periodFilter)
        PeriodOptionSummary(
            id = "period_${idx}_${periodFilter.toPersistedString()}",
            label = label,
            subtitle = subtitle,
            filter = periodFilter,
            transactionCount = count,
            totalAmountPaise = total,
            isSelected = filterState.period == periodFilter,
        )
    }
}
