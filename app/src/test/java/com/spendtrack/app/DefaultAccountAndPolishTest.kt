package com.spendtrack.app

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.ui.DefaultAccountPreferences
import com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator
import com.spendtrack.app.ui.formatFullEpochDate
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Locale

class DefaultAccountAndPolishTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath")
        )
        return candidates.first { it.exists() }.readText()
    }

    private fun account(
        id: Long,
        name: String,
        isCard: Boolean = false,
        balancePaise: Long = 10_000_00L,
        limitPaise: Long? = null,
    ) = AccountEntity(
        id = id,
        name = name,
        isCreditCard = isCard,
        balancePaise = balancePaise,
        creditLimitPaise = limitPaise,
    )

    @Test
    fun testResolveAccountIndexPrefersInitialAccountOverDefault() {
        val accounts = listOf(
            account(1L, "HDFC Bank"),
            account(2L, "Slice SFB"),
            account(3L, "SBI Cashback", isCard = true)
        )
        assertEquals(2, DefaultAccountPreferences.resolveAccountIndex(accounts, initialAccountId = 3L, defaultAccountId = 2L))
    }

    @Test
    fun testResolveAccountIndexUsesDefaultAccountForNewTransactions() {
        val accounts = listOf(
            account(1L, "HDFC Bank"),
            account(2L, "Slice SFB"),
            account(3L, "SBI Cashback")
        )
        assertEquals(1, DefaultAccountPreferences.resolveAccountIndex(accounts, initialAccountId = null, defaultAccountId = 2L))
    }

    @Test
    fun testResolveAccountIndexFallsBackToZeroWhenDefaultDeletedOrUnset() {
        val accounts = listOf(
            account(1L, "HDFC Bank"),
            account(2L, "Slice SFB")
        )
        assertEquals(0, DefaultAccountPreferences.resolveAccountIndex(accounts, initialAccountId = null, defaultAccountId = null))
        assertEquals(0, DefaultAccountPreferences.resolveAccountIndex(accounts, initialAccountId = null, defaultAccountId = 999L))
        assertEquals(0, DefaultAccountPreferences.resolveAccountIndex(emptyList(), initialAccountId = null, defaultAccountId = 2L))
    }

    @Test
    fun testDefaultAccountRemovedFromSettingsPreferencesButKeptInManageAccountAndAddTx() {
        val appSource = listOf(
            "ui/SpendTrackApp.kt",
            "ui/screens/AccountsCategoriesBudgetsScreens.kt",
            "ui/screens/SettingsHomeScreen.kt",
        ).joinToString("\n", transform = ::readMainSource)
        val addTxSource = readMainSource("ui/transactions/AddTransactionScreen.kt")

        assertTrue(addTxSource.contains("defaultAccountId: Long? = null"))
        assertTrue(addTxSource.contains("DefaultAccountPreferences.resolveAccountIndex"))
        assertFalse(appSource.contains("showDefaultAccountDialog"))
        assertTrue(appSource.contains("Text(\"Default account\""))
        assertTrue(appSource.contains("DefaultAccountPreferences.getDefaultAccountId"))
        assertTrue(appSource.contains("DefaultAccountPreferences.setDefaultAccountId"))
    }

    @Test
    fun testFullMonthDateFormatForAddTransaction() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val epoch = LocalDate.of(2026, 11, 26).toEpochDay()
            assertEquals("26 November 2026", formatFullEpochDate(epoch))
        } finally {
            Locale.setDefault(previousLocale)
        }

        val addTxSource = readMainSource("ui/transactions/AddTransactionScreen.kt")
        assertTrue(addTxSource.contains("dateText = formatFullEpochDate(dateEpochDay)"))
        assertTrue(addTxSource.contains("dateText = formatFullEpochDate(endDateEpochDay)"))
    }

    @Test
    fun testCreditCardUsageCalculatorAnd30PercentStop() {
        val exact30 = CreditCardUsageCalculator.calculate(usedPaise = 30_000_00L, limitPaise = 100_000_00L)
        assertEquals(30_000_00L, exact30.recommendedLimitPaise)
        assertEquals(30, exact30.utilizationPercentRounded)
        assertFalse(exact30.isOverRecommended)
        assertEquals(0.30f, exact30.progress, 0.001f)

        val above30 = CreditCardUsageCalculator.calculate(usedPaise = 35_000_00L, limitPaise = 100_000_00L)
        assertEquals(35, above30.utilizationPercentRounded)
        assertTrue(above30.isOverRecommended)

        val combined = CreditCardUsageCalculator.calculateCombined(
            listOf(
                account(1L, "Cash", isCard = false, balancePaise = 50_000_00L),
                account(2L, "Amazon Pay ICICI", isCard = true, balancePaise = 20_000_00L, limitPaise = 100_000_00L),
                account(3L, "HDFC MoneyBack+", isCard = true, balancePaise = 40_000_00L, limitPaise = 100_000_00L),
            )
        )
        assertEquals(2, combined.cardCount)
        assertEquals(60_000_00L, combined.usedPaise)
        assertEquals(200_000_00L, combined.limitPaise)
        assertEquals(60_000_00L, combined.recommendedLimitPaise)
        assertFalse(combined.isOverRecommended)
        assertEquals(30, combined.utilizationPercentRounded)
    }

    @Test
    fun testPersonalLedgerFilterActiveHidesSettledButPreservesSquareOff() {
        val entries = listOf(
            OwedEntity(id = 1L, personName = "Sanket K.", amountPaise = 0L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 100_00L, repaidAmountPaise = 100_00L),
            OwedEntity(id = 2L, personName = "Shubhankar D.", amountPaise = 0L, direction = OwedDirection.I_OWE, originalAmountPaise = 200_00L, repaidAmountPaise = 200_00L),
            OwedEntity(id = 3L, personName = "Asha K.", amountPaise = 100_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 4L, personName = "Asha K.", amountPaise = 100_00L, direction = OwedDirection.I_OWE),
            OwedEntity(id = 5L, personName = "Yash M.", amountPaise = 250_00L, direction = OwedDirection.OWED_TO_ME),
        )
        val active = PersonalLedgerCalculator.filterActive(PersonalLedgerCalculator.consolidateByPerson(entries))
        assertEquals(listOf("Yash M.", "Asha K."), active.map { it.displayName })
    }

    @Test
    fun testExpensesAnd7DayLineAreaChartsAndPlainXAxisUi() {
        val cardSource = readMainSource("ui/charts/SpendingAnalyticsCard.kt")
        val lineSupport = readMainSource("ui/charts/LineAreaChartSupport.kt")
        val financeCharts = readMainSource("ui/FinanceCharts.kt")
        val appSource = listOf(
            "ui/screens/LedgerAndLoansScreens.kt",
            "ui/screens/AccountsCategoriesBudgetsScreens.kt",
        ).joinToString("\n", transform = ::readMainSource)

        assertTrue(cardSource.contains("if (mode == SpendingChartMode.CATEGORIES)"))
        assertFalse(cardSource.contains("ProportionalSplitTrack"))
        assertFalse(cardSource.contains("Total spent in "))
        assertTrue(cardSource.contains("SmoothLineAreaChart("))
        assertTrue(financeCharts.contains("SmoothLineAreaChart("))
        assertTrue(lineSupport.contains("drawLineAreaSeries("))
        assertFalse(lineSupport.contains("surfaceContainerHighest"))
        assertTrue(cardSource.contains("CategoryBreakdownDonutSection("))
        assertTrue(cardSource.contains("CategoriesSplitSection("))

        assertTrue(appSource.contains("PersonalLedgerCalculator.filterActive"))
        assertTrue(appSource.contains("% Paid"))
        assertFalse(appSource.contains("% paid"))
        assertTrue(appSource.contains("CreditCardAccountCard("))
        assertTrue(appSource.contains("30% rec. stop"))

        val recurringSource = readMainSource("ui/recurring/RecurringTransactionsScreen.kt")
        assertTrue(recurringSource.contains("titleLarge.copy(fontSize = 19.sp)"))
        assertTrue(recurringSource.contains("titleMedium"))
        assertTrue(recurringSource.contains("bodySmall"))
        assertTrue(recurringSource.contains("maxLines = 2"))

        val fdSource = readMainSource("ui/fd/FixedDepositsScreen.kt")
        assertTrue(fdSource.contains("titleLarge.copy(fontSize = 19.sp)"))
        assertTrue(fdSource.contains("style = MaterialTheme.typography.titleMedium"))
        assertTrue(fdSource.contains("style = MaterialTheme.typography.labelSmall"))
        assertTrue(fdSource.contains("style = MaterialTheme.typography.bodySmall"))
        assertTrue(fdSource.contains("maxLines = 2"))
    }

    @Test
    fun testDonutCounterRemovedResetChipAddedAndAverageLineTonedDown() {
        val cardSource = readMainSource("ui/charts/SpendingAnalyticsCard.kt")
        val lineSupport = readMainSource("ui/charts/LineAreaChartSupport.kt")
        val financeCharts = readMainSource("ui/FinanceCharts.kt")

        // Donut hole keeps label + amount + period pill when unselected, and "% of total" pill when selected
        assertFalse(cardSource.contains("if (splits.size == 1) \"category\" else \"categories\""))
        assertFalse(cardSource.contains("transactionCount} tx"))
        assertFalse(cardSource.contains("item.transactionCount"))
        assertTrue(cardSource.contains("\${item.percentageFormatted} of total"))

        // Select Month dialog places year switcher on centered row with fixed equal button size
        val dateDialogs = readMainSource("ui/spending/DateFilterDialogs.kt")
        assertTrue(dateDialogs.contains("Modifier.requiredSize(40.dp)"))
        assertTrue(dateDialogs.contains("Alignment.CenterHorizontally"))

        // Reset selection button & average reference line removed cleanly while retaining horizontal gridlines
        assertTrue(financeCharts.contains("Reset selection"))
        assertTrue(cardSource.contains("Reset selection"))
        assertFalse(financeCharts.contains("CategorySpendingDonut"))
        assertFalse(lineSupport.contains("avgAxisPaint"))
        assertFalse(lineSupport.contains("targetAvgY"))
    }

    @Test
    fun testLoanRepaymentHistoryMatchingAndUiWiring() {
        val loan = com.spendtrack.app.data.local.LoanEntity(
            id = 5L,
            name = "Education Loan",
            originalPrincipalPaise = 500_000_00L,
            currentOutstandingPaise = 350_000_00L,
            interestRateBps = 850,
            emiPaise = 12_000_00L,
            nextDueEpochDay = LocalDate.of(2026, 12, 5).toEpochDay(),
            remainingTenureMonths = 36,
            principalPaidPaise = 150_000_00L,
            interestPaidPaise = 20_000_00L,
        )
        val txs = listOf(
            com.spendtrack.app.data.local.TransactionEntity(
                id = 1L,
                dateEpochDay = LocalDate.of(2026, 10, 5).toEpochDay(),
                description = "Loan Repayment: Education Loan — Oct EMI",
                amountPaise = 12_000_00L,
                categoryId = 0L,
                accountId = 2L,
                isExcludedFromCalculations = true,
                originalExpenseId = 5L,
                isLoanRepayment = true,
            ),
            com.spendtrack.app.data.local.TransactionEntity(
                id = 2L,
                dateEpochDay = LocalDate.of(2026, 11, 5).toEpochDay(),
                description = "Loan Repayment: Education Loan",
                amountPaise = 15_000_00L,
                categoryId = 0L,
                accountId = 2L,
                isExcludedFromCalculations = true,
                originalExpenseId = 5L,
                isLoanRepayment = true,
            ),
            com.spendtrack.app.data.local.TransactionEntity(
                id = 3L,
                dateEpochDay = LocalDate.of(2026, 11, 6).toEpochDay(),
                description = "Loan Repayment: Car Loan",
                amountPaise = 8_000_00L,
                categoryId = 0L,
                accountId = 1L,
                isExcludedFromCalculations = true,
                originalExpenseId = 9L,
                isLoanRepayment = true,
            ),
        )
        val history = com.spendtrack.app.ui.ledger.LoanRepaymentHistoryCalculator.repaymentsForLoan(loan, txs)
        assertEquals(2, history.size)
        assertEquals(15_000_00L, history[0].transaction.amountPaise)
        assertEquals("Oct EMI", history[1].note)

        val appSource = readMainSource("ui/screens/LedgerAndLoansScreens.kt")
        assertTrue(appSource.contains("LoanHistoryDialog("))
        assertTrue(appSource.contains("onShowHistory ="))
    }

    @Test
    fun testSettingsSculptedTilesAndWidgetCenterAlignmentAndConfigState() {
        val geminiWidget = readMainSource("widget/SpendTrackGeminiActionWidget.kt")
        val quickWidget = readMainSource("widget/SpendTrackQuickActionWidget.kt")
        val cardWidget = readMainSource("widget/SpendTrackCardGaugeWidget.kt")
        val configActivity = readMainSource("widget/CardWidgetConfigActivity.kt")
        val appSource = readMainSource("ui/screens/SettingsHomeScreen.kt")

        // Centered Quick Action / Gemini widget pills
        assertTrue(geminiWidget.contains("contentAlignment = Alignment.Center"))
        assertTrue(geminiWidget.contains("horizontalAlignment = Alignment.Horizontal.CenterHorizontally"))
        assertTrue(quickWidget.contains("horizontalAlignment = Alignment.Horizontal.CenterHorizontally"))

        // Reactive Glance State + unique configure URI on Specific Card Widget
        assertTrue(cardWidget.contains("PreferencesGlanceStateDefinition"))
        assertTrue(cardWidget.contains("SELECTED_CARD_ID_KEY"))
        assertTrue(cardWidget.contains("spendtrack://card_widget/configure/"))
        assertTrue(configActivity.contains("updateAppWidgetState"))

        // Settings Sculpted Metric Tiles & Split Button
        assertTrue(appSource.contains("SettingsSculptedHeroTile("))
        assertTrue(appSource.contains("SettingsFixedDepositBanner("))
        assertTrue(appSource.contains("SettingsUtilityTile("))
        assertTrue(appSource.contains("Fixed Deposits"))
        assertTrue(appSource.contains("Shared Expenses"))
        assertTrue(appSource.contains("Recurring Transactions"))
        assertTrue(appSource.contains("Alerts and Reminders"))
        assertTrue(appSource.contains("Biometric Authentication"))
        assertTrue(appSource.contains("leadingLabel = \"Import\""))
        assertTrue(appSource.contains("Backup and Restore"))
        assertTrue(appSource.contains("text = \"\$activeFdCount\""))
        assertTrue(appSource.contains("badgeText = \"\$activeRecurringCount\""))
        assertFalse(appSource.contains("\$activeFdCount active"))
        assertFalse(appSource.contains("\$activeRecurringCount active"))
    }
}
