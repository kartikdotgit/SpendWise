package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.WalletEffect
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.charts.CategorySplitSide
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class SpendingUnifiedFilterTest {

    private val today = LocalDate.of(2026, 12, 16)
    private val dec16 = today.toEpochDay()
    private val dec15 = LocalDate.of(2026, 12, 15).toEpochDay()
    private val nov20 = LocalDate.of(2026, 11, 20).toEpochDay()
    private val feb29Leap = LocalDate.of(2024, 2, 29).toEpochDay()

    private val accounts = listOf(
        TestFixtures.account(id = 1L, name = "HDFC Savings", bank = "HDFC", maskedNumber = "4821", balancePaise = 1_00_000_00L),
        TestFixtures.account(id = 2L, name = "Amazon Pay ICICI", bank = "ICICI", maskedNumber = "9012", isCreditCard = true, creditLimitPaise = 1_50_000_00L, balancePaise = 12_000_00L),
        TestFixtures.account(id = 3L, name = "Cash Wallet", bank = "Wallet", maskedNumber = "", balancePaise = 4_000_00L),
    )

    private val categories = listOf(
        CategoryEntity(id = 10L, name = "Groceries", isIncomeCategory = false, colorHex = "#7AD896"),
        CategoryEntity(id = 11L, name = "Dining Out", isIncomeCategory = false, colorHex = "#FFB77C"),
        CategoryEntity(id = 20L, name = "Salary", isIncomeCategory = true, recordAsIncome = true),
        CategoryEntity(id = 21L, name = "Refund", isIncomeCategory = true, recordAsIncome = false),
    )

    @Test
    fun periodFilter_computesRangesLabelsSteppingAndPersistenceAccurately() {
        val thisMonth = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, offset = 0)
        assertEquals(
            LocalDate.of(2026, 12, 1).toEpochDay()..LocalDate.of(2026, 12, 31).toEpochDay(),
            thisMonth.epochRange(today),
        )
        assertEquals("December 2026", thisMonth.headerTitle(today, Locale.ENGLISH))
        assertEquals("Dec 2026", thisMonth.compactPillLabel(today, Locale.ENGLISH))
        assertTrue(thisMonth.canStepBackward)
        assertFalse(thisMonth.canStepForward)

        val prevMonth = thisMonth.step(-1) as SpendingPeriodFilter.ChartBucket
        assertEquals(-1, prevMonth.offset)
        assertTrue(prevMonth.canStepForward)
        assertEquals("November 2026", prevMonth.headerTitle(today, Locale.ENGLISH))
        assertEquals(thisMonth, prevMonth.step(+1))

        val leapFeb = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, offset = 0)
            .epochRange(LocalDate.of(2024, 2, 10))
        assertTrue(feb29Leap in leapFeb!!)

        val last7 = SpendingPeriodFilter.Last7Days
        assertEquals((dec16 - 6L)..dec16, last7.epochRange(today))
        assertFalse(last7.canStepBackward)
        assertNull(last7.selectedPresetChip)

        val custom = SpendingPeriodFilter.CustomRange(dec15, dec16)
        assertEquals(custom, SpendingPeriodFilter.fromPersistedString(custom.toPersistedString()))
        assertEquals(DateFilterType.THIS_MONTH, thisMonth.toTransactionDateFilter().type)
        assertEquals(DateFilterType.ALL_DATES, SpendingPeriodFilter.AllDates.toTransactionDateFilter().type)
        assertEquals(thisMonth, SpendingPeriodFilter.fromTransactionDateFilter(TransactionDateFilter(DateFilterType.THIS_MONTH), today))
    }

    @Test
    fun amountPresetsAndCustomValidation_handleBoundariesDecimalsNegativesAndLargeInputs() {
        assertTrue(SpendingAmountPreset.UNDER_100.range.matches(9_999L))
        assertFalse(SpendingAmountPreset.UNDER_100.range.matches(10_000L))
        assertTrue(SpendingAmountPreset.BETWEEN_100_500.range.matches(10_000L))
        assertTrue(SpendingAmountPreset.BETWEEN_100_500.range.matches(50_000L))
        assertFalse(SpendingAmountPreset.BETWEEN_100_500.range.matches(50_001L))
        assertTrue(SpendingAmountPreset.BETWEEN_500_2000.range.matches(50_000L))
        assertTrue(SpendingAmountPreset.BETWEEN_500_2000.range.matches(2_00_000L))
        assertTrue(SpendingAmountPreset.OVER_2000.range.matches(99_99_99_999_00L))
        assertFalse(SpendingAmountPreset.OVER_2000.range.matches(1_99_999L))

        val validDecimal = validateCustomAmountRange("125.75", "500.50")
        assertTrue(validDecimal.isValid)
        assertEquals(TransactionAmountRange(12_575L, 50_050L), validDecimal.range)

        val openStart = validateCustomAmountRange("", "250")
        assertTrue(openStart.isValid)
        assertEquals(TransactionAmountRange(null, 25_000L), openStart.range)

        assertFalse(validateCustomAmountRange("-10", "500").isValid)
        assertFalse(validateCustomAmountRange("500", "100").isValid)
        assertFalse(validateCustomAmountRange("abc", "100").isValid)
        assertFalse(validateCustomAmountRange("99999999999999999999999", "").isValid)
    }

    @Test
    fun derivePresentation_enforcesUnifiedDatasetDonutParityAndCategoryFiltering() {
        val txns = listOf(
            // Shared groceries: amount ₹1200, myShare ₹600
            TestFixtures.tx(id = 1L, accountId = 1L, categoryId = 10L, type = TransactionType.EXPENSE, amountPaise = 1_200_00L, isShared = true, mySharePaise = 600_00L, sharedWith = "Priya", dateEpochDay = dec16),
            // Dining out: ₹400 on Amazon Pay card
            TestFixtures.tx(id = 2L, accountId = 2L, categoryId = 11L, type = TransactionType.EXPENSE, amountPaise = 400_00L, description = "Cafe Coffee", dateEpochDay = dec16),
            // Excluded expense: visible in list, excluded from donut & summary totals
            TestFixtures.tx(id = 3L, accountId = 1L, categoryId = 10L, type = TransactionType.EXPENSE, amountPaise = 9_999_00L, description = "Excluded Adjustment", isExcludedFromCalculations = true, dateEpochDay = dec15),
            // Uncategorized fallback expense -> should fall under -1L "Other"
            TestFixtures.tx(id = 4L, accountId = 3L, categoryId = 999L, type = TransactionType.EXPENSE, amountPaise = 200_00L, description = "Misc Cash", dateEpochDay = dec15),
            // Transfer in current month -> NOT in expense donut, visible in ALL/TRANSFER
            TestFixtures.tx(id = 5L, accountId = 1L, destinationAccountId = 2L, categoryId = 10L, type = TransactionType.TRANSFER, amountPaise = 5_000_00L, description = "Card Bill", dateEpochDay = dec16),
            // Income in current month
            TestFixtures.tx(id = 6L, accountId = 1L, categoryId = 20L, type = TransactionType.INCOME, amountPaise = 50_000_00L, recordAsIncome = true, dateEpochDay = dec15),
            // Historical Nov grocery expense -> outside Month(0), shown in Month(-1) or AllDates
            TestFixtures.tx(id = 7L, accountId = 1L, categoryId = 10L, type = TransactionType.EXPENSE, amountPaise = 800_00L, dateEpochDay = nov20),
        )

        val baseState = SpendingFilterState(
            kindMode = SpendingKindMode.EXPENSE,
            period = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, 0),
        )
        val basePres = deriveSpendingPresentation(
            filterState = baseState,
            transactions = txns,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
        )

        // Donut total uses Groceries(600) + Dining Out(400) + Other(200) = 1200 (excludes id=3, transfer id=5, nov id=7)
        assertEquals(1_200_00L, basePres.donutTotalPaise)
        assertEquals(listOf(10L, 11L, -1L), basePres.donutSplits.map { it.categoryId })
        assertEquals(listOf(2L, 1L, 4L, 3L), basePres.finalTransactions.map { it.id })
        assertEquals(-1_200_00L, basePres.summaryNetPaise)
        assertEquals(2, basePres.dateGroups.size)
        assertEquals(dec16, basePres.dateGroups[0].epochDay)
        assertEquals(-1_000_00L, basePres.dateGroups[0].netAmountPaise)
        assertEquals(-200_00L, basePres.dateGroups[1].netAmountPaise)

        // Selecting Groceries filters finalTransactions ONLY, keeping complete donut distribution
        val selectedGroceries = deriveSpendingPresentation(
            filterState = baseState.copy(selectedCategoryId = 10L),
            transactions = txns,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
        )
        assertEquals(1_200_00L, selectedGroceries.donutTotalPaise)
        assertEquals(3, selectedGroceries.donutSplits.size)
        assertEquals(listOf(1L, 3L), selectedGroceries.finalTransactions.map { it.id })
        assertEquals(-600_00L, selectedGroceries.summaryNetPaise)

        // Selecting uncategorized "Other" (-1L) slice filters only uncategorized expenses
        val selectedOther = deriveSpendingPresentation(
            filterState = baseState.copy(selectedCategoryId = -1L),
            transactions = txns,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
        )
        assertEquals(listOf(4L), selectedOther.finalTransactions.map { it.id })
        assertEquals(-200_00L, selectedOther.summaryNetPaise)

        // Search by account name matches Amazon Pay tx
        val accountSearch = deriveSpendingPresentation(
            filterState = baseState.copy(query = "Amazon Pay"),
            transactions = txns,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
        )
        assertEquals(listOf(2L), accountSearch.finalTransactions.map { it.id })
        assertEquals(400_00L, accountSearch.donutTotalPaise)

        // Switching Expense -> Income clears category while preserving search & secondary filters
        val switchedToIncome = baseState.copy(
            selectedCategoryId = 10L,
            selectedAccountIds = setOf(1L),
            query = "HDFC",
        ).withKindMode(SpendingKindMode.INCOME)
        assertNull(switchedToIncome.selectedCategoryId)
        assertEquals(SpendingKindMode.INCOME, switchedToIncome.kindMode)
        assertEquals(setOf(1L), switchedToIncome.selectedAccountIds)
        assertEquals("HDFC", switchedToIncome.query)

        // Reset secondary filters keeps period, mode, search, and category
        val resetSecondary = baseState.copy(
            selectedCategoryId = 10L,
            selectedAccountIds = setOf(1L, 2L),
            amountRange = SpendingAmountPreset.OVER_2000.range,
            query = "priya",
        ).resetSecondaryFilters()
        assertTrue(resetSecondary.selectedAccountIds.isEmpty())
        assertFalse(resetSecondary.amountRange.isActive)
        assertEquals(10L, resetSecondary.selectedCategoryId)
        assertEquals("priya", resetSecondary.query)
        assertEquals(baseState.period, resetSecondary.period)

        // Clear all additional filters keeps period and Expense/Income mode
        val clearedAll = baseState.copy(
            kindMode = SpendingKindMode.INCOME,
            selectedCategoryId = 20L,
            selectedAccountIds = setOf(1L),
            amountRange = SpendingAmountPreset.OVER_2000.range,
            query = "salary",
        ).clearAllAdditionalFilters()
        assertEquals(SpendingKindMode.INCOME, clearedAll.kindMode)
        assertEquals(baseState.period, clearedAll.period)
        assertNull(clearedAll.selectedCategoryId)
        assertTrue(clearedAll.selectedAccountIds.isEmpty())
        assertFalse(clearedAll.amountRange.isActive)
        assertEquals("", clearedAll.query)

        // Invalid category is auto-cleared when not loading, preserved while loading
        val staleCategoryPres = deriveSpendingPresentation(
            filterState = baseState.copy(selectedCategoryId = 9999L),
            transactions = txns,
            categories = categories,
            accounts = accounts,
            isLoading = false,
            today = today,
            locale = Locale.ENGLISH,
        )
        assertNull(staleCategoryPres.resolvedCategoryId)
        val loadingPres = deriveSpendingPresentation(
            filterState = baseState.copy(selectedCategoryId = 9999L),
            transactions = emptyList(),
            categories = categories,
            accounts = accounts,
            isLoading = true,
            today = today,
            locale = Locale.ENGLISH,
        )
        assertEquals(9999L, loadingPres.resolvedCategoryId)

        // Transfer mode isolates transfers cleanly without corrupting Expense donut
        val transferModePres = deriveSpendingPresentation(
            filterState = baseState.copy(kindMode = SpendingKindMode.TRANSFER),
            transactions = txns,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
        )
        assertEquals(listOf(5L), transferModePres.finalTransactions.map { it.id })
        assertEquals(1_200_00L, transferModePres.donutTotalPaise)

        // Period summary options list dynamic historical months from transactions
        val periodOptions = buildSpendingPeriodOptions(
            filterState = baseState,
            transactions = txns,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
        )
        val novOption = periodOptions.firstOrNull {
            it.label.contains("November 2026")
        }
        assertNotNull(novOption)
        assertEquals(1, novOption!!.transactionCount)
        assertEquals(800_00L, novOption.totalAmountPaise)
        assertEquals(4, basePres.expenseScopeCount)
        assertEquals(4, transferModePres.expenseScopeCount)
    }

    @Test
    fun currentMonthDefault_handlesRolloverLeapYearsAndResetPeriod() {
        val defaultFilter = SpendingFilterState()
        assertEquals(SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, 0), defaultFilter.period)
        assertEquals("BUCKET:MONTH:0", SpendingPeriodFilter.default().toPersistedString())
        assertEquals(SpendingPeriodFilter.default(), SpendingPeriodFilter.fromPersistedString(null))
        assertEquals(SpendingPeriodFilter.default(), SpendingPeriodFilter.fromPersistedString(""))

        // Month rollover & year rollover
        val jan31 = LocalDate.of(2027, 1, 31)
        val feb01 = LocalDate.of(2027, 2, 1)
        val dec31 = LocalDate.of(2026, 12, 31)
        assertEquals(
            LocalDate.of(2027, 1, 1).toEpochDay()..LocalDate.of(2027, 1, 31).toEpochDay(),
            SpendingPeriodFilter.default().epochRange(jan31),
        )
        assertEquals("January 2027", SpendingPeriodFilter.default().headerTitle(jan31, Locale.ENGLISH))
        assertEquals(
            LocalDate.of(2027, 2, 1).toEpochDay()..LocalDate.of(2027, 2, 28).toEpochDay(),
            SpendingPeriodFilter.default().epochRange(feb01),
        )
        assertEquals(
            LocalDate.of(2026, 12, 1).toEpochDay()..LocalDate.of(2026, 12, 31).toEpochDay(),
            SpendingPeriodFilter.default().epochRange(dec31),
        )
        assertEquals("December 2026", SpendingPeriodFilter.default().step(-1).headerTitle(jan31, Locale.ENGLISH))

        // Leap vs non-leap February boundaries (2024 leap, 2025 non-leap, 2000 leap, 2100 non-leap)
        assertEquals(
            LocalDate.of(2024, 2, 1).toEpochDay()..LocalDate.of(2024, 2, 29).toEpochDay(),
            SpendingPeriodFilter.default().epochRange(LocalDate.of(2024, 2, 15)),
        )
        assertEquals(
            LocalDate.of(2025, 2, 1).toEpochDay()..LocalDate.of(2025, 2, 28).toEpochDay(),
            SpendingPeriodFilter.default().epochRange(LocalDate.of(2025, 2, 15)),
        )
        assertEquals(
            LocalDate.of(2000, 2, 1).toEpochDay()..LocalDate.of(2000, 2, 29).toEpochDay(),
            SpendingPeriodFilter.default().epochRange(LocalDate.of(2000, 2, 10)),
        )
        assertEquals(
            LocalDate.of(2100, 2, 1).toEpochDay()..LocalDate.of(2100, 2, 28).toEpochDay(),
            SpendingPeriodFilter.default().epochRange(LocalDate.of(2100, 2, 10)),
        )

        // Resetting period restores current calendar month without altering secondary filters
        val modified = defaultFilter.copy(
            period = SpendingPeriodFilter.AllDates,
            selectedAccountIds = setOf(1L),
            query = "coffee",
        )
        val reset = modified.resetPeriod()
        assertEquals(SpendingPeriodFilter.default(), reset.period)
        assertEquals(setOf(1L), reset.selectedAccountIds)
        assertEquals("coffee", reset.query)
    }

    @Test
    fun sliderMapping_preservesUnboundedMaxLargeCustomBoundsAndPresetsWithoutLoss() {
        // Any -> 0f..1f
        val anyPos = spendingAmountRangeToSliderBounds(SpendingAmountPreset.ANY.range)
        assertEquals(0f, anyPos.start, 0.001f)
        assertEquals(1f, anyPos.endInclusive, 0.001f)

        // Presets map to well-separated visual segments
        val under100Pos = spendingAmountRangeToSliderBounds(SpendingAmountPreset.UNDER_100.range)
        assertEquals(0f, under100Pos.start, 0.001f)
        assertTrue(under100Pos.endInclusive in 0.24f..0.26f)

        val midPos = spendingAmountRangeToSliderBounds(SpendingAmountPreset.BETWEEN_100_500.range)
        assertEquals(0.25f, midPos.start, 0.001f)
        assertEquals(0.50f, midPos.endInclusive, 0.001f)

        val upperPos = spendingAmountRangeToSliderBounds(SpendingAmountPreset.BETWEEN_500_2000.range)
        assertEquals(0.50f, upperPos.start, 0.001f)
        assertEquals(0.75f, upperPos.endInclusive, 0.001f)

        val over2000Pos = spendingAmountRangeToSliderBounds(SpendingAmountPreset.OVER_2000.range)
        assertEquals(0.75f, over2000Pos.start, 0.001f)
        assertEquals(1f, over2000Pos.endInclusive, 0.001f)

        // Unbounded max and huge custom bounds (> slider ceiling ₹10,000) do not clamp persisted paise
        val hugeRange = TransactionAmountRange(minimumPaise = 2_00_000L, maximumPaise = 25_00_000L)
        val hugeVisual = spendingAmountRangeToSliderBounds(hugeRange)
        assertEquals(0.75f, hugeVisual.start, 0.001f)
        assertEquals(1f, hugeVisual.endInclusive, 0.001f)

        // Dragging only the start thumb while end remains at ceiling preserves hugeRange.maximumPaise
        val draggedStartOnly = sliderBoundsToAmountRange(
            startPos = 0.50f,
            endPos = 1.0f,
            previousRange = hugeRange,
            startMoved = true,
            endMoved = false,
        )
        assertEquals(TransactionAmountRange(50_000L, 25_00_000L), draggedStartOnly)

        // Dragging end thumb back down to ceiling updates max to unbounded when user moved end thumb
        val draggedEndToMax = sliderBoundsToAmountRange(
            startPos = 0.75f,
            endPos = 1.0f,
            previousRange = TransactionAmountRange(2_00_000L, 5_00_000L),
            startMoved = false,
            endMoved = true,
        )
        assertEquals(TransactionAmountRange(2_00_000L, null), draggedEndToMax)

        // Dragging both back to 0..1 restores Any (null, null)
        val restoredAny = sliderBoundsToAmountRange(
            startPos = 0f,
            endPos = 1f,
            previousRange = TransactionAmountRange(50_000L, 2_00_000L),
            startMoved = true,
            endMoved = true,
        )
        assertEquals(TransactionAmountRange(null, null), restoredAny)
    }

    @Test
    fun periodOptions_andLargeDataset_1600Transactions_remainDeterministic() {
        val customRange = SpendingPeriodFilter.CustomRange(dec15, dec16)
        val steppedWeek = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.WEEK, -2)
        assertEquals("CUSTOM RANGE", customRange.classificationKicker())
        assertEquals("WEEKLY", steppedWeek.classificationKicker())
        assertEquals("7d", SpendingPeriodFilter.Last7Days.shortChartLabel(today, Locale.ENGLISH))
        assertEquals("30d", SpendingPeriodFilter.Last30Days.shortChartLabel(today, Locale.ENGLISH))
        assertEquals("All", SpendingPeriodFilter.AllDates.shortChartLabel(today, Locale.ENGLISH))
        assertEquals("15 Dec – 16 Dec 2026", customRange.dateBoundsLabel(today, Locale.ENGLISH))

        val bulk = (1..1_600).map { idx ->
            TestFixtures.tx(
                id = idx.toLong(),
                accountId = if (idx % 5 == 0) 0L else (1L + (idx % 3)),
                categoryId = if (idx % 4 == 0) 20L else 10L + (idx % 2),
                type = when {
                    idx % 10 == 0 -> TransactionType.TRANSFER
                    idx % 4 == 0 -> TransactionType.INCOME
                    else -> TransactionType.EXPENSE
                },
                amountPaise = ((idx % 100) + 1) * 2_500L,
                isSettlementRoundoff = (idx % 5 == 0),
                affectsWalletBalance = (idx % 5 != 0),
                dateEpochDay = dec16 - (idx % 45),
            )
        }
        val state = SpendingFilterState(
            kindMode = SpendingKindMode.ALL,
            period = customRange,
            selectedAccountIds = setOf(NON_CASH_ACCOUNT_FILTER_ID),
        )
        val p1 = deriveSpendingPresentation(state, bulk, categories, accounts, today = today, locale = Locale.ENGLISH)
        val p2 = deriveSpendingPresentation(state, bulk, categories, accounts, today = today, locale = Locale.ENGLISH)
        assertEquals(p1, p2)
        assertTrue(p1.finalTransactions.isNotEmpty())
        assertTrue(p1.finalTransactions.all { it.isSettlementRoundoff || !it.affectsWalletBalance || it.accountId <= 0L })

        val opts = buildSpendingPeriodOptions(state, bulk, categories, accounts, today = today, locale = Locale.ENGLISH)
        assertTrue(opts.any { it.filter == customRange && it.isSelected })
        val steppedOpts = buildSpendingPeriodOptions(
            state.copy(period = steppedWeek),
            bulk,
            categories,
            accounts,
            today = today,
            locale = Locale.ENGLISH,
        )
        assertTrue(steppedOpts.any { it.filter == steppedWeek && it.isSelected })
    }

    @Test
    fun nonCashFilterSearchAndCounts_respectAuthoritativeWalletEffectProvenance() {
        // 1: cash settlement allocation (affectedAccountBalance = true)
        val cashAllocTx = TestFixtures.tx(
            id = 501L,
            accountId = 1L,
            categoryId = 10L,
            type = TransactionType.INCOME,
            amountPaise = 500_00L,
            description = "Settlement from Ava",
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
            affectsWalletBalance = true,
            dateEpochDay = dec16,
        )
        // 2: explicit non-cash allocation (affectedAccountBalance = false) while keeping source accountId = 2L
        val nonCashAllocTx = TestFixtures.tx(
            id = 502L,
            accountId = 2L,
            categoryId = 10L,
            type = TransactionType.EXPENSE,
            amountPaise = 300_00L,
            description = "Net settlement offset",
            isExcludedFromCalculations = true,
            keepInAccountBalance = false,
            affectsWalletBalance = false,
            dateEpochDay = dec16,
        )
        // 3: conflicting allocations (true + false) -> AMBIGUOUS (must NOT classify as Non-cash or zero)
        val conflictingTx = TestFixtures.tx(
            id = 503L,
            accountId = 1L,
            categoryId = 10L,
            type = TransactionType.INCOME,
            amountPaise = 900_00L,
            description = "Conflict settlement",
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
            affectsWalletBalance = true,
            dateEpochDay = dec16,
        )
        // 4: legacy linked excluded tx without allocations -> AMBIGUOUS
        val legacyUnresolvedTx = TestFixtures.tx(
            id = 504L,
            accountId = 1L,
            categoryId = 10L,
            type = TransactionType.INCOME,
            amountPaise = 200_00L,
            description = "Legacy linked adjustment",
            isExcludedFromCalculations = true,
            keepInAccountBalance = false,
            affectsWalletBalance = true,
            originalExpenseId = 88L,
            dateEpochDay = dec16,
        )
        // 5: cash tx whose old non-cash allocation was tombstoned -> resolves to CASH via remaining allocation
        val tombstonedAllocTx = TestFixtures.tx(
            id = 505L,
            accountId = 3L,
            categoryId = 10L,
            type = TransactionType.INCOME,
            amountPaise = 400_00L,
            description = "Tombstoned offset settlement",
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
            affectsWalletBalance = true,
            dateEpochDay = dec16,
        )

        val txs = listOf(cashAllocTx, nonCashAllocTx, conflictingTx, legacyUnresolvedTx, tombstonedAllocTx)
        val initialAllocations = listOf(
            SettlementAllocationEntity(id = 1L, settlementTransactionId = 501L, owedId = 10L, personName = "Ava", appliedPaise = 500_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = dec16, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 2L, settlementTransactionId = 502L, owedId = 11L, personName = "Bea", appliedPaise = 300_00L, direction = OwedDirection.I_OWE, dateEpochDay = dec16, affectedAccountBalance = false),
            SettlementAllocationEntity(id = 3L, settlementTransactionId = 503L, owedId = 12L, personName = "Cy", appliedPaise = 450_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = dec16, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 4L, settlementTransactionId = 503L, owedId = 13L, personName = "Cy", appliedPaise = 450_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = dec16, affectedAccountBalance = false),
            SettlementAllocationEntity(id = 5L, settlementTransactionId = 505L, owedId = 14L, personName = "Dan", appliedPaise = 400_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = dec16, affectedAccountBalance = false, deletedAt = 1_700_000_000L),
            SettlementAllocationEntity(id = 6L, settlementTransactionId = 505L, owedId = 15L, personName = "Dan", appliedPaise = 400_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = dec16, affectedAccountBalance = true),
        )
        val baseState = SpendingFilterState(
            kindMode = SpendingKindMode.ALL,
            period = SpendingPeriodFilter.AllDates,
            selectedAccountIds = setOf(NON_CASH_ACCOUNT_FILTER_ID),
        )

        val nonCashPres = deriveSpendingPresentation(
            filterState = baseState,
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
            settlementAllocations = initialAllocations,
        )
        assertEquals(WalletEffect.CASH, nonCashPres.walletEffects[501L])
        assertEquals(WalletEffect.NON_CASH, nonCashPres.walletEffects[502L])
        assertEquals(WalletEffect.AMBIGUOUS, nonCashPres.walletEffects[503L])
        assertEquals(WalletEffect.AMBIGUOUS, nonCashPres.walletEffects[504L])
        assertEquals(WalletEffect.CASH, nonCashPres.walletEffects[505L])
        // Only nonCashAllocTx (502) matches Non-cash filter; AMBIGUOUS (503, 504) must NOT be treated as Non-cash
        assertEquals(listOf(502L), nonCashPres.finalTransactions.map { it.id })
        assertEquals(1, nonCashPres.accountMatchCounts[NON_CASH_ACCOUNT_FILTER_ID])
        // Preserve account association on 502 independently of wallet movement
        val accountTwoPres = deriveSpendingPresentation(
            filterState = baseState.copy(selectedAccountIds = setOf(2L)),
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
            settlementAllocations = initialAllocations,
        )
        assertEquals(listOf(502L), accountTwoPres.finalTransactions.map { it.id })

        // Search "Non-cash" matches NON_CASH only; "Review wallet" matches AMBIGUOUS only
        val nonCashSearch = deriveSpendingPresentation(
            filterState = baseState.copy(selectedAccountIds = emptySet(), query = "Non-cash"),
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
            settlementAllocations = initialAllocations,
        )
        assertEquals(listOf(502L), nonCashSearch.finalTransactions.map { it.id })

        val ambiguousSearch = deriveSpendingPresentation(
            filterState = baseState.copy(selectedAccountIds = emptySet(), query = "Review wallet"),
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
            settlementAllocations = initialAllocations,
        )
        assertEquals(setOf(503L, 504L), ambiguousSearch.finalTransactions.map { it.id }.toSet())

        // Allocation-only update on 501L (without mutating tx entity) changes counts & results immediately
        val updatedAllocations = initialAllocations.map { row ->
            if (row.id == 1L) row.copy(affectedAccountBalance = false) else row
        }
        val lateUpdatePres = deriveSpendingPresentation(
            filterState = baseState,
            transactions = txs.map { if (it.id == 501L) it.copy(keepInAccountBalance = false, affectsWalletBalance = false) else it },
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
            settlementAllocations = updatedAllocations,
        )
        assertEquals(WalletEffect.NON_CASH, lateUpdatePres.walletEffects[501L])
        // Allocation-only flip on 501 with tx keepInAccountBalance still true triggers AMBIGUOUS per contract
        val allocOnlyPres = deriveSpendingPresentation(
            filterState = baseState,
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
            settlementAllocations = updatedAllocations,
        )
        assertEquals(WalletEffect.AMBIGUOUS, allocOnlyPres.walletEffects[501L])
        assertEquals(listOf(502L), allocOnlyPres.finalTransactions.map { it.id })
        // Absent-evidence resolving via newly added allocation-only row for 504L promotes 504 from AMBIGUOUS -> NON_CASH
        val lateResolvedFor504 = deriveSpendingPresentation(
            filterState = baseState,
            transactions = txs.map { if (it.id == 504L) it.copy(originalExpenseId = null) else it },
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ENGLISH,
            settlementAllocations = initialAllocations + SettlementAllocationEntity(
                id = 7L,
                settlementTransactionId = 504L,
                owedId = 16L,
                personName = "Eva",
                appliedPaise = 200_00L,
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = dec16,
                affectedAccountBalance = false,
            ),
        )
        assertEquals(WalletEffect.NON_CASH, lateResolvedFor504.walletEffects[504L])
        assertEquals(setOf(502L, 504L), lateResolvedFor504.finalTransactions.map { it.id }.toSet())
    }
}
