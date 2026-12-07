package com.spendtrack.app

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import com.spendtrack.app.ui.spending.DateFilterType
import com.spendtrack.app.ui.spending.TransactionDateFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class ComprehensiveFeatureHardeningTest {

    @Test
    fun testSharedExpensePeopleAreUniqueRenamePreservesHistoryAndDeactivateBlocksSelection() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val personId = repo.createPerson("Shubhankar")
        assertEquals(personId, repo.createPerson(" shubhankar "))
        assertEquals(1, env.database.people().observeAll().first().size)
        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Cash", balancePaise = 10_000L))
        val categoryId = env.categoriesDao.insert(CategoryEntity(id = 1L, name = "Food"))
        val split = SharedExpenseHelper.serialize(
            SplitDetails(
                participants = listOf("You", "Shubhankar"),
                shares = mapOf("You" to 500L, "Shubhankar" to 500L)
            )
        )
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = LocalDate.of(2026, 10, 31).toEpochDay(), description = "Dinner", amountPaise = 1_000L,
                categoryId = categoryId, accountId = accountId, isShared = true, splitDetails = split
            )
        )
        val balanceBeforeRename = env.accountsDao.getById(accountId)!!.balancePaise

        repo.renamePerson(personId, "Shubh")

        val updatedTransaction = env.transactionsDao.getById(txId)!!
        assertEquals(listOf("You", "Shubh"), SharedExpenseHelper.deserialize(updatedTransaction.splitDetails)!!.participants)
        assertEquals("Shubh", env.owedDao.observeAll().first().single().personName)
        assertEquals(1_000L, updatedTransaction.amountPaise)
        assertEquals(balanceBeforeRename, env.accountsDao.getById(accountId)!!.balancePaise)
        assertTrue(runCatching { repo.deletePerson(personId) }.isFailure)

        repo.setPersonActive(personId, false)
        repo.syncPeopleFromHistory()
        assertTrue(env.database.people().observeActive().first().isEmpty())
        assertEquals("Shubh", env.owedDao.observeAll().first().single().personName)
        assertTrue(runCatching {
            repo.addOwed(OwedEntity(personName = "Unknown", amountPaise = 100L, direction = OwedDirection.OWED_TO_ME))
        }.isFailure)
    }

    @Test
    fun testSavingsInterestPeriodFormattingAcrossMonthAndLeapYearBoundaries() {
        assertEquals(
            "Interest for 31-Oct-2026",
            SavingsInterestPeriods.description(
                InterestCreditFrequency.DAILY,
                SavingsInterestPeriods.containing(LocalDate.of(2026, 10, 31), InterestCreditFrequency.DAILY)
            )
        )
        assertEquals(
            "Interest for 01-Feb-2024 - 29-Feb-2024",
            SavingsInterestPeriods.description(
                InterestCreditFrequency.MONTHLY,
                SavingsInterestPeriods.containing(LocalDate.of(2024, 2, 12), InterestCreditFrequency.MONTHLY)
            )
        )
        assertEquals(
            SavingsInterestPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31)),
            SavingsInterestPeriods.containing(LocalDate.of(2026, 12, 31), InterestCreditFrequency.QUARTERLY)
        )
        assertEquals(
            LocalDate.of(2026, 9, 30),
            SavingsInterestPeriods.lastCompletedThrough(LocalDate.of(2026, 10, 1), InterestCreditFrequency.QUARTERLY)
        )
    }

    // =========================================================================
    // 1. SHARED EXPENSE HELPER TESTS
    // =========================================================================

    @Test
    fun testSharedExpenseParticipantsAreNotHardcoded() {
        val members = SharedExpenseHelper.DEFAULT_PARTICIPANTS
        assertTrue("Default participants must be empty (not hardcoded)", members.isEmpty())
    }

    @Test
    fun testSharedExpenseWithDynamicOwedParticipants() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val bankId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Bank", balancePaise = 50000L))
        val catId = env.categoriesDao.insert(CategoryEntity(id = 1L, name = "Dining", isIncomeCategory = false))

        // Create a shared expense with participants "You" and "Dev" (added dynamically)
        val splitDetails = SharedExpenseHelper.serialize(
            SplitDetails(
                payer = "You",
                splitMethod = SplitMethod.EQUAL,
                participants = listOf("You", "Dev"),
                shares = mapOf("You" to 2500L, "Dev" to 2500L)
            )
        )
        val tx = TransactionEntity(
            dateEpochDay = LocalDate.now().toEpochDay(),
            description = "Dinner with Dev",
            amountPaise = 5000L,
            categoryId = catId,
            accountId = bankId,
            type = TransactionType.EXPENSE,
            isShared = true,
            mySharePaise = 2500L,
            sharedWith = "Dev",
            splitDetails = splitDetails
        )
        val txId = repo.addTransaction(tx)
        assertTrue(txId > 0)

        // Verify Dev was inserted into Owed with OWED_TO_ME
        val owedEntries = env.owedDao.getByPerson("Dev")
        assertEquals(1, owedEntries.size)
        assertEquals(2500L, owedEntries[0].amountPaise)
        assertEquals(OwedDirection.OWED_TO_ME, owedEntries[0].direction)
        assertEquals("Dinner with Dev", owedEntries[0].note)

        // Verify "You" was not added as an owed entry
        val youEntries = env.owedDao.getByPerson("You")
        assertTrue(youEntries.isEmpty())
    }

    @Test
    fun testPayCardFromAccountsSectionCreatesTransactionEntry() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val bankId = env.accountsDao.insert(AccountEntity(id = 1L, name = "HDFC Bank", balancePaise = 25000L, isCreditCard = false))
        val cardId = env.accountsDao.insert(AccountEntity(id = 2L, name = "ICICI Credit Card", balancePaise = 8000L, isCreditCard = true))

        repo.payCard(cardId, bankId, 8000L, LocalDate.of(2026, 10, 25).toEpochDay())

        // 1. Account balances updated
        val updatedBank = env.accountsDao.getById(bankId)!!
        val updatedCard = env.accountsDao.getById(cardId)!!
        assertEquals(17000L, updatedBank.balancePaise)
        assertEquals(0L, updatedCard.balancePaise)

        // 2. Transaction entry must be created
        val allTx = env.transactionsDao.observeAll().first()
        val payTx = allTx.firstOrNull { it.accountId == bankId && it.destinationAccountId == cardId }
        assertNotNull(payTx)
        assertEquals(8000L, payTx!!.amountPaise)
        assertEquals(TransactionType.TRANSFER, payTx.type)
        assertEquals("Bill Payment: ICICI Credit Card", payTx.description)
        assertFalse(payTx.isExcludedFromCalculations)
    }

    @Test
    fun testEqualSplit_exactDivisibility() {
        val shares = SharedExpenseHelper.calculateEqualSplit(6000L, listOf("Yash", "Kartik", "Aryan"))
        assertEquals(3, shares.size)
        assertEquals(2000L, shares["Yash"])
        assertEquals(2000L, shares["Kartik"])
        assertEquals(2000L, shares["Aryan"])
        assertEquals(6000L, shares.values.sum())
    }

    @Test
    fun testEqualSplit_remainderPaiseDistribution() {
        // 1000 paise divided among 3 people: 1000 / 3 = 333 rem 1 -> First person gets 334
        val shares = SharedExpenseHelper.calculateEqualSplit(1000L, listOf("Kartik", "Yash", "Sanket"))
        assertEquals(334L, shares["Kartik"])
        assertEquals(333L, shares["Yash"])
        assertEquals(333L, shares["Sanket"])
        assertEquals(1000L, shares.values.sum())
    }

    @Test
    fun testCustomSplitValidation() {
        val customValid = mapOf("Kartik" to 500L, "Yash" to 300L, "Nilesh" to 200L)
        assertTrue(SharedExpenseHelper.validateCustomSplit(1000L, customValid))

        val customMismatched = mapOf("Kartik" to 500L, "Yash" to 300L, "Nilesh" to 100L)
        assertFalse(SharedExpenseHelper.validateCustomSplit(1000L, customMismatched))

        val customNegative = mapOf("Kartik" to 1200L, "Yash" to -200L)
        assertFalse(SharedExpenseHelper.validateCustomSplit(1000L, customNegative))
    }

    @Test
    fun testSplitDetailsJsonRoundTrip() {
        val details = SplitDetails(
            payer = "Kartik",
            splitMethod = SplitMethod.CUSTOM,
            participants = listOf("Kartik", "Aryan"),
            shares = mapOf("Kartik" to 400L, "Aryan" to 600L)
        )
        val json = SharedExpenseHelper.serialize(details)
        val parsed = SharedExpenseHelper.deserialize(json)
        assertNotNull(parsed)
        assertEquals(details.payer, parsed?.payer)
        assertEquals(details.splitMethod, parsed?.splitMethod)
        assertEquals(details.participants, parsed?.participants)
        assertEquals(details.shares, parsed?.shares)
    }

    // =========================================================================
    // 2. SAVINGS INTEREST CALCULATOR TESTS
    // =========================================================================

    @Test
    fun testDailyBalanceInterestCalculation() {
        // Daily balance 1,000,000 paise (Rs 10,000) at 365 bps (3.65% p.a.) for 10 days
        // Formula: balance * (rateBps / 10000) * (days / 365) = 1,000,000 * 0.0365 * (10 / 365) = 1000 paise (Rs 10)
        val dailyBalances = (1L..10L).associateWith { 1_000_000L }
        val interest = SavingsInterestCalculator.calculateInterestPaise(
            dailyBalances = dailyBalances,
            fallbackBalancePaise = 1_000_000L,
            interestRateBps = 365,
            method = InterestCalculationMethod.DAILY,
            startEpochDay = 1L,
            endEpochDay = 10L
        )
        assertEquals(1000L, interest)
    }

    @Test
    fun testMonthlyAverageInterestCalculation() {
        val daily = mutableMapOf<Long, Long>()
        for (day in 1L..20L) daily[day] = 10000L
        for (day in 21L..30L) daily[day] = 20000L

        val interest = SavingsInterestCalculator.calculateInterestPaise(
            dailyBalances = daily,
            fallbackBalancePaise = 10000L,
            interestRateBps = 1200,
            method = InterestCalculationMethod.MONTHLY_AVERAGE,
            startEpochDay = 1L,
            endEpochDay = 30L
        )
        assertTrue(interest > 0)
    }

    @Test
    fun testDailyBalanceReconstruction() {
        // Start with opening balance of 1000 paise on day 10
        // Day 12: credit 500 paise
        // Day 14: debit 300 paise
        val txs = listOf(
            TransactionEntity(id = 1L, dateEpochDay = 12L, description = "Deposit", amountPaise = 500L, categoryId = 0L, accountId = 1L, type = TransactionType.INCOME),
            TransactionEntity(id = 2L, dateEpochDay = 14L, description = "Expense", amountPaise = 300L, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE)
        )
        val balances = SavingsInterestCalculator.reconstructDailyBalances(
            currentBalancePaise = 1200L, // 1000 + 500 - 300 = 1200 on day 15
            todayEpochDay = 15L,
            accountTransactions = txs,
            startEpochDay = 10L,
            endEpochDay = 15L
        )

        assertEquals(6, balances.size) // days 10, 11, 12, 13, 14, 15
        assertEquals(1000L, balances[10L])
        assertEquals(1000L, balances[11L])
        assertEquals(1500L, balances[12L])
        assertEquals(1500L, balances[13L])
        assertEquals(1200L, balances[14L])
        assertEquals(1200L, balances[15L])
    }

    @Test
    fun testSliceCumulativeDailyInterestCalculationOnAtom() {
        // ₹4,002.14 at 550 bps (5.50% p.a.) in 2026 (non-leap year, 365 days)
        // Daily accrual = 400214 * 0.055 / 365 = 60.3062 paise
        // Without cumulative carryover: 60p every single day (drops 0.3062p forever)
        // With month-to-date cumulative carryover:
        // Day 1: round(60.3062) - 0 = 60p
        // Day 2: round(120.6124) - 60 = 61p
        // Day 3: round(180.9186) - 121 = 60p
        // Day 4: round(241.2248) - 181 = 60p
        // Day 5: round(301.5310) - 241 = 61p
        val startEpochDay = LocalDate.of(2026, 11, 1).toEpochDay()
        val dailyBalances = (0L..9L).associate { offset ->
            (startEpochDay + offset) to 400_214L
        }

        var cumulativePaid = 0L
        val expectedPayouts = listOf(60L, 61L, 60L, 60L, 61L, 60L, 60L, 60L, 61L, 60L)

        for (offset in 0L..9L) {
            val targetDay = startEpochDay + offset
            val payout = SavingsInterestCalculator.calculateCumulativeDailyInterestPaise(
                dailyBalances = dailyBalances,
                fallbackBalancePaise = 400_214L,
                interestRateBps = 550,
                targetEpochDay = targetDay,
                alreadyPaidInMonthPaise = cumulativePaid
            )
            assertEquals("Day ${offset + 1} payout mismatch", expectedPayouts[offset.toInt()], payout)
            cumulativePaid += payout
        }
        assertEquals(603L, cumulativePaid) // Exactly 603 paise across 10 days
    }

    @Test
    fun testSliceSfbSubPaisaCarryoverBumpsTo148Paise() {
        // Steady ₹9,782.54 at 550 bps (5.50% p.a.)
        // Daily accrual = 978254 * 0.055 / 365 = 147.4081 paise
        // Day 1: round(147.4081) - 0 = 147 paise
        // Day 2: round(294.8163) - 147 = 148 paise (bumps to 148 paise from cumulative sub-paisa carryover)
        val nov1Epoch = LocalDate.of(2026, 11, 1).toEpochDay()
        val nov2Epoch = LocalDate.of(2026, 11, 2).toEpochDay()

        val balances = mapOf(
            nov1Epoch to 978_254L,
            nov2Epoch to 978_254L
        )

        val payoutDay1 = SavingsInterestCalculator.calculateCumulativeDailyInterestPaise(
            dailyBalances = balances,
            fallbackBalancePaise = 978_254L,
            interestRateBps = 550,
            targetEpochDay = nov1Epoch,
            alreadyPaidInMonthPaise = 0L
        )
        assertEquals(147L, payoutDay1)

        val payoutDay2 = SavingsInterestCalculator.calculateCumulativeDailyInterestPaise(
            dailyBalances = balances,
            fallbackBalancePaise = 978_254L,
            interestRateBps = 550,
            targetEpochDay = nov2Epoch,
            alreadyPaidInMonthPaise = payoutDay1
        )
        assertEquals(148L, payoutDay2)
    }

    @Test
    fun testCalculateDailyInterestPaiseMatchesStatementAndCarriesRemainder() {
        // ₹9,782.54 at 550 bps (5.50% p.a.)
        // Daily accrual = 978254 * 0.055 / 365 = 147.40816 paise
        // Remainder should carry over and bump payout from 147p to 148p on day 7
        val balancePaise = 978_254L
        val rateBps = 550
        var remainder = 0.0
        val results = mutableListOf<Long>()

        for (day in 1..7) {
            val (payout, newRem) = SavingsInterestCalculator.calculateDailyInterestPaise(
                balancePaise = balancePaise,
                interestRateBps = rateBps,
                daysInYear = 365,
                subPaisaRemainder = remainder
            )
            results.add(payout)
            remainder = newRem
        }

        // Total over 7 days: 978254 * 0.055 / 365 * 7 = 1031.857 -> exactly 1032 paise
        // Sub-paisa carryover accurately pays 148p on days 2, 4, 7 without truncation loss
        assertEquals(listOf(147L, 148L, 147L, 148L, 147L, 147L, 148L), results)
        assertEquals(1032L, results.sum())
    }

    @Test
    fun testSliceSfbMultiDayCatchupCalculatesCorrectDailyAmounts() = runBlocking {
        val env = createTestEnvironment()
        val accountId = env.accountsDao.insert(
            AccountEntity(
                id = 2L,
                name = "Slice SFB - 7164",
                balancePaise = 971_620L,
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 11, 15).toEpochDay()
            )
        )
        // Today is Nov 21; catch-up processes Nov 16 through Nov 20 (5 days)
        val today = LocalDate.of(2026, 11, 21)

        val postedCount = env.repository.processDueSavingsInterest(today)
        assertEquals(5, postedCount)

        val txs = env.transactionsDao.observeAll().first().filter { it.accountId == accountId }.sortedBy { it.dateEpochDay }
        assertEquals(5, txs.size)

        // Verify each day is within reasonable daily bounds (~₹1.46 - ₹1.47), NOT ₹19+
        txs.forEach { tx ->
            assertTrue("Interest amount ${tx.amountPaise} must be between 140 and 150 paise", tx.amountPaise in 140L..150L)
        }

        // Verify dates match the day after accrual
        assertEquals("Interest for 16-Nov-2026", txs[0].description)
        assertEquals(LocalDate.of(2026, 11, 17).toEpochDay(), txs[0].dateEpochDay)

        assertEquals("Interest for 20-Nov-2026", txs[4].description)
        assertEquals(LocalDate.of(2026, 11, 21).toEpochDay(), txs[4].dateEpochDay)

        // Verify running again is a no-op
        assertEquals(0, env.repository.processDueSavingsInterest(today))
    }

    @Test
    fun testParseInterestDateAndDuplicateMatching() {
        val date1 = SavingsInterestCalculator.parseInterestDate("Interest for 15-Nov-2026")
        assertEquals(LocalDate.of(2026, 11, 15), date1)

        val date2 = SavingsInterestCalculator.parseInterestDate("Interest Cr. for 15-Nov-2026")
        assertEquals(LocalDate.of(2026, 11, 15), date2)

        val date3 = SavingsInterestCalculator.parseInterestDate("Daily interest cr. for 31-Aug-2026")
        assertEquals(LocalDate.of(2026, 8, 31), date3)

        assertNull(SavingsInterestCalculator.parseInterestDate("UPI Transfer to Friend"))

        val txInternal = TransactionEntity(
            id = 1L, dateEpochDay = LocalDate.of(2026, 11, 16).toEpochDay(),
            description = "Interest for 15-Nov-2026", amountPaise = 148L, categoryId = 1L,
            accountId = 2L, type = TransactionType.INCOME
        )
        val txStatement = TransactionEntity(
            id = 2L, dateEpochDay = LocalDate.of(2026, 11, 16).toEpochDay(),
            description = "Interest Cr. for 15-Nov-2026", amountPaise = 148L, categoryId = 1L,
            accountId = 2L, type = TransactionType.INCOME
        )

        assertTrue(
            SavingsInterestCalculator.isDuplicateInterest(
                tx = txInternal,
                accountId = 2L,
                date = LocalDate.of(2026, 11, 15),
                frequency = InterestCreditFrequency.DAILY,
                periodDescription = "Interest for 15-Nov-2026"
            )
        )

        assertTrue(
            SavingsInterestCalculator.isDuplicateInterest(
                tx = txStatement,
                accountId = 2L,
                date = LocalDate.of(2026, 11, 15),
                frequency = InterestCreditFrequency.DAILY,
                periodDescription = "Interest for 15-Nov-2026"
            )
        )

        assertFalse(
            SavingsInterestCalculator.isDuplicateInterest(
                tx = txStatement,
                accountId = 2L,
                date = LocalDate.of(2026, 11, 14),
                frequency = InterestCreditFrequency.DAILY,
                periodDescription = "Interest for 14-Nov-2026"
            )
        )
    }

    // =========================================================================
    // 3. TRANSACTION REPORTING EXCLUSION TESTS
    // =========================================================================

    @Test
    fun testTransactionExclusionFromTotalsAndCharts() {
        val today = LocalDate.of(2026, 10, 15).toEpochDay()
        val cat1 = CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false)
        val cat2 = CategoryEntity(id = 2L, name = "Salary", isIncomeCategory = true)

        val txNormalExpense = TransactionEntity(id = 1L, dateEpochDay = today, description = "Dinner", amountPaise = 500L, categoryId = cat1.id, accountId = 1L, type = TransactionType.EXPENSE, isExcludedFromCalculations = false)
        val txExcludedExpense = TransactionEntity(id = 2L, dateEpochDay = today, description = "Owed Settlement Out", amountPaise = 1000L, categoryId = cat1.id, accountId = 1L, type = TransactionType.EXPENSE, isExcludedFromCalculations = true)
        val txNormalIncome = TransactionEntity(id = 3L, dateEpochDay = today, description = "Salary", amountPaise = 5000L, categoryId = cat2.id, accountId = 1L, type = TransactionType.INCOME, isExcludedFromCalculations = false)
        val txExcludedIncome = TransactionEntity(id = 4L, dateEpochDay = today, description = "Owed Settlement In", amountPaise = 2000L, categoryId = cat2.id, accountId = 1L, type = TransactionType.INCOME, isExcludedFromCalculations = true)

        val all = listOf(txNormalExpense, txExcludedExpense, txNormalIncome, txExcludedIncome)

        // Spending total should only include non-excluded expenses
        val spending = all.filter { it.type == TransactionType.EXPENSE && !it.isExcludedFromReports }.sumOf { it.mySharePaise ?: it.amountPaise }
        assertEquals(500L, spending)

        // Income total should only include non-excluded incomes
        val income = all.filter { it.type == TransactionType.INCOME && !it.isExcludedFromReports }.sumOf { it.amountPaise }
        assertEquals(5000L, income)

        // Chart filtering
        val filteredForChart = TransactionDateFilter.filterForChart(all, null, TransactionDateFilter(DateFilterType.ALL_DATES), LocalDate.ofEpochDay(today))
        assertEquals(2, filteredForChart.size) // txNormalExpense and txNormalIncome
        assertTrue(filteredForChart.contains(txNormalExpense))
        assertTrue(filteredForChart.contains(txNormalIncome))
        assertFalse(filteredForChart.contains(txExcludedExpense))
        assertFalse(filteredForChart.contains(txExcludedIncome))

        // Budget calculation should exclude excluded transactions
        val budget = BudgetEntity(id = 1L, categoryId = cat1.id, monthKey = "2026-10", limitPaise = 2000L)
        val topBudgets = TopBudgetsCalculator.calculateTopBudgetCategories(listOf(budget), listOf(cat1), all, "2026-10")
        assertEquals(1, topBudgets.size)
        assertEquals(500L, topBudgets[0].spentPaise) // only 500L, excluded 1000L omitted!
    }

    @Test
    fun testExcludeFromCalculationsDoesNotAffectAccountBalance() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val accId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Test Bank", balancePaise = 10000L))
        val catId = env.categoriesDao.insert(CategoryEntity(id = 1L, name = "General", isIncomeCategory = false))
        val incCatId = env.categoriesDao.insert(CategoryEntity(id = 2L, name = "General Income", isIncomeCategory = true))

        // 1. Add expense with isExcludedFromCalculations = true -> balance must remain 10000
        val tx1 = TransactionEntity(
            dateEpochDay = LocalDate.now().toEpochDay(),
            description = "Excluded Expense",
            amountPaise = 3000L,
            categoryId = catId,
            accountId = accId,
            type = TransactionType.EXPENSE,
            isExcludedFromCalculations = true
        )
        val id1 = repo.addTransaction(tx1)
        val accAfterTx1 = env.accountsDao.getById(accId)!!
        assertEquals(10000L, accAfterTx1.balancePaise) // Balance untouched!

        // 2. Add income with isExcludedFromCalculations = true -> balance must remain 10000
        val tx2 = TransactionEntity(
            dateEpochDay = LocalDate.now().toEpochDay(),
            description = "Excluded Income",
            amountPaise = 5000L,
            categoryId = incCatId,
            accountId = accId,
            type = TransactionType.INCOME,
            isExcludedFromCalculations = true
        )
        val id2 = repo.addTransaction(tx2)
        val accAfterTx2 = env.accountsDao.getById(accId)!!
        assertEquals(10000L, accAfterTx2.balancePaise) // Balance untouched!

        // 3. Delete excluded transaction -> balance must still remain 10000
        repo.deleteTransaction(id1)
        val accAfterDelete = env.accountsDao.getById(accId)!!
        assertEquals(10000L, accAfterDelete.balancePaise) // Still 10000!

        // 4. Update tx2 to isExcludedFromCalculations = false -> balance should now increase by 5000 to 15000
        val savedTx2 = env.transactionsDao.getById(id2)!!
        repo.updateTransaction(savedTx2.copy(isExcludedFromCalculations = false))
        val accAfterUpdate = env.accountsDao.getById(accId)!!
        assertEquals(15000L, accAfterUpdate.balancePaise) // Now applied!
    }

    // =========================================================================
    // 4. CHART ANIMATION STATE TEST
    // =========================================================================

    @Test
    fun testChartAnimationStateExecutesOnlyOncePerSession() {
        ChartAnimationState.resetForTesting()
        assertTrue(ChartAnimationState.shouldAnimate("test_chart_1"))
        // Second call must return false (no re-animation on returning to screen)
        assertFalse(ChartAnimationState.shouldAnimate("test_chart_1"))
        assertFalse(ChartAnimationState.shouldAnimate("test_chart_1"))

        // Independent chart id animates once
        assertTrue(ChartAnimationState.shouldAnimate("test_chart_2"))
        assertFalse(ChartAnimationState.shouldAnimate("test_chart_2"))

        // After reset, can animate again
        ChartAnimationState.resetForTesting()
        assertTrue(ChartAnimationState.shouldAnimate("test_chart_1"))
    }

    // =========================================================================
    // 5. IN-MEMORY REPOSITORY ACCOUNTING TESTS (OWED, LOAN, SAVINGS INTEREST)
    // =========================================================================

    @Test
    fun testFullRepaymentOfOwedEntry() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository

        // Initial setup: Account has 5,000 paise
        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Savings Account", balancePaise = 5000L))

        // Person owes me 1,500 paise
        val owedId = env.owedDao.insert(
            OwedEntity(
                id = 1L,
                personName = "Kartik",
                amountPaise = 1500L,
                direction = OwedDirection.OWED_TO_ME,
                note = "Dinner split",
                sourceTransactionId = 100L,
                originalAmountPaise = 1500L,
                repaidAmountPaise = 0L
            )
        )

        // Settle full repayment of 1,500 paise into accountId
        val txId = repo.settleOwed(owedId, 1500L, accountId, LocalDate.of(2026, 10, 15).toEpochDay(), "Full repayment")
        assertTrue(txId > 0)

        // 1. Account must be credited by 1,500 paise (5000 + 1500 = 6500)
        val updatedAccount = env.accountsDao.getById(accountId)!!
        assertEquals(6500L, updatedAccount.balancePaise)

        // 2. Owed record must be updated: remaining = 0, repaid = 1500
        val updatedOwed = env.owedDao.getById(owedId)!!
        assertEquals(0L, updatedOwed.amountPaise)
        assertEquals(1500L, updatedOwed.repaidAmountPaise)
        assertEquals(1500L, updatedOwed.originalAmountPaise)

        // 3. Linked transaction must exist with originalExpenseId = 100, isExcludedFromReports = true
        val tx = env.transactionsDao.getById(txId)!!
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals(1500L, tx.amountPaise)
        assertEquals(100L, tx.originalExpenseId)
        assertTrue(tx.isExcludedFromReports)
    }

    @Test
    fun testPartialRepaymentOfOwedEntry() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository

        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "HDFC Bank", balancePaise = 10000L))
        val owedId = env.owedDao.insert(
            OwedEntity(
                id = 1L,
                personName = "Yash",
                amountPaise = 2000L,
                direction = OwedDirection.OWED_TO_ME,
                note = "Hotel stay",
                sourceTransactionId = 200L,
                originalAmountPaise = 2000L,
                repaidAmountPaise = 0L
            )
        )

        // First partial repayment: 800 paise
        val tx1 = repo.settleOwed(owedId, 800L, accountId, LocalDate.of(2026, 10, 10).toEpochDay())
        assertTrue(tx1 > 0)

        var account = env.accountsDao.getById(accountId)!!
        assertEquals(10800L, account.balancePaise)

        var owed = env.owedDao.getById(owedId)!!
        assertEquals(1200L, owed.amountPaise)
        assertEquals(800L, owed.repaidAmountPaise)

        // Second partial repayment: 1200 paise (remaining)
        val tx2 = repo.settleOwed(owedId, 1200L, accountId, LocalDate.of(2026, 10, 15).toEpochDay())
        assertTrue(tx2 > 0)

        account = env.accountsDao.getById(accountId)!!
        assertEquals(12000L, account.balancePaise)

        owed = env.owedDao.getById(owedId)!!
        assertEquals(0L, owed.amountPaise)
        assertEquals(2000L, owed.repaidAmountPaise)

        // Attempting to repay more than outstanding must fail
        try {
            repo.settleOwed(owedId, 100L, accountId)
            fail("Expected exception when settling more than outstanding")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("cannot exceed outstanding"))
        }
    }

    @Test
    fun testSettlementWhenIOweSomeone() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository

        // I have 5,000 paise in bank
        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "SBI", balancePaise = 5000L))

        // I owe Sanket 1,000 paise
        val owedId = env.owedDao.insert(
            OwedEntity(
                id = 1L,
                personName = "Sanket",
                amountPaise = 1000L,
                direction = OwedDirection.I_OWE,
                note = "Cab fare"
            )
        )

        // I repay Sanket 1,000 paise from SBI
        val txId = repo.settleOwed(owedId, 1000L, accountId, LocalDate.of(2026, 10, 20).toEpochDay())
        assertTrue(txId > 0)

        // Account must be debited: 5000 - 1000 = 4000
        val account = env.accountsDao.getById(accountId)!!
        assertEquals(4000L, account.balancePaise)

        // Transaction must be recorded as EXPENSE and excluded from reports
        val tx = env.transactionsDao.getById(txId)!!
        assertEquals(TransactionType.EXPENSE, tx.type)
        assertEquals(1000L, tx.amountPaise)
        assertTrue(tx.isExcludedFromReports)
    }

    @Test
    fun testLoanRepaymentAccounting() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository

        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Salary Account", balancePaise = 50000L))
        val cardId = env.accountsDao.insert(AccountEntity(id = 2L, name = "Credit Card", balancePaise = 0L, isCreditCard = true))

        val loanId = env.loansDao.insert(
            LoanEntity(
                id = 1L,
                name = "Home Loan",
                originalPrincipalPaise = 100000L,
                currentOutstandingPaise = 80000L,
                interestRateBps = 850,
                emiPaise = 15000L,
                nextDueEpochDay = LocalDate.now().plusMonths(1).toEpochDay(),
                remainingTenureMonths = 24,
                principalPaidPaise = 20000L,
                interestPaidPaise = 0L,
                includeInNetWorth = true
            )
        )

        // Cannot repay loan from credit card
        try {
            repo.repayLoan(loanId, cardId, 15000L)
            fail("Expected exception when repaying loan from credit card")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("cannot be paid from a credit card"))
        }

        // Repay from Salary Account
        val txId = repo.repayLoan(loanId, accountId, 15000L)
        assertTrue(txId > 0)

        // Account debited
        val account = env.accountsDao.getById(accountId)!!
        assertEquals(35000L, account.balancePaise)

        // Loan outstanding reduced and principal paid increased
        val loan = env.loansDao.getById(loanId)!!
        assertEquals(65000L, loan.currentOutstandingPaise)
        assertEquals(35000L, loan.principalPaidPaise)

        // Linked transaction created, excluded from reports
        val tx = env.transactionsDao.getById(txId)!!
        assertEquals(15000L, tx.amountPaise)
        assertEquals(loanId, tx.originalExpenseId)
        assertTrue(tx.isLoanRepayment)
        assertTrue(tx.isExcludedFromReports)
    }

    @Test
    fun testDeletingLoanRepaymentReversesAccountAndLoanBalances() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Salary Account", balancePaise = 50000L))
        val loanId = env.loansDao.insert(
            LoanEntity(
                id = 1L,
                name = "Home Loan",
                originalPrincipalPaise = 100000L,
                currentOutstandingPaise = 80000L,
                interestRateBps = 850,
                emiPaise = 15000L,
                nextDueEpochDay = LocalDate.now().plusMonths(1).toEpochDay(),
                remainingTenureMonths = 24,
                principalPaidPaise = 20000L,
                interestPaidPaise = 0L,
                includeInNetWorth = true
            )
        )

        val txId = repo.repayLoan(loanId, accountId, 15000L)
        repo.deleteTransaction(txId)

        assertEquals(50000L, env.accountsDao.getById(accountId)!!.balancePaise)
        assertEquals(80000L, env.loansDao.getById(loanId)!!.currentOutstandingPaise)
        assertEquals(20000L, env.loansDao.getById(loanId)!!.principalPaidPaise)
        assertNull(env.transactionsDao.getById(txId))
    }

    @Test
    fun testEditingLoanRepaymentKeepsAccountAndLoanBalancesLinked() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Salary Account", balancePaise = 50000L))
        val loanId = env.loansDao.insert(
            LoanEntity(
                id = 1L,
                name = "Home Loan",
                originalPrincipalPaise = 100000L,
                currentOutstandingPaise = 80000L,
                interestRateBps = 850,
                emiPaise = 15000L,
                nextDueEpochDay = LocalDate.now().plusMonths(1).toEpochDay(),
                remainingTenureMonths = 24,
                principalPaidPaise = 20000L,
                interestPaidPaise = 0L,
                includeInNetWorth = true
            )
        )
        val txId = repo.repayLoan(loanId, accountId, 15000L)

        repo.updateTransaction(env.transactionsDao.getById(txId)!!.copy(amountPaise = 10000L))

        assertEquals(40000L, env.accountsDao.getById(accountId)!!.balancePaise)
        assertEquals(70000L, env.loansDao.getById(loanId)!!.currentOutstandingPaise)
        assertEquals(30000L, env.loansDao.getById(loanId)!!.principalPaidPaise)
        assertTrue(env.transactionsDao.getById(txId)!!.isLoanRepayment)

        repo.deleteTransaction(txId)

        assertEquals(50000L, env.accountsDao.getById(accountId)!!.balancePaise)
        assertEquals(80000L, env.loansDao.getById(loanId)!!.currentOutstandingPaise)
        assertEquals(20000L, env.loansDao.getById(loanId)!!.principalPaidPaise)
    }

    @Test
    fun testPostSavingsInterestAccounting() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository

        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Kotak 811", balancePaise = 10000L, interestRateBps = 350, interestCreditFrequency = InterestCreditFrequency.DAILY.name))
        val date = LocalDate.of(2026, 10, 31).toEpochDay()

        val txId = repo.postSavingsInterest(accountId, 350L, date)
        assertTrue(txId > 0)

        // Account credited: 10000 + 350 = 10350
        val account = env.accountsDao.getById(accountId)!!
        assertEquals(10350L, account.balancePaise)
        assertEquals(date, account.lastInterestPostingEpochDay)

        // Transaction description matches convention "Interest for {{date}}"
        val tx = env.transactionsDao.getById(txId)!!
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals(350L, tx.amountPaise)
        assertEquals("Interest for 31-Oct-2026", tx.description)
        assertEquals(accountId, tx.accountId)
        assertEquals("Interest", env.categoriesDao.getById(tx.categoryId)!!.name)
    }

    @Test
    fun testAutomaticDailyInterestUsesAccrualDateAndActualPostingDate() = runBlocking {
        val env = createTestEnvironment()
        val accountId = env.accountsDao.insert(
            AccountEntity(
                id = 1L,
                name = "Daily account",
                balancePaise = 1_000_000L,
                interestRateBps = 365,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 10, 30).toEpochDay()
            )
        )
        val postingDate = LocalDate.of(2026, 11, 1)

        assertEquals(1, env.repository.processDueSavingsInterest(postingDate))

        val tx = env.transactionsDao.observeAll().first().single()
        assertEquals("Interest for 31-Oct-2026", tx.description)
        assertEquals(postingDate.toEpochDay(), tx.dateEpochDay)
        assertEquals(accountId, tx.accountId)
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals("Interest", env.categoriesDao.getById(tx.categoryId)!!.name)
        assertEquals(1_000_100L, env.accountsDao.getById(accountId)!!.balancePaise)
    }

    @Test
    fun testAutomaticMonthlyInterestUsesFullPeriodAcrossAccountsAndPreventsRetryDuplicates() = runBlocking {
        val env = createTestEnvironment()
        val postingDate = LocalDate.of(2026, 11, 1)
        val periodEnd = LocalDate.of(2026, 10, 31).toEpochDay()
        val firstAccountId = env.accountsDao.insert(
            AccountEntity(
                id = 1L,
                name = "First account",
                balancePaise = 1_000_000L,
                interestRateBps = 365,
                interestCreditFrequency = InterestCreditFrequency.MONTHLY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 9, 30).toEpochDay()
            )
        )
        val secondAccountId = env.accountsDao.insert(
            AccountEntity(
                id = 2L,
                name = "Second account",
                balancePaise = 2_000_000L,
                interestRateBps = 365,
                interestCreditFrequency = InterestCreditFrequency.MONTHLY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 9, 30).toEpochDay()
            )
        )

        assertEquals(2, env.repository.processDueSavingsInterest(postingDate))

        val firstTx = env.transactionsDao.observeAll().first().single { it.accountId == firstAccountId }
        val secondTx = env.transactionsDao.observeAll().first().single { it.accountId == secondAccountId }
        assertEquals("Interest for 01-Oct-2026 - 31-Oct-2026", firstTx.description)
        assertEquals(firstTx.description, secondTx.description)
        assertEquals(postingDate.toEpochDay(), firstTx.dateEpochDay)
        assertEquals(postingDate.toEpochDay(), secondTx.dateEpochDay)
        assertEquals(TransactionType.INCOME, firstTx.type)
        assertEquals(TransactionType.INCOME, secondTx.type)
        assertEquals("Interest", env.categoriesDao.getById(firstTx.categoryId)!!.name)
        assertEquals(firstTx.categoryId, secondTx.categoryId)
        assertEquals(1_000_000L + firstTx.amountPaise, env.accountsDao.getById(firstAccountId)!!.balancePaise)
        assertEquals(2_000_000L + secondTx.amountPaise, env.accountsDao.getById(secondAccountId)!!.balancePaise)

        // Simulate a retry with a stale cursor and a fresh repository after application restart.
        env.accountsDao.update(env.accountsDao.getById(firstAccountId)!!.copy(lastInterestPostingEpochDay = LocalDate.of(2026, 9, 30).toEpochDay()))
        val restartedRepository = FinanceRepository(env.database)
        assertEquals(0, restartedRepository.processDueSavingsInterest(postingDate))
        assertEquals(1, env.transactionsDao.observeAll().first().count { it.accountId == firstAccountId })
        assertEquals(periodEnd, env.accountsDao.getById(firstAccountId)!!.lastInterestPostingEpochDay)
        assertEquals(1_000_000L + firstTx.amountPaise, env.accountsDao.getById(firstAccountId)!!.balancePaise)
    }

    @Test
    fun testAutomaticQuarterlyInterestUsesCalendarQuarterAndPostingDate() = runBlocking {
        val env = createTestEnvironment()
        val accountId = env.accountsDao.insert(
            AccountEntity(
                id = 1L,
                name = "Quarterly account",
                balancePaise = 1_000_000L,
                interestRateBps = 365,
                interestCreditFrequency = InterestCreditFrequency.QUARTERLY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 9, 30).toEpochDay()
            )
        )
        val postingDate = LocalDate.of(2027, 1, 1)

        assertEquals(1, env.repository.processDueSavingsInterest(postingDate))

        val tx = env.transactionsDao.observeAll().first().single()
        assertEquals("Interest for 01-Oct-2026 - 31-Dec-2026", tx.description)
        assertEquals(postingDate.toEpochDay(), tx.dateEpochDay)
        assertEquals(accountId, tx.accountId)
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals("Interest", env.categoriesDao.getById(tx.categoryId)!!.name)
        assertEquals(1_000_000L + tx.amountPaise, env.accountsDao.getById(accountId)!!.balancePaise)
    }

    @Test
    fun testCategorySafeDisableOnDelete() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository

        val catId = env.categoriesDao.insert(CategoryEntity(id = 1L, name = "Utilities", isIncomeCategory = false))
        val category = env.categoriesDao.getById(catId)!!

        // If category is used by transaction, deleteCategory should mark isDisabled = true rather than deleting
        env.transactionsDao.insert(TransactionEntity(id = 1L, dateEpochDay = 100L, description = "Power bill", amountPaise = 1000L, categoryId = catId, accountId = 1L, type = TransactionType.EXPENSE))

        val deleted = repo.deleteCategory(category)
        assertTrue(deleted)

        val updatedCategory = env.categoriesDao.getById(catId)!!
        assertTrue(updatedCategory.isDisabled)
    }

    @Test
    fun testCreateRecurringScheduleFromExistingTransaction() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository

        val accountId = env.accountsDao.insert(AccountEntity(id = 1L, name = "HDFC", balancePaise = 50000L))
        val catId = env.categoriesDao.insert(CategoryEntity(id = 1L, name = "Subscriptions", isIncomeCategory = false))

        // Existing transaction in the transaction log
        val txId = env.transactionsDao.insert(
            TransactionEntity(
                id = 10L,
                dateEpochDay = 20000L,
                description = "Netflix",
                amountPaise = 64900L,
                categoryId = catId,
                accountId = accountId,
                type = TransactionType.EXPENSE
            )
        )

        // Make recurring schedule from existing transaction
        val existingTx = env.transactionsDao.getById(txId)!!
        val recurringSchedule = RecurringTransactionEntity(
            description = existingTx.description,
            amountPaise = existingTx.amountPaise,
            categoryId = existingTx.categoryId,
            accountId = existingTx.accountId,
            type = existingTx.type,
            frequency = RecurrenceFrequency.MONTHLY,
            startDateEpochDay = existingTx.dateEpochDay,
            nextOccurrenceEpochDay = existingTx.dateEpochDay + 30,
            isEnabled = true
        )
        repo.addRecurringTransaction(recurringSchedule)

        val schedules = env.recurringTransactionsDao.observeAll().first()
        assertEquals(1, schedules.size)
        assertEquals("Netflix", schedules[0].description)
        assertEquals(64900L, schedules[0].amountPaise)
        assertEquals(RecurrenceFrequency.MONTHLY, schedules[0].frequency)
        assertTrue(schedules[0].isEnabled)
    }

    @Test
    fun testBackupAndRestoreSupportsNewFields() = runBlocking {
        val env = createTestEnvironment()
        val backupRepo = BackupRepository(env.database)

        // Insert records with new fields
        val accountId = env.accountsDao.insert(
            AccountEntity(
                id = 1L,
                name = "ICICI",
                balancePaise = 25000L,
                interestRateBps = 400,
                interestCalculationMethod = "DAILY",
                interestCreditFrequency = "QUARTERLY",
                lastInterestPostingEpochDay = 20000L
            )
        )
        val catId = env.categoriesDao.insert(CategoryEntity(id = 1L, name = "Groceries", isIncomeCategory = false, isDisabled = true, colorHex = "#FF5722"))
        val txId = env.transactionsDao.insert(
            TransactionEntity(
                id = 1L,
                dateEpochDay = 20000L,
                description = "Dinner with team",
                amountPaise = 6000L,
                categoryId = catId,
                accountId = accountId,
                type = TransactionType.EXPENSE,
                isExcludedFromCalculations = true,
                originalExpenseId = 999L,
                isLoanRepayment = true,
                splitDetails = """{"Kartik":3000,"Yash":3000}"""
            )
        )
        val owedId = env.owedDao.insert(
            OwedEntity(
                id = 1L,
                personName = "Aryan",
                amountPaise = 1000L,
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 2500L,
                repaidAmountPaise = 1500L
            )
        )

        // Export backup
        val jsonString = backupRepo.export()
        assertNotNull(jsonString)

        // Clear in-memory tables
        env.accountsDao.clear()
        env.categoriesDao.clear()
        env.transactionsDao.clear()
        env.owedDao.clear()

        // Restore backup
        backupRepo.restore(jsonString)

        // Verify restored records retain new fields
        val restoredAccount = env.accountsDao.getById(accountId)!!
        assertEquals(400, restoredAccount.interestRateBps)
        assertEquals("DAILY", restoredAccount.interestCalculationMethod)
        assertEquals("QUARTERLY", restoredAccount.interestCreditFrequency)
        assertEquals(20000L, restoredAccount.lastInterestPostingEpochDay)

        val restoredCategory = env.categoriesDao.getById(catId)!!
        assertTrue(restoredCategory.isDisabled)
        assertEquals("#FF5722", restoredCategory.colorHex)

        val restoredTx = env.transactionsDao.getById(txId)!!
        assertTrue(restoredTx.isExcludedFromReports)
        assertEquals(999L, restoredTx.originalExpenseId)
        assertTrue(restoredTx.isLoanRepayment)
        assertEquals("""{"Kartik":3000,"Yash":3000}""", restoredTx.splitDetails)

        val restoredOwed = env.owedDao.getById(owedId)!!
        assertEquals(2500L, restoredOwed.originalAmountPaise)
        assertEquals(1500L, restoredOwed.repaidAmountPaise)
    }

    @Test
    fun testPostingDateSeparationAndBalanceReconstruction() = runBlocking {
        val env = createTestEnvironment()
        val accountId = env.accountsDao.insert(
            AccountEntity(
                id = 10L,
                name = "Slice SFB - 7164",
                balancePaise = 1_000_000L, // ₹10,000.00
                interestRateBps = 550,      // 5.50%
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 11, 15).toEpochDay()
            )
        )

        // Today is Nov 18; processDueSavingsInterest will process Nov 16 and Nov 17
        val today = LocalDate.of(2026, 11, 18)
        val postedCount = env.repository.processDueSavingsInterest(today)
        assertEquals(2, postedCount)

        val txs = env.transactionsDao.observeAll().first().filter { it.accountId == accountId }.sortedBy { it.dateEpochDay }
        assertEquals(2, txs.size)

        // Tx 1: Interest for 16-Nov earned on 16-Nov closing balance, posted on 17-Nov
        assertEquals("Interest for 16-Nov-2026", txs[0].description)
        assertEquals(LocalDate.of(2026, 11, 17).toEpochDay(), txs[0].dateEpochDay)
        val int16 = txs[0].amountPaise

        // Tx 2: Interest for 17-Nov earned on 17-Nov closing balance (compounded with int16), posted on 18-Nov
        assertEquals("Interest for 17-Nov-2026", txs[1].description)
        assertEquals(LocalDate.of(2026, 11, 18).toEpochDay(), txs[1].dateEpochDay)
        val int17 = txs[1].amountPaise

        // Verify account balance in database is 10,000 + int16 + int17
        val updatedAccount = env.accountsDao.getById(accountId)!!
        assertEquals(1_000_000L + int16 + int17, updatedAccount.balancePaise)
        assertEquals(LocalDate.of(2026, 11, 17).toEpochDay(), updatedAccount.lastInterestPostingEpochDay)

        // Reconstruct daily balances backwards from updated balance
        val reconstructed = SavingsInterestCalculator.reconstructDailyBalances(
            currentBalancePaise = updatedAccount.balancePaise,
            todayEpochDay = today.toEpochDay(),
            accountTransactions = txs,
            startEpochDay = LocalDate.of(2026, 11, 15).toEpochDay(),
            endEpochDay = today.toEpochDay()
        )

        // 15-Nov: closing balance must be original 10,000 (neither int16 nor int17 was posted yet)
        assertEquals(1_000_000L, reconstructed[LocalDate.of(2026, 11, 15).toEpochDay()])
        // 16-Nov: closing balance must still be original 10,000 (int16 is posted on 17-Nov morning!)
        assertEquals(1_000_000L, reconstructed[LocalDate.of(2026, 11, 16).toEpochDay()])
        // 17-Nov: closing balance includes int16, but NOT int17 (int17 is posted on 18-Nov morning!)
        assertEquals(1_000_000L + int16, reconstructed[LocalDate.of(2026, 11, 17).toEpochDay()])
        // 18-Nov: closing balance includes both int16 and int17
        assertEquals(1_000_000L + int16 + int17, reconstructed[LocalDate.of(2026, 11, 18).toEpochDay()])

        // Verify duplicate detection against imported statement:
        // Statement imported transaction for 16-Nov interest has date = 17-Nov
        val statementTx = com.spendtrack.app.importer.model.NormalizedTransaction(
            dateEpochDay = LocalDate.of(2026, 11, 17).toEpochDay(),
            amountPaise = int16,
            direction = com.spendtrack.app.importer.model.Direction.CREDIT,
            rawNarration = "Interest Cr. for 16-Nov-2026",
            normalizedMerchant = "",
            referenceNumber = "2026111712345",
            transactionType = com.spendtrack.app.importer.model.ImporterTransactionType.UNKNOWN,
            sourceAccountId = accountId,
            balanceAfterPaise = 1_000_000L + int16,
            sourceFilename = "slice_statement.pdf",
            parserIdentifier = "SLICE_SAVINGS_V1",
            duplicateFingerprint = "fp1"
        )
        val flagged = com.spendtrack.app.importer.duplicate.DuplicateDetector.flagDuplicates(
            listOf(statementTx),
            txs
        )
        assertEquals(com.spendtrack.app.importer.model.ImportStatus.DUPLICATE, flagged[0].status)
    }

    @Test
    fun testPendingCreditCardBillCalculationAndHidingWhenPaid() = runBlocking {
        val env = createTestEnvironment()
        // Slice Credit Card with statement cycle day 15
        val cardId = env.accountsDao.insert(
            AccountEntity(
                id = 13L,
                name = "Slice Credit Card - 4831",
                balancePaise = 620_080L, // Statement bill as of Nov 15: ₹6,200.80
                isCreditCard = true,
                statementCycleDay = 15,
                dueDay = 1
            )
        )
        val bankId = env.accountsDao.insert(
            AccountEntity(
                id = 2L,
                name = "Slice SFB - 7164",
                balancePaise = 1_000_000L,
                isCreditCard = false
            )
        )

        // Nov 16: User pays ₹100 towards the card
        env.repository.payCard(cardId = cardId, sourceId = bankId, amountPaise = 10_000L, dateEpochDay = LocalDate.of(2026, 11, 16).toEpochDay())

        // Nov 20: User spends ₹899 on Jio Prepaid, receives ₹75 spark cashback
        env.repository.addTransaction(
            TransactionEntity(
                dateEpochDay = LocalDate.of(2026, 11, 20).toEpochDay(),
                description = "Jio Prepaid",
                amountPaise = 89_900L,
                categoryId = 1L,
                accountId = cardId,
                type = TransactionType.EXPENSE
            )
        )
        env.repository.addTransaction(
            TransactionEntity(
                dateEpochDay = LocalDate.of(2026, 11, 20).toEpochDay(),
                description = "spark cashback",
                amountPaise = 7_500L,
                categoryId = 1L,
                accountId = cardId,
                type = TransactionType.INCOME
            )
        )

        val updatedCard = env.accountsDao.getById(cardId)!!
        // Card balance is 6200.80 - 100.00 + 899.00 - 75.00 = ₹6,924.80 (692,480 paise)
        assertEquals(692_480L, updatedCard.balancePaise)

        val txs = env.transactionsDao.observeAll().first()

        // Today is Nov 21
        val today = LocalDate.of(2026, 11, 21)
        val cycleDay = updatedCard.statementCycleDay ?: 1
        val currStatementDate = if (today.dayOfMonth >= cycleDay) today.withDayOfMonth(cycleDay) else today.minusMonths(1).withDayOfMonth(cycleDay)
        val periodEndEpoch = currStatementDate.toEpochDay() // Nov 15

        val postStatementTxns = txs.filter { it.accountId == cardId && it.dateEpochDay > periodEndEpoch && !it.isExcludedFromCalculations }
        val postStatementExpenses = postStatementTxns.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountPaise }
        val postStatementRefunds = postStatementTxns.filter { it.type == TransactionType.INCOME }.sumOf { it.amountPaise }
        val netPostStatementSpends = (postStatementExpenses - postStatementRefunds).coerceAtLeast(0L)

        // Net post-statement spends must be 899 - 75 = ₹824.00 (82,400 paise)
        assertEquals(82_400L, netPostStatementSpends)

        // Unpaid statement bill must be exactly 6924.80 - 824.00 = ₹6,100.80 (610,080 paise)
        val unpaidBill = (updatedCard.balancePaise - netPostStatementSpends).coerceAtLeast(0L)
        assertEquals(610_080L, unpaidBill)

        // When the user pays the remaining ₹6,100.80, the unpaid bill becomes 0 and card hides
        env.repository.payCard(cardId = cardId, sourceId = bankId, amountPaise = 610_080L, dateEpochDay = today.toEpochDay())
        val cardAfterFullPayment = env.accountsDao.getById(cardId)!!
        assertEquals(82_400L, cardAfterFullPayment.balancePaise) // only unbilled spends remain

        val unpaidAfterPayment = (cardAfterFullPayment.balancePaise - netPostStatementSpends).coerceAtLeast(0L)
        assertEquals(0L, unpaidAfterPayment)
    }

    @Test
    fun testDailyBackupGenerationAfterInterestAndPruning(): Unit = runBlocking {
        val env = createTestEnvironment()
        val accountId = env.accountsDao.insert(
            AccountEntity(
                id = 2L,
                name = "Slice SFB - 7164",
                balancePaise = 971_620L,
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 11, 19).toEpochDay()
            )
        )

        // Today is Nov 21: midnight worker credits interest for Nov 20
        val today = LocalDate.of(2026, 11, 21)
        val postedCount = env.repository.processDueSavingsInterest(today)
        assertEquals(1, postedCount)

        // Create temporary backup directory
        val tempDir = java.nio.file.Files.createTempDirectory("spendtrack_test_backups").toFile()
        val backupDir = File(tempDir, com.spendtrack.app.data.backup.DailyBackupManager.BACKUP_DIR_NAME).apply { mkdirs() }

        // Seed an expired backup (>30 days) and a recent backup (within 30 days)
        val expiredFile = File(backupDir, com.spendtrack.app.data.backup.DailyBackupManager.backupFileName(today.minusDays(35))).apply { writeText("{}") }
        val recentFile = File(backupDir, com.spendtrack.app.data.backup.DailyBackupManager.backupFileName(today.minusDays(10))).apply { writeText("{}") }
        assertTrue(expiredFile.exists())
        assertTrue(recentFile.exists())

        // Execute daily backup immediately after interest is credited
        val result = com.spendtrack.app.data.backup.DailyBackupManager.performDailyBackup(
            context = null,
            database = env.database,
            today = today,
            customBackupDir = backupDir
        )

        assertTrue(result.isSuccess)
        val backupFile = result.getOrThrow()
        assertTrue(backupFile.exists())
        assertEquals("SpendWise_Backup_21-Nov-2026.json", backupFile.name)

        // Verify expired file (>30 days) was pruned, recent file (<=30 days) was kept
        assertFalse("Backup older than 30 days must be pruned", expiredFile.exists())
        assertTrue("Backup within 30 days must be retained", recentFile.exists())

        // Verify exported backup contains updated account balance and the interest transaction
        val json = org.json.JSONObject(backupFile.readText())
        val accounts = json.getJSONArray("accounts")
        assertEquals(1, accounts.length())
        val accountJson = accounts.getJSONObject(0)
        assertEquals(2L, accountJson.getLong("id"))
        assertEquals("Slice SFB - 7164", accountJson.getString("name"))

        val txs = json.getJSONArray("transactions")
        assertEquals(1, txs.length())
        val txJson = txs.getJSONObject(0)
        assertEquals("Interest for 20-Nov-2026", txJson.getString("description"))
        assertEquals(today.toEpochDay(), txJson.getLong("date")) // Posted on Nov 21

        tempDir.deleteRecursively()
    }

    @Test
    fun testPersonNetSettlementCancelsMixedDirectionsCleanly() = runBlocking {
        val env = createTestEnvironment()
        val bankId = env.accountsDao.insert(AccountEntity(id = 1L, name = "Bank", balancePaise = 500_00L))
        env.owedDao.insert(
            OwedEntity(id = 1L, personName = "Yash M.", amountPaise = 80_00L, direction = OwedDirection.OWED_TO_ME, note = "Lunch", originalAmountPaise = 80_00L)
        )
        env.owedDao.insert(
            OwedEntity(id = 2L, personName = "Yash M.", amountPaise = 110_00L, direction = OwedDirection.I_OWE, note = "Dinner", originalAmountPaise = 110_00L)
        )

        val txId = env.repository.settlePersonNet("yash m.", 20_00L, bankId)
        val tx = env.transactionsDao.getById(txId)!!
        assertEquals(TransactionType.EXPENSE, tx.type)
        assertEquals("Net Settlement to Yash M.", tx.description)
        assertEquals(20_00L, tx.amountPaise)
        assertEquals(480_00L, env.accountsDao.getById(bankId)!!.balancePaise)

        val e1 = env.owedDao.getById(1L)!!
        val e2 = env.owedDao.getById(2L)!!
        assertEquals(0L, e1.amountPaise)
        assertEquals(10_00L, e2.amountPaise)

        // Incoming net settlement uses "Net Settlement from {{Person's Name}}"
        env.owedDao.insert(
            OwedEntity(id = 3L, personName = "Nilesh A.", amountPaise = 150_00L, direction = OwedDirection.OWED_TO_ME, note = "Dinner", originalAmountPaise = 150_00L)
        )
        env.owedDao.insert(
            OwedEntity(id = 4L, personName = "Nilesh A.", amountPaise = 50_00L, direction = OwedDirection.I_OWE, note = "Tea", originalAmountPaise = 50_00L)
        )
        val incomingTxId = env.repository.settlePersonNet("nilesh a.", 100_00L, bankId)
        val incomingTx = env.transactionsDao.getById(incomingTxId)!!
        assertEquals(TransactionType.INCOME, incomingTx.type)
        assertEquals("Net Settlement from Nilesh A.", incomingTx.description)
        assertEquals(100_00L, incomingTx.amountPaise)
        assertEquals(580_00L, env.accountsDao.getById(bankId)!!.balancePaise)
    }

    @Test
    fun testSliceRepoRateTransitionBeforeAndFromOct7_2026() = runBlocking {
        val env = createTestEnvironment()
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                id = 1L,
                name = "Slice SFB - 7164",
                balancePaise = 1_000_000L, // ₹10,000.00
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 10, 4).toEpochDay()
            )
        )
        val today = LocalDate.of(2026, 10, 9) // Processes Oct 5, 6, 7, 8
        val count = env.repository.processDueSavingsInterest(today)
        assertEquals(4, count)

        val txs = env.transactionsDao.observeAll().first().filter { it.accountId == sliceId }.sortedBy { it.dateEpochDay }
        assertEquals(4, txs.size)
        // Oct 5 & 6 at 5.25%: 10000 * 0.0525 / 365 = ₹1.4383 -> 144p
        assertEquals("Interest for 05-Oct-2026", txs[0].description)
        assertEquals(144L, txs[0].amountPaise)
        assertEquals("Interest for 06-Oct-2026", txs[1].description)
        assertEquals(144L, txs[1].amountPaise)
        // Oct 7 & 8 at 5.50%: ~10002.88 * 0.055 / 365 = ₹1.5072 -> 151p
        assertEquals("Interest for 07-Oct-2026", txs[2].description)
        assertEquals(151L, txs[2].amountPaise)
        assertEquals("Interest for 08-Oct-2026", txs[3].description)
        assertEquals(151L, txs[3].amountPaise)
    }

    @Test
    fun testSliceEodIncludesExcludedSettlementsSelfTransfersAndExcludesDayPlusOne() = runBlocking {
        val env = createTestEnvironment()
        val day15 = LocalDate.of(2026, 11, 15).toEpochDay()
        val day16 = LocalDate.of(2026, 11, 16).toEpochDay()
        val day17 = LocalDate.of(2026, 11, 17).toEpochDay()

        val bankId = env.accountsDao.insert(AccountEntity(id = 1L, name = "HDFC", balancePaise = 2_000_000L))
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                id = 2L,
                name = "Slice SFB",
                balancePaise = 1_000_000L, // ₹10,000 opening on Nov 15
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = day15
            )
        )
        // Excluded settlement credit of ₹10,000 on Nov 16 -> true EOD on Nov 16 becomes ₹20,000
        env.owedDao.insert(
            OwedEntity(id = 1L, personName = "Yash M.", amountPaise = 1_000_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 1_000_000L)
        )
        env.repository.settleOwed(1L, 1_000_000L, sliceId, day16, "Excluded settlement")

        // Day 17 (D+1) transfer OUT of ₹5,000 should NOT change Nov 16 EOD
        env.repository.addTransaction(
            TransactionEntity(
                dateEpochDay = day17,
                description = "Transfer back",
                amountPaise = 500_000L,
                categoryId = 0L,
                accountId = sliceId,
                destinationAccountId = bankId,
                type = TransactionType.TRANSFER,
                isExcludedFromCalculations = false
            )
        )

        val today = LocalDate.of(2026, 11, 17)
        val posted = env.repository.processDueSavingsInterest(today)
        assertEquals(1, posted)
        val interestTx = env.transactionsDao.observeAll().first().single { it.accountId == sliceId && it.description == "Interest for 16-Nov-2026" }
        // ₹20,000 * 5.50% / 365 = ₹3.01369 -> 301 paise
        assertEquals(301L, interestTx.amountPaise)
    }

    @Test
    fun testSliceBackdatedTransactionAddEditDeleteRecalculatesForward() = runBlocking {
        val env = createTestEnvironment()
        val catId = env.categoriesDao.insert(CategoryEntity(id = 1L, name = "Salary", isIncomeCategory = true))
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                id = 1L,
                name = "Slice SFB - 7164",
                balancePaise = 1_000_000L, // ₹10,000
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 11, 15).toEpochDay()
            )
        )
        // Initial postings up to today=19 Nov (accrual 16, 17, 18 Nov)
        val day17 = LocalDate.of(2026, 11, 17).toEpochDay()
        env.repository.processDueSavingsInterest(LocalDate.of(2026, 11, 19))
        val day17InitialInt = env.transactionsDao.observeAll().first().single { it.description == "Interest for 17-Nov-2026" }.amountPaise
        assertEquals(151L, day17InitialInt) // on ₹10,001.51

        // 1. Add backdated +₹10,000 deposit on Nov 17 -> cascades recalculation using system clock's yesterday cutoff;
        // Let's also explicitly invoke recalculateSliceInterestFrom(today = Nov 19) to test historical cutoff deterministically.
        val backdatedTxId = env.repository.addTransaction(
            TransactionEntity(
                dateEpochDay = day17,
                description = "Backdated deposit",
                amountPaise = 1_000_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        env.repository.recalculateSliceInterestFrom(sliceId, day17, LocalDate.of(2026, 11, 19))
        val day17AfterAdd = env.transactionsDao.observeAll().first().single { it.description == "Interest for 17-Nov-2026" }.amountPaise
        assertEquals(301L, day17AfterAdd) // ~₹20,001.51 * 5.5% / 365 = 301p

        // 2. Edit backdated deposit to +₹20,000 -> ~₹30,001.51 * 5.5% / 365 = 452p
        val savedTx = env.transactionsDao.getById(backdatedTxId)!!
        env.repository.updateTransaction(savedTx.copy(amountPaise = 2_000_000L))
        env.repository.recalculateSliceInterestFrom(sliceId, day17, LocalDate.of(2026, 11, 19))
        val day17AfterEdit = env.transactionsDao.observeAll().first().single { it.description == "Interest for 17-Nov-2026" }.amountPaise
        assertEquals(452L, day17AfterEdit)

        // 3. Delete backdated deposit -> reverts back to 151p without duplicate transactions
        env.repository.deleteTransaction(backdatedTxId)
        env.repository.recalculateSliceInterestFrom(sliceId, day17, LocalDate.of(2026, 11, 19))
        val day17AfterDelete = env.transactionsDao.observeAll().first().filter { it.description == "Interest for 17-Nov-2026" }
        assertEquals(1, day17AfterDelete.size)
        assertEquals(151L, day17AfterDelete.single().amountPaise)
    }

    @Test
    fun testSquareOffPersonBalancesSettlesEqualEntriesWithoutBankTransactions() = runBlocking {
        val env = createTestEnvironment()
        val bankId = env.accountsDao.insert(AccountEntity(name = "HDFC", balancePaise = 5_000_00L))

        val yash1 = env.owedDao.insert(
            OwedEntity(personName = "Yash M.", amountPaise = 60_00L, direction = OwedDirection.OWED_TO_ME, note = "Lunch", originalAmountPaise = 60_00L)
        )
        val yash2 = env.owedDao.insert(
            OwedEntity(personName = "yash m.", amountPaise = 40_00L, direction = OwedDirection.OWED_TO_ME, note = "Auto", originalAmountPaise = 40_00L)
        )
        val yash3 = env.owedDao.insert(
            OwedEntity(personName = " Yash M. ", amountPaise = 100_00L, direction = OwedDirection.I_OWE, note = "Dinner", originalAmountPaise = 100_00L)
        )
        val yashSettled = env.owedDao.insert(
            OwedEntity(personName = "Yash M.", amountPaise = 0L, direction = OwedDirection.I_OWE, note = "Earlier", originalAmountPaise = 50_00L, repaidAmountPaise = 50_00L)
        )
        val riyaOpen = env.owedDao.insert(
            OwedEntity(personName = "Riya S.", amountPaise = 25_00L, direction = OwedDirection.OWED_TO_ME, note = "Coffee", originalAmountPaise = 25_00L)
        )

        // Unequal person cannot be squared off
        val unequalAttempt = runCatching { env.repository.squareOffPersonBalances("riya s.") }
        assertTrue(unequalAttempt.exceptionOrNull() is IllegalArgumentException)

        // Equal multi-entry person squares off cleanly with zero bank movement
        val settledCount = env.repository.squareOffPersonBalances("yash m.")
        assertEquals(3, settledCount)

        val allOwed = env.owedDao.observeAll().first().associateBy { it.id }
        assertEquals(0L, allOwed.getValue(yash1).amountPaise)
        assertEquals(60_00L, allOwed.getValue(yash1).repaidAmountPaise)
        assertEquals(0L, allOwed.getValue(yash2).amountPaise)
        assertEquals(40_00L, allOwed.getValue(yash2).repaidAmountPaise)
        assertEquals(0L, allOwed.getValue(yash3).amountPaise)
        assertEquals(100_00L, allOwed.getValue(yash3).repaidAmountPaise)
        assertEquals(0L, allOwed.getValue(yashSettled).amountPaise)
        assertEquals(50_00L, allOwed.getValue(yashSettled).repaidAmountPaise)
        assertEquals(25_00L, allOwed.getValue(riyaOpen).amountPaise)

        // Zero bank transactions created and bank balance unchanged
        assertTrue(env.transactionsDao.observeAll().first().isEmpty())
        assertEquals(5_000_00L, env.accountsDao.getById(bankId)?.balancePaise)

        // Re-running after settlement rejects because no open equal balances remain
        val secondAttempt = runCatching { env.repository.squareOffPersonBalances("yash m.") }
        assertTrue(secondAttempt.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun testSliceFdMaturityRecalculatesCascadedDailyInterest() = runBlocking {
        val env = createTestEnvironment()
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                id = 1L,
                name = "Slice SFB - 7164",
                balancePaise = 10_000_00L, // ₹10,000
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 11, 15).toEpochDay()
            )
        )
        val fdId = env.fixedDepositsDao.insert(
            FixedDepositEntity(
                name = "Matured Slice FD",
                linkedAccountId = sliceId,
                principalPaise = 10_000_00L,
                interestRateBps = 700,
                startDateEpochDay = LocalDate.of(2026, 1, 1).toEpochDay(),
                maturityDateEpochDay = LocalDate.of(2026, 11, 17).toEpochDay(),
                maturityAmountPaise = 10_500_00L,
                status = FixedDepositStatus.ACTIVE,
                isExisting = true
            )
        )
        val day17 = LocalDate.of(2026, 11, 17).toEpochDay()
        env.repository.processDueSavingsInterest(LocalDate.of(2026, 11, 19))
        val day17BeforeMaturity = env.transactionsDao.observeAll().first()
            .single { it.description == "Interest for 17-Nov-2026" }.amountPaise
        assertEquals(151L, day17BeforeMaturity)

        env.repository.matureFixedDeposit(fdId, day17)
        env.repository.recalculateSliceInterestFrom(sliceId, day17, LocalDate.of(2026, 11, 19))

        // After ₹10,500 FD maturity inflow on Nov 17, EOD on Nov 17 becomes ₹20,501.51 -> 309p
        val day17AfterMaturity = env.transactionsDao.observeAll().first()
            .single { it.description == "Interest for 17-Nov-2026" }.amountPaise
        assertEquals(309L, day17AfterMaturity)
    }

    @Test
    fun testSliceCatchUpCompoundingAndIdempotencyAcrossMay8And9Boundary() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                name = "Slice SFB",
                bank = "Slice Small Finance Bank",
                balancePaise = 4553_57L,
                interestRateBps = 525,
                interestRateSchedule = SavingsInterestCalculator.defaultSliceRateScheduleSerialized(),
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = LocalDate.of(2026, 5, 7).toEpochDay()
            )
        )

        val postedFirst = repo.processDueSavingsInterest(LocalDate.of(2026, 5, 10))
        assertEquals(2, postedFirst)

        val txs = env.transactionsDao.observeAll().first()
            .filter { it.accountId == sliceId }
            .sortedBy { it.dateEpochDay }
        assertEquals(2, txs.size)
        assertEquals("Interest for 08-May-2026", txs[0].description)
        assertEquals(LocalDate.of(2026, 5, 9).toEpochDay(), txs[0].dateEpochDay)
        assertEquals(65L, txs[0].amountPaise)

        // Day 8's Rs 0.65 credited on May 9 pushes EOD(May 9) to Rs 4,554.22 -> Rs 0.66
        assertEquals("Interest for 09-May-2026", txs[1].description)
        assertEquals(LocalDate.of(2026, 5, 10).toEpochDay(), txs[1].dateEpochDay)
        assertEquals(66L, txs[1].amountPaise)

        val updatedAccount = env.accountsDao.getById(sliceId)!!
        assertEquals(4554_88L, updatedAccount.balancePaise)

        val postedSecond = repo.processDueSavingsInterest(LocalDate.of(2026, 5, 10))
        assertEquals(0, postedSecond)
        assertEquals(2, env.transactionsDao.observeAll().first().count { it.accountId == sliceId })
    }

    @Test
    fun testSliceStrictEodExcludesDayPlusOneTransactionsDuringCatchUp() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val otherCatId = env.categoriesDao.insert(CategoryEntity(name = "Salary", isIncomeCategory = true))
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                name = "Slice SFB",
                bank = "Slice Small Finance Bank",
                balancePaise = 10531_32L,
                interestRateBps = 550,
                interestRateSchedule = SavingsInterestCalculator.defaultSliceRateScheduleSerialized(),
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = LocalDate.of(2026, 11, 25).toEpochDay()
            )
        )
        // Deposit dated T+1 (27 Nov 2026) already present when batch runs on 27 Nov 2026
        env.transactionsDao.insert(
            TransactionEntity(
                dateEpochDay = LocalDate.of(2026, 11, 27).toEpochDay(),
                description = "UPI Deposit on Batch Day",
                amountPaise = 10000_00L,
                categoryId = otherCatId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )

        val posted = repo.processDueSavingsInterest(LocalDate.of(2026, 11, 27))
        assertEquals(1, posted)

        val interestTx = env.transactionsDao.observeAll().first()
            .single { it.accountId == sliceId && it.description == "Interest for 26-Nov-2026" }
        // Computed strictly on EOD(26 Nov) = Rs 531.32 @ 5.50% -> Rs 0.08 (excludes 27 Nov Rs 10,000)
        assertEquals(8L, interestTx.amountPaise)
        assertEquals(LocalDate.of(2026, 11, 27).toEpochDay(), interestTx.dateEpochDay)
        assertEquals(10531_40L, env.accountsDao.getById(sliceId)!!.balancePaise)
    }

    @Test
    fun testSliceSubPaisaAndNegativeBalancesSkipPosting() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val lowBalId = env.accountsDao.insert(
            AccountEntity(
                name = "Slice SFB Low",
                bank = "Slice Small Finance Bank",
                balancePaise = 52L,
                interestRateBps = 525,
                interestRateSchedule = SavingsInterestCalculator.defaultSliceRateScheduleSerialized(),
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = LocalDate.of(2026, 7, 29).toEpochDay()
            )
        )
        val negBalId = env.accountsDao.insert(
            AccountEntity(
                name = "Slice SFB Neg",
                bank = "Slice Small Finance Bank",
                balancePaise = -500_00L,
                interestRateBps = 525,
                interestRateSchedule = SavingsInterestCalculator.defaultSliceRateScheduleSerialized(),
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = LocalDate.of(2026, 7, 29).toEpochDay()
            )
        )

        val posted = repo.processDueSavingsInterest(LocalDate.of(2026, 7, 31))
        assertEquals(0, posted)
        assertTrue(env.transactionsDao.observeAll().first().isEmpty())
        assertEquals(52L, env.accountsDao.getById(lowBalId)!!.balancePaise)
        assertEquals(-500_00L, env.accountsDao.getById(negBalId)!!.balancePaise)
    }

    @Test
    fun testSliceInterestInheritsInterestCategoryRecordAsIncomeSetting() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val interestCatId = env.categoriesDao.insert(
            CategoryEntity(name = "Interest", isIncomeCategory = true, recordAsIncome = false)
        )
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                name = "Slice SFB",
                bank = "Slice Small Finance Bank",
                balancePaise = 16702_00L,
                interestRateBps = 525,
                interestRateSchedule = SavingsInterestCalculator.defaultSliceRateScheduleSerialized(),
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = LocalDate.of(2026, 4, 3).toEpochDay()
            )
        )

        val posted = repo.processDueSavingsInterest(LocalDate.of(2026, 4, 5))
        assertEquals(1, posted)
        val tx = env.transactionsDao.observeAll().first().single { it.accountId == sliceId }
        assertEquals("Interest for 04-Apr-2026", tx.description)
        assertEquals(240L, tx.amountPaise)
        assertEquals(interestCatId, tx.categoryId)
        assertEquals(TransactionType.INCOME, tx.type)
        assertFalse(tx.recordAsIncome)
    }

    @Test
    fun testUpdateSharedExpensePreservesOwedRepaymentHistoryAndSkipsAutomatedInterestLoop() = runBlocking {
        val env = createTestEnvironment()
        val repo = env.repository
        val accId = env.accountsDao.insert(AccountEntity(name = "Main Bank", balancePaise = 100_000L))
        val cat1 = env.categoriesDao.insert(CategoryEntity(name = "Food", isIncomeCategory = false))
        val cat2 = env.categoriesDao.insert(CategoryEntity(name = "Entertainment", isIncomeCategory = false))
        val interestCat = env.categoriesDao.insert(CategoryEntity(name = "Interest", isIncomeCategory = true, recordAsIncome = false))

        val splitJson = SharedExpenseHelper.serialize(
            SplitDetails(
                payer = "You",
                splitMethod = SplitMethod.EQUAL,
                participants = listOf("You", "Aryan"),
                shares = mapOf("You" to 50_000L, "Aryan" to 50_000L)
            )
        )
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = LocalDate.of(2026, 4, 10).toEpochDay(),
                description = "Dinner",
                amountPaise = 100_000L,
                categoryId = cat1,
                accountId = accId,
                type = TransactionType.EXPENSE,
                isShared = true,
                mySharePaise = 50_000L,
                sharedWith = "Aryan",
                splitDetails = splitJson
            )
        )

        // Record partial repayment of ₹200 (20_000L) by Aryan
        val owedBefore = env.owedDao.getBySourceTransactionId(txId).single()
        repo.settleOwed(owedBefore.id, 20_000L, accId, LocalDate.of(2026, 4, 11).toEpochDay(), "Part pay")
        val settledRow = env.owedDao.getBySourceTransactionId(txId).single()
        assertEquals(20_000L, settledRow.repaidAmountPaise)
        assertEquals(30_000L, settledRow.amountPaise)

        // User edits category/description without changing split
        val originalTx = env.transactionsDao.getById(txId)!!
        repo.updateTransaction(originalTx.copy(categoryId = cat2, description = "Team Dinner"))

        val preservedRow = env.owedDao.getBySourceTransactionId(txId).single()
        assertEquals(20_000L, preservedRow.repaidAmountPaise)
        assertEquals(30_000L, preservedRow.amountPaise)
        assertEquals(50_000L, preservedRow.originalAmountPaise)
        assertEquals("Team Dinner", preservedRow.note)

        // Updating an automated interest transaction must not trigger Slice interest recalculation
        val sliceId = env.accountsDao.insert(
            AccountEntity(
                name = "Slice SFB",
                bank = "Slice Small Finance Bank",
                balancePaise = 1_000_000L,
                interestRateBps = 525,
                interestRateSchedule = SavingsInterestCalculator.defaultSliceRateScheduleSerialized(),
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = LocalDate.of(2026, 4, 10).toEpochDay()
            )
        )
        val intTxId = env.transactionsDao.insert(
            TransactionEntity(
                dateEpochDay = LocalDate.of(2026, 4, 11).toEpochDay(),
                description = "Interest for 10-Apr-2026",
                amountPaise = 150L,
                categoryId = interestCat,
                accountId = sliceId,
                type = TransactionType.INCOME,
                recordAsIncome = false
            )
        )
        val intTx = env.transactionsDao.getById(intTxId)!!
        repo.updateTransaction(intTx.copy(amountPaise = 200L))
        assertEquals(200L, env.transactionsDao.getById(intTxId)!!.amountPaise)
    }

    @Test
    fun testPayCardAndDeleteTransferRemovesCardPaymentRecord() = runBlocking {
        val env = createTestEnvironment()
        val sourceId = env.accountsDao.insert(
            AccountEntity(name = "HDFC Savings", balancePaise = 50_000_00L, isCreditCard = false)
        )
        val cardId = env.accountsDao.insert(
            AccountEntity(name = "Coral Card", balancePaise = 12_000_00L, isCreditCard = true)
        )
        val payEpoch = LocalDate.of(2026, 11, 15).toEpochDay()

        env.repository.payCard(cardId = cardId, sourceId = sourceId, amountPaise = 5_000_00L, dateEpochDay = payEpoch)
        assertEquals(1, env.cardPaymentsDao.observeAll().first().size)
        assertEquals(45_000_00L, env.accountsDao.getById(sourceId)!!.balancePaise)
        assertEquals(7_000_00L, env.accountsDao.getById(cardId)!!.balancePaise)

        val transferTx = env.transactionsDao.observeAll().first().single()
        env.repository.deleteTransaction(transferTx.id)

        assertTrue("Deleting card payment transfer must remove matching CardPaymentEntity", env.cardPaymentsDao.observeAll().first().isEmpty())
        assertEquals(50_000_00L, env.accountsDao.getById(sourceId)!!.balancePaise)
        assertEquals(12_000_00L, env.accountsDao.getById(cardId)!!.balancePaise)
    }

    @Test
    fun testEditCardPaymentSyncsAndDeletesCardPaymentRecord() = runBlocking {
        val env = createTestEnvironment()
        val hdfcId = env.accountsDao.insert(AccountEntity(name = "HDFC Savings", balancePaise = 50_000_00L, isCreditCard = false))
        val sbiId = env.accountsDao.insert(AccountEntity(name = "SBI Savings", balancePaise = 40_000_00L, isCreditCard = false))
        val coralCardId = env.accountsDao.insert(AccountEntity(name = "Coral Card", balancePaise = 12_000_00L, isCreditCard = true))
        val day1 = LocalDate.of(2026, 11, 10).toEpochDay()
        val day2 = LocalDate.of(2026, 11, 12).toEpochDay()

        env.repository.payCard(cardId = coralCardId, sourceId = hdfcId, amountPaise = 5_000_00L, dateEpochDay = day1)
        val initialTx = env.transactionsDao.observeAll().first().single()
        val initialCp = env.cardPaymentsDao.getByTransactionId(initialTx.id)!!
        assertEquals(5_000_00L, initialCp.amountPaise)

        // Edit amount, date, and source bank -> CardPaymentEntity must stay synced
        env.repository.updateTransaction(
            initialTx.copy(amountPaise = 7_500_00L, dateEpochDay = day2, accountId = sbiId)
        )
        val syncedCp = env.cardPaymentsDao.getByTransactionId(initialTx.id)!!
        assertEquals(7_500_00L, syncedCp.amountPaise)
        assertEquals(day2, syncedCp.dateEpochDay)
        assertEquals(sbiId, syncedCp.sourceAccountId)
        assertEquals(coralCardId, syncedCp.cardAccountId)
        assertEquals(50_000_00L, env.accountsDao.getById(hdfcId)!!.balancePaise)
        assertEquals(32_500_00L, env.accountsDao.getById(sbiId)!!.balancePaise)
        assertEquals(4_500_00L, env.accountsDao.getById(coralCardId)!!.balancePaise)

        // Retarget transfer to non-card destination (HDFC Savings) -> obsolete CardPaymentEntity deleted
        val editedTransfer = env.transactionsDao.getById(initialTx.id)!!
        env.repository.updateTransaction(editedTransfer.copy(destinationAccountId = hdfcId))
        assertNull(env.cardPaymentsDao.getByTransactionId(initialTx.id))
        assertTrue(env.cardPaymentsDao.observeAll().first().isEmpty())
    }

    @Test
    fun testSettlePersonNetKeepsBalanceLinkAndValidCarryOverAuditInvariant() = runBlocking {
        val env = createTestEnvironment()
        val today = LocalDate.of(2026, 11, 28)
        val bankId = env.accountsDao.insert(AccountEntity(name = "HDFC", balancePaise = 50_000_00L))
        // Open OwedEntity: Riya owes ₹100; plus an unlinked settlement row making net = ₹150 to trigger carry-over insertion
        env.owedDao.insert(
            OwedEntity(id = 1L, personName = "Riya", amountPaise = 10_000L, originalAmountPaise = 10_000L, direction = OwedDirection.OWED_TO_ME)
        )
        env.owedDao.insert(
            OwedEntity(id = 2L, personName = "Riya", amountPaise = 5_000L, originalAmountPaise = 5_000L, repaidAmountPaise = 0L, direction = OwedDirection.I_OWE, isSettlement = true)
        )

        val settlementTxId = env.repository.settlePersonNet("riya", 15_000L, bankId, today.toEpochDay())
        val settlementTx = env.transactionsDao.getById(settlementTxId)!!
        assertTrue(settlementTx.isExcludedFromCalculations)
        assertTrue(settlementTx.keepInAccountBalance)
        assertEquals(50_150_00L, env.accountsDao.getById(bankId)!!.balancePaise)

        // Carry-over OwedEntity row must obey amount + repaid == original with amountPaise == 0L
        val carryOverRow = env.owedDao.observeAll().first().first { it.isSettlement && it.direction == OwedDirection.OWED_TO_ME }
        assertEquals(0L, carryOverRow.amountPaise)
        assertEquals(5_000L, carryOverRow.repaidAmountPaise)
        assertEquals(5_000L, carryOverRow.originalAmountPaise)

        // Editing settlement amount updates balance cleanly and auditDataHealth stays healthy
        env.repository.updateTransaction(settlementTx.copy(amountPaise = 20_000L))
        assertEquals(50_200_00L, env.accountsDao.getById(bankId)!!.balancePaise)
        val healthAfterEdit = env.repository.auditDataHealth(today)
        assertTrue("Data health must stay healthy after settlePersonNet edit: $healthAfterEdit", healthAfterEdit.isHealthy)

        // Deleting settlement reverts bank balance cleanly back to initial ₹50,000
        env.repository.deleteTransaction(settlementTxId)
        assertEquals(50_000_00L, env.accountsDao.getById(bankId)!!.balancePaise)
    }

    @Test
    fun testFixedDepositPrincipalReconcilesInDataHealthWithoutSyntheticTransactions() = runBlocking {
        val env = createTestEnvironment()
        val today = LocalDate.of(2026, 11, 28)
        val salaryCat = env.categoriesDao.insert(CategoryEntity(name = "Salary", isIncomeCategory = true, recordAsIncome = true))
        val bankId = env.accountsDao.insert(AccountEntity(name = "HDFC Bank", balancePaise = 10_000_00L)) // True opening = ₹10,000

        // Salary +₹60,000 -> bank becomes ₹70,000
        env.repository.addTransaction(
            TransactionEntity(
                dateEpochDay = today.minusDays(5).toEpochDay(),
                description = "Salary",
                amountPaise = 60_000_00L,
                categoryId = salaryCat,
                accountId = bankId,
                type = TransactionType.INCOME,
            )
        )
        // Open ₹50,000 non-existing FD -> bank drops to ₹20,000 (< ledgerNet ₹60,000) without creating a tx
        env.repository.addFixedDeposit(
            name = "Tax Saver FD",
            linkedAccountId = bankId,
            principalPaise = 50_000_00L,
            interestRateBps = 700,
            startDateEpochDay = today.minusDays(2).toEpochDay(),
            maturityDateEpochDay = today.plusDays(365).toEpochDay(),
            maturityAmountPaise = 53_500_00L,
            isExisting = false,
        )
        assertEquals(1, env.transactionsDao.observeAll().first().size)
        assertEquals(20_000_00L, env.accountsDao.getById(bankId)!!.balancePaise)

        val auditWithActiveFd = env.repository.auditDataHealth(today)
        assertTrue("Active FD must not trigger false negative-opening anomaly", auditWithActiveFd.isHealthy)
        assertEquals(10_000_00L, auditWithActiveFd.balanceAudits.single().impliedOpeningPaise)

        // Existing FD maturing credits ₹10,000 principal + ₹700 interest -> impliedOpening still equals ₹10,000
        val existingFdId = env.repository.addFixedDeposit(
            name = "Old Existing FD",
            linkedAccountId = bankId,
            principalPaise = 10_000_00L,
            interestRateBps = 700,
            startDateEpochDay = today.minusDays(365).toEpochDay(),
            maturityDateEpochDay = today.toEpochDay(),
            maturityAmountPaise = 10_700_00L,
            isExisting = true,
        )
        env.repository.matureFixedDeposit(existingFdId, today.toEpochDay())

        val auditAfterMaturedExisting = env.repository.auditDataHealth(today)
        assertTrue(auditAfterMaturedExisting.isHealthy)
        assertEquals(10_000_00L, auditAfterMaturedExisting.balanceAudits.single().impliedOpeningPaise)
    }

    @Test
    fun testProcessDueSavingsInterest_quarterlyCatchUpMatchesSequentialPeriods() = runBlocking {
        val lastPosting = LocalDate.of(2025, 12, 31).toEpochDay()
        val depositDay = LocalDate.of(2026, 2, 15).toEpochDay()

        val batchEnv = createTestEnvironment()
        val batchCat = batchEnv.categoriesDao.insert(CategoryEntity(name = "Income", isIncomeCategory = true))
        val batchAccId = batchEnv.accountsDao.insert(
            AccountEntity(
                name = "HDFC Savings",
                bank = "HDFC Bank",
                balancePaise = 1_500_000L,
                interestRateBps = 350,
                interestCreditFrequency = InterestCreditFrequency.QUARTERLY.name,
                lastInterestPostingEpochDay = lastPosting,
            )
        )
        batchEnv.transactionsDao.insert(
            TransactionEntity(
                dateEpochDay = depositDay,
                description = "Bonus",
                amountPaise = 500_000L,
                categoryId = batchCat,
                accountId = batchAccId,
                type = TransactionType.INCOME,
            )
        )

        val stepEnv = createTestEnvironment()
        val stepCat = stepEnv.categoriesDao.insert(CategoryEntity(name = "Income", isIncomeCategory = true))
        val stepAccId = stepEnv.accountsDao.insert(
            AccountEntity(
                name = "HDFC Savings",
                bank = "HDFC Bank",
                balancePaise = 1_500_000L,
                interestRateBps = 350,
                interestCreditFrequency = InterestCreditFrequency.QUARTERLY.name,
                lastInterestPostingEpochDay = lastPosting,
            )
        )
        stepEnv.transactionsDao.insert(
            TransactionEntity(
                dateEpochDay = depositDay,
                description = "Bonus",
                amountPaise = 500_000L,
                categoryId = stepCat,
                accountId = stepAccId,
                type = TransactionType.INCOME,
            )
        )

        val batchPosted = batchEnv.repository.processDueSavingsInterest(LocalDate.of(2026, 7, 1))
        val q1Posted = stepEnv.repository.processDueSavingsInterest(LocalDate.of(2026, 4, 1))
        val q2Posted = stepEnv.repository.processDueSavingsInterest(LocalDate.of(2026, 7, 1))

        assertEquals(2, batchPosted)
        assertEquals(1, q1Posted)
        assertEquals(1, q2Posted)
        assertEquals(stepEnv.accountsDao.getById(stepAccId)!!.balancePaise, batchEnv.accountsDao.getById(batchAccId)!!.balancePaise)
        assertEquals(
            stepEnv.accountsDao.getById(stepAccId)!!.lastInterestPostingEpochDay,
            batchEnv.accountsDao.getById(batchAccId)!!.lastInterestPostingEpochDay
        )
        assertEquals(
            stepEnv.transactionsDao.observeAll().first().filter { it.description.startsWith("Interest") }.map { it.amountPaise },
            batchEnv.transactionsDao.observeAll().first().filter { it.description.startsWith("Interest") }.map { it.amountPaise }
        )
    }

    // =========================================================================
    // IN-MEMORY TEST ENVIRONMENT SETUP
    // =========================================================================

    private class TestEnvironment(
        val accountsDao: InMemoryAccountDao,
        val transactionsDao: InMemoryTransactionDao,
        val categoriesDao: InMemoryCategoryDao,
        val owedDao: InMemoryOwedDao,
        val loansDao: InMemoryLoanDao,
        val budgetsDao: InMemoryBudgetDao,
        val fixedDepositsDao: InMemoryFixedDepositDao,
        val recurringTransactionsDao: InMemoryRecurringTransactionDao,
        val cardPaymentsDao: InMemoryCardPaymentDao,
        val database: SpendTrackDatabase,
        val repository: FinanceRepository
    )

    private fun createTestEnvironment(): TestEnvironment {
        val accountsList = mutableListOf<AccountEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val loansList = mutableListOf<LoanEntity>()
        val budgetsList = mutableListOf<BudgetEntity>()
        val fixedDepositsList = mutableListOf<FixedDepositEntity>()
        val recurringTransactionsList = mutableListOf<RecurringTransactionEntity>()
        val recurringOccurrencesList = mutableListOf<RecurringOccurrenceEntity>()
        val cardPaymentsList = mutableListOf<CardPaymentEntity>()

        val accountsDao = InMemoryAccountDao(accountsList, transactionsList, fixedDepositsList, recurringTransactionsList)
        val transactionsDao = InMemoryTransactionDao(transactionsList)
        val categoriesDao = InMemoryCategoryDao(categoriesList, transactionsList, budgetsList, recurringTransactionsList)
        val owedDao = InMemoryOwedDao(owedList)
        val loansDao = InMemoryLoanDao(loansList)
        val budgetsDao = InMemoryBudgetDao(budgetsList)
        val fixedDepositsDao = InMemoryFixedDepositDao(fixedDepositsList)
        val recurringDao = InMemoryRecurringTransactionDao(recurringTransactionsList)
        val recurringOccurrencesDao = InMemoryRecurringOccurrenceDao(recurringOccurrencesList)
        val cardPaymentsDao = InMemoryCardPaymentDao(cardPaymentsList)
        val peopleDao = InMemoryPersonDao()
        val importHistoryList = mutableListOf<com.spendtrack.app.data.local.ImportHistoryEntity>()
        val importHistoryDao = object : com.spendtrack.app.data.local.ImportHistoryDao {
            override suspend fun insert(history: com.spendtrack.app.data.local.ImportHistoryEntity): Long = 1L
            override suspend fun insertAll(entities: List<com.spendtrack.app.data.local.ImportHistoryEntity>) { importHistoryList.addAll(entities) }
            override suspend fun getAll(): List<com.spendtrack.app.data.local.ImportHistoryEntity> = importHistoryList.toList()
            override suspend fun getByFileHash(hash: String): com.spendtrack.app.data.local.ImportHistoryEntity? = null
            override suspend fun clear() { importHistoryList.clear() }
        }

        val dummyDb = java.lang.reflect.Proxy.newProxyInstance(
            androidx.sqlite.db.SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "inTransaction" -> true
                "isOpen" -> true
                "isWriteAheadLoggingEnabled" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as androidx.sqlite.db.SupportSQLiteDatabase

        val dummyHelper = java.lang.reflect.Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java)
        ) { _, method, _ ->
            if (method.name == "getWritableDatabase" || method.name == "getReadableDatabase") dummyDb
            else null
        } as SupportSQLiteOpenHelper

        val mockDb = object : SpendTrackDatabase() {
            override val openHelper: SupportSQLiteOpenHelper = dummyHelper

            init {
                val directExecutor = java.util.concurrent.Executor { it.run() }
                androidx.room.RoomDatabase::class.java.declaredFields.forEach { f ->
                    f.isAccessible = true
                    when (f.name) {
                        "mAllowMainThreadQueries", "allowMainThreadQueries" -> runCatching { f.set(this, true) }
                        "mOpenHelper", "openHelper" -> runCatching { f.set(this, dummyHelper) }
                        "internalTransactionExecutor", "mTransactionExecutor", "transactionExecutor" -> runCatching { f.set(this, directExecutor) }
                        "internalQueryExecutor", "mQueryExecutor", "queryExecutor" -> runCatching { f.set(this, directExecutor) }
                    }
                }
            }

            override fun accounts(): AccountDao = accountsDao
            override fun transactions(): TransactionDao = transactionsDao
            override fun categories(): CategoryDao = categoriesDao
            override fun budgets(): BudgetDao = budgetsDao
            override fun loans(): LoanDao = loansDao
            override fun owed(): OwedDao = owedDao
            override fun cardPayments(): CardPaymentDao = cardPaymentsDao
            override fun fixedDeposits(): FixedDepositDao = fixedDepositsDao
            override fun recurringTransactions(): RecurringTransactionDao = recurringDao
            override fun recurringOccurrences(): RecurringOccurrenceDao = recurringOccurrencesDao
            override fun importHistory(): com.spendtrack.app.data.local.ImportHistoryDao = importHistoryDao
            override fun people(): PersonDao = peopleDao
            private inline fun <reified DAO : Any> emptyNotificationDaoProxy(): DAO =
                java.lang.reflect.Proxy.newProxyInstance(
                    DAO::class.java.classLoader,
                    arrayOf(DAO::class.java)
                ) { _, method, _ ->
                    when (method.name) {
                        "observeAll" -> flowOf(emptyList<Any>())
                        "getAll", "getByTransactionId", "getByOwedId", "getAllLinkedTransactionIds" -> emptyList<Any>()
                        else -> null
                    }
                } as DAO
            private val _pendingDao by lazy { emptyNotificationDaoProxy<PendingTransactionDao>() }
            private val _merchantRuleDao by lazy { emptyNotificationDaoProxy<MerchantRuleDao>() }
            private val _mutedRuleDao by lazy { emptyNotificationDaoProxy<MutedSenderRuleDao>() }
            private val _listenerEventDao by lazy { emptyNotificationDaoProxy<ListenerEventLogDao>() }
            private val _settlementAllocationsDao by lazy { emptyNotificationDaoProxy<SettlementAllocationDao>() }
            override fun settlementAllocations(): SettlementAllocationDao = _settlementAllocationsDao
            override fun pendingTransactions(): PendingTransactionDao = _pendingDao
            override fun merchantRules(): MerchantRuleDao = _merchantRuleDao
            override fun mutedSenderRules(): MutedSenderRuleDao = _mutedRuleDao
            override fun listenerEventLogs(): ListenerEventLogDao = _listenerEventDao
            override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = emptyNotificationDaoProxy()
            override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = emptyNotificationDaoProxy()

            override fun inTransaction(): Boolean = true
            override val isOpen: Boolean = true

            override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper {
                return dummyHelper
            }

            override fun createInvalidationTracker(): InvalidationTracker {
                return InvalidationTracker(this, emptyMap(), emptyMap(), "accounts")
            }

            override fun clearAllTables() {}
        }

        val repository = FinanceRepository(mockDb)

        return TestEnvironment(
            accountsDao,
            transactionsDao,
            categoriesDao,
            owedDao,
            loansDao,
            budgetsDao,
            fixedDepositsDao,
            recurringDao,
            cardPaymentsDao,
            mockDb,
            repository
        )
    }

    private class InMemoryCardPaymentDao(private val list: MutableList<CardPaymentEntity>) : CardPaymentDao {
        override fun observeAll(): Flow<List<CardPaymentEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: CardPaymentEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<CardPaymentEntity>) { list.addAll(entities) }
        override suspend fun update(entity: CardPaymentEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: CardPaymentEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun getById(id: Long): CardPaymentEntity? =
            list.firstOrNull { it.id == id }
        override suspend fun getByTransactionId(transactionId: Long): CardPaymentEntity? =
            list.firstOrNull { it.transactionId == transactionId }
        override suspend fun deleteById(id: Long): Int =
            if (list.removeAll { it.id == id }) 1 else 0
        override suspend fun deleteByTransactionId(transactionId: Long) {
            list.removeAll { it.transactionId == transactionId }
        }
        override suspend fun deleteMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) {
            list.removeAll { it.cardAccountId == cardId && it.sourceAccountId == sourceId && it.amountPaise == amountPaise && it.dateEpochDay == dateEpochDay }
        }
        override suspend fun clear() { list.clear() }
    }

    private class InMemoryAccountDao(
        private val list: MutableList<AccountEntity>,
        private val transactionsList: List<TransactionEntity>,
        private val fdsList: List<FixedDepositEntity>,
        private val recurringList: List<RecurringTransactionEntity>
    ) : AccountDao {
        override fun observeAll(): Flow<List<AccountEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: AccountEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<AccountEntity>) { list.addAll(entities) }
        override suspend fun update(entity: AccountEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: AccountEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun getById(id: Long): AccountEntity? = list.firstOrNull { it.id == id }
        override suspend fun transactionCount(accountId: Long): Int = transactionsList.count { it.accountId == accountId || it.destinationAccountId == accountId }
        override suspend fun recurringCount(accountId: Long): Int = recurringList.count { it.accountId == accountId }
    }

    private class InMemoryTransactionDao(private val list: MutableList<TransactionEntity>) : TransactionDao {
        private var nextId = 1L
        override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: TransactionEntity): Long {
            val maxExisting = list.maxOfOrNull { it.id } ?: 0L
            if (nextId <= maxExisting) nextId = maxExisting + 1L
            val id = if (entity.id == 0L) nextId++ else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<TransactionEntity>) { list.addAll(entities) }
        override suspend fun update(entity: TransactionEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: TransactionEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun getById(id: Long): TransactionEntity? = list.firstOrNull { it.id == id }
        override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
            list.filter { it.originalExpenseId == originalExpenseId }
        override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> =
            flowOf(list.filter { it.dateEpochDay in startEpochDay..endEpochDay })
        override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
            list.filter { it.dateEpochDay in startEpochDay..endEpochDay }
        override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> =
            flowOf(list.sortedByDescending { it.dateEpochDay }.take(limit))
        override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
            list.filter { it.deletedAt == null && it.settlementGroupId == groupId }
        override suspend fun getSharedTransactions(): List<TransactionEntity> =
            list.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
        override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> =
            list.filter { it.deletedAt == null && it.id in ids }.map { TransactionEpochDay(it.id, it.dateEpochDay) }
        override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) {
            val updated = list.map { if (it.categoryId == categoryId) it.copy(recordAsIncome = recordAsIncome) else it }
            list.clear()
            list.addAll(updated)
        }
    }

    private class InMemoryCategoryDao(
        private val list: MutableList<CategoryEntity>,
        private val txList: List<TransactionEntity>,
        private val budgetList: List<BudgetEntity>,
        private val recurringList: List<RecurringTransactionEntity>
    ) : CategoryDao {
        override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(list.toList())
        override suspend fun count(): Int = list.size
        override suspend fun insert(entity: CategoryEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<CategoryEntity>) { list.addAll(entities) }
        override suspend fun update(entity: CategoryEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: CategoryEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun transactionCount(categoryId: Long): Int = txList.count { it.categoryId == categoryId }
        override suspend fun budgetCount(categoryId: Long): Int = budgetList.count { it.categoryId == categoryId }
        override suspend fun recurringCount(categoryId: Long): Int = recurringList.count { it.categoryId == categoryId }
        override suspend fun getById(id: Long): CategoryEntity? = list.firstOrNull { it.id == id }
        override suspend fun getByName(name: String): CategoryEntity? = list.firstOrNull { it.name.equals(name, ignoreCase = true) }
        override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
            list.firstOrNull {
                it.deletedAt == null && it.name.trim().equals(name.trim(), ignoreCase = true) && it.isIncomeCategory == isIncomeCategory
            }
    }

    private class InMemoryOwedDao(private val list: MutableList<OwedEntity>) : OwedDao {
        override fun observeAll(): Flow<List<OwedEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: OwedEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<OwedEntity>) { list.addAll(entities) }
        override suspend fun update(entity: OwedEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: OwedEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun deleteForTransaction(transactionId: Long) {
            list.removeAll { it.sourceTransactionId == transactionId }
        }
        override suspend fun getById(id: Long): OwedEntity? = list.firstOrNull { it.id == id }
        override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> =
            list.filter { it.sourceTransactionId == transactionId }
        override suspend fun getByPerson(personName: String): List<OwedEntity> =
            list.filter { it.personName.equals(personName, ignoreCase = true) }
        override suspend fun getAll(): List<OwedEntity> = list.filter { it.deletedAt == null }
        override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
            list.filter { it.deletedAt == null && it.personName.replace(" ", "").lowercase() == compactName }
        override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? =
            list.firstOrNull { it.linkedTransactionId == transactionId }
        override suspend fun deleteByLinkedTransactionId(transactionId: Long) {
            list.removeAll { it.linkedTransactionId == transactionId }
        }
        override suspend fun getAllLinkedTransactionIds(): List<Long> =
            list.mapNotNull { it.linkedTransactionId }
    }

    private class InMemoryLoanDao(private val list: MutableList<LoanEntity>) : LoanDao {
        override fun observeAll(): Flow<List<LoanEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: LoanEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<LoanEntity>) { list.addAll(entities) }
        override suspend fun update(entity: LoanEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: LoanEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun getById(id: Long): LoanEntity? = list.firstOrNull { it.id == id }
    }

    private class InMemoryBudgetDao(private val list: MutableList<BudgetEntity>) : BudgetDao {
        override fun observeAll(): Flow<List<BudgetEntity>> = flowOf(list.toList())
        override suspend fun forMonth(monthKey: String): List<BudgetEntity> = list.filter { it.monthKey == monthKey }
        override suspend fun latestMonthBefore(monthKey: String): String? = null
        override suspend fun find(categoryId: Long, monthKey: String): BudgetEntity? =
            list.firstOrNull { it.categoryId == categoryId && it.monthKey == monthKey }
        override suspend fun insert(entity: BudgetEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<BudgetEntity>) { list.addAll(entities) }
        override suspend fun update(entity: BudgetEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: BudgetEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
    }

    private class InMemoryFixedDepositDao(private val list: MutableList<FixedDepositEntity>) : FixedDepositDao {
        override fun observeAll(): Flow<List<FixedDepositEntity>> = flowOf(list.toList())
        override suspend fun getById(id: Long): FixedDepositEntity? = list.firstOrNull { it.id == id }
        override suspend fun getDueActiveDeposits(todayEpochDay: Long): List<FixedDepositEntity> =
            list.filter { it.status == FixedDepositStatus.ACTIVE && it.maturityDateEpochDay <= todayEpochDay }
        override suspend fun insert(entity: FixedDepositEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<FixedDepositEntity>) { list.addAll(entities) }
        override suspend fun update(entity: FixedDepositEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: FixedDepositEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun activeCountForAccount(accountId: Long): Int =
            list.count { it.linkedAccountId == accountId && it.status == FixedDepositStatus.ACTIVE }
    }

    private class InMemoryRecurringTransactionDao(private val list: MutableList<RecurringTransactionEntity>) : RecurringTransactionDao {
        override fun observeAll(): Flow<List<RecurringTransactionEntity>> = flowOf(list.toList())
        override suspend fun getById(id: Long): RecurringTransactionEntity? = list.firstOrNull { it.id == id }
        override suspend fun getDueSchedules(todayEpochDay: Long): List<RecurringTransactionEntity> =
            list.filter { it.isEnabled && it.nextOccurrenceEpochDay <= todayEpochDay }
        override suspend fun activeCount(): Int = list.count { it.isEnabled }
        override suspend fun getSharedSchedules(): List<RecurringTransactionEntity> =
            list.filter { it.deletedAt == null && (it.isShared || it.sharedWith.isNotBlank()) }
        override suspend fun insert(entity: RecurringTransactionEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<RecurringTransactionEntity>) { list.addAll(entities) }
        override suspend fun update(entity: RecurringTransactionEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: RecurringTransactionEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
    }

    private class InMemoryRecurringOccurrenceDao(private val list: MutableList<RecurringOccurrenceEntity>) : RecurringOccurrenceDao {
        override suspend fun hasOccurrence(scheduleId: Long, occurrenceEpochDay: Long): Boolean =
            list.any { it.scheduleId == scheduleId && it.occurrenceEpochDay == occurrenceEpochDay }
        override suspend fun insert(entity: RecurringOccurrenceEntity): Long {
            val id = if (entity.id == 0L) (list.size + 1).toLong() else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<RecurringOccurrenceEntity>) { list.addAll(entities) }
        override suspend fun update(entity: RecurringOccurrenceEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: RecurringOccurrenceEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun forSchedule(scheduleId: Long): List<RecurringOccurrenceEntity> =
            list.filter { it.scheduleId == scheduleId }
        override suspend fun getAll(): List<RecurringOccurrenceEntity> = list.toList()
        override suspend fun getByTransactionId(transactionId: Long): List<RecurringOccurrenceEntity> =
            list.filter { it.transactionId == transactionId }
        override suspend fun deleteByTransactionId(transactionId: Long) {
            list.removeAll { it.transactionId == transactionId }
        }
        override suspend fun deleteForSchedule(scheduleId: Long) {
            list.removeAll { it.scheduleId == scheduleId }
        }
        override suspend fun clear() { list.clear() }
    }
}
