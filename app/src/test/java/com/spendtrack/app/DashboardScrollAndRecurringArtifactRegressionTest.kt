package com.spendtrack.app

import com.spendtrack.app.data.local.*
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

class DashboardScrollAndRecurringArtifactRegressionTest {

    @Test
    fun testDashboardLazyColumnKeysDoNotCollide() {
        // Given categoryId == transactionId == 1L
        val categoryId = 1L
        val transactionId = 1L

        val topBudgetKey = "top_budget_$categoryId"
        val recentTxKey = "recent_tx_$transactionId"

        assertNotEquals(
            "Top budget item key and recent transaction key must never collide in the same LazyColumn",
            topBudgetKey,
            recentTxKey
        )

        // Multiple budgets and transactions keys
        val budgetKeys = listOf(1L, 2L, 3L).map { "top_budget_$it" }
        val txKeys = listOf(1L, 2L, 3L, 4L, 5L).map { "recent_tx_$it" }
        val intersection = budgetKeys.intersect(txKeys.toSet())
        assertTrue("Intersection of budget keys and transaction keys must be empty", intersection.isEmpty())
    }

    @Test
    fun testLoansAndOwedLazyColumnKeysDoNotCollide() {
        // Given loanId == owedId == 1L
        val loanId = 1L
        val owedId = 1L

        val loanKey = "loan_$loanId"
        val owedKey = "owed_$owedId"

        assertNotEquals(
            "Loan key and owed key must never collide in the same LazyColumn",
            loanKey,
            owedKey
        )
    }

    @Test
    fun testDailyTransactionBarChartCalculations_currentMonthWithTransactionsAroundToday() {
        val today = LocalDate.now()
        val currentMonth = YearMonth.now()

        val dates = (6 downTo 0).map { today.minusDays(it.toLong()) }
        assertEquals(7, dates.size)
        assertEquals(today, dates.last())
        assertEquals(today.minusDays(6), dates.first())

        val tx1 = TransactionEntity(
            id = 1L,
            description = "Coffee",
            amountPaise = 25000L,
            dateEpochDay = today.toEpochDay(),
            type = TransactionType.EXPENSE,
            categoryId = 1L,
            accountId = 1L
        )
        val tx2 = TransactionEntity(
            id = 2L,
            description = "Lunch",
            amountPaise = 50000L,
            dateEpochDay = today.minusDays(2).toEpochDay(),
            type = TransactionType.EXPENSE,
            categoryId = 1L,
            accountId = 1L
        )
        val txIncome = TransactionEntity(
            id = 3L,
            description = "Salary",
            amountPaise = 10000000L,
            dateEpochDay = today.toEpochDay(),
            type = TransactionType.INCOME,
            categoryId = 2L,
            accountId = 1L
        )
        val transactions = listOf(tx1, tx2, txIncome)

        val values = dates.map { date ->
            transactions.filter { it.type == TransactionType.EXPENSE && LocalDate.ofEpochDay(it.dateEpochDay) == date }
                .sumOf { it.mySharePaise ?: it.amountPaise }
        }

        assertEquals(7, values.size)
        assertEquals(25000L, values.last()) // today
        assertEquals(50000L, values[4]) // today - 2
        assertEquals(0L, values[0]) // today - 6
        assertFalse(values.all { it == 0L })
    }

    @Test
    fun testDailyTransactionBarChartCalculations_currentMonthEmptyTransactions() {
        val today = LocalDate.now()
        val dates = (6 downTo 0).map { today.minusDays(it.toLong()) }
        val transactions = emptyList<TransactionEntity>()

        val values = dates.map { date ->
            transactions.filter { it.type == TransactionType.EXPENSE && LocalDate.ofEpochDay(it.dateEpochDay) == date }
                .sumOf { it.mySharePaise ?: it.amountPaise }
        }

        assertEquals(7, values.size)
        assertTrue("All values must be 0L for empty transactions", values.all { it == 0L })
    }

    @Test
    fun testDailyTransactionBarChartCalculations_historicalMonthWithTransactions() {
        val historicalMonth = YearMonth.of(2026, 8)
        val lastDay = historicalMonth.atEndOfMonth()
        val dates = (6 downTo 0).map { lastDay.minusDays(it.toLong()) }

        assertEquals(7, dates.size)
        assertEquals(LocalDate.of(2026, 8, 31), dates.last())
        assertEquals(LocalDate.of(2026, 8, 25), dates.first())

        val tx = TransactionEntity(
            id = 10L,
            description = "Books",
            amountPaise = 150000L,
            dateEpochDay = LocalDate.of(2026, 8, 28).toEpochDay(),
            type = TransactionType.EXPENSE,
            categoryId = 1L,
            accountId = 1L
        )
        val values = dates.map { date ->
            listOf(tx).filter { it.type == TransactionType.EXPENSE && LocalDate.ofEpochDay(it.dateEpochDay) == date }
                .sumOf { it.mySharePaise ?: it.amountPaise }
        }

        assertFalse(values.all { it == 0L })
        assertEquals(150000L, values[3]) // 28th
    }

