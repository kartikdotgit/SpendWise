package com.spendtrack.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.dashboard.DashboardUiState
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.screens.AccountsScreen
import com.spendtrack.app.ui.screens.BudgetsScreen
import com.spendtrack.app.ui.screens.CategoriesScreen
import com.spendtrack.app.ui.screens.Dashboard
import com.spendtrack.app.ui.screens.EditAccountScreen
import com.spendtrack.app.ui.screens.LoansOwed
import com.spendtrack.app.ui.screens.Spending
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.spending.TransactionDateFilter
import com.spendtrack.app.ui.spending.TransactionKindFilter
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class UiVerificationCaptureTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun captureAfterAddTransactionDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            onSaved = {},
                            onCancel = {},
                            defaultAccountId = 1L,
                            owedParticipants = listOf("Vikram", "Priya"),
                            onSaveRecurring = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Add Transaction").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_add_transaction_dark")
    }

    @Test
    fun captureAfterAddTransactionLight() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            onSaved = {},
                            onCancel = {},
                            defaultAccountId = 1L,
                            owedParticipants = listOf("Vikram", "Priya"),
                            onSaveRecurring = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Add Transaction").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_add_transaction_light")
    }

    @Test
    fun captureAfterAddTransactionOled() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            onSaved = {},
                            onCancel = {},
                            defaultAccountId = 1L,
                            owedParticipants = listOf("Vikram", "Priya"),
                            onSaveRecurring = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Add Transaction").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_add_transaction_oled")
    }

    @Test
    fun captureAfterEditTransactionDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            onSaved = {},
                            onCancel = {},
                            initial = UiScreenshotFixtures.sampleExpense,
                            defaultAccountId = 1L,
                            owedParticipants = listOf("Vikram", "Priya"),
                            onSaveEditWithRecurring = { _, _ -> },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Edit Transaction").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_edit_transaction_dark")
    }

    @Test
    fun captureAfterAccountsDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AccountsScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            defaultAccountId = 1L,
                            onBack = {},
                            onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                            onEditAccount = {},
                            onSettings = {},
                            onPayCard = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Accounts").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_accounts_dark")
    }

    @Test
    fun captureAfterAccountsOled() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AccountsScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            defaultAccountId = 1L,
                            onBack = {},
                            onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                            onEditAccount = {},
                            onSettings = {},
                            onPayCard = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Accounts").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_accounts_oled")
    }

    @Test
    fun captureAfterAccountsLight() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AccountsScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            defaultAccountId = 1L,
                            onBack = {},
                            onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                            onEditAccount = {},
                            onSettings = {},
                            onPayCard = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Accounts").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_accounts_light")
    }

    @Test
    fun captureAfterEditAccountDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        EditAccountScreen(
                            account = UiScreenshotFixtures.accounts.last(),
                            accounts = UiScreenshotFixtures.accounts,
                            isDefaultAccount = false,
                            onBack = {},
                            onSave = {},
                            onDelete = {},
                            onPayCard = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Edit Account").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_edit_account_dark")
    }

    @Test
    fun captureUntouchedRegressionScreens() {
        val month = YearMonth.now()
        val netWorth = NetWorthCalculator.calculate(
            accounts = UiScreenshotFixtures.accounts,
            transactions = UiScreenshotFixtures.transactions,
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = emptyList(),
            selectedMonth = month,
        )
        val ready = DashboardUiState.Ready(
            selectedMonth = month,
            isCurrentMonth = true,
            netWorthBreakdown = netWorth,
            monthSpendingPaise = 1_980_00L,
            spendingTrend = MetricTrend(isPositive = true, isUp = false, percentage = 8, text = "-8%"),
            monthIncomePaise = 78_000_00L,
            incomeTrend = MetricTrend(isPositive = true, isUp = true, percentage = 4, text = "+4%"),
            availableSavingsPaise = netWorth.cashTotalPaise,
            savingsTrend = MetricTrend(isPositive = true, isUp = true, percentage = 2, text = "+2%"),
            cardDuesPaise = netWorth.creditCardDuesPaise,
            cardDuesTrend = MetricTrend(isPositive = false, isUp = false, percentage = 0, text = "2 cards"),
            pendingBills = emptyList(),
            pendingDraftCount = 0,
            dailySpendingSeries = computeDailySpendingSeries(UiScreenshotFixtures.transactions, month),
            allTransactions = UiScreenshotFixtures.transactions,
            topBudgets = emptyList(),
            recentTransactions = UiScreenshotFixtures.transactions,
            totalTransactionCount = UiScreenshotFixtures.transactions.size,
            accounts = UiScreenshotFixtures.accounts,
            categories = UiScreenshotFixtures.categories,
            accountMap = UiScreenshotFixtures.accounts.associateBy { it.id },
            categoryMap = UiScreenshotFixtures.categories.associateBy { it.id },
        )
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Dashboard(
                            uiState = ready,
                            bottomContentPadding = 24.dp,
                            onMonthSelected = {},
                            onOpenNetWorthBreakdown = {},
                            onPayCard = {},
                            onSettings = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Dashboard").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_untouched_dashboard_dark")
    }

    @Test
    fun captureUntouchedSpendingDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Spending(
                            transactions = UiScreenshotFixtures.transactions,
                            categories = UiScreenshotFixtures.categories,
                            accounts = UiScreenshotFixtures.accounts,
                            remove = { _, _ -> },
                            bottomContentPadding = 24.dp,
                            listState = rememberLazyListState(),
                            query = "",
                            onQueryChange = {},
                            categoryFilter = null,
                            onCategoryFilterChange = {},
                            accountFilter = null,
                            onAccountFilterChange = {},
                            kindFilter = TransactionKindFilter.ALL,
                            onKindFilterChange = {},
                            amountRange = TransactionAmountRange(),
                            onAmountRangeChange = {},
                            dateFilter = TransactionDateFilter(),
                            onDateFilterChange = {},
                            onEdit = {},
                            onSettings = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Spending").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_untouched_spending_dark")
    }

    @Test
    fun captureUntouchedLedgerDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        LoansOwed(
                            loans = emptyList(),
                            owed = emptyList(),
                            accounts = UiScreenshotFixtures.accounts,
                            transactions = UiScreenshotFixtures.transactions,
                            bottomContentPadding = 24.dp,
                            onEditLoan = {},
                            onRepayLoan = { _, _, _ -> },
                            onOpenPersonLedger = {},
                            onSquareOffPerson = {},
                            onSettings = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Ledger").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_untouched_ledger_dark")
    }

    @Test
    fun captureUntouchedCategoriesAndBudgetsDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        CategoriesScreen(
                            categories = UiScreenshotFixtures.categories,
                            onBack = {},
                            onAdd = { _, _, _ -> },
                            onUpdate = {},
                            onDelete = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Categories").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_untouched_categories_dark")
    }

    @Test
    fun captureUntouchedBudgetsDark() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        BudgetsScreen(
                            budgets = emptyList(),
                            categories = UiScreenshotFixtures.categories,
                            transactions = UiScreenshotFixtures.transactions,
                            onBack = {},
                            onSave = { _, _, _ -> },
                            onDelete = {},
                            ensureMonth = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Budget").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "after_untouched_budgets_dark")
    }

    @Test
    fun captureUntouchedNavigationShell() {
        compose.setContent {
            SpendTrackApp()
        }
        compose.waitForIdle()
        UiCaptureSupport.captureIfRequested(compose, "after_untouched_navigation_shell")
    }
}
