package com.spendtrack.app.ui

import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.dashboard.DashboardUiState
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.dashboard.PendingBill
import com.spendtrack.app.ui.dashboard.TopBudgetItem
import com.spendtrack.app.ui.screens.AboutScreen
import com.spendtrack.app.ui.screens.AccountsScreen
import com.spendtrack.app.ui.screens.AppearanceScreen
import com.spendtrack.app.ui.screens.CategoriesScreen
import com.spendtrack.app.ui.screens.Dashboard
import com.spendtrack.app.ui.screens.DataScreen
import com.spendtrack.app.ui.screens.LoansOwed
import com.spendtrack.app.ui.screens.Settings
import com.spendtrack.app.ui.screens.Spending
import com.spendtrack.app.ui.spending.SpendingKindMode
import com.spendtrack.app.ui.spending.SpendingPeriodFilter
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.theme.resolveSpendTrackColorScheme
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import com.spendtrack.app.ui.update.AppUpdateCheckController
import com.spendtrack.app.ui.update.AppUpdateFetchResponse
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max
import kotlin.math.min

/**
 * Integrated Phase 2.6 physical-device verification and synthetic screenshot suite
 * covering dynamic colour contrast, Light/Dark/OLED compatibility, privacy masking,
 * and every redesigned Phase 2.6 surface.
 */
@RunWith(AndroidJUnit4::class)
class Phase26VerificationCaptureTest {

    @get:Rule
    val compose = createComposeRule()