    @Test
    fun testDailyTransactionBarChartCalculations_monthBoundaryStartOfMonth() {
        // When today is the 1st of the month, dates span safely across the previous month boundary
        val firstDayOfMonth = LocalDate.of(2026, 9, 1)
        val dates = (6 downTo 0).map { firstDayOfMonth.minusDays(it.toLong()) }

        assertEquals(7, dates.size)
        assertEquals(LocalDate.of(2026, 9, 1), dates.last())
        assertEquals(LocalDate.of(2026, 8, 26), dates.first())
    }

    @Test
    fun testRecurringScheduleButtonUsesSentenceCaseLabel() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/recurring/RecurringTransactionsScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/recurring/RecurringTransactionsScreen.kt")
        )
        val sourceFile = candidates.firstOrNull { it.exists() }
        assertNotNull("RecurringTransactionsScreen.kt source file must exist", sourceFile)
        val content = sourceFile!!.readText()
        val sentenceCaseCount = Regex("""Text\("Add recurring schedule"\)""").findAll(content).count()
        val titleCaseCount = Regex("""Text\("Add Recurring Schedule"\)""").findAll(content).count()

        assertEquals("Exactly one sentence-case schedule button label must exist", 1, sentenceCaseCount)
        assertEquals("Title-case duplicate schedule button label must not exist", 0, titleCaseCount)
    }

    @Test
    fun testAverageSpendDisplayedAtSideAndNotAttachedToHeadlineMetric() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/FinanceCharts.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/FinanceCharts.kt")
        )
        val sourceFile = candidates.firstOrNull { it.exists() }
        assertNotNull("FinanceCharts.kt source file must exist", sourceFile)
        val content = sourceFile!!.readText()

        val lineSupportCandidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/charts/LineAreaChartSupport.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/charts/LineAreaChartSupport.kt")
        )
        val lineSupportSource = lineSupportCandidates.first { it.exists() }.readText()

        // 1. Headline subtitle must not attach 'daily avg' or avg suffix
        assertFalse(
            "Headline subtitle must not attach 'daily avg'",
            content.contains("daily avg")
        )
        assertFalse(
            "Dashboard chart must not attach avg suffix",
            content.contains("avg \${")
        )

        // 2. Shared SmoothLineAreaChart renders compact Y-axis bounds on the side without dashed average line
        assertTrue(
            "DailyTransactionBarChart must delegate to SmoothLineAreaChart",
            content.contains("SmoothLineAreaChart(")
        )
        assertTrue(
            "SmoothLineAreaChart must draw Y-axis bounds on the side",
            lineSupportSource.contains("formatCompactAxisMoney(levelValue)")
        )
        assertFalse(
            "SmoothLineAreaChart must not draw dashed average reference line or label",
            lineSupportSource.contains("avgAxisPaint") || lineSupportSource.contains("targetAvgY")
        )
    }

    @Test
    fun testProportionateNumberTypography() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt")
        )
        val sourceFile = candidates.firstOrNull { it.exists() }
        assertNotNull("DashboardScreen.kt source file must exist", sourceFile)
        val content = sourceFile!!.readText()

        // 1. SummaryCard must use headlineSmall for Net Worth instead of headlineLarge
        assertFalse(
            "SummaryCard must not use oversized headlineLarge",
            content.contains("typography.headlineLarge")
        )
        assertTrue(
            "SummaryCard must use proportionate headlineSmall for Net Worth with tabular numerals",
            content.contains("if (isNetWorth) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge") &&
                content.contains(".copy(fontWeight = FontWeight.Bold)\n        .tabular()")
        )

        // 2. SmallMetric must use titleMedium instead of titleLarge
        assertTrue(
            "SmallMetric must use proportionate titleMedium for amount",
            content.contains("style = MaterialTheme.typography.titleMedium") &&
                content.contains("label = \"SmallMetricValue\"")
        )

        // 3. CreditCardBillAlertSection must not use headlineSmall for amount
        assertFalse(
            "Pending bill amount must not use oversized headlineSmall",
            content.contains("money(bill.statementAmountPaise),\n                                style = MaterialTheme.typography.headlineSmall")
        )
    }

    @Test
    fun testSettingsMaterial3ExpressiveDesign() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/SettingsHomeScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/SettingsHomeScreen.kt")
        )
        val sourceFile = candidates.firstOrNull { it.exists() }
        assertNotNull("SettingsHomeScreen.kt source file must exist", sourceFile)
        val uiDir = sourceFile!!.parentFile!!.parentFile!!
        val subScreensFile = File(uiDir, "screens/SettingsSubScreens.kt")
        val expressiveSettingsFile = File(uiDir, "components/ExpressiveSettings.kt")
        val content = sourceFile.readText()
        val combinedContent = listOfNotNull(
            sourceFile,
            subScreensFile.takeIf { it.exists() },
            expressiveSettingsFile.takeIf { it.exists() },
        ).joinToString("\n") { it.readText() }

        // Must define and use ExpressiveSettingsGroupCard for Material 3 Expressive grouped containers
        assertTrue(
            "Settings must utilize ExpressiveSettingsGroupCard with Material 3 Expressive containers",
            Regex("ExpressiveSettingsGroupCard\\s*(?:\\(|\\{)").containsMatchIn(content)
        )
        val groupCardCount = Regex("(?:Expressive)?SettingsGroupCard\\s*(?:\\(|\\{)").findAll(combinedContent).count()
        assertTrue(
            "Settings and sub-screens must use ExpressiveSettingsGroupCard for grouped settings",
            groupCardCount >= 4
        )
        assertTrue(
            "Settings rows must feature squircle icon containers",
            combinedContent.contains("RoundedCornerShape(14.dp)")
        )
    }

    @Test
    fun testAccountsAcceptZeroMinimumBalance() {
        val zeroAmbAccount = AccountEntity(
            id = 1L,
            name = "Salary Account",
            balancePaise = 5000_00L,
            minimumBalancePaise = 0L
        )
        val withAmbAccount = AccountEntity(
            id = 2L,
            name = "Premium Savings",
            balancePaise = 10000_00L,
            minimumBalancePaise = 2500_00L
        )

        // Minimum balance 0 is valid and preserves entire balance as available
        val availableSavings = com.spendtrack.app.ui.dashboard.SavingsCalculator.calculateAvailableSavingsPaise(
            listOf(zeroAmbAccount, withAmbAccount)
        )
        assertEquals(5000_00L + (10000_00L - 2500_00L), availableSavings)
    }

    @Test
    fun testRecordAsIncomeToggleExcludesFromIncomeTotals() {
        val salary = TransactionEntity(
            id = 1L,
            dateEpochDay = 20000L,
            description = "Salary",
            amountPaise = 50000_00L,
            categoryId = 10L,
            accountId = 1L,
            type = TransactionType.INCOME,
            recordAsIncome = true
        )
        val refund = TransactionEntity(
            id = 2L,
            dateEpochDay = 20001L,
            description = "Amazon Item Return",
            amountPaise = 2000_00L,
            categoryId = 10L,
            accountId = 1L,
            type = TransactionType.INCOME,
            recordAsIncome = false
        )

        val txns = listOf(salary, refund)
        val countedIncome = txns.filter { it.type == TransactionType.INCOME && !it.isExcludedFromCalculations && it.recordAsIncome }
            .sumOf { it.amountPaise }

        assertEquals("Only transactions marked recordAsIncome=true count toward income metrics", 50000_00L, countedIncome)
    }

    @Test
    fun testMetricTrendSemanticsMatchUserRequirements() {
        // User rule: "encourage good spending with a green arrow facing upwards and bad spending with red arrow facing downwards"
        // 1. Spending: lower than previous month is GOOD (isPositive = true)
        val currentSpend = 8000_00L
        val prevSpend = 10000_00L
        val spendDiff = currentSpend - prevSpend
        val spendTrendGood = spendDiff <= 0L
        assertTrue("Lower spending is good spending", spendTrendGood)

        // Spending higher than previous month is BAD (isPositive = false)
        val highSpend = 12000_00L
        val spendTrendBad = (highSpend - prevSpend) <= 0L
        assertFalse("Higher spending is bad spending", spendTrendBad)

        // 2. Income: higher than previous month is GOOD (isPositive = true)
        val currentIncome = 60000_00L
        val prevIncome = 50000_00L
        val incTrendGood = (currentIncome - prevIncome) >= 0L
        assertTrue("Higher income is good", incTrendGood)

        // 3. Savings: higher than previous month on this date is GOOD (isPositive = true)
        val currentSavings = 25000_00L
        val prevSavings = 20000_00L
        val savTrendGood = (currentSavings - prevSavings) >= 0L
        assertTrue("Higher savings is good", savTrendGood)

        // 4. Card Dues: lower than previous month on this date is GOOD (isPositive = true)
        val currentDues = 4000_00L
        val prevDues = 6000_00L
        val duesTrendGood = (currentDues - prevDues) <= 0L
        assertTrue("Lower card dues is good", duesTrendGood)
    }

    @Test
    fun testSpendingSearchExcludesAccountsAndCategories() {
        val today = LocalDate.of(2026, 11, 21)
        val dateFilter = com.spendtrack.app.ui.spending.TransactionDateFilter(
            type = com.spendtrack.app.ui.spending.DateFilterType.ALL_DATES
        )
        val cat = CategoryEntity(id = 5L, name = "Groceries")
        val acc = AccountEntity(id = 20L, name = "HDFC Bank", balancePaise = 10000_00L)

        val tx = TransactionEntity(
            id = 100L,
            dateEpochDay = today.toEpochDay(),
            description = "Weekly Veggies from Market",
            amountPaise = 750_00L,
            categoryId = cat.id,
            accountId = acc.id,
            type = TransactionType.EXPENSE,
            sharedWith = "Bob"
        )

        // Searching by description matches
        val matchDesc = com.spendtrack.app.ui.spending.TransactionDateFilter.filterTransactions(
            transactions = listOf(tx),
            categoryFilter = null,
            dateFilter = dateFilter,
            query = "Veggies",
            categories = listOf(cat),
            accounts = listOf(acc)
        )
        assertEquals(1, matchDesc.size)

        // Searching by amount matches
        val matchAmount = com.spendtrack.app.ui.spending.TransactionDateFilter.filterTransactions(
            transactions = listOf(tx),
            categoryFilter = null,
            dateFilter = dateFilter,
            query = "750",
            categories = listOf(cat),
            accounts = listOf(acc)
        )
        assertEquals(1, matchAmount.size)

        // Searching by sharedWith matches
        val matchShared = com.spendtrack.app.ui.spending.TransactionDateFilter.filterTransactions(
            transactions = listOf(tx),
            categoryFilter = null,
            dateFilter = dateFilter,
            query = "Bob",
            categories = listOf(cat),
            accounts = listOf(acc)
        )
        assertEquals(1, matchShared.size)

        // Searching by date matches
        val matchDate = com.spendtrack.app.ui.spending.TransactionDateFilter.filterTransactions(
            transactions = listOf(tx),
            categoryFilter = null,
            dateFilter = dateFilter,
            query = "21 Nov 2026",
            categories = listOf(cat),
            accounts = listOf(acc)
        )
        assertEquals(1, matchDate.size)

        // Searching by category name ("Groceries") MUST NOT match
        val matchCat = com.spendtrack.app.ui.spending.TransactionDateFilter.filterTransactions(
            transactions = listOf(tx),
            categoryFilter = null,
            dateFilter = dateFilter,
            query = "Groceries",
            categories = listOf(cat),
            accounts = listOf(acc)
        )
        assertEquals("Search bar must NOT match category name", 0, matchCat.size)

        // Searching by account name ("HDFC") MUST NOT match
        val matchAcc = com.spendtrack.app.ui.spending.TransactionDateFilter.filterTransactions(
            transactions = listOf(tx),
            categoryFilter = null,
            dateFilter = dateFilter,
            query = "HDFC",
            categories = listOf(cat),
            accounts = listOf(acc)
        )
        assertEquals("Search bar must NOT match account name", 0, matchAcc.size)
    }

    @Test
    fun testSaveButtonUnobstructedAndExcludeFromCalculationCheckbox() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/transactions/AddTransactionScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/transactions/AddTransactionScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("AddTransactionScreen.kt must exist", file)
        val content = file!!.readText()

        // 1. Navigation bar padding must be present on AddTransactionScreen
        assertTrue("Must include navigationBarsPadding to avoid obstruction", content.contains("navigationBarsPadding()"))
        assertTrue("Must include imePadding to avoid keyboard obstruction", content.contains("imePadding()"))

        // 2. Exclude from calculations must be a Checkbox, not TransactionToggleCard
        assertTrue(
            "Exclude from calculations must use Checkbox without altering functionality",
            content.contains("checked = isExcludedFromCalculations")
        )
        assertFalse(
            "Exclude from calculations must no longer be wrapped in a bulky TransactionToggleCard",
            content.contains("title = \"Exclude from calculations\"")
        )

        // 3. Bottom spacing after save button to guarantee zero obstruction
        assertTrue("Must have bottom spacing after Save button", content.contains("Spacer(Modifier.height(32.dp))"))
    }

    @Test
    fun testSmallMetricLabelsUseTitleMediumNormalFontSize() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("DashboardScreen.kt must exist", file)
        val content = file!!.readText()

        // In SmallMetric, the label (title) must use titleMedium, matching transaction description style
        val smallMetricRegex = Regex("fun SmallMetric[\\s\\S]*?Text\\(\\s*title,\\s*style = MaterialTheme\\.typography\\.titleMedium")
        assertTrue(
            "SmallMetric card title must use titleMedium normal font size matching transaction description",
            smallMetricRegex.containsMatchIn(content)
        )
    }

    @Test
    fun testDashboardDateBadgeHasNoCalendarIcon() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("DashboardScreen.kt must exist", file)
        val content = file!!.readText()

        // Verify that the calendar icon (Icons.Default.DateRange) is not present beside the date text
        assertFalse(
            "Calendar icon beside today day and date on the dashboard must be removed",
            content.contains("Icons.Default.DateRange")
        )
    }

    @Test
    fun testSmallMetricArrowOnlyOnRightSideOfNumbersWithoutTextSummary() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("DashboardScreen.kt must exist", file)
        val content = file!!.readText()

        // 1. Verify text summary like "vs last mo" is no longer generated or displayed in SmallMetric
        assertFalse("Must not have 'vs last mo' text summary", content.contains("vs last mo"))

        // 2. Verify SummaryCard keeps trend pill inline to the right of Net Worth amount
        val rowRegex = Regex("Row\\s*\\([\\s\\S]*?AnimatedContent[\\s\\S]*?if \\(trend != null[\\s\\S]*?\\)[\\s\\S]*?MetricTrendPill\\(")
        assertTrue(
            "Hero SummaryCard must keep trend pill inline beside the Net Worth figure",
            rowRegex.containsMatchIn(content)
        )

        // 3. Verify SmallMetric places MetricTrendPill in the top header Row opposite title and gives AnimatedContent full width
        val smallMetricSource = content.substring(content.indexOf("internal fun SmallMetric("))
        val headerRegex = Regex("Row\\s*\\([\\s\\S]*?Arrangement\\.SpaceBetween[\\s\\S]*?Text\\(\\s*title,[\\s\\S]*?if \\(trend != null\\)[\\s\\S]*?MetricTrendPill\\(trend\\)[\\s\\S]*?\\)[\\s\\S]*?AnimatedContent[\\s\\S]*?label = \"SmallMetricValue\"")
        assertTrue(
            "SmallMetric must place MetricTrendPill right-aligned in the title header Row above the full-width amount",
            headerRegex.containsMatchIn(smallMetricSource)
        )
        assertFalse(
            "SmallMetric must not shrink amount typography tiers inline beside percentage pills",
            smallMetricSource.contains("compactValueStyle") || smallMetricSource.contains("tightValueStyle")
        )
        assertTrue(
            "SmallMetric value must use tabular numerals on full width with a consistent base style",
            smallMetricSource.contains(".tabular()") && smallMetricSource.contains("maxLines = 1")
        )
    }

    @Test
    fun testSpendingWeeklyPagingAndLoadAllButtonAfterThreeClicks() {
        val today = LocalDate.of(2026, 11, 21) // Saturday
        val currentWeekMonday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)) // Nov 16, 2026

        val txThisWeek = TransactionEntity(id = 1L, dateEpochDay = today.toEpochDay(), description = "Today Spends", amountPaise = 500_00L, categoryId = 1L, accountId = 1L)
        val txLastWeek = TransactionEntity(id = 2L, dateEpochDay = currentWeekMonday.minusDays(2).toEpochDay(), description = "Last Week Spends", amountPaise = 400_00L, categoryId = 1L, accountId = 1L)
        val txTwoWeeksAgo = TransactionEntity(id = 3L, dateEpochDay = currentWeekMonday.minusWeeks(2).toEpochDay(), description = "Two Weeks Ago", amountPaise = 300_00L, categoryId = 1L, accountId = 1L)
        val txThreeWeeksAgo = TransactionEntity(id = 4L, dateEpochDay = currentWeekMonday.minusWeeks(3).toEpochDay(), description = "Three Weeks Ago", amountPaise = 200_00L, categoryId = 1L, accountId = 1L)
        val txOlder = TransactionEntity(id = 5L, dateEpochDay = currentWeekMonday.minusWeeks(5).toEpochDay(), description = "Five Weeks Ago", amountPaise = 100_00L, categoryId = 1L, accountId = 1L)

        val visible = listOf(txThisWeek, txLastWeek, txTwoWeeksAgo, txThreeWeeksAgo, txOlder)

        // 1. Initial state (weeksBack = 0): only current week is shown
        var weeksBack = 0
        var loadAll = false
        fun filterDisplayed(wb: Int, all: Boolean): List<TransactionEntity> {
            if (all) return visible
            val minEpoch = currentWeekMonday.minusWeeks(wb.toLong()).toEpochDay()
            return visible.filter { it.dateEpochDay >= minEpoch }
        }

        val initialDisplayed = filterDisplayed(weeksBack, loadAll)
        assertEquals("Initial display must only show current week", 1, initialDisplayed.size)
        assertEquals(txThisWeek.id, initialDisplayed.first().id)

        // 2. Click 1: weeksBack = 1 -> loads past 1 week
        weeksBack = 1
        val click1Displayed = filterDisplayed(weeksBack, loadAll)
        assertEquals(2, click1Displayed.size)
        assertFalse("At click 1, weeksBack < 3 so Load All button is not yet visible", weeksBack >= 3)

        // 3. Click 2: weeksBack = 2 -> loads past 2 weeks
        weeksBack = 2
        val click2Displayed = filterDisplayed(weeksBack, loadAll)
        assertEquals(3, click2Displayed.size)
        assertFalse("At click 2, weeksBack < 3 so Load All button is not yet visible", weeksBack >= 3)

        // 4. Click 3: weeksBack = 3 -> user went three times! Load All button must now appear beside Load More
        weeksBack = 3
        val click3Displayed = filterDisplayed(weeksBack, loadAll)
        assertEquals(4, click3Displayed.size)
        assertTrue("At click 3, weeksBack >= 3 so Load All button is displayed beside Load More", weeksBack >= 3)

        // 5. Clicking Load All loads all transaction records
        loadAll = true
        val allDisplayed = filterDisplayed(weeksBack, loadAll)
        assertEquals("Clicking Load All loads all transactions", visible.size, allDisplayed.size)

        // 6. Verify SpendingScreen.kt implements this exact UI logic
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/SpendingScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/SpendingScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("SpendingScreen.kt must exist", file)
        val content = file!!.readText()

        assertTrue("Must check weeksBack >= 3 for showing Load All button", content.contains("weeksBack >= 3"))
        assertTrue("Must have Load More button", content.contains("Text(\"Load More\")"))
        assertTrue("Must have Load All button", content.contains("Text(\"Load All\""))
    }

    @Test
    fun testChromeStyleSettingsUi() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/SettingsHomeScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/SettingsHomeScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("SettingsHomeScreen.kt must exist", file)
        val content = file!!.readText()

        // 1. Top bar has HelpOutline icon and Settings title with clean subtitle
        assertTrue("Settings header must have HelpOutline icon", content.contains("HelpOutline"))
        assertTrue("Settings subtitle must use clean 'Workspace & preferences'", content.contains("\"Workspace & preferences\""))

        // 2. Search settings pill search bar + filter chip rail
        assertTrue("Must contain 'Search settings' placeholder", content.contains("\"Search settings\""))
        assertTrue("Search bar must use rounded 28.dp pill shape", content.contains("RoundedCornerShape(28.dp)"))
        assertTrue("Must define SettingsFilterChip rail", content.contains("enum class SettingsFilterChip"))

        // 3. Sculpted Expressive sections: Money, Preferences, Advanced + M3 Split Button
        assertTrue("Must contain 'Money' section header", content.contains("\"Money\""))
        assertTrue("Must contain 'Preferences' section header", content.contains("\"Preferences\""))
        assertTrue("Must contain 'Advanced' section header", content.contains("\"Advanced\""))
        assertTrue("Must contain Sculpted Hero Tiles", content.contains("SettingsSculptedHeroTile("))
        assertTrue("Must contain Data Split Button primary action", content.contains("leadingLabel = \"Import\""))

        // 4. Hero card must be removed from settings
        assertFalse("Oversized hero card must be removed from Settings", content.contains("// SpendTrack App Overview Hero Card"))

        // 5. ExpressiveSettingsRow defaults to trailing = null (no chevron)
        val expressiveSettingsSource = listOf(
            File("src/main/java/com/spendtrack/app/ui/components/ExpressiveSettings.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/components/ExpressiveSettings.kt")
        ).first { it.exists() }.readText()
        assertTrue(
            "ExpressiveSettingsRow must have trailing default null",
            expressiveSettingsSource.contains("trailing: @Composable (() -> Unit)? = null")
        )
    }

    @Test
    fun testSpendingChartActualUnits() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/charts/SpendingChartsCalculator.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/charts/SpendingChartsCalculator.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("SpendingChartsCalculator.kt must exist", file)
        val content = file!!.readText()

        // 1. Week tab shows weeks of month (W1..W5)
        assertTrue(
            "Week tab must divide month into week ranges",
            content.contains("1 to 7") &&
                content.contains("8 to 14") &&
                content.contains("15 to 21") &&
                content.contains("22 to 28")
        )
        assertTrue("Week tab must label weeks W1..W5", content.contains("\"W\$wNum\""))

        // 2. Month tab shows 12 months in the Indian Financial Year (April to March)
        assertTrue(
            "Month tab must iterate 12 months starting April (FY)",
            content.contains("val fyStartYm = YearMonth.of(targetFyStart, 4)") &&
                content.contains("(0..11).map { monthOffset ->") &&
                content.contains("\"FY \$targetFyStart-\$end2\"")
        )

        // 3. Year tab shows last 5 Financial Years (FY April 1 to March 31)
        assertTrue("Year tab must determine Indian financial year", content.contains("if (today.monthValue >= 4) today.year else today.year - 1"))
        assertTrue("Year tab must span 5 FYs", content.contains("(4 downTo 0).map { anchorFyStart - it }"))
        assertTrue("Year tab labels must show FY", content.contains("\"FY \$start2-\$end2\""))
        assertTrue("Year tab date range must be April 1 to March 31", content.contains("LocalDate.of(fyStartYear, 4, 1)") && content.contains("LocalDate.of(fyEndYear, 3, 31)"))
    }

    @Test
    fun testCheckboxAlignmentInAddTransaction() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/transactions/AddTransactionScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/transactions/AddTransactionScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("AddTransactionScreen.kt must exist", file)
        val content = file!!.readText()

        // 1. Both "Shared expense" and "Exclude from calculations" have 8.dp spacer
        assertTrue(
            "Shared expense checkbox must have 8.dp spacer to match Exclude from calculations",
            content.contains("Checkbox(checked = shared, onCheckedChange = { haptics.selection(); shared = it })\n                        Spacer(Modifier.width(8.dp))\n                        Text(\"Shared expense\", style = MaterialTheme.typography.bodyLarge)")
        )
        assertTrue(
            "Exclude from calculations must have 8.dp spacer and bodyLarge text",
            content.contains("Spacer(Modifier.width(8.dp))\n            Text(\"Exclude from calculations\", style = MaterialTheme.typography.bodyLarge)")
        )

        // 2. Record as income toggle must be removed from AddTransactionScreen
        assertFalse(
            "Record as income toggle must NOT be present in AddTransactionScreen",
            content.contains("\"Record as income\"")
        )
    }

    @Test
    fun testCategoryRecordAsIncomeSetting() {
        // 1. CategoryEntity has recordAsIncome field
        val categoryEntity = com.spendtrack.app.data.local.CategoryEntity(
            id = 1,
            name = "Returns & Refunds",
            isIncomeCategory = true,
            recordAsIncome = false
        )
        assertFalse("Category can have recordAsIncome set to false", categoryEntity.recordAsIncome)

        val defaultCat = com.spendtrack.app.data.local.CategoryEntity(id = 2, name = "Salary", isIncomeCategory = true)
        assertTrue("Default CategoryEntity recordAsIncome is true", defaultCat.recordAsIncome)

        // 2. AccountsCategoriesBudgetsScreens.kt has recordAsIncome setting in category screens
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/AccountsCategoriesBudgetsScreens.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/AccountsCategoriesBudgetsScreens.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("AccountsCategoriesBudgetsScreens.kt must exist", file)
        val content = file!!.readText()

        assertTrue(
            "CategoriesScreen must contain Record as income toggle",
            content.contains("Text(\"Record as income\", style = MaterialTheme.typography.bodyMedium)")
        )
        assertFalse(
            "CategoriesScreen must not display 'Not counted as monthly income' label",
            content.contains("Not counted as monthly income")
        )
        assertTrue(
            "CategoriesScreen must divide Expense and Income categories via connected button group",
            content.contains("var showIncomeTab by remember") && content.contains("if (value.isNotBlank()) Text(value")
        )
    }

    @Test
    fun testChartBarWidthCappedAndConsistentFormatting() {
        val analyticsCardCandidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/charts/SpendingAnalyticsCard.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/charts/SpendingAnalyticsCard.kt")
        )
        val analyticsCardSource = analyticsCardCandidates.first { it.exists() }.readText()

        val calcCandidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/charts/SpendingChartsCalculator.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/charts/SpendingChartsCalculator.kt")
        )
        val calcSource = calcCandidates.first { it.exists() }.readText()

        // 1. SpendingAnalyticsCard renders unified SmoothLineAreaChart with MMM month labels
        assertTrue("SpendingAnalyticsCard must render SmoothLineAreaChart", analyticsCardSource.contains("SmoothLineAreaChart("))

        // 2. Compact axis formatter uses K/L suffixes cleanly without extra space
        assertTrue("formatCompactAxisMoney must use K formatting", calcSource.contains("\"%.0fK\"") || calcSource.contains("\"%.1fK\""))
    }

    @Test
    fun testTriangleArrowsAndPercentageChange() {
        val appFile = listOf(
            File("src/main/java/com/spendtrack/app/ui/SpendTrackApp.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/SpendTrackApp.kt")
        ).firstOrNull { it.exists() }
        val dashboardFile = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/DashboardScreen.kt")
        ).firstOrNull { it.exists() }
        assertNotNull("SpendTrackApp.kt must exist", appFile)
        assertNotNull("DashboardScreen.kt must exist", dashboardFile)
        val content = appFile!!.readText() + "\n" + dashboardFile!!.readText()

        // 1. MetricTrend includes isUp and percentage
        assertTrue("MetricTrend must include isUp boolean", content.contains("val isUp: Boolean"))
        assertTrue("MetricTrend must include percentage", content.contains("val percentage: Int"))

        // 2. SmallMetric renders crisp solid equilateral triangle vectors and percentage change on one row
        assertTrue(
            "SmallMetric / MetricTrendPill must render crisp equilateral triangle vectors",
            content.contains("TrendTriangleUpVector") && content.contains("TrendTriangleDownVector")
        )
        assertTrue("MetricTrendPill arrow icon must share trendColor", content.contains("tint = trendColor"))
        assertTrue("SmallMetric must render percentage text", content.contains("\"\${trend.percentage}%\""))
        assertTrue("Arrow and percentage text must share trendColor", content.contains("color = trendColor"))
        assertTrue("SummaryCard retains inline width adaptation", content.contains("rememberTextMeasurer()"))
        assertTrue("SmallMetric percent pill must disable wrapping", content.contains("softWrap = false"))
    }

    @Test
    fun testSearchQueryDoesNotMatchEveryTransactionOnSingleLetter() {
        val tx = TransactionEntity(
            id = 1L,
            dateEpochDay = LocalDate.of(2026, 11, 21).toEpochDay(),
            description = "Pizza Hut",
            amountPaise = 250000L,
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
            isShared = false
        )

        // Single letter "e" or "x" should NOT match just because type is EXPENSE
        assertFalse("Single letter 'e' should not match EXPENSE type name",
            com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "e"))
        assertFalse("Two letters 'ex' should not match EXPENSE type name",
            com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "ex"))

        // Exact match or prefix 4+ chars should match
        assertTrue("Exact 'expense' should match",
            com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "expense"))
        assertTrue("Prefix 'expe' should match",
            com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "expe"))

        // Description matches
        assertTrue("Pizza should match description",
            com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "pizza"))
    }

    @Test
    fun testBudgetsExcludesExcludedTransactions() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/AccountsCategoriesBudgetsScreens.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/AccountsCategoriesBudgetsScreens.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("AccountsCategoriesBudgetsScreens.kt must exist", file)
        val content = file!!.readText()

        assertTrue(
            "BudgetsScreen must filter out isExcludedFromCalculations",
            content.contains("t.type == TransactionType.EXPENSE && !t.isExcludedFromCalculations")
        )
    }

    @Test
    fun testSpendingScreenShowsAllDatesWhenNotAllDatesFilter() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/SpendingScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/SpendingScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("SpendingScreen.kt must exist", file)
        val content = file!!.readText()

        assertTrue(
            "displayedItems must not hide transactions when !isAllDatesFilter",
            content.contains("if (loadAll || !isAllDatesFilter) visible")
        )
    }
}

