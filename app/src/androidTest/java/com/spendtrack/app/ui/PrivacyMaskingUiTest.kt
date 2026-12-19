package com.spendtrack.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.foundation.lazy.rememberLazyListState
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.RecurrenceFrequency
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.data.repository.SettlementLedgerManager
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.importer.detector.StatementFormat
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.StatementFileEntry
import com.spendtrack.app.importer.ui.ReviewFilter
import com.spendtrack.app.importer.ui.ReviewStage
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.charts.AnalyticsScreen
import com.spendtrack.app.ui.dashboard.DashboardUiState
import com.spendtrack.app.ui.dashboard.NetWorthBreakdownScreen
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.dashboard.PendingBill
import com.spendtrack.app.ui.dashboard.TopBudgetItem
import com.spendtrack.app.ui.fd.FixedDepositsScreen
import com.spendtrack.app.ui.notifications.TransactionDraftsScreen
import com.spendtrack.app.ui.recurring.RecurringTransactionsScreen
import com.spendtrack.app.ui.screens.AccountsScreen
import com.spendtrack.app.ui.screens.BudgetsScreen
import com.spendtrack.app.ui.screens.CardPaymentScreen
import com.spendtrack.app.ui.screens.Dashboard
import com.spendtrack.app.ui.screens.PersonLedgerDetailScreen
import com.spendtrack.app.ui.screens.Spending
import com.spendtrack.app.ui.spending.SpendingPeriodFilter
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.spending.TransactionDateFilter
import com.spendtrack.app.ui.spending.TransactionDeleteConfirmationDialog
import com.spendtrack.app.ui.spending.TransactionKindFilter
import com.spendtrack.app.ui.screens.LoansOwed
import com.spendtrack.app.ui.screens.PersonLedgerDetailScreen
import com.spendtrack.app.ui.screens.SharedExpensesPeopleScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyMaskingUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun hasStateDescriptionContaining(needle: String): SemanticsMatcher =
        SemanticsMatcher("StateDescription contains '$needle'") { node ->
            SemanticsProperties.StateDescription in node.config &&
                node.config[SemanticsProperties.StateDescription].contains(needle)
        }

    private fun assertNoUnmaskedCurrencyMatches(vararg distinctAmounts: String) {
        distinctAmounts.forEach { amount ->
            compose.onAllNodesWithText(amount, substring = true)
                .fetchSemanticsNodes()
                .let { nodes ->
                    assertTrue("Expected masked amount not to expose '$amount'", nodes.isEmpty())
                }
        }
    }

    @Test
    fun dashboard_togglePersistsAcrossRestart_andMasksMetricsBillsBudgetsChartAndRecentActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = UserProfilePreferences.isAmountsHidden(context)
        UserProfilePreferences.setAmountsHidden(context, false)
        try {
            val today = LocalDate.now()
            val todayEpoch = today.toEpochDay()
            val month = YearMonth.from(today)

            val accounts = listOf(
                AccountEntity(id = 1L, name = "Salary Bank", balancePaise = 2_34_567_89L),
                AccountEntity(
                    id = 2L,
                    name = "Coral Privacy Card",
                    balancePaise = 14_321_10L,
                    isCreditCard = true,
                    creditLimitPaise = 1_00_000_00L,
                    statementCycleDay = 15,
                    dueDay = 25,
                ),
            )
            val categories = listOf(
                CategoryEntity(id = 1L, name = "Groceries", isIncomeCategory = false),
                CategoryEntity(id = 2L, name = "Payroll", isIncomeCategory = true),
            )
            val transactions = listOf(
                TransactionEntity(
                    id = 11L,
                    accountId = 2L,
                    categoryId = 1L,
                    type = TransactionType.EXPENSE,
                    amountPaise = 6_543_21L,
                    dateEpochDay = todayEpoch,
                    description = "Fresh Mart Order",
                ),
                TransactionEntity(
                    id = 12L,
                    accountId = 1L,
                    categoryId = 2L,
                    type = TransactionType.INCOME,
                    amountPaise = 87_654_00L,
                    dateEpochDay = todayEpoch,
                    description = "Consulting Fee",
                ),
            )
            val netWorth = NetWorthCalculator.calculate(
                accounts = accounts,
                transactions = transactions,
                fixedDeposits = emptyList(),
                loans = emptyList(),
                owed = emptyList(),
                selectedMonth = month,
            )
            val readyState = DashboardUiState.Ready(
                selectedMonth = month,
                isCurrentMonth = true,
                netWorthBreakdown = netWorth,
                monthSpendingPaise = 6_543_21L,
                spendingTrend = MetricTrend(isPositive = true, isUp = false, percentage = 14, text = "-14%"),
                monthIncomePaise = 87_654_00L,
                incomeTrend = MetricTrend(isPositive = true, isUp = true, percentage = 22, text = "+22%"),
                availableSavingsPaise = 2_34_567_89L,
                savingsTrend = MetricTrend(isPositive = true, isUp = true, percentage = 9, text = "+9%"),
                cardDuesPaise = 14_321_10L,
                cardDuesTrend = MetricTrend(isPositive = false, isUp = false, percentage = 0, text = "1 card"),
                pendingBills = listOf(
                    PendingBill(
                        card = accounts[1],
                        statementAmountPaise = 14_321_10L,
                        prevStatementDate = today.minusMonths(1),
                        currStatementDate = today,
                    ),
                ),
                pendingDraftCount = 0,
                dailySpendingSeries = computeDailySpendingSeries(transactions, month, today = today),
                allTransactions = transactions,
                topBudgets = listOf(
                    TopBudgetItem(
                        categoryId = 1L,
                        categoryName = "Groceries",
                        spentPaise = 6_543_21L,
                        budgetPaise = 12_345_00L,
                        utilization = 0.53,
                        visualProgress = 0.53f,
                        utilizationPercentageFormatted = "53%",
                    ),
                ),
                recentTransactions = transactions,
                totalTransactionCount = transactions.size,
                accounts = accounts,
                categories = categories,
                accountMap = accounts.associateBy { it.id },
                categoryMap = categories.associateBy { it.id },
            )

            var recomposeEpoch by mutableIntStateOf(0)
            compose.setContent {
                val epoch = recomposeEpoch
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                        androidx.compose.runtime.key(epoch) {
                            Dashboard(
                                uiState = readyState,
                                bottomContentPadding = 16.dp,
                                onMonthSelected = {},
                                onOpenNetWorthBreakdown = {},
                                onPayCard = {},
                                onSettings = {},
                            )
                        }
                    }
                }
            }

            // Visible state shows real values before toggling (Card Dues metric + Pending Bill card, Spending + 7-day chart)
            compose.onAllNodesWithText("₹14,321.10", substring = true).onFirst().assertIsDisplayed()
            compose.onAllNodesWithText("₹6,543.21").onFirst().assertIsDisplayed()

            // Toggle authoritative Dashboard visibility button -> hides all dashboard readouts
            compose.onNodeWithContentDescription("Hide amounts").performClick()
            compose.waitForIdle()
            assertTrue(UserProfilePreferences.isAmountsHidden(context))

            // Simulate process restart / fresh composition reading persisted SharedPreferences
            compose.runOnIdle { recomposeEpoch++ }
            compose.waitForIdle()
            assertTrue(UserProfilePreferences.isAmountsHidden(context))
            compose.onNodeWithContentDescription("Show amounts").assertIsDisplayed()

            // Verify zero distinct synthetic monetary amounts or trend/budget percentages leak
            assertNoUnmaskedCurrencyMatches(
                "2,34,567.89",
                "14,321.10",
                "6,543.21",
                "87,654.00",
                "12,345",
                "53%",
                "-14%",
                "+22%",
                "+9%",
            )
            val list = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            list.performScrollToNode(hasStateDescriptionContaining("Chart amounts hidden"))
            val dailyChart = compose.onNode(hasStateDescriptionContaining("Chart amounts hidden"))
            dailyChart.assertIsDisplayed()
            // Tapping the hidden 7-day chart must not expose any daily spend amount
            dailyChart.performTouchInput { click(Offset(centerX, centerY)) }
            compose.waitForIdle()
            assertNoUnmaskedCurrencyMatches("6,543.21", "87,654.00")
            list.performScrollToNode(hasText("Top Budgets"))
            compose.onNodeWithText("••%").assertIsDisplayed()
            compose.onNodeWithText("₹•••• / ₹••••").assertIsDisplayed()
            compose.onNode(hasStateDescriptionContaining("Budget amounts hidden")).assertIsDisplayed()
            list.performScrollToNode(hasText("Recent Activity"))
            compose.onNodeWithText("−₹••••").assertIsDisplayed()
            compose.onNodeWithText("+₹••••").assertIsDisplayed()

            // Disabling privacy immediately restores visible values
            list.performScrollToNode(hasContentDescription("Show amounts"))
            compose.onNodeWithContentDescription("Show amounts").performClick()
            compose.waitForIdle()
            assertFalse(UserProfilePreferences.isAmountsHidden(context))
            compose.onAllNodesWithText("₹14,321.10", substring = true).onFirst().assertIsDisplayed()
        } finally {
            UserProfilePreferences.setAmountsHidden(context, original)
        }
    }

    @Test
    fun analyticsAndDonut_maskLineChartSelectionAndDonutPercentagesAndSemantics() {
        val today = LocalDate.now().toEpochDay()
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Housing", isIncomeCategory = false),
            CategoryEntity(id = 2L, name = "Transport", isIncomeCategory = false),
        )
        val transactions = listOf(
            TransactionEntity(
                id = 1L,
                accountId = 1L,
                categoryId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 43_210_00L,
                dateEpochDay = today,
                description = "Apartment Rent",
            ),
            TransactionEntity(
                id = 2L,
                accountId = 1L,
                categoryId = 2L,
                type = TransactionType.EXPENSE,
                amountPaise = 5_432_10L,
                dateEpochDay = today,
                description = "Cab Ride",
            ),
        )
        var hiddenState by mutableStateOf(true)

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AnalyticsScreen(
                            transactions = transactions,
                            categories = categories,
                            bottomContentPadding = 16.dp,
                            amountsHiddenOverride = hiddenState,
                        )
                    }
                }
            }
        }

        // Expenses line chart hides total and scrub state
        compose.onNodeWithText("₹••••").assertIsDisplayed()
        compose.onNode(hasStateDescriptionContaining("Chart amounts hidden")).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("48,642.10", "43,210", "5,432.10")

        // Switch to Categories Donut, verify ring percentages & selection a11y are masked
        compose.onNodeWithText("Categories").performClick()
        compose.onNode(hasText("₹••••") and hasAnyAncestor(hasTestTag("DonutCenterReadout"))).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("48,642.10", "88.8%", "11.2%")

        // Tap donut ring to select a slice -> percentage pill stays masked ("••%") & semantics hide amounts/%
        val chartNode = compose.onNodeWithTag("CategoryDonutChart")
        chartNode.performTouchInput {
            click(Offset(centerX + width * 0.40f, centerY - height * 0.12f))
        }
        compose.onNode(hasText("••%") and hasAnyAncestor(hasTestTag("DonutCenterReadout"))).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("43,210", "5,432.10", "88.8%", "11.2%")
        chartNode.assert(SemanticsMatcher("No leaked percentage in StateDescription") { node ->
            val stateDesc = node.config.getOrElseNullable(SemanticsProperties.StateDescription) { null }.orEmpty()
            !stateDesc.contains("%") && !stateDesc.contains("43,210") && !stateDesc.contains("5,432")
        })

        // Toggle back to visible -> immediately reveals amounts and exact percentages
        compose.runOnIdle { hiddenState = false }
        compose.onNode(hasText("₹48,642.10") or hasText("₹43,210.00") or hasText("₹5,432.10")).assertIsDisplayed()
    }

    @Test
    fun accountsCreditUtilizationAndBudgets_maskPercentagesProgressAndAuditValues() {
        val month = YearMonth.now().toString()
        val todayEpoch = LocalDate.now().toEpochDay()
        val accounts = listOf(
            AccountEntity(id = 1L, name = "Salary Bank", balancePaise = 91_234_56L),
            AccountEntity(
                id = 2L,
                name = "Atlas Metal",
                balancePaise = 42_500_00L,
                isCreditCard = true,
                creditLimitPaise = 1_00_000_00L,
                statementCycleDay = 20,
                dueDay = 10,
            ),
        )
        val categories = listOf(CategoryEntity(id = 1L, name = "Dining", isIncomeCategory = false))
        val budgets = listOf(BudgetEntity(id = 1L, categoryId = 1L, monthKey = month, limitPaise = 15_000_00L))
        val transactions = listOf(
            TransactionEntity(
                id = 1L,
                accountId = 1L,
                categoryId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 9_750_00L,
                dateEpochDay = todayEpoch,
                description = "Dinner Club",
            ),
        )
        var screenMode by mutableStateOf("accounts")
        var hiddenState by mutableStateOf(true)

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (screenMode == "accounts") {
                            AccountsScreen(
                                accounts = accounts,
                                onBack = {},
                                onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                                onEditAccount = {},
                                amountsHiddenOverride = hiddenState,
                            )
                        } else {
                            BudgetsScreen(
                                budgets = budgets,
                                categories = categories,
                                transactions = transactions,
                                onBack = {},
                                onSave = { _, _, _ -> },
                                onDelete = {},
                                ensureMonth = {},
                                amountsHiddenOverride = hiddenState,
                            )
                        }
                    }
                }
            }
        }

        // Accounts + Credit Card Utilization
        compose.onNodeWithText("Assets ₹•••• · Cards ₹••••").assertIsDisplayed()
        compose.onNodeWithText("••% used").assertIsDisplayed()
        compose.onNodeWithText("••% used of ₹••••", substring = true).assertIsDisplayed()
        compose.onNode(hasStateDescriptionContaining("Credit utilization hidden")).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("91,234.56", "42,500", "43%", "42%", "1,00,000", "30,000")

        compose.runOnIdle { hiddenState = false }
        compose.onNodeWithText("₹42,500.00").assertIsDisplayed()
        compose.onNodeWithText("43% used").assertIsDisplayed()

        // Budgets screen
        compose.runOnIdle {
            hiddenState = true
            screenMode = "budgets"
        }
        compose.onNodeWithText("••%").assertIsDisplayed()
        compose.onNodeWithText("₹•••• / ₹••••").assertIsDisplayed()
        compose.onNode(hasStateDescriptionContaining("Budget amounts hidden")).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("9,750", "15,000", "65%")

        compose.runOnIdle { hiddenState = false }
        compose.onNodeWithText("65%").assertIsDisplayed()
        compose.onNodeWithText("₹9,750.00 / ₹15,000.00").assertIsDisplayed()
    }

    @Test
    fun ledgerLoanProgressHistoryAndSettlement_maskBalancesAndProgressWhilePreservingInput() {
        val today = LocalDate.now().toEpochDay()
        val loan = LoanEntity(
            id = 1L,
            name = "Education Loan",
            originalPrincipalPaise = 2_00_000_00L,
            currentOutstandingPaise = 1_24_500_00L,
            interestRateBps = 850,
            emiPaise = 12_345_00L,
            nextDueEpochDay = today + 10L,
            remainingTenureMonths = 12,
            principalPaidPaise = 75_500_00L,
            interestPaidPaise = 14_200_00L,
        )
        val owed = listOf(
            OwedEntity(
                id = 1L,
                personName = "Neha Kapoor",
                amountPaise = 7_654_00L,
                direction = OwedDirection.OWED_TO_ME,
                note = "Flight tickets",
            ),
        )
        val summary = PersonalLedgerCalculator.consolidateByPerson(owed, emptyList()).first()
        val accounts = listOf(AccountEntity(id = 1L, name = "HDFC Bank", balancePaise = 98_765_00L))
        var mode by mutableStateOf("ledger")
        var hiddenState by mutableStateOf(true)

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        when (mode) {
                            "ledger" -> LoansOwed(
                                loans = listOf(loan),
                                owed = owed,
                                accounts = accounts,
                                bottomContentPadding = 16.dp,
                                onEditLoan = {},
                                onRepayLoan = { _, _, _ -> },
                                onOpenPersonLedger = {},
                                onSquareOffPerson = {},
                                onSettings = {},
                                amountsHiddenOverride = hiddenState,
                            )
                            "detail" -> PersonLedgerDetailScreen(
                                summary = summary,
                                personId = 1L,
                                owedEntries = owed,
                                accounts = accounts,
                                transactions = emptyList(),
                                bottomContentPadding = 16.dp,
                                onBack = {},
                                onUpdateOwed = {},
                                onDeleteOwed = {},
                                onConfirmSettlement = {},
                                onLinkExistingTransaction = { _, _ -> },
                                onUnlinkSettlement = {},
                                onSquareOffPerson = {},
                                onNavigateToOriginalTransaction = {},
                                amountsHiddenOverride = hiddenState,
                            )
                            else -> SharedExpensesPeopleScreen(
                                people = listOf(PersonEntity(id = 1L, name = "Neha Kapoor", normalizedName = "neha kapoor")),
                                transactions = emptyList(),
                                recurringTransactions = emptyList(),
                                owed = owed,
                                bottomContentPadding = 16.dp,
                                onBack = {},
                                onCreate = {},
                                onRename = { _, _ -> },
                                onSetActive = { _, _ -> },
                                onDelete = {},
                                amountsHiddenOverride = hiddenState,
                            )
                        }
                    }
                }
            }
        }

        // Loan progress badge & wavy progress bar are masked
        compose.onNodeWithText("••% Paid").assertIsDisplayed()
        compose.onNode(hasStateDescriptionContaining("Loan repayment progress hidden")).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("1,24,500", "12,345", "37%", "7,654")

        // Open History dialog while hidden by tapping the loan card
        compose.onNodeWithText("Education Loan").performClick()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("••% Paid")).assertIsDisplayed()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Paid: ₹••••")).assertIsDisplayed()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Remaining: ₹••••")).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("75,500", "1,24,500", "37%")
        compose.onNodeWithText("Close").performClick()

        // Open Loan Repay sheet -> EMI placeholder & balances masked while editable input works
        compose.onNodeWithText("Repay").performClick()
        compose.onNodeWithTag("LoanRepaySheet").assertIsDisplayed()
        val repayField = compose.onNode(hasSetTextAction() and hasText("Principal repayment"))
        repayField.performClick()
        compose.onNodeWithText("EMI: ₹••••", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Outstanding: ₹••••").assertIsDisplayed()
        compose.onNodeWithText("Paid: ₹••••").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("12,345", "1,24,500", "75,500", "98,765")
        repayField.performTextReplacement("500")
        compose.onNodeWithText("Pay ₹500.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close repayment sheet").performClick()

        // Person detail + Settle sheet preserves editable amount input while masking stored pending balance & diff
        compose.runOnIdle { mode = "detail" }
        compose.onNodeWithText("Settle Up").performClick()
        compose.onNodeWithText("Exact pending balance: ₹••••").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("7,654", "98,765")
        compose.onNode(hasSetTextAction()).performTextReplacement("500")
        compose.onNodeWithText("Mark as fully settled (round off ₹••••)").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("7,154", "7,654")
        compose.onNodeWithContentDescription("Close settle up sheet").performClick()

        // Shared expenses people summary hides balance when hidden and restores when visible
        compose.runOnIdle { mode = "people" }
        compose.onNodeWithText("Owed to you: ₹••••").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("7,654")
        compose.runOnIdle { hiddenState = false }
        compose.onNodeWithText("Owed to you: ₹7,654.00").assertIsDisplayed()
    }

    @Test
    fun secondarySummaryScreens_netWorthFdRecurringCardPaymentDrafts_maskAndRestore() {
        val today = LocalDate.now().toEpochDay()
        val accounts = listOf(
            AccountEntity(id = 1L, name = "HDFC Premier", balancePaise = 3_45_678_90L),
            AccountEntity(
                id = 2L,
                name = "Regalia Gold",
                balancePaise = 28_432_10L,
                isCreditCard = true,
                creditLimitPaise = 2_00_000_00L,
                statementCycleDay = 15,
                dueDay = 25,
            ),
        )
        val categories = listOf(CategoryEntity(id = 1L, name = "Utilities", isIncomeCategory = false))
        val fds = listOf(
            FixedDepositEntity(
                id = 1L,
                name = "Tax Saver FD",
                linkedAccountId = 1L,
                principalPaise = 1_50_000_00L,
                interestRateBps = 725,
                startDateEpochDay = today - 30L,
                maturityDateEpochDay = today + 335L,
                maturityAmountPaise = 1_61_200_00L,
            ),
        )
        val recurring = listOf(
            RecurringTransactionEntity(
                id = 1L,
                description = "Fiber Broadband",
                amountPaise = 1_543_21L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                frequency = RecurrenceFrequency.MONTHLY,
                startDateEpochDay = today,
                nextOccurrenceEpochDay = today + 30L,
            ),
        )
        val drafts = listOf(
            PendingTransactionEntity(
                id = 1L,
                rawTitle = "Bank Debit Alert",
                rawText = "Paid 8765.43",
                sourcePackage = "com.example.bank",
                postedAt = System.currentTimeMillis(),
                amountPaise = 8_765_43L,
                type = TransactionType.EXPENSE,
                merchantName = "Metro Mart",
                matchedAccountId = 1L,
                suggestedCategoryId = 1L,
            ),
        )
        val netWorth = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = emptyList(),
            fixedDeposits = fds,
            loans = emptyList(),
            owed = emptyList(),
            selectedMonth = YearMonth.now(),
        )
        var screen by mutableStateOf("networth")
        var hiddenState by mutableStateOf(true)

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        when (screen) {
                            "networth" -> NetWorthBreakdownScreen(
                                breakdown = netWorth,
                                onBack = {},
                                amountsHiddenOverride = hiddenState,
                            )
                            "fd" -> FixedDepositsScreen(
                                fixedDeposits = fds,
                                accounts = accounts,
                                onBack = {},
                                onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                                onUpdate = {},
                                onDelete = {},
                                onMature = {},
                                amountsHiddenOverride = hiddenState,
                            )
                            "recurring" -> RecurringTransactionsScreen(
                                recurringTransactions = recurring,
                                accounts = accounts,
                                categories = categories,
                                onBack = {},
                                onAddNew = {},
                                onToggleEnable = { _, _ -> },
                                onUpdate = {},
                                onDelete = {},
                                amountsHiddenOverride = hiddenState,
                            )
                            "cardpay" -> CardPaymentScreen(
                                accounts = accounts,
                                onBack = {},
                                onPay = { _, _, _ -> },
                                amountsHiddenOverride = hiddenState,
                            )
                            else -> TransactionDraftsScreen(
                                drafts = drafts,
                                accounts = accounts,
                                categories = categories,
                                defaultAccountId = 1L,
                                onBack = {},
                                onOpenSettings = {},
                                onApprove = { _, _ -> },
                                onEdit = { _, _ -> },
                                onDismiss = {},
                                onIgnoreSimilar = { _, _, _ -> },
                                amountsHiddenOverride = hiddenState,
                            )
                        }
                    }
                }
            }
        }

        // Net Worth Breakdown
        compose.onAllNodesWithText("₹••••").onFirst().assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("3,45,678.90", "1,50,000", "28,432.10", "4,67,246.80")

        // Fixed Deposits
        compose.runOnIdle { screen = "fd" }
        compose.onAllNodesWithText("₹••••").onFirst().assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("1,50,000", "1,61,200")

        // Recurring Transactions
        compose.runOnIdle { screen = "recurring" }
        compose.onNodeWithText("₹••••").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("1,543.21")

        // Card Payment
        compose.runOnIdle { screen = "cardpay" }
        compose.onNodeWithText("Statement: ₹••••").assertIsDisplayed()
        compose.onNodeWithText("Available: ₹••••").assertIsDisplayed()
        compose.onNodeWithText("Pay Statement Bill").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("28,432.10", "3,45,678.90")

        // Transaction Drafts
        compose.runOnIdle { screen = "drafts" }
        compose.onNodeWithText("−₹••••").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("8,765.43")
        compose.runOnIdle { hiddenState = false }
        compose.onNodeWithText("−₹8,765.43").assertIsDisplayed()
    }

    @Test
    fun settlementRoundoffAndWriteoff_maskHistorySearchViewerDeleteAndRestore_inBothDirections() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = UserProfilePreferences.isAmountsHidden(context)
        UserProfilePreferences.setAmountsHidden(context, true)
        try {
            val today = LocalDate.now().toEpochDay()
            val accounts = listOf(AccountEntity(id = 1L, name = "Salary Bank", balancePaise = 90_000_00L))
            val roundOffCategory = CategoryEntity(
                id = 99L,
                name = SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME,
                isSystemCategory = true,
            )
            val underpayDesc = SettlementLedgerManager.buildRoundOffNoteWithPayment(4_000L, 3_700L, "Ava", 300L)
            val overpayDesc = SettlementLedgerManager.buildRoundOffNoteWithPayment(2_000L, 2_550L, "Ava", 550L)
            val writeOffDesc = SettlementLedgerManager.buildZeroCashWriteOffNote(500L, "Ava")

            val underpayCash = TransactionEntity(
                id = 101L,
                accountId = 1L,
                categoryId = 0L,
                type = TransactionType.INCOME,
                amountPaise = 3_700L,
                dateEpochDay = today,
                description = "Settlement from Ava",
                isExcludedFromCalculations = true,
                settlementGroupId = "grp-under",
                originalPendingPaise = 4_000L,
                actualSettledPaise = 3_700L,
            )
            val underpayRoundOff = TransactionEntity(
                id = 102L,
                accountId = 0L,
                categoryId = 99L,
                type = TransactionType.EXPENSE,
                amountPaise = 300L,
                dateEpochDay = today,
                description = underpayDesc,
                isSettlementRoundoff = true,
                affectsWalletBalance = false,
                settlementGroupId = "grp-under",
                originalPendingPaise = 4_000L,
                actualSettledPaise = 3_700L,
            )
            val overpayCash = TransactionEntity(
                id = 103L,
                accountId = 1L,
                categoryId = 0L,
                type = TransactionType.EXPENSE,
                amountPaise = 2_550L,
                dateEpochDay = today,
                description = "Settlement to Ava",
                isExcludedFromCalculations = true,
                settlementGroupId = "grp-over",
                originalPendingPaise = 2_000L,
                actualSettledPaise = 2_550L,
            )
            val overpayRoundOff = TransactionEntity(
                id = 104L,
                accountId = 0L,
                categoryId = 99L,
                type = TransactionType.INCOME,
                amountPaise = 550L,
                dateEpochDay = today,
                description = overpayDesc,
                isSettlementRoundoff = true,
                affectsWalletBalance = false,
                settlementGroupId = "grp-over",
                originalPendingPaise = 2_000L,
                actualSettledPaise = 2_550L,
            )
            val writeOffTx = TransactionEntity(
                id = 105L,
                accountId = 0L,
                categoryId = 99L,
                type = TransactionType.EXPENSE,
                amountPaise = 500L,
                dateEpochDay = today,
                description = writeOffDesc,
                isSettlementRoundoff = true,
                affectsWalletBalance = false,
                originalPendingPaise = 500L,
                actualSettledPaise = 0L,
            )
            val transactions = listOf(underpayCash, underpayRoundOff, overpayCash, overpayRoundOff, writeOffTx)
            val owedEntries = listOf(
                OwedEntity(
                    id = 1L,
                    personName = "Ava",
                    amountPaise = 0L,
                    repaidAmountPaise = 4_000L,
                    originalAmountPaise = 4_000L,
                    direction = OwedDirection.OWED_TO_ME,
                    note = "Dinner",
                    linkedTransactionId = 101L,
                ),
                OwedEntity(
                    id = 2L,
                    personName = "Ava",
                    amountPaise = 0L,
                    repaidAmountPaise = 2_000L,
                    originalAmountPaise = 2_000L,
                    direction = OwedDirection.I_OWE,
                    note = "Cab",
                    linkedTransactionId = 103L,
                ),
            )
            val allocations = listOf(
                SettlementAllocationEntity(
                    id = 1L,
                    settlementTransactionId = 101L,
                    owedId = 1L,
                    personName = "Ava",
                    direction = OwedDirection.OWED_TO_ME,
                    appliedPaise = 3_700L,
                    dateEpochDay = today,
                    affectedAccountBalance = true,
                ),
                SettlementAllocationEntity(
                    id = 2L,
                    settlementTransactionId = 102L,
                    owedId = 1L,
                    personName = "Ava",
                    direction = OwedDirection.OWED_TO_ME,
                    appliedPaise = 300L,
                    dateEpochDay = today,
                    affectedAccountBalance = false,
                ),
                SettlementAllocationEntity(
                    id = 3L,
                    settlementTransactionId = 103L,
                    owedId = 2L,
                    personName = "Ava",
                    direction = OwedDirection.I_OWE,
                    appliedPaise = 2_000L,
                    dateEpochDay = today,
                    affectedAccountBalance = true,
                ),
                SettlementAllocationEntity(
                    id = 4L,
                    settlementTransactionId = 104L,
                    owedId = 2L,
                    personName = "Ava",
                    direction = OwedDirection.I_OWE,
                    appliedPaise = 550L,
                    dateEpochDay = today,
                    affectedAccountBalance = false,
                ),
            )
            val summary = PersonalLedgerCalculator.consolidateByPerson(owedEntries, allocations).first()

            var surface by mutableStateOf("ledger")
            var searchQuery by mutableStateOf("round-off")
            var hiddenOverride by mutableStateOf<Boolean?>(null)
            val deletePolicy = SettlementRoundOffPolicy.resolveDeletePolicy(underpayCash, transactions, "Ava")

            compose.setContent {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            when (surface) {
                                "ledger" -> PersonLedgerDetailScreen(
                                    summary = summary,
                                    personId = 1L,
                                    owedEntries = owedEntries,
                                    settlementAllocations = allocations,
                                    transactions = transactions,
                                    accounts = accounts,
                                    bottomContentPadding = 16.dp,
                                    onBack = {},
                                    onUpdateOwed = {},
                                    onDeleteOwed = {},
                                    onConfirmSettlement = {},
                                    onLinkExistingTransaction = { _, _ -> },
                                    onUnlinkSettlement = {},
                                    onSquareOffPerson = {},
                                    onNavigateToOriginalTransaction = {},
                                    amountsHiddenOverride = hiddenOverride,
                                )
                                "spending" -> Spending(
                                    transactions = transactions,
                                    categories = listOf(roundOffCategory),
                                    accounts = accounts,
                                    owed = owedEntries,
                                    settlementAllocations = allocations,
                                    people = listOf(PersonEntity(id = 1L, name = "Ava", normalizedName = "ava")),
                                    remove = { _, _ -> },
                                    bottomContentPadding = 16.dp,
                                    listState = rememberLazyListState(),
                                    query = searchQuery,
                                    onQueryChange = { searchQuery = it },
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
                                    kindModeOverride = com.spendtrack.app.ui.spending.SpendingKindMode.ALL,
                                    periodFilterOverride = SpendingPeriodFilter.AllDates,
                                    amountsHiddenOverride = hiddenOverride,
                                )
                                else -> TransactionDeleteConfirmationDialog(
                                    transaction = underpayCash,
                                    linkedPersonName = "Ava",
                                    deletePolicy = deletePolicy,
                                    amountsHidden = hiddenOverride ?: UserProfilePreferences.isAmountsHidden(context),
                                    onConfirm = { _, _ -> },
                                    onDismiss = {},
                                )
                            }
                        }
                    }
                }
            }

            // 1. Ledger history hides round-off & zero-cash values under hidden-first startup
            compose.onAllNodesWithText("Settled ₹•••• with ₹•••• (Ava) — ₹•••• round-off").onFirst().assertIsDisplayed()
            assertNoUnmaskedCurrencyMatches("₹40", "₹37", "₹3", "₹20", "₹25.50", "₹5.50", "₹5")

            // 2. Spending Search + Transaction Viewer mask generated titles and settlement metadata
            compose.runOnIdle { surface = "spending" }
            val spendingList = compose.onNodeWithTag("SpendingLazyColumn")
            spendingList.performScrollToNode(hasTestTag("SpendingTxCard_104"))
            compose.onNodeWithTag("SpendingTxCard_104").assertIsDisplayed()
            spendingList.performScrollToNode(hasTestTag("SpendingTxCard_105"))
            compose.onNodeWithTag("SpendingTxCard_105").assertIsDisplayed()
            spendingList.performScrollToNode(hasTestTag("SpendingTxCard_102"))
            compose.onNodeWithTag("SpendingTxCard_102").assertIsDisplayed()
            assertNoUnmaskedCurrencyMatches("₹40", "₹37", "₹3", "₹20", "₹25.50", "₹5.50", "₹5")

            compose.onNodeWithTag("SpendingTxCard_102").performClick()
            compose.onNodeWithTag("TransactionViewerSheet").assertIsDisplayed()
            compose.onNodeWithText("Pending ₹•••• · Settled ₹••••").assertIsDisplayed()
            assertNoUnmaskedCurrencyMatches("₹40", "₹37", "₹3")
            compose.onNodeWithContentDescription("Close details").performClick()

            // 3. Paired delete confirmation copy masks sibling generated description & original pending
            compose.runOnIdle { surface = "delete" }
            compose.onNodeWithText("Settled ₹•••• with ₹•••• (Ava) — ₹•••• round-off", substring = true).assertIsDisplayed()
            compose.onNodeWithText("Restores original ₹•••• pending balance for Ava.", substring = true).assertIsDisplayed()
            assertNoUnmaskedCurrencyMatches("₹40", "₹37", "₹3")

            // 4. Reveal toggle restores exact stored descriptions without mutating database models
            compose.runOnIdle {
                UserProfilePreferences.setAmountsHidden(context, false)
                hiddenOverride = false
            }
            compose.onNodeWithText(underpayDesc, substring = true).assertIsDisplayed()
            assertTrue(underpayRoundOff.description == underpayDesc)
            assertTrue(writeOffTx.description == writeOffDesc)
        } finally {
            UserProfilePreferences.setAmountsHidden(context, original)
        }
    }

    @Test
    fun spendingCustomFilterBounds_andChipAccessibilityActions_maskAndRevealAcrossRestoration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = UserProfilePreferences.isAmountsHidden(context)
        UserProfilePreferences.setAmountsHidden(context, true)
        try {
            val restorationTester = StateRestorationTester(compose)
            var amountRange by mutableStateOf(TransactionAmountRange(minimumPaise = 1_234L, maximumPaise = 5_678L))
            val tx = TransactionEntity(
                id = 201L,
                accountId = 1L,
                categoryId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 2_500L,
                dateEpochDay = LocalDate.now().toEpochDay(),
                description = "Coffee",
            )
            restorationTester.setContent {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Spending(
                                transactions = listOf(tx),
                                categories = listOf(CategoryEntity(id = 1L, name = "Food")),
                                accounts = listOf(AccountEntity(id = 1L, name = "Bank", balancePaise = 50_000L)),
                                remove = { _, _ -> },
                                bottomContentPadding = 16.dp,
                                listState = rememberLazyListState(),
                                query = "",
                                onQueryChange = {},
                                categoryFilter = null,
                                onCategoryFilterChange = {},
                                accountFilter = null,
                                onAccountFilterChange = {},
                                kindFilter = TransactionKindFilter.ALL,
                                onKindFilterChange = {},
                                amountRange = amountRange,
                                onAmountRangeChange = { amountRange = it },
                                dateFilter = TransactionDateFilter(),
                                onDateFilterChange = {},
                                onEdit = {},
                                onSettings = {},
                                periodFilterOverride = SpendingPeriodFilter.AllDates,
                            )
                        }
                    }
                }
            }

            // Masked custom range chip & semantics (text, contentDescription, onClickLabel)
            val amountChip = compose.onNodeWithTag("ActiveFilterChip_chip_amount")
            amountChip.assertIsDisplayed()
            amountChip.assert(SemanticsMatcher("Masked filter chip semantics") { node ->
                val cd = node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.joinToString(" ").orEmpty()
                val clickLabel = node.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label.orEmpty()
                cd.contains("₹•••• – ₹••••") && clickLabel == "Remove filter ₹•••• – ₹••••"
            })
            assertNoUnmaskedCurrencyMatches("12.34", "56.78")

            // Simulate process/state restoration while hidden remains true
            restorationTester.emulateSavedInstanceStateRestore()
            compose.onNodeWithTag("ActiveFilterChip_chip_amount").assertIsDisplayed()
            assertNoUnmaskedCurrencyMatches("12.34", "56.78")

            // Open filters sheet -> header label and range slider StateDescription mask bounds
            compose.onNodeWithText("Filters").performClick()
            compose.onNodeWithTag("SpendingFiltersBottomSheet").assertIsDisplayed()
            compose.onAllNodesWithText("₹•••• – ₹••••").onFirst().assertIsDisplayed()
            compose.onNodeWithTag("FilterAmountRangeSlider").assert(hasStateDescriptionContaining("₹•••• – ₹••••"))
            compose.onNodeWithContentDescription("Close filters").performClick()

            // Toggle to visible -> reveals exact bounds in chip, action label, and filter slider
            compose.runOnIdle { UserProfilePreferences.setAmountsHidden(context, false) }
            compose.onNodeWithTag("ActiveFilterChip_chip_amount").assert(SemanticsMatcher("Visible filter chip semantics") { node ->
                val cd = node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.joinToString(" ").orEmpty()
                val clickLabel = node.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label.orEmpty()
                cd.contains("₹12.34 – ₹56.78") && clickLabel == "Remove filter ₹12.34 – ₹56.78"
            })
        } finally {
            UserProfilePreferences.setAmountsHidden(context, original)
        }
    }

    @Test
    fun importStatementPreview_andCardPaymentCustomPlaceholder_maskAndPreserveDeliberateInput() {
        val today = LocalDate.now().toEpochDay()
        val accounts = listOf(
            AccountEntity(id = 1L, name = "Salary Bank", balancePaise = 2_34_567_89L),
            AccountEntity(
                id = 2L,
                name = "Atlas Card",
                balancePaise = 14_321_10L,
                isCreditCard = true,
                creditLimitPaise = 1_00_000_00L,
                statementCycleDay = 15,
                dueDay = 25,
            ),
        )
        val categories = listOf(CategoryEntity(id = 1L, name = "Interest", isIncomeCategory = true))
        val batch = ImportBatch(
            files = listOf(StatementFileEntry(filename = "slice.csv", format = StatementFormat.SLICE_SAVINGS, transactionCount = 1)),
            accountMappings = mapOf("slice.csv" to 1L),
            transactions = listOf(
                NormalizedTransaction(
                    dateEpochDay = today,
                    amountPaise = 43_210_00L,
                    direction = Direction.CREDIT,
                    rawNarration = "MONTHLY INTEREST CREDIT",
                    normalizedMerchant = "Slice Interest",
                    referenceNumber = null,
                    transactionType = ImporterTransactionType.INTEREST,
                    sourceAccountId = 1L,
                    sourceFilename = "slice.csv",
                    parserIdentifier = "SLICE",
                    duplicateFingerprint = "fp-1",
                    categoryId = 1L,
                    calculatedInterestPaise = 4_567_89L,
                    interestMismatchPaise = 123_45L,
                ),
            ),
        )
        var screenMode by mutableStateOf("import")
        var hiddenState by mutableStateOf(true)

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (screenMode == "import") {
                            ReviewStage(
                                batch = batch,
                                currentFilter = ReviewFilter.ALL,
                                accounts = accounts,
                                categories = categories,
                                amountsHidden = hiddenState,
                                onFilterSelected = {},
                                onAccept = {},
                                onRemove = {},
                                onUndo = {},
                                onEdit = {},
                                onAcceptAllHighConfidence = {},
                                onRemoveAllDuplicates = {},
                                onDiscard = {},
                                onConfirmImport = {},
                            )
                        } else {
                            CardPaymentScreen(
                                accounts = accounts,
                                onBack = {},
                                onPay = { _, _, _ -> },
                                amountsHiddenOverride = hiddenState,
                            )
                        }
                    }
                }
            }
        }

        // Import preview hides amount, mismatch diff, and calculated interest until revealed
        compose.onNodeWithText("+₹••••").assertIsDisplayed()
        compose.onNodeWithText("Interest check: differs by ₹•••• vs calculated ₹••••").assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("43,210", "123.45", "4,567.89")

        compose.runOnIdle { hiddenState = false }
        compose.onNodeWithText("+₹43,210.00").assertIsDisplayed()
        compose.onNodeWithText("Interest check: differs by +₹123.45 vs calculated ₹4,567.89").assertIsDisplayed()

        // Card Payment Custom tab masks placeholder ("Enter amount", never statement 14321.10) while permitting deliberate entry
        compose.runOnIdle {
            hiddenState = true
            screenMode = "cardpay"
        }
        compose.onNodeWithText("Custom").performClick()
        val customInput = compose.onNode(hasSetTextAction())
        customInput.performScrollTo().performClick()
        compose.onNodeWithText("Enter amount", useUnmergedTree = true).assertIsDisplayed()
        assertNoUnmaskedCurrencyMatches("14321.10", "14,321.10")

        customInput.performTextInput("500")
        compose.onNodeWithText("Pay ₹500.00").assertIsDisplayed()
        compose.onNodeWithText("Statement: ₹••••").assertIsDisplayed()
    }
}