    private fun contrastRatio(a: Color, b: Color): Float {
        val l1 = a.luminance()
        val l2 = b.luminance()
        return (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
    }

    private fun assertSchemeContrast(name: String, scheme: ColorScheme) {
        val pairs = listOf(
            "onBackground/background" to (scheme.onBackground to scheme.background),
            "onSurface/surface" to (scheme.onSurface to scheme.surface),
            "onSurface/surfaceContainerLow" to (scheme.onSurface to scheme.surfaceContainerLow),
            "onSurfaceVariant/surface" to (scheme.onSurfaceVariant to scheme.surface),
            "onPrimary/primary" to (scheme.onPrimary to scheme.primary),
            "onPrimaryContainer/primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
            "onSecondaryContainer/secondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
            "onErrorContainer/errorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
        )
        pairs.forEach { (pairName, colors) ->
            val ratio = contrastRatio(colors.first, colors.second)
            assertTrue(
                "$name $pairName contrast ratio too low: $ratio",
                ratio >= 3.0f,
            )
        }
    }

    @Test
    fun dynamicColorSchemes_meetContrastAcrossLightDarkAndOled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lightDynamic = resolveSpendTrackColorScheme(
            context = context,
            darkTheme = false,
            dynamicColor = true,
            trueBlack = false,
        )
        val darkDynamic = resolveSpendTrackColorScheme(
            context = context,
            darkTheme = true,
            dynamicColor = true,
            trueBlack = false,
        )
        val oledDynamic = resolveSpendTrackColorScheme(
            context = context,
            darkTheme = true,
            dynamicColor = true,
            trueBlack = true,
        )

        assertSchemeContrast("LightDynamic", lightDynamic)
        assertSchemeContrast("DarkDynamic", darkDynamic)
        assertSchemeContrast("OledDynamic", oledDynamic)

        assertEquals(Color.Black, oledDynamic.background)
        assertEquals(Color.Black, oledDynamic.surface)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertEquals(darkDynamic.primary, oledDynamic.primary)
            assertEquals(darkDynamic.primaryContainer, oledDynamic.primaryContainer)
        }
    }

    @Test
    fun captureAllPhase26RepresentativeScreens() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val originalHidden = UserProfilePreferences.isAmountsHidden(context)
        UserProfilePreferences.setAmountsHidden(context, false)

        val today = LocalDate.now()
        val todayEpoch = today.toEpochDay()
        val month = YearMonth.from(today)

        val sampleTransactions = UiScreenshotFixtures.transactions + listOf(
            TransactionEntity(
                id = 104L,
                dateEpochDay = todayEpoch - 2L,
                description = "Goa Dinner Split",
                amountPaise = 2_400_00L,
                categoryId = 2L,
                accountId = 4L,
                type = TransactionType.EXPENSE,
                isShared = true,
                sharedWith = "Rohan, Ananya",
                mySharePaise = 800_00L,
            ),
            TransactionEntity(
                id = 105L,
                dateEpochDay = todayEpoch - 3L,
                description = "Electricity Bill",
                amountPaise = 1_850_00L,
                categoryId = 4L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            ),
        )
        val sampleLoans = listOf(
            LoanEntity(
                id = 1L,
                name = "HDFC Home Loan",
                originalPrincipalPaise = 25_00_000_00L,
                currentOutstandingPaise = 18_50_000_00L,
                interestRateBps = 850,
                emiPaise = 24_500_00L,
                nextDueEpochDay = todayEpoch + 5L,
                remainingTenureMonths = 120,
                principalPaidPaise = 6_50_000_00L,
                interestPaidPaise = 1_20_000_00L,
            ),
            LoanEntity(
                id = 2L,
                name = "Car Loan",
                originalPrincipalPaise = 8_00_000_00L,
                currentOutstandingPaise = 3_20_000_00L,
                interestRateBps = 925,
                emiPaise = 16_800_00L,
                nextDueEpochDay = todayEpoch + 12L,
                remainingTenureMonths = 24,
                principalPaidPaise = 4_80_000_00L,
                interestPaidPaise = 45_000_00L,
            ),
        )
        val sampleOwed = listOf(
            OwedEntity(
                id = 11L,
                personName = "Rohan Sharma",
                amountPaise = 4_250_00L,
                originalAmountPaise = 5_000_00L,
                repaidAmountPaise = 750_00L,
                direction = OwedDirection.OWED_TO_ME,
                note = "Goa flight split",
                dateEpochDay = todayEpoch - 2L,
            ),
            OwedEntity(
                id = 12L,
                personName = "Ananya Venkatesh",
                amountPaise = 1_800_00L,
                originalAmountPaise = 1_800_00L,
                repaidAmountPaise = 0L,
                direction = OwedDirection.I_OWE,
                note = "Concert tickets",
                dateEpochDay = todayEpoch - 1L,
            ),
        )
        val netWorth = NetWorthCalculator.calculate(
            accounts = UiScreenshotFixtures.accounts,
            transactions = sampleTransactions,
            fixedDeposits = emptyList(),
            loans = sampleLoans,
            owed = sampleOwed,
            selectedMonth = month,
        )
        val readyDashboard = DashboardUiState.Ready(
            selectedMonth = month,
            isCurrentMonth = true,
            netWorthBreakdown = netWorth,
            monthSpendingPaise = 6_230_00L,
            spendingTrend = MetricTrend(isPositive = true, isUp = false, percentage = 12, text = "-12%"),
            monthIncomePaise = 78_000_00L,
            incomeTrend = MetricTrend(isPositive = true, isUp = true, percentage = 5, text = "+5%"),
            availableSavingsPaise = netWorth.cashTotalPaise,
            savingsTrend = MetricTrend(isPositive = true, isUp = true, percentage = 3, text = "+3%"),
            cardDuesPaise = netWorth.creditCardDuesPaise,
            cardDuesTrend = MetricTrend(isPositive = false, isUp = false, percentage = 0, text = "2 cards"),
            pendingBills = listOf(
                PendingBill(
                    card = UiScreenshotFixtures.accounts[4],
                    statementAmountPaise = 38_400_00L,
                    prevStatementDate = today.minusMonths(1),
                    currStatementDate = today,
                ),
            ),
            pendingDraftCount = 0,
            dailySpendingSeries = computeDailySpendingSeries(sampleTransactions, month, today = today),
            allTransactions = sampleTransactions,
            topBudgets = listOf(
                TopBudgetItem(
                    categoryId = 1L,
                    categoryName = "Groceries",
                    spentPaise = 1_480_00L,
                    budgetPaise = 5_000_00L,
                    utilization = 0.296,
                    visualProgress = 0.296f,
                    utilizationPercentageFormatted = "30%",
                ),
            ),
            recentTransactions = sampleTransactions.take(4),
            totalTransactionCount = sampleTransactions.size,
            accounts = UiScreenshotFixtures.accounts,
            categories = UiScreenshotFixtures.categories,
            accountMap = UiScreenshotFixtures.accounts.associateBy { it.id },
            categoryMap = UiScreenshotFixtures.categories.associateBy { it.id },
        )
        val upToDateController = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { true },
            fetchLatestRelease = {
                AppUpdateFetchResponse.HttpSuccess(
                    """{"tag_name": "v3.0.2", "name": "SpendWise v3.0.2", "draft": false}"""
                )
            },
            ioDispatcher = Dispatchers.Unconfined,
        )

        var screen by mutableStateOf("dashboard")
        var darkTheme by mutableStateOf(true)
        var trueBlack by mutableStateOf(true)
        var dynamicColor by mutableStateOf(true)
        var kindMode by mutableStateOf(SpendingKindMode.EXPENSE)
        var period by mutableStateOf<SpendingPeriodFilter>(
            SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, offset = 0)
        )
        var categoryFilter by mutableStateOf<Long?>(null)
        var query by mutableStateOf("")
        var accountFilters by mutableStateOf<Set<Long>>(emptySet())
        var amountRange by mutableStateOf(TransactionAmountRange())

        try {
            compose.setContent {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SpendTrackTheme(
                        darkTheme = darkTheme,
                        dynamicColor = dynamicColor,
                        trueBlack = trueBlack,
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            when (screen) {
                                "dashboard" -> Dashboard(
                                    uiState = readyDashboard,
                                    bottomContentPadding = 96.dp,
                                    onMonthSelected = {},
                                    onOpenNetWorthBreakdown = {},
                                    onPayCard = {},
                                    onSettings = {},
                                )
                                "spending" -> Spending(
                                    transactions = sampleTransactions,
                                    categories = UiScreenshotFixtures.categories,
                                    accounts = UiScreenshotFixtures.accounts,
                                    remove = { _, _ -> },
                                    bottomContentPadding = 96.dp,
                                    listState = rememberLazyListState(),
                                    query = query,
                                    onQueryChange = { query = it },
                                    categoryFilter = categoryFilter,
                                    onCategoryFilterChange = { categoryFilter = it },
                                    accountFilter = null,
                                    onAccountFilterChange = {},
                                    kindFilter = kindMode.toLegacyKindFilter(),
                                    onKindFilterChange = {},
                                    amountRange = amountRange,
                                    onAmountRangeChange = { amountRange = it },
                                    dateFilter = period.toTransactionDateFilter(today),
                                    onDateFilterChange = {},
                                    onEdit = {},
                                    onSettings = {},
                                    accountFilters = accountFilters,
                                    onAccountFiltersChange = { accountFilters = it },
                                    kindModeOverride = kindMode,
                                    onKindModeOverrideChange = { kindMode = it },
                                    periodFilterOverride = period,
                                    onPeriodFilterOverrideChange = { period = it },
                                    todayOverride = today,
                                )
                                "ledger" -> LoansOwed(
                                    loans = sampleLoans,
                                    owed = sampleOwed,
                                    accounts = UiScreenshotFixtures.accounts,
                                    transactions = sampleTransactions,
                                    bottomContentPadding = 96.dp,
                                    onEditLoan = {},
                                    onRepayLoan = { _, _, _ -> },
                                    onOpenPersonLedger = {},
                                    onSquareOffPerson = {},
                                    onSettings = {},
                                )
                                "accounts" -> AccountsScreen(
                                    accounts = UiScreenshotFixtures.accounts,
                                    defaultAccountId = 1L,
                                    onBack = {},
                                    onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                                    onEditAccount = {},
                                    onPayCard = {},
                                )
                                "add_tx" -> AddTransactionScreen(
                                    accounts = UiScreenshotFixtures.accounts,
                                    categories = UiScreenshotFixtures.categories,
                                    onSaved = {},
                                    onCancel = {},
                                    defaultAccountId = 1L,
                                    owedParticipants = listOf("Rohan Sharma", "Ananya Venkatesh"),
                                    onSaveRecurring = {},
                                )
                                "categories" -> CategoriesScreen(
                                    categories = UiScreenshotFixtures.categories,
                                    onBack = {},
                                    onAdd = { _, _, _ -> },
                                    onUpdate = {},
                                    onDelete = {},
                                )
                                "appearance" -> AppearanceScreen(
                                    themeMode = if (darkTheme) AppThemeMode.DARK else AppThemeMode.LIGHT,
                                    trueBlack = trueBlack,
                                    onThemeModeChange = {},
                                    onTrueBlackChange = {},
                                    onBack = {},
                                )
                                "settings" -> Settings(
                                    accounts = UiScreenshotFixtures.accounts.size,
                                    categories = UiScreenshotFixtures.categories.size,
                                    activeFdCount = 2,
                                    activeRecurringCount = 4,
                                    bottomContentPadding = 96.dp,
                                    onBack = {},
                                    onAccounts = {},
                                    onCategories = {},
                                    onFixedDeposits = {},
                                    onRecurring = {},
                                    onBudgets = {},
                                    onData = {},
                                    onReminders = {},
                                    onAppearance = {},
                                    onAbout = {},
                                    onSharedExpenses = {},
                                    biometricEnabled = true,
                                    onBiometricPreferenceChange = {},
                                    themeMode = if (darkTheme) AppThemeMode.DARK else AppThemeMode.LIGHT,
                                    trueBlack = trueBlack,
                                    pendingDraftCount = 0,
                                )
                                "data" -> DataScreen(
                                    viewModel = viewModel(),
                                    restoreBackupUri = null,
                                    onRestoreBackupUriConsumed = {},
                                    onPickRestoreBackup = {},
                                    onCreateBackup = {},
                                    onBack = {},
                                    onImportStatement = {},
                                )
                                "about" -> AboutScreen(
                                    onBack = {},
                                    updateController = upToDateController,
                                )
                            }
                        }
                    }
                }
            }

            // 1. Dashboard visible (Dynamic OLED + Light) & hidden (Dynamic OLED)
            compose.onNodeWithText("Dashboard").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_dashboard_visible_dynamic_oled")

            compose.runOnIdle {
                darkTheme = false
                trueBlack = false
            }
            UiCaptureSupport.captureIfRequested(compose, "p26_dashboard_visible_dynamic_light")

            compose.runOnIdle {
                darkTheme = true
                trueBlack = true
            }
            compose.onNodeWithContentDescription("Hide amounts").performClick()
            compose.onNodeWithContentDescription("Show amounts").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_dashboard_hidden_dynamic_oled")

            compose.onNodeWithContentDescription("Show amounts").performClick()
            compose.onNodeWithContentDescription("Hide amounts").assertIsDisplayed()

            // 2. Spending + Filters Sheet + Time Period Selector
            compose.runOnIdle { screen = "spending" }
            compose.onNodeWithTag("SpendingLazyColumn").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_spending_dynamic_oled")

            compose.onNodeWithTag("SpendingFiltersButton").performClick()
            compose.onNodeWithTag("SpendingFiltersBottomSheet").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_filters_sheet_dynamic_oled", useDialog = true)
            compose.onNodeWithContentDescription("Close filters").performClick()

            compose.onNodeWithTag("SpendingPeriodTrigger").performClick()
            compose.onNodeWithTag("SpendingPeriodBottomSheet").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_time_period_sheet_dynamic_oled", useDialog = true)
            compose.onNodeWithContentDescription("Close period selector").performClick()

            // 3. Ledger balance hero
            compose.runOnIdle { screen = "ledger" }
            compose.onNodeWithTag("LedgerBalanceHero").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_ledger_hero_dynamic_oled")

            // 4. Accounts carousel & Credit Cards carousel
            compose.runOnIdle { screen = "accounts" }
            compose.onNodeWithTag("CashBankCarousel").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_accounts_carousel_dynamic_oled")
            compose.onNodeWithTag("AccountsLazyColumn").performScrollToNode(hasTestTag("CreditCardsCarousel"))
            compose.onNodeWithTag("CreditCardsCarousel").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_credit_cards_carousel_dynamic_oled")

            // 5. Restored Add Transaction screen
            compose.runOnIdle { screen = "add_tx" }
            compose.onNodeWithText("Add Transaction").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_add_transaction_dynamic_oled")

            // 6. Categories deck & floating dock
            compose.runOnIdle { screen = "categories" }
            compose.onNodeWithTag("CategoriesFloatingDock").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_categories_deck_dynamic_oled")
            compose.onNodeWithTag("CategoriesTabIncome").performClick()
            compose.onNodeWithText("INCOME CATEGORIES (2)").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_categories_income_dynamic_oled")

            // 7. Simplified Appearance, Settings, Data & Backup, About
            compose.runOnIdle { screen = "appearance" }
            compose.onNodeWithText("Appearance").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_appearance_dynamic_oled")

            compose.runOnIdle { screen = "settings" }
            compose.onNodeWithTag("SettingsLazyColumn").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_settings_dynamic_oled")

            compose.runOnIdle { screen = "data" }
            compose.onNodeWithText("Data & backup").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_data_backup_dynamic_oled")

            compose.runOnIdle { screen = "about" }
            compose.onNodeWithTag("AboutLauncherIcon").assertIsDisplayed()
            compose.onNodeWithText("Up to date").assertIsDisplayed()
            UiCaptureSupport.captureIfRequested(compose, "p26_about_uptodate_dynamic_oled")
        } finally {
            UserProfilePreferences.setAmountsHidden(context, originalHidden)
        }
    }
}
