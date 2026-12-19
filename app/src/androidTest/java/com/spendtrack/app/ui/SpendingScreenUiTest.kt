package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import kotlin.math.abs
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.charts.CategorySplitSide
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.screens.Spending
import com.spendtrack.app.ui.spending.SpendingKindMode
import com.spendtrack.app.ui.spending.SpendingPeriodFilter
import com.spendtrack.app.ui.spending.SpendingPeriodSheetContent
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.spending.TransactionDateFilter
import com.spendtrack.app.ui.spending.TransactionKindFilter
import com.spendtrack.app.ui.spending.buildSpendingPeriodOptions
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@RunWith(AndroidJUnit4::class)
class SpendingScreenUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val todayEpoch = LocalDate.now().toEpochDay()

    private val accounts = listOf(
        AccountEntity(id = 1L, name = "HDFC Bank", bank = "HDFC", maskedNumber = "1234", balancePaise = 85_000_00L, isCreditCard = false),
        AccountEntity(id = 2L, name = "ICICI Coral", bank = "ICICI", maskedNumber = "5678", balancePaise = 4_200_00L, isCreditCard = true),
    )

    private val categories = listOf(
        CategoryEntity(id = 1L, name = "Food & Dining", isIncomeCategory = false),
        CategoryEntity(id = 2L, name = "Transport", isIncomeCategory = false),
        CategoryEntity(id = 3L, name = "Salary", isIncomeCategory = true, recordAsIncome = true),
    )

    private val transactions = listOf(
        TransactionEntity(
            id = 101L,
            dateEpochDay = todayEpoch,
            description = "Morning Coffee",
            amountPaise = 32_000L, // ₹320.00
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
        ),
        TransactionEntity(
            id = 102L,
            dateEpochDay = todayEpoch,
            description = "Metro Pass",
            amountPaise = 80_000L, // ₹800.00
            categoryId = 2L,
            accountId = 2L,
            type = TransactionType.EXPENSE,
            isShared = true,
            mySharePaise = 80_000L,
            sharedWith = "Aman",
        ),
        TransactionEntity(
            id = 103L,
            dateEpochDay = todayEpoch - 1L,
            description = "Evening Snacks",
            amountPaise = 8_000L, // ₹80.00
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
            isExcludedFromCalculations = true,
        ),
        TransactionEntity(
            id = 104L,
            dateEpochDay = todayEpoch,
            description = "Monthly Payroll",
            amountPaise = 5_000_000L, // ₹50,000.00
            categoryId = 3L,
            accountId = 1L,
            type = TransactionType.INCOME,
            recordAsIncome = true,
        ),
        TransactionEntity(
            id = 105L,
            dateEpochDay = todayEpoch - 45L,
            description = "Earlier Flight",
            amountPaise = 420_000L, // ₹4,200.00
            categoryId = 2L,
            accountId = 2L,
            type = TransactionType.EXPENSE,
        ),
    )

    @Composable
    private fun TestSpendingHost(
        txList: List<TransactionEntity> = transactions,
        owedList: List<OwedEntity> = emptyList(),
        allocationList: List<SettlementAllocationEntity> = emptyList(),
        initialPeriod: SpendingPeriodFilter = SpendingPeriodFilter.default(),
        darkTheme: Boolean = true,
        trueBlack: Boolean = true,
        dynamicColor: Boolean = false,
        reducedMotion: Boolean = true,
        isLoading: Boolean = false,
        dataReadErrorMessage: String? = null,
        onRetryRead: (() -> Unit)? = null,
        amountsHidden: Boolean = false,
        todayOverride: LocalDate? = null,
        computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
        onEdit: (TransactionEntity) -> Unit = {},
        onDelete: (Long, Boolean) -> Unit = { _, _ -> },
    ) {
        var query by remember { mutableStateOf("") }
        var categoryFilter by remember { mutableStateOf<Long?>(null) }
        var accountFilter by remember { mutableStateOf<Long?>(null) }
        var accountFilters by remember { mutableStateOf<Set<Long>>(emptySet()) }
        var kindFilter by remember { mutableStateOf(TransactionKindFilter.EXPENSE) }
        var kindMode by remember { mutableStateOf(SpendingKindMode.EXPENSE) }
        var lastChartSide by remember { mutableStateOf(CategorySplitSide.EXPENSES) }
        var amountRange by rememberSaveable(
            stateSaver = listSaver<TransactionAmountRange, String>(
                save = { listOf(it.minimumPaise?.toString().orEmpty(), it.maximumPaise?.toString().orEmpty()) },
                restore = { TransactionAmountRange(it.getOrNull(0)?.toLongOrNull(), it.getOrNull(1)?.toLongOrNull()) },
            ),
        ) { mutableStateOf(TransactionAmountRange()) }
        var dateFilter by remember { mutableStateOf(TransactionDateFilter()) }
        var periodFilter by remember { mutableStateOf(initialPeriod) }
        var includeRoundOffs by remember { mutableStateOf(true) }

        CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
            SpendTrackTheme(
                darkTheme = darkTheme,
                dynamicColor = dynamicColor,
                trueBlack = trueBlack,
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Spending(
                        transactions = txList,
                        categories = categories,
                        accounts = accounts,
                        owed = owedList,
                        settlementAllocations = allocationList,
                        remove = onDelete,
                        bottomContentPadding = 24.dp,
                        listState = rememberLazyListState(),
                        query = query,
                        onQueryChange = { query = it },
                        categoryFilter = categoryFilter,
                        onCategoryFilterChange = { categoryFilter = it },
                        accountFilter = accountFilter,
                        onAccountFilterChange = { accountFilter = it },
                        kindFilter = kindFilter,
                        onKindFilterChange = { kindFilter = it },
                        amountRange = amountRange,
                        onAmountRangeChange = { amountRange = it },
                        dateFilter = dateFilter,
                        onDateFilterChange = { dateFilter = it },
                        onEdit = onEdit,
                        onSettings = {},
                        accountFilters = accountFilters,
                        onAccountFiltersChange = { accountFilters = it },
                        kindModeOverride = kindMode,
                        onKindModeOverrideChange = { kindMode = it },
                        lastChartSideOverride = lastChartSide,
                        onLastChartSideChange = { lastChartSide = it },
                        periodFilterOverride = periodFilter,
                        onPeriodFilterOverrideChange = { periodFilter = it },
                        includeRoundOffsOverride = includeRoundOffs,
                        onIncludeRoundOffsChange = { includeRoundOffs = it },
                        isLoading = isLoading,
                        dataReadErrorMessage = dataReadErrorMessage,
                        onRetryRead = onRetryRead,
                        amountsHiddenOverride = amountsHidden,
                        todayOverride = todayOverride,
                        computationDispatcher = computationDispatcher,
                    )
                }
            }
        }
    }

    private fun scrollSpendingToTag(tag: String) {
        compose.onNodeWithTag("SpendingLazyColumn").performScrollToNode(hasTestTag(tag))
    }

    private fun scrollSpendingToText(text: String) {
        compose.onNodeWithTag("SpendingLazyColumn").performScrollToNode(hasText(text))
    }

    @Test
    fun unifiedFiltering_talkBackSliceSelection_andModeSwitchBehavior() {
        compose.setContent {
            TestSpendingHost(initialPeriod = SpendingPeriodFilter.AllDates)
        }

        // Default Expense mode shows Total Expense across Food (320) + Transport (800 + 4200 = 5000) -> 5320.00
        compose.onNodeWithText("Total Expense").assertIsDisplayed()
        compose.onNodeWithText("₹5,320.00").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_101")
        compose.onNodeWithTag("SpendingTxCard_101").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_102")
        compose.onNodeWithTag("SpendingTxCard_102").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_104").assertDoesNotExist() // Income hidden in Expense mode

        // TalkBack Next category selects top category (Transport = 5000.00, 94.0%)
        scrollSpendingToTag("CategoryDonutChart")
        val donut = compose.onNodeWithTag("CategoryDonutChart")
        val nextAction = donut.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .first { it.label == "Next category" }
        compose.runOnUiThread { nextAction.action() }

        // List filters immediately to Transport items while donut retains complete Transport% / category focus
        scrollSpendingToTag("SpendingActiveChipsStrip")
        compose.onNodeWithTag("SpendingActiveChipsStrip").assertIsDisplayed()
        compose.onNodeWithTag("ActiveFilterChip_chip_cat_2").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_102")
        compose.onNodeWithTag("SpendingTxCard_102").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_101").assertDoesNotExist()

        // Removing the category chip restores Food & Dining without altering search or mode
        scrollSpendingToTag("ActiveFilterChip_chip_cat_2")
        compose.onNodeWithTag("ActiveFilterChip_chip_cat_2").performClick()
        compose.onNodeWithTag("SpendingActiveChipsStrip").assertDoesNotExist()
        scrollSpendingToTag("SpendingTxCard_101")
        compose.onNodeWithTag("SpendingTxCard_101").assertIsDisplayed()

        // Re-select Transport, then switch to Income -> category auto-clears & Salary appears
        scrollSpendingToTag("CategoryDonutChart")
        compose.runOnUiThread { nextAction.action() }
        scrollSpendingToTag("ActiveFilterChip_chip_cat_2")
        compose.onNodeWithTag("ActiveFilterChip_chip_cat_2").assertIsDisplayed()
        scrollSpendingToTag("CategoryDonutChart")
        compose.onNodeWithTag("FlowChip_INCOME").performClick()

        compose.onNodeWithText("Total Income").assertIsDisplayed()
        compose.onNodeWithText("₹50,000.00").assertIsDisplayed()
        compose.onNodeWithTag("SpendingActiveChipsStrip").assertDoesNotExist()
        scrollSpendingToTag("SpendingTxCard_104")
        compose.onNodeWithTag("SpendingTxCard_104").assertIsDisplayed()

        // Switch back to Expense and type search query -> updates BOTH donut and list live
        scrollSpendingToTag("CategoryDonutChart")
        compose.onNodeWithTag("FlowChip_EXPENSES").performClick()
        scrollSpendingToTag("SpendingSearchInput")
        compose.onNodeWithTag("SpendingSearchInput").performTextInput("Coffee")
        compose.onNodeWithText("₹320.00").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_101")
        compose.onNodeWithTag("SpendingTxCard_101").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_102").assertDoesNotExist()

        // Clear search button restores full dataset
        scrollSpendingToTag("SpendingClearSearchButton")
        compose.onNodeWithTag("SpendingClearSearchButton").performClick()
        compose.onNodeWithText("₹5,320.00").assertIsDisplayed()
    }

    @Test
    fun periodSheet_andFiltersSheet_liveFilteringValidationAndIndependentClear() {
        compose.setContent {
            TestSpendingHost(initialPeriod = SpendingPeriodFilter.AllDates)
        }

        // Open Period sheet -> verify title, counts & dynamic options + Custom Date Range
        compose.onNodeWithTag("SpendingPeriodTrigger").performClick()
        compose.onNodeWithTag("SpendingPeriodBottomSheet").assertIsDisplayed()
        compose.onNodeWithText("Select Time Period").assertIsDisplayed()
        compose.onNodeWithTag("SpendingCustomRangeButton").assertIsDisplayed()
        compose.onNodeWithTag("SpendingPeriodList").performScrollToNode(hasText("Last 7 Days"))
        compose.onNodeWithText("Last 7 Days").performClick()

        // Only recent transactions remain (Earlier Flight 45 days ago excluded -> ₹320 + ₹800 = ₹1,120.00)
        compose.onNodeWithText("₹1,120.00").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_105").assertDoesNotExist()

        // Add search + secondary filter -> verify Filter badge, live sheet count, invalid custom range error
        compose.onNodeWithTag("SpendingSearchInput").performTextInput("Coffee")
        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNodeWithTag("SpendingFiltersBottomSheet").assertIsDisplayed()

        // Custom invalid range (min > max) shows validation error without applying invalid bounds
        val minInput = compose.onNode(hasAnyAncestor(hasTestTag("FilterMinAmountInput")) and hasSetTextAction())
        val maxInput = compose.onNode(hasAnyAncestor(hasTestTag("FilterMaxAmountInput")) and hasSetTextAction())
        minInput.performScrollTo().performTextInput("5000")
        maxInput.performScrollTo().performTextInput("100")
        compose.onNodeWithTag("FilterAmountValidationError").performScrollTo().assertIsDisplayed()

        // Valid preset & multi-account selection update Apply Filters(count) live
        compose.onNodeWithTag("FilterAmountPreset_BETWEEN_100_500").performScrollTo().performClick()
        compose.onNodeWithTag("FilterAccount_1").performScrollTo().performClick()
        compose.onNodeWithTag("SpendingFiltersApply").performClick()

        // Combined active chips (account + amount + query) -> Clear all resets chips while keeping Last 7 Days & Expense mode
        compose.onNodeWithTag("SpendingActiveChipsStrip").assertIsDisplayed()
        compose.onNodeWithTag("SpendingActiveChipsStrip").performScrollToNode(hasTestTag("SpendingClearAllChips"))
        compose.onNodeWithTag("SpendingClearAllChips").performClick()
        compose.onNodeWithTag("SpendingActiveChipsStrip").assertDoesNotExist()
        compose.onNodeWithText("₹1,120.00").assertIsDisplayed() // Last 7 Days preserved!
    }

    @Test
    fun connectedCards_viewerEditFlow_andSafeDeleteConfirmation() {
        val edited = mutableListOf<Long>()
        val deleted = mutableListOf<Pair<Long, Boolean>>()
        compose.setContent {
            TestSpendingHost(
                initialPeriod = SpendingPeriodFilter.AllDates,
                onEdit = { edited += it.id },
                onDelete = { id, policy -> deleted += id to policy },
            )
        }

        scrollSpendingToTag("SpendingDateHeader_$todayEpoch")
        compose.onNodeWithTag("SpendingDateHeader_$todayEpoch").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_101")
        compose.onNodeWithTag("SpendingTxCard_101").performClick()

        // Viewer sheet shows full details + Edit & Delete actions
        compose.onNodeWithTag("TransactionViewerSheet").assertIsDisplayed()
        compose.onNodeWithTag("ViewerEditButton").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("ViewerDeleteButton").assertHeightIsAtLeast(48.dp)

        // Edit routes directly to existing Edit Transaction callback with exact tx
        compose.onNodeWithTag("ViewerEditButton").performClick()
        assertEquals(listOf(101L), edited)
        compose.onNodeWithTag("TransactionViewerSheet").assertDoesNotExist()

        // Re-open viewer -> Delete confirmation Cancel leaves state untouched
        scrollSpendingToTag("SpendingTxCard_101")
        compose.onNodeWithTag("SpendingTxCard_101").performClick()
        compose.onNodeWithTag("ViewerDeleteButton").performClick()
        compose.onNodeWithTag("CancelDeleteButton").performClick()
        assertTrue(deleted.isEmpty())

        // Confirm delete executes operation exactly once
        compose.onNodeWithTag("ViewerDeleteButton").performClick()
        compose.onNodeWithTag("ConfirmDeleteButton").performClick()
        assertEquals(1, deleted.size)
        assertEquals(101L, deleted.single().first)
    }

    @Test
    fun statesAndPrivacy_loading_readError_emptyFilters_andAmountsHidden() {
        val isLoading = mutableStateOf(true)
        val errorMsg = mutableStateOf<String?>(null)
        val hidden = mutableStateOf(false)
        val txState = mutableStateOf(transactions)

        compose.setContent {
            TestSpendingHost(
                txList = txState.value,
                initialPeriod = SpendingPeriodFilter.AllDates,
                isLoading = isLoading.value,
                dataReadErrorMessage = errorMsg.value,
                amountsHidden = hidden.value,
            )
        }

        // Loading state never masquerades as confirmed ₹0.00
        compose.onNodeWithTag("SpendingLoadingSkeleton").assertIsDisplayed()
        compose.onNodeWithText("No Transactions Yet").assertDoesNotExist()

        // Read error state distinguishes storage failure from empty data
        compose.runOnIdle {
            isLoading.value = false
            errorMsg.value = "Failed to read database"
        }
        compose.onNodeWithText("Unable to Load Transactions").assertIsDisplayed()
        compose.onNodeWithText("No Transactions Yet").assertDoesNotExist()

        // Recovered + Privacy amountsHidden masks donut, summary, headers, and rows
        compose.runOnIdle {
            errorMsg.value = null
            hidden.value = true
        }
        scrollSpendingToTag("DonutCenterReadout")
        compose.onNode(
            hasText("₹••••") and hasAnyAncestor(hasTestTag("DonutCenterReadout")),
        ).assertIsDisplayed()
        scrollSpendingToTag("SpendingSummaryRow")
        compose.onNodeWithText("Transactions").assertIsDisplayed()
        compose.onNodeWithTag("SpendingSummaryAmount").assertDoesNotExist()
        scrollSpendingToTag("SpendingTxCard_101")
        compose.onNode(
            hasTestTag("SpendingTxCard_101") and hasText("−₹••••"),
        ).assertIsDisplayed()
        compose.onNodeWithText("₹320.00").assertDoesNotExist()

        // Unmatched query shows empty filter state with quick-clear action
        compose.runOnIdle { hidden.value = false }
        scrollSpendingToTag("SpendingSearchInput")
        compose.onNodeWithTag("SpendingSearchInput").performTextReplacement("zqxw_nonexistent")
        scrollSpendingToText("No Matching Expenses")
        compose.onNodeWithText("No Matching Expenses").assertIsDisplayed()
        scrollSpendingToText("Clear Search")
        compose.onNodeWithText("Clear Search").performClick()
        scrollSpendingToTag("SpendingTxCard_101")
        compose.onNodeWithTag("SpendingTxCard_101").assertIsDisplayed()

        // Truly empty dataset
        compose.runOnIdle { txState.value = emptyList() }
        scrollSpendingToText("No Transactions Yet")
        compose.onNodeWithText("No Transactions Yet").assertIsDisplayed()
    }

    @Test
    fun responsiveAccessibilityMatrix_width360And412_and200PercentFontScale() {
        val viewportWidth = mutableStateOf<Dp>(360.dp)
        val fontScale = mutableStateOf(2.0f)

        compose.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(currentDensity.density, fontScale = fontScale.value),
            ) {
                Box(modifier = Modifier.width(viewportWidth.value).fillMaxSize()) {
                    TestSpendingHost(
                        initialPeriod = SpendingPeriodFilter.AllDates,
                        darkTheme = false,
                        trueBlack = false,
                    )
                }
            }
        }

        fun assertCoreControlsFitAndAccessible() {
            compose.onNodeWithText("Spending").assertIsDisplayed()
            compose.onNodeWithTag("SpendingFiltersButton")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            compose.onNodeWithTag("FlowChip_EXPENSES")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
            compose.onNodeWithTag("FlowChip_INCOME")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
            compose.onNodeWithTag("SpendingPeriodTrigger")
                .assertHeightIsAtLeast(48.dp)
            compose.onNodeWithContentDescription("Settings")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)

            val filterBounds = compose.onNodeWithTag("SpendingFiltersButton").getUnclippedBoundsInRoot()
            assertTrue("Filter button overflowed viewport", filterBounds.right <= viewportWidth.value + 1.dp)
            assertFalse(filterBounds.left < 0.dp)

            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithText("Spending", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("Spending header ellipsized", layouts.single().isLineEllipsized(0))
        }

        assertCoreControlsFitAndAccessible()

        // Switch to 392dp @ 1.5x and 412dp @ 1.0x
        compose.runOnIdle {
            viewportWidth.value = 392.dp
            fontScale.value = 1.5f
        }
        assertCoreControlsFitAndAccessible()

        compose.runOnIdle {
            viewportWidth.value = 412.dp
            fontScale.value = 1.0f
        }
        assertCoreControlsFitAndAccessible()
        compose.onAllNodesWithText("Transactions").assertCountEquals(1)
    }

    @Test
    fun scopeTransferAll_roundOffAndNonCash_andCustomDateRangeDialog() {
        val extendedTx = transactions + listOf(
            TransactionEntity(
                id = 106L,
                dateEpochDay = todayEpoch,
                description = "ICICI Card Bill",
                amountPaise = 2_500_00L,
                categoryId = 1L,
                accountId = 1L,
                destinationAccountId = 2L,
                type = TransactionType.TRANSFER,
            ),
            TransactionEntity(
                id = 107L,
                dateEpochDay = todayEpoch,
                description = "Settlement Roundoff",
                amountPaise = 500L,
                categoryId = 1L,
                accountId = 0L,
                type = TransactionType.EXPENSE,
                isSettlementRoundoff = true,
                affectsWalletBalance = false,
            ),
        )
        compose.setContent {
            TestSpendingHost(
                txList = extendedTx,
                initialPeriod = SpendingPeriodFilter.AllDates,
            )
        }

        // Open Filters -> Transfers scope
        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNodeWithTag("FilterScope_TRANSFER").performScrollTo().performClick()
        compose.onNodeWithTag("SpendingFiltersApply").performClick()

        compose.onNodeWithTag("ActiveFilterChip_chip_scope").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_106")
        compose.onNodeWithTag("SpendingTxCard_106").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_101").assertDoesNotExist()

        // Switch to All Types, toggle Non-cash and Exclude round-offs
        scrollSpendingToTag("SpendingFiltersButton")
        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNodeWithTag("FilterScope_ALL").performScrollTo().performClick()
        compose.onNodeWithTag("FilterRoundOffToggle").performScrollTo().performClick()
        compose.onNodeWithTag("FilterAccount_NonCash").performScrollTo().performClick()
        compose.onNodeWithTag("SpendingFiltersApply").performClick()

        compose.onNodeWithTag("ActiveFilterChip_chip_no_roundoffs").assertIsDisplayed()
        compose.onNodeWithTag("SpendingActiveChipsStrip").performScrollToNode(hasTestTag("ActiveFilterChip_chip_acc_-100"))
        compose.onNodeWithTag("ActiveFilterChip_chip_acc_-100").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_107")
        compose.onNodeWithTag("SpendingTxCard_107").assertIsDisplayed()

        // Clear all restores Expense mode & hides secondary chips while keeping All Dates
        scrollSpendingToTag("SpendingActiveChipsStrip")
        compose.onNodeWithTag("SpendingActiveChipsStrip").performScrollToNode(hasTestTag("SpendingClearAllChips"))
        compose.onNodeWithTag("SpendingClearAllChips").performClick()
        compose.onNodeWithTag("SpendingActiveChipsStrip").assertDoesNotExist()

        // Open Period sheet -> open Custom Date Range dialog and apply
        scrollSpendingToTag("SpendingPeriodTrigger")
        compose.onNodeWithTag("SpendingPeriodTrigger").performClick()
        compose.onNodeWithTag("SpendingCustomRangeButton").performClick()
        compose.onNodeWithText("Custom Date Range").assertIsDisplayed()
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Custom Date Range").assertDoesNotExist()
    }

    @Test
    fun largeDatasetScroll_200Transactions_rendersAndScrollsSmoothly() {
        val bulk = (1..200).map { idx ->
            TransactionEntity(
                id = 1_000L + idx,
                dateEpochDay = todayEpoch - (idx % 30).toLong(),
                description = "Bulk Merchant #$idx",
                amountPaise = 10_000L + (idx * 250L),
                categoryId = if (idx % 2 == 0) 1L else 2L,
                accountId = if (idx % 3 == 0) 2L else 1L,
                type = TransactionType.EXPENSE,
            )
        }
        compose.setContent {
            TestSpendingHost(
                txList = bulk,
                initialPeriod = SpendingPeriodFilter.AllDates,
            )
        }
        compose.onNodeWithText("Spending").assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_1001")
        compose.onNodeWithTag("SpendingTxCard_1001").assertIsDisplayed()
        compose.onNodeWithTag("SpendingLazyColumn").performScrollToIndex(0)
        compose.onNodeWithTag("CategoryDonutChart").assertIsDisplayed()
    }

    @Test
    fun spendingSimplification_hidesPeriodPills_removesSummaryBadgeAndSubtotals_andShowsSharedWith() {
        val multiShared = TransactionEntity(
            id = 201L,
            dateEpochDay = todayEpoch,
            description = "Group Dinner",
            amountPaise = 150_000L,
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
            isShared = true,
            mySharePaise = 50_000L,
            sharedWith = "Person A, Person B",
        )
        val missingMetaShared = TransactionEntity(
            id = 202L,
            dateEpochDay = todayEpoch - 2L,
            description = "Shared Cab",
            amountPaise = 40_000L,
            categoryId = 2L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
            isShared = true,
            mySharePaise = 20_000L,
            sharedWith = "",
        )
        compose.setContent {
            TestSpendingHost(
                txList = transactions + listOf(multiShared, missingMetaShared),
                initialPeriod = SpendingPeriodFilter.AllDates,
            )
        }

        // #01: Week / Month / Year buttons removed on Spending screen
        compose.onNodeWithText("Week").assertDoesNotExist()
        compose.onNodeWithText("Month").assertDoesNotExist()
        compose.onNodeWithText("Year").assertDoesNotExist()

        // #04: Transactions header retains only heading (no count badge, no aggregate amount)
        scrollSpendingToTag("SpendingSummaryRow")
        compose.onNodeWithText("Transactions").assertIsDisplayed()
        compose.onNodeWithTag("SpendingSummaryAmount").assertDoesNotExist()
        compose.onNode(
            hasText("5") and hasAnyAncestor(hasTestTag("SpendingSummaryRow")),
        ).assertDoesNotExist()

        // #09: Daily headers show Today / Yesterday without daily subtotal amounts
        scrollSpendingToTag("SpendingDateHeader_$todayEpoch")
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNode(
            hasText("−₹", substring = true) and hasAnyAncestor(hasTestTag("SpendingDateHeader_$todayEpoch")),
        ).assertDoesNotExist()

        // #10: Shared transaction badges show Shared Transaction with name(s), never My share badge on card
        scrollSpendingToTag("SpendingTxCard_102")
        compose.onNodeWithText("Shared Transaction with Aman").assertIsDisplayed()
        compose.onNodeWithText("My share", substring = true).assertDoesNotExist()

        scrollSpendingToTag("SpendingTxCard_201")
        compose.onNodeWithText("Shared Transaction with Person A, Person B").assertIsDisplayed()

        scrollSpendingToTag("SpendingTxCard_202")
        compose.onNodeWithText("Shared Transaction").assertIsDisplayed()

        // Viewer details retain complete share breakdown & amounts
        compose.onNodeWithTag("SpendingTxCard_201").performClick()
        compose.onNodeWithTag("TransactionViewerSheet").assertIsDisplayed()
        compose.onNodeWithText("Your share: ₹500.00").assertIsDisplayed()
        compose.onNodeWithText("Person A, Person B").assertIsDisplayed()
    }

    @Test
    fun currentMonthDefault_leapYearAndResetRestoresCurrentCalendarMonth() {
        val leapToday = LocalDate.of(2024, 2, 15)
        val feb29Epoch = LocalDate.of(2024, 2, 29).toEpochDay()
        val jan10Epoch = LocalDate.of(2024, 1, 10).toEpochDay()
        val leapTxs = listOf(
            TransactionEntity(
                id = 301L,
                dateEpochDay = feb29Epoch,
                description = "Leap Day Lunch",
                amountPaise = 25_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            ),
            TransactionEntity(
                id = 302L,
                dateEpochDay = jan10Epoch,
                description = "Jan Groceries",
                amountPaise = 90_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            ),
        )
        compose.setContent {
            TestSpendingHost(
                txList = leapTxs,
                initialPeriod = SpendingPeriodFilter.default(),
                todayOverride = leapToday,
            )
        }

        // #02: Fresh default resolves dynamically to February 2024 (includes Feb 29, excludes Jan)
        compose.onNode(
            hasTestTag("SpendingPeriodTrigger") and hasText("February 2024"),
        ).assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_301")
        compose.onNodeWithTag("SpendingTxCard_301").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_302").assertDoesNotExist()

        // Step backward to January 2024 -> shows Jan Groceries, then step forward / reset restores February 2024
        scrollSpendingToTag("CategoryDonutChart")
        compose.onNodeWithContentDescription("Previous").performClick()
        compose.onNode(
            hasTestTag("SpendingPeriodTrigger") and hasText("January 2024"),
        ).assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_302")
        compose.onNodeWithTag("SpendingTxCard_302").assertIsDisplayed()

        // Step back even further to empty month -> This Month button restores current calendar month
        scrollSpendingToTag("CategoryDonutChart")
        compose.onNodeWithContentDescription("Previous").performClick()
        scrollSpendingToText("This Month")
        compose.onNodeWithText("This Month").performClick()
        compose.onNode(
            hasTestTag("SpendingPeriodTrigger") and hasText("February 2024"),
        ).assertIsDisplayed()
    }

    @Test
    fun filtersSheet_bentoScopes_accountsMorph_sliderAndCustomSync_andResetApply() {
        compose.setContent {
            TestSpendingHost(
                initialPeriod = SpendingPeriodFilter.AllDates,
                darkTheme = false,
                trueBlack = false,
            )
        }

        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNodeWithTag("SpendingFiltersBottomSheet").assertIsDisplayed()

        // A: Header starburst live badge & 48dp close button
        compose.onNodeWithTag("FilterLiveCountBadge").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close filters")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)

        // B: Bento scopes preserve single selection and 48dp touch targets
        for (mode in SpendingKindMode.entries) {
            compose.onNodeWithTag("FilterScope_${mode.name}")
                .performScrollTo()
                .assertHeightIsAtLeast(48.dp)
        }
        compose.onNodeWithTag("FilterScope_EXPENSE").assertIsSelected()
        compose.onNodeWithTag("FilterScope_INCOME").performScrollTo().performClick()
        compose.onNodeWithTag("FilterScope_INCOME").assertIsSelected()
        compose.onNodeWithTag("FilterScope_EXPENSE").assertIsNotSelected()
        compose.onNodeWithTag("FilterScope_EXPENSE").performScrollTo().performClick()

        // C: Multi-account selection updates badge & Apply count
        compose.onNodeWithTag("FilterAccount_1").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("FilterAccount_1").assertIsSelected()
        compose.onNodeWithTag("FilterAccount_2").performScrollTo().performClick()
        compose.onNodeWithTag("FilterAccount_2").assertIsSelected()

        // D: Preset selection, typing clears preset, clearing both restores Any, slider accessible
        compose.onNodeWithTag("FilterAmountPreset_BETWEEN_100_500").performScrollTo().performClick()
        compose.onNodeWithTag("FilterAmountPreset_BETWEEN_100_500").assertIsSelected()

        val minInput = compose.onNode(hasAnyAncestor(hasTestTag("FilterMinAmountInput")) and hasSetTextAction())
        val maxInput = compose.onNode(hasAnyAncestor(hasTestTag("FilterMaxAmountInput")) and hasSetTextAction())
        minInput.performScrollTo().performTextReplacement("100")
        compose.onNodeWithTag("FilterAmountPreset_BETWEEN_100_500").assertIsNotSelected()

        minInput.performTextReplacement("")
        maxInput.performTextReplacement("")
        compose.onNodeWithTag("FilterAmountPreset_ANY").performScrollTo().assertIsSelected()

        compose.onNodeWithTag("FilterAmountRangeSlider").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("FilterAmountRangeSlider").performTouchInput { swipeRight() }

        // E: Sticky 56dp Reset clears secondary filters without dismissing; 56dp Apply dismisses
        compose.onNodeWithTag("SpendingFiltersReset")
            .assertHeightIsAtLeast(56.dp)
            .assertWidthIsAtLeast(56.dp)
            .performClick()
        compose.onNodeWithTag("SpendingFiltersBottomSheet").assertIsDisplayed()
        compose.onNodeWithTag("FilterAccount_1").performScrollTo().assertIsNotSelected()
        compose.onNodeWithTag("FilterAmountPreset_ANY").performScrollTo().assertIsSelected()

        compose.onNodeWithTag("SpendingFiltersApply")
            .assertHeightIsAtLeast(56.dp)
            .performClick()
        compose.onNodeWithTag("SpendingFiltersBottomSheet").assertDoesNotExist()
    }

    @Test
    fun periodSheet_snapDeck_quickSwitch_spendDistribution_bidirectionalSyncAndPrivacy() {
        val hiddenState = mutableStateOf(false)
        val periodState = mutableStateOf<SpendingPeriodFilter>(SpendingPeriodFilter.default())
        val today = LocalDate.now()

        compose.setContent {
            val options = buildSpendingPeriodOptions(
                filterState = com.spendtrack.app.ui.spending.SpendingFilterState(
                    kindMode = SpendingKindMode.EXPENSE,
                    period = periodState.value,
                ),
                transactions = transactions,
                categories = categories,
                accounts = accounts,
                today = today,
            )
            SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SpendingPeriodSheetContent(
                        options = options,
                        currentPeriod = periodState.value,
                        kindMode = SpendingKindMode.EXPENSE,
                        hasActiveSecondaryOrSearchFilters = false,
                        amountsHidden = hiddenState.value,
                        today = today,
                        onSelectPeriod = { periodState.value = it },
                        onOpenCustomRange = {},
                        onDismiss = {},
                    )
                }
            }
        }

        // Zones A, B, C, D all visible and synchronized
        compose.onNodeWithText("Select Time Period").assertIsDisplayed()
        compose.onNodeWithText("Expense totals for each period").assertIsDisplayed()
        compose.onNodeWithText("QUICK SWITCH").assertIsDisplayed()
        compose.onNodeWithText("Spend Distribution").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("SpendingCustomRangeButton").performScrollTo().assertIsDisplayed()

        // Clicking Quick Switch Last 7d updates authoritative period and syncs carousel & spark bar
        compose.onNodeWithTag("PeriodQuickChip_LAST_7_DAYS").performScrollTo().performClick()
        assertEquals(SpendingPeriodFilter.Last7Days, periodState.value)
        compose.onNodeWithTag("PeriodQuickChip_LAST_7_DAYS").assertIsSelected()
        compose.onNodeWithTag("PeriodSparkBar_LAST_7_DAYS").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("SpendingPeriodList").performScrollToNode(hasTestTag("PeriodDeckCard_LAST_7_DAYS"))
        compose.onNodeWithTag("PeriodDeckCard_LAST_7_DAYS").assertIsSelected()

        // Clicking Spend Distribution spark bar for All Dates updates everything cleanly
        compose.onNodeWithTag("PeriodSparkBar_ALL_DATES").performScrollTo().performClick()
        assertEquals(SpendingPeriodFilter.AllDates, periodState.value)
        compose.onNodeWithTag("SpendingPeriodList").performScrollToNode(hasTestTag("PeriodDeckCard_ALL_DATES"))
        compose.onNodeWithTag("PeriodDeckCard_ALL_DATES").assertIsSelected()

        // Privacy Hide Amounts masks totals and spark bar accessible descriptions
        compose.runOnIdle { hiddenState.value = true }
        compose.onNode(
            hasTestTag("PeriodSparkBar_ALL_DATES") and hasContentDescription("hidden amount", substring = true),
        ).assertIsDisplayed()
        compose.onNodeWithText("₹5,320.00").assertDoesNotExist()
    }

    @Test
    fun largeDataset_1600Transactions_rendersAndFiltersDeterministically() {
        val bulk = (1..1_600).map { idx ->
            TransactionEntity(
                id = 2_000L + idx,
                dateEpochDay = todayEpoch - (idx % 20).toLong(),
                description = "Large Batch #$idx",
                amountPaise = 10_000L + (idx * 100L),
                categoryId = if (idx % 2 == 0) 1L else 2L,
                accountId = if (idx % 3 == 0) 2L else 1L,
                type = if (idx % 5 == 0) TransactionType.INCOME else TransactionType.EXPENSE,
            )
        }
        compose.setContent {
            TestSpendingHost(
                txList = bulk,
                initialPeriod = SpendingPeriodFilter.AllDates,
            )
        }

        compose.onNodeWithText("Spending").assertIsDisplayed()
        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNodeWithTag("FilterScope_INCOME").performScrollTo().performClick()
        compose.onNodeWithTag("SpendingFiltersApply").performClick()
        compose.onNodeWithText("Total Income").assertIsDisplayed()
    }

    @Test
    fun categoryBreakdownHeader_hidesPeriodSubtitle_preservesPeriodSelectorDonutBadgeAndAlignment() {
        val decToday = LocalDate.of(2026, 12, 18)
        val decEpoch = decToday.toEpochDay()
        val decTransactions = listOf(
            TransactionEntity(
                id = 501L,
                dateEpochDay = decEpoch,
                description = "Groceries",
                amountPaise = 148_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            ),
            TransactionEntity(
                id = 502L,
                dateEpochDay = decEpoch - 1L,
                description = "Metro Card",
                amountPaise = 50_000L,
                categoryId = 2L,
                accountId = 2L,
                type = TransactionType.EXPENSE,
            ),
            TransactionEntity(
                id = 503L,
                dateEpochDay = decEpoch - 2L,
                description = "December Salary",
                amountPaise = 5_000_000L,
                categoryId = 3L,
                accountId = 1L,
                type = TransactionType.INCOME,
                recordAsIncome = true,
            ),
        )
        var darkTheme by mutableStateOf(true)
        var trueBlack by mutableStateOf(true)
        var fontScale by mutableStateOf(1.0f)
        var viewportWidth by mutableStateOf(396.dp)

        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale),
            ) {
                Box(modifier = Modifier.requiredWidth(viewportWidth).fillMaxSize()) {
                    TestSpendingHost(
                        txList = decTransactions,
                        initialPeriod = SpendingPeriodFilter.default(),
                        darkTheme = darkTheme,
                        trueBlack = trueBlack,
                        todayOverride = decToday,
                    )
                }
            }
        }

        // Main period selector remains above the chart and period badge remains inside donut center
        compose.onAllNodesWithText("December 2026", useUnmergedTree = true).assertCountEquals(1)
        compose.onNode(
            hasTestTag("SpendingPeriodTrigger") and hasText("December 2026"),
        ).assertIsDisplayed()
        compose.onNode(
            hasText("Dec 2026") and hasAnyAncestor(hasTestTag("DonutCenterReadout")),
        ).assertIsDisplayed()
        compose.onNodeWithText("Total Expense").assertIsDisplayed()

        // Subtitle beneath Category Breakdown heading and its extra vertical space are removed
        compose.onNodeWithTag("BreakdownHeaderSubtitle", useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(
            hasAnyAncestor(hasTestTag("BreakdownHeaderMeta")) and hasText("December 2026"),
            useUnmergedTree = true,
        ).assertDoesNotExist()
        compose.onNodeWithTag("BreakdownHeaderMeta", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Category Breakdown").assertIsDisplayed()

        // Expense/Income toggle stays aligned on the right and vertically centered with Category Breakdown
        val triggerBounds = compose.onNodeWithTag("SpendingPeriodTrigger").getUnclippedBoundsInRoot()
        val metaBounds = compose.onNodeWithTag("BreakdownHeaderMeta", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val trackBounds = compose.onNodeWithTag("FlowChipTrack", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val donutBounds = compose.onNodeWithTag("CategoryDonutChart").getUnclippedBoundsInRoot()
        assertTrue("Expected horizontal toggle right of heading: meta=$metaBounds track=$trackBounds", metaBounds.right <= trackBounds.left)
        val metaMidY = (metaBounds.top + metaBounds.bottom).value / 2f
        val trackMidY = (trackBounds.top + trackBounds.bottom).value / 2f
        assertTrue("Expected vertical alignment between heading and toggle: metaMid=$metaMidY trackMid=$trackMidY", abs(metaMidY - trackMidY) <= 4f)
        assertTrue("Expected trimmed gap below period selector (${trackBounds.top - triggerBounds.bottom})", (trackBounds.top - triggerBounds.bottom) <= 16.dp)
        assertTrue("Expected trimmed gap above donut (${donutBounds.top - trackBounds.bottom})", (donutBounds.top - trackBounds.bottom) <= 12.dp)

        UiCaptureSupport.captureIfRequested(compose, "p37_spending_oled_default")

        // Income switch still updates chart calculations & filtering cleanly
        compose.onNodeWithTag("FlowChip_INCOME").performClick()
        compose.onNodeWithText("Total Income").assertIsDisplayed()
        compose.onNodeWithText("₹50,000.00").assertIsDisplayed()
        compose.onNodeWithTag("FlowChip_EXPENSES").performClick()
        compose.onNodeWithText("Total Expense").assertIsDisplayed()
        compose.onNodeWithText("₹1,980.00").assertIsDisplayed()

        // Narrow 360dp viewport falls back cleanly to 2-row left-aligned toggle with compact vertical rhythm
        compose.runOnIdle { viewportWidth = 360.dp }
        val narrowMeta = compose.onNodeWithTag("BreakdownHeaderMeta", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val narrowTrack = compose.onNodeWithTag("FlowChipTrack", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val narrowDonut = compose.onNodeWithTag("CategoryDonutChart").getUnclippedBoundsInRoot()
        assertTrue("Expected narrow 2-row alignment: meta=$narrowMeta track=$narrowTrack", narrowTrack.top >= narrowMeta.bottom)
        assertTrue("Expected left-aligned stacked toggle", abs((narrowTrack.left - narrowMeta.left).value) <= 2f)
        assertTrue("Expected compact stacked gap (${narrowTrack.top - narrowMeta.bottom})", (narrowTrack.top - narrowMeta.bottom) <= 12.dp)
        assertTrue("Expected trimmed gap above donut (${narrowDonut.top - narrowTrack.bottom})", (narrowDonut.top - narrowTrack.bottom) <= 12.dp)

        compose.runOnIdle {
            viewportWidth = 396.dp
            darkTheme = false
            trueBlack = false
        }
        UiCaptureSupport.captureIfRequested(compose, "p37_spending_light_default")

        compose.runOnIdle {
            viewportWidth = 360.dp
            darkTheme = true
            trueBlack = true
            fontScale = 2.0f
        }
        compose.onNodeWithTag("BreakdownHeaderSubtitle", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithText("December 2026", useUnmergedTree = true).assertCountEquals(1)
        compose.onNode(
            hasText("Dec 2026") and hasAnyAncestor(hasTestTag("DonutCenterReadout")),
        ).assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "p37_spending_200pct")
    }

    @Test
    fun nonCashProvenanceAndOverflowUnavailable_propagateThroughRowsViewerAndDonut() {
        val decToday = LocalDate.of(2026, 12, 18)
        val decEpoch = decToday.toEpochDay()
        val nonCashTx = TransactionEntity(
            id = 901L,
            dateEpochDay = decEpoch,
            description = "Net settlement offset",
            amountPaise = 400_00L,
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
            isExcludedFromCalculations = true,
            keepInAccountBalance = false,
            affectsWalletBalance = false,
        )
        val ambiguousTx = TransactionEntity(
            id = 902L,
            dateEpochDay = decEpoch,
            description = "Mixed proof settlement",
            amountPaise = 300_00L,
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
            affectsWalletBalance = true,
        )
        val lateAllocTx = TransactionEntity(
            id = 903L,
            dateEpochDay = decEpoch,
            description = "Pending proof settlement",
            amountPaise = 200_00L,
            categoryId = 1L,
            accountId = 2L,
            type = TransactionType.EXPENSE,
            isExcludedFromCalculations = false,
            keepInAccountBalance = false,
            affectsWalletBalance = true,
        )
        var txState by mutableStateOf(listOf(nonCashTx, ambiguousTx, lateAllocTx))
        var allocState by mutableStateOf(
            listOf(
                SettlementAllocationEntity(id = 1L, settlementTransactionId = 901L, owedId = 10L, personName = "Ava", appliedPaise = 400_00L, direction = OwedDirection.I_OWE, dateEpochDay = decEpoch, affectedAccountBalance = false),
                SettlementAllocationEntity(id = 2L, settlementTransactionId = 902L, owedId = 11L, personName = "Bea", appliedPaise = 150_00L, direction = OwedDirection.I_OWE, dateEpochDay = decEpoch, affectedAccountBalance = true),
                SettlementAllocationEntity(id = 3L, settlementTransactionId = 902L, owedId = 12L, personName = "Bea", appliedPaise = 150_00L, direction = OwedDirection.I_OWE, dateEpochDay = decEpoch, affectedAccountBalance = false),
            ),
        )

        compose.setContent {
            TestSpendingHost(
                txList = txState,
                allocationList = allocState,
                initialPeriod = SpendingPeriodFilter.AllDates,
                todayOverride = decToday,
            )
        }

        // Row 901 preserves "HDFC Savings · Non-cash", row 902 shows "Review wallet"
        scrollSpendingToTag("SpendingTxCard_901")
        compose.onNode(
            hasAnyAncestor(hasTestTag("SpendingTxCard_901")) and hasText("Non-cash", substring = true),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        scrollSpendingToTag("SpendingTxCard_902")
        compose.onNode(
            hasAnyAncestor(hasTestTag("SpendingTxCard_902")) and hasText("Review wallet", substring = true),
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Allocation-only late update on 903 promotes it from CASH -> NON_CASH without touching tx entity
        compose.runOnIdle {
            allocState = allocState + SettlementAllocationEntity(
                id = 4L,
                settlementTransactionId = 903L,
                owedId = 13L,
                personName = "Cy",
                appliedPaise = 200_00L,
                direction = OwedDirection.I_OWE,
                dateEpochDay = decEpoch,
                affectedAccountBalance = false,
            )
        }
        compose.waitForIdle()
        scrollSpendingToTag("SpendingTxCard_903")
        compose.onNode(
            hasAnyAncestor(hasTestTag("SpendingTxCard_903")) and hasText("Non-cash", substring = true),
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Filtering by Non-cash includes 901 & 903 while excluding AMBIGUOUS 902
        scrollSpendingToTag("SpendingFiltersButton")
        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNodeWithTag("FilterAccount_NonCash").performScrollTo().performClick()
        compose.onNodeWithTag("SpendingFiltersApply").performClick()
        scrollSpendingToTag("SpendingTxCard_901")
        compose.onNodeWithTag("SpendingTxCard_901").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_902").assertDoesNotExist()

        // Viewer shows "Non-cash" metadata while preserving HDFC Bank account name
        compose.onNodeWithTag("SpendingTxCard_901").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("TransactionViewerSheet").assertIsDisplayed()
        compose.onNode(
            hasAnyAncestor(hasTestTag("TransactionViewerSheet")) and
                hasText("HDFC Bank", substring = true) and
                hasText("Non-cash", substring = true),
        ).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Close details").performClick()

        // Clear Non-cash filter & inject Long.MAX_VALUE + 2 overflow -> donut & summary become "Unavailable"
        scrollSpendingToTag("SpendingFiltersButton")
        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNodeWithTag("FilterAccount_NonCash").performScrollTo().performClick()
        compose.onNodeWithTag("SpendingFiltersApply").performClick()
        compose.runOnIdle {
            txState = listOf(
                TransactionEntity(id = 950L, dateEpochDay = decEpoch, description = "Overflow A", amountPaise = Long.MAX_VALUE, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
                TransactionEntity(id = 951L, dateEpochDay = decEpoch, description = "Overflow B", amountPaise = 2L, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
            )
        }
        compose.waitForIdle()
        compose.onNode(
            hasAnyAncestor(hasTestTag("DonutCenterReadout")) and hasText("Unavailable"),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNodeWithText("₹0.00").assertDoesNotExist()
    }

    @Test
    fun a5_largeDataset_guardsStaleActions_handlesReadRetry_andSupportsABASwitch() {
        val decToday = LocalDate.of(2026, 12, 18)
        val decEpoch = decToday.toEpochDay()
        val pendingWork = ArrayDeque<Runnable>()
        val manualDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                synchronized(pendingWork) { pendingWork.addLast(block) }
            }
        }
        fun drainAllWork() {
            while (true) {
                val next = synchronized(pendingWork) {
                    if (pendingWork.isEmpty()) null else pendingWork.removeFirst()
                } ?: break
                next.run()
            }
        }

        val datasetA = (1L..1_501L).map { idx ->
            TransactionEntity(
                id = idx,
                dateEpochDay = decEpoch,
                description = if (idx == 1L) "Alpha Coffee" else "Item $idx",
                amountPaise = 10_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            )
        }
        var txState by mutableStateOf(datasetA)
        var readError by mutableStateOf<String?>(null)
        var retryCount = 0

        compose.setContent {
            TestSpendingHost(
                txList = txState,
                initialPeriod = SpendingPeriodFilter.AllDates,
                todayOverride = decToday,
                computationDispatcher = manualDispatcher,
                dataReadErrorMessage = readError,
                onRetryRead = {
                    retryCount += 1
                    readError = null
                },
            )
        }

        // Initial 1,501-row load shows loading skeleton until off-main work finishes (no fake zero or empty state)
        compose.onNodeWithText("No Matching Transactions").assertDoesNotExist()
        compose.runOnIdle { drainAllWork() }
        compose.waitForIdle()
        scrollSpendingToTag("SpendingTxCard_1")
        compose.onNodeWithTag("SpendingTxCard_1").assertIsDisplayed()

        // Change query to B while worker is paused -> stale notice shown, stale rows withheld (non-actionable)
        scrollSpendingToTag("SpendingSearchInput")
        compose.onNodeWithTag("SpendingSearchInput").performTextReplacement("NoSuchMerchantXYZ")
        compose.waitForIdle()
        compose.onNodeWithTag("SpendingAsyncUpdatingIndicator").assertIsDisplayed()
        compose.onNodeWithTag("SpendingUpdatingSummaryNotice").assertIsDisplayed()
        compose.onNodeWithTag("SpendingTxCard_1").assertDoesNotExist()

        // A -> B -> A revert before B finishes, then drain -> Alpha Coffee clickable again
        scrollSpendingToTag("SpendingSearchInput")
        compose.onNodeWithTag("SpendingSearchInput").performTextReplacement("")
        compose.runOnIdle { drainAllWork() }
        compose.waitForIdle()
        scrollSpendingToTag("SpendingTxCard_1")
        compose.onNodeWithTag("SpendingTxCard_1").performClick()
        compose.onNodeWithContentDescription("Close details").performClick()

        // Read error displays sanitized message and triggers retry callback
        compose.runOnIdle { readError = "Unable to refresh transactions. Showing last loaded items — tap Retry to try again." }
        compose.waitForIdle()
        scrollSpendingToTag("SpendingReadRetryButton")
        compose.onNodeWithTag("SpendingReadRetryButton").performClick()
        compose.waitForIdle()
        assertEquals(1, retryCount)
    }

    @Test
    fun a5_filterSheet_retainsOpenSheetAndInvalidDraftAcrossStateRestoration() {
        val restorationTester = StateRestorationTester(compose)
        restorationTester.setContent {
            TestSpendingHost(initialPeriod = SpendingPeriodFilter.AllDates)
        }
        compose.onNodeWithTag("SpendingFiltersButton").performClick()
        compose.onNode(hasAnyAncestor(hasTestTag("FilterMinAmountInput")) and hasSetTextAction())
            .performScrollTo()
            .performTextInput("900")
        compose.onNode(hasAnyAncestor(hasTestTag("FilterMaxAmountInput")) and hasSetTextAction())
            .performScrollTo()
            .performTextInput("100")
        compose.waitForIdle()
        compose.onNodeWithText("Minimum must not exceed maximum.", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        // Sheet remains open with invalid crossed-bounds draft preserved and not silently wiped on sync
        compose.onNodeWithText("Minimum must not exceed maximum.", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithTag("SpendingFiltersApply").assertIsNotEnabled()
    }
}
