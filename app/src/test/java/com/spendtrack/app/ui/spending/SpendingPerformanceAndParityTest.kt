package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.WalletEffect
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.charts.CategorySplitSide
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import com.spendtrack.app.ui.computeDailySpendingSeries
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException

class SpendingPerformanceAndParityTest {

    private val today = LocalDate.of(2026, 12, 18)
    private val todayEpoch = today.toEpochDay()

    private val categories = listOf(
        CategoryEntity(id = 1L, name = "Food & Dining", isIncomeCategory = false),
        CategoryEntity(id = 2L, name = "Groceries", isIncomeCategory = false),
        CategoryEntity(id = 3L, name = "Rent & Housing", isIncomeCategory = false),
        CategoryEntity(id = 4L, name = "Salary", isIncomeCategory = true, recordAsIncome = true),
        CategoryEntity(id = 5L, name = "Cashback", isIncomeCategory = true, recordAsIncome = true),
        CategoryEntity(id = 6L, name = "Non-Income Reimburse", isIncomeCategory = true, recordAsIncome = false),
    )

    private val accounts = listOf(
        TestFixtures.account(id = 1L, name = "HDFC Bank", isCreditCard = false),
        TestFixtures.account(id = 2L, name = "ICICI Coral", isCreditCard = true),
    )

    private fun buildParityDataset() = listOf(
        // This week + this month expenses
        TestFixtures.tx(id = 1L, dateEpochDay = todayEpoch, description = "Lunch", amountPaise = 45_000L, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
        // Shared expense uses mySharePaise for financial attribution
        TestFixtures.tx(id = 2L, dateEpochDay = todayEpoch, description = "Team Dinner", amountPaise = 200_000L, isShared = true, mySharePaise = 50_000L, categoryId = 1L, accountId = 2L, type = TransactionType.EXPENSE),
        // Earlier this month (outside current week if mid-month, still inside Dec 2026)
        TestFixtures.tx(id = 3L, dateEpochDay = LocalDate.of(2026, 12, 2).toEpochDay(), description = "Fresh Produce", amountPaise = 82_550L, categoryId = 2L, accountId = 1L, type = TransactionType.EXPENSE),
        // Archived / missing category falls back to Other (-1L)
        TestFixtures.tx(id = 4L, dateEpochDay = todayEpoch - 1L, description = "Legacy Expense", amountPaise = 12_000L, categoryId = 999L, accountId = 1L, type = TransactionType.EXPENSE),
        // Round-off entry
        TestFixtures.tx(id = 5L, dateEpochDay = todayEpoch, description = "Settlement Roundoff", amountPaise = 400L, categoryId = 1L, accountId = 0L, type = TransactionType.EXPENSE, isSettlementRoundoff = true, affectsWalletBalance = false),
        // Excluded entry (omitted from calculations & donut)
        TestFixtures.tx(id = 6L, dateEpochDay = todayEpoch, description = "Ignored Expense", amountPaise = 99_900L, categoryId = 3L, accountId = 1L, type = TransactionType.EXPENSE, isExcludedFromCalculations = true),
        // Previous month in current financial year (Nov 2026, FY 2026-27 starts Apr 2026)
        TestFixtures.tx(id = 7L, dateEpochDay = LocalDate.of(2026, 11, 10).toEpochDay(), description = "Monthly Rent", amountPaise = 1_800_000L, categoryId = 3L, accountId = 1L, type = TransactionType.EXPENSE),
        // Income: Salary & Cashback + non-income refund
        TestFixtures.tx(id = 8L, dateEpochDay = todayEpoch - 2L, description = "Dec Salary", amountPaise = 8_500_000L, categoryId = 4L, accountId = 1L, type = TransactionType.INCOME, recordAsIncome = true),
        TestFixtures.tx(id = 9L, dateEpochDay = todayEpoch, description = "Card Cashback", amountPaise = 25_000L, categoryId = 5L, accountId = 2L, type = TransactionType.INCOME, recordAsIncome = true),
        TestFixtures.tx(id = 10L, dateEpochDay = todayEpoch, description = "Split Reimbursement", amountPaise = 40_000L, categoryId = 6L, accountId = 1L, type = TransactionType.INCOME, recordAsIncome = false),
        // Transfer (excluded from expense/income donut & accounting total)
        TestFixtures.tx(id = 11L, dateEpochDay = todayEpoch, description = "Card Bill Transfer", amountPaise = 500_000L, categoryId = 1L, accountId = 1L, destinationAccountId = 2L, type = TransactionType.TRANSFER),
    )

    @Test
    fun financialParity_matchesOriginalCategoryDonutDataAcrossWeekMonthYear() {
        val txs = buildParityDataset()
        for (period in SpendingChartPeriod.entries) {
            for (includeRoundOffs in listOf(true, false)) {
                val expectedDonut = SpendingChartsCalculator.computeCategoryDonutData(
                    transactions = txs,
                    categories = categories,
                    period = period,
                    offset = 0,
                    today = today,
                    locale = Locale.ROOT,
                    includeRoundOffs = includeRoundOffs,
                )

                val expensePresentation = deriveSpendingPresentation(
                    filterState = SpendingFilterState(
                        kindMode = SpendingKindMode.EXPENSE,
                        period = SpendingPeriodFilter.ChartBucket(period, 0),
                        includeRoundOffs = includeRoundOffs,
                    ),
                    transactions = txs,
                    categories = categories,
                    accounts = accounts,
                    today = today,
                    locale = Locale.ROOT,
                )
                assertEquals(
                    "Expense total mismatch for $period includeRoundOffs=$includeRoundOffs",
                    expectedDonut.expenseTotalPaise,
                    expensePresentation.donutTotalPaise,
                )
                assertEquals(expectedDonut.expenseSplits.size, expensePresentation.donutSplits.size)
                expectedDonut.expenseSplits.zip(expensePresentation.donutSplits).forEach { (exp, act) ->
                    assertEquals(exp.categoryId, act.categoryId)
                    assertEquals(exp.amountPaise, act.amountPaise)
                    assertEquals(exp.transactionCount, act.transactionCount)
                    assertEquals(exp.percentage, act.percentage, 0.0001f)
                }

                val incomePresentation = deriveSpendingPresentation(
                    filterState = SpendingFilterState(
                        kindMode = SpendingKindMode.INCOME,
                        period = SpendingPeriodFilter.ChartBucket(period, 0),
                        includeRoundOffs = includeRoundOffs,
                    ),
                    transactions = txs,
                    categories = categories,
                    accounts = accounts,
                    today = today,
                    locale = Locale.ROOT,
                )
                assertEquals(
                    "Income total mismatch for $period includeRoundOffs=$includeRoundOffs",
                    expectedDonut.incomeTotalPaise,
                    incomePresentation.donutTotalPaise,
                )
                assertEquals(expectedDonut.incomeSplits, incomePresentation.donutSplits)
            }
        }
    }

    @Test
    fun categorySelection_preservesDonutDistributionAcrossRapidChangesAndEdgeCases() {
        val txs = buildParityDataset()
        val baseline = deriveSpendingPresentation(
            filterState = SpendingFilterState(
                kindMode = SpendingKindMode.EXPENSE,
                period = SpendingPeriodFilter.AllDates,
            ),
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
        )
        assertTrue(baseline.donutSplits.size >= 3)

        // Rapid slice switching keeps exact same donut splits and total
        for (slice in baseline.donutSplits) {
            val selected = deriveSpendingPresentation(
                filterState = baseline.filterState.copy(selectedCategoryId = slice.categoryId),
                transactions = txs,
                categories = categories,
                accounts = accounts,
                today = today,
            )
            assertEquals(baseline.donutSplits, selected.donutSplits)
            assertEquals(baseline.donutTotalPaise, selected.donutTotalPaise)
            assertTrue(selected.finalTransactions.isNotEmpty())
            assertTrue(selected.finalTransactions.all { it.type == TransactionType.EXPENSE })
        }

        // Archived / deleted category fallback (-1L) filters matching legacy expenses cleanly
        val fallbackSelected = deriveSpendingPresentation(
            filterState = baseline.filterState.copy(selectedCategoryId = -1L),
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
        )
        assertEquals(listOf(4L), fallbackSelected.finalTransactions.map { it.id })

        // Single-category & very large amounts (Rs. 100 Cr+ without integer overflow)
        val largeAmount = 1_000_000_000_00L // ₹100,00,00,000.00
        val singleLarge = listOf(
            TestFixtures.tx(id = 100L, dateEpochDay = todayEpoch, description = "Asset Buy", amountPaise = largeAmount, categoryId = 3L, accountId = 1L),
            TestFixtures.tx(id = 101L, dateEpochDay = todayEpoch, description = "Stamp Duty", amountPaise = largeAmount, categoryId = 3L, accountId = 1L),
        )
        val largeDerived = deriveSpendingPresentation(
            filterState = SpendingFilterState(period = SpendingPeriodFilter.AllDates),
            transactions = singleLarge,
            categories = categories,
            accounts = accounts,
            today = today,
        )
        assertEquals(2_000_000_000_00L, largeDerived.donutTotalPaise)
        assertEquals(1, largeDerived.donutSplits.size)
        assertEquals(100f, largeDerived.donutSplits.single().percentage, 0.0001f)
        assertEquals("₹2,00,00,00,000.00", formatIndianMoney(largeDerived.donutTotalPaise))

        // Empty dataset check
        val emptyDerived = deriveSpendingPresentation(
            filterState = SpendingFilterState(selectedCategoryId = 1L),
            transactions = emptyList(),
            categories = categories,
            accounts = accounts,
            isLoading = false,
            today = today,
        )
        assertTrue(emptyDerived.donutSplits.isEmpty())
        assertEquals(0L, emptyDerived.donutTotalPaise)
        assertNull(emptyDerived.resolvedCategoryId)
    }

    @Test
    fun largeDatasetPerformance_1000And5000Transactions() {
        val largeCategories = (1L..12L).map { idx ->
            CategoryEntity(id = idx, name = "Category $idx", isIncomeCategory = idx > 9L)
        }
        val largeAccounts = (1L..4L).map { idx ->
            TestFixtures.account(id = idx, name = "Account $idx", isCreditCard = idx >= 3L)
        }

        fun generateTransactions(count: Int): List<TransactionEntityAlias> = List(count) { i ->
            val type = when {
                i % 15 == 0 -> TransactionType.TRANSFER
                i % 5 == 0 -> TransactionType.INCOME
                else -> TransactionType.EXPENSE
            }
            val catId = when (type) {
                TransactionType.INCOME -> 10L + (i % 3)
                else -> 1L + (i % 9)
            }
            TestFixtures.tx(
                id = i.toLong() + 1L,
                dateEpochDay = todayEpoch - (i % 180),
                description = "Merchant #$i ${if (i % 7 == 0) "Swiggy" else "Store"}",
                amountPaise = ((i % 250) + 1) * 1_500L,
                categoryId = catId,
                accountId = 1L + (i % 4),
                destinationAccountId = if (type == TransactionType.TRANSFER) 2L else null,
                type = type,
                isExcludedFromCalculations = (i % 40 == 0),
                isSettlementRoundoff = (i % 50 == 0),
            )
        }

        fun measureScenario(label: String, count: Int, iterations: Int = 15) {
            val txs = generateTransactions(count)
            val baseFilter = SpendingFilterState(
                kindMode = SpendingKindMode.EXPENSE,
                period = SpendingPeriodFilter.AllDates,
            )
            val filteredState = SpendingFilterState(
                kindMode = SpendingKindMode.EXPENSE,
                period = SpendingPeriodFilter.Last30Days,
                selectedCategoryId = 2L,
                selectedAccountIds = setOf(1L, 3L),
                amountRange = TransactionAmountRange(10_000L, 2_50_000L),
                query = "Swiggy",
            )
            // Warmup
            repeat(3) {
                deriveSpendingPresentation(baseFilter, txs, largeCategories, largeAccounts, today = today)
                deriveSpendingPresentation(filteredState, txs, largeCategories, largeAccounts, today = today)
                buildSpendingPeriodOptions(baseFilter, txs, largeCategories, largeAccounts, today = today)
            }

            val deriveTimesNs = LongArray(iterations)
            val filterTimesNs = LongArray(iterations)
            val periodTimesNs = LongArray(iterations)
            for (iter in 0 until iterations) {
                val t0 = System.nanoTime()
                val res = deriveSpendingPresentation(baseFilter, txs, largeCategories, largeAccounts, today = today)
                val t1 = System.nanoTime()
                val resFiltered = deriveSpendingPresentation(filteredState, txs, largeCategories, largeAccounts, today = today)
                val t2 = System.nanoTime()
                val opts = buildSpendingPeriodOptions(baseFilter, txs, largeCategories, largeAccounts, today = today)
                val t3 = System.nanoTime()
                assertTrue(res.finalTransactions.isNotEmpty())
                assertTrue(resFiltered.finalTransactions.all { it.categoryId == 2L })
                assertTrue(opts.isNotEmpty())
                deriveTimesNs[iter] = t1 - t0
                filterTimesNs[iter] = t2 - t1
                periodTimesNs[iter] = t3 - t2
            }

            fun stats(samples: LongArray): String {
                val ms = samples.map { it / 1_000_000.0 }
                return "avg=%.2fms min=%.2fms max=%.2fms".format(Locale.ROOT, ms.average(), ms.min(), ms.max())
            }

            val deriveAvgMs = deriveTimesNs.average() / 1_000_000.0
            val filterAvgMs = filterTimesNs.average() / 1_000_000.0
            val periodAvgMs = periodTimesNs.average() / 1_000_000.0
            println("BENCH[$label n=$count]: derive=(${stats(deriveTimesNs)}) filtered=(${stats(filterTimesNs)}) periodOptions=(${stats(periodTimesNs)})")
            assertTrue("$label derive avg=${deriveAvgMs}ms exceeded 500ms", deriveAvgMs < 500.0)
            assertTrue("$label filtered avg=${filterAvgMs}ms exceeded 500ms", filterAvgMs < 500.0)
            assertTrue("$label periodOptions avg=${periodAvgMs}ms exceeded 500ms", periodAvgMs < 500.0)
        }

        measureScenario("MEDIUM", 1_000)
        measureScenario("LARGE", 5_000)
    }

    @Test
    fun preparedQueryMatcher_edgeCases_matchLegacySemantics() {
        val unicodeSplitJson =
            """{"payer":"An\u0061nd","participants":["An\u0061nd","Meera"],"shares":{"An\u0061nd":25000,"Meera":25000}}"""
        val edgeTxs = buildParityDataset() + listOf(
            TestFixtures.tx(
                id = 201L,
                dateEpochDay = todayEpoch,
                description = "Extreme Boundary",
                amountPaise = Long.MIN_VALUE,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            ),
            TestFixtures.tx(
                id = 202L,
                dateEpochDay = todayEpoch - 3L,
                description = "Group Trip",
                amountPaise = 50_000L,
                mySharePaise = 25_000L,
                isShared = true,
                splitDetails = unicodeSplitJson,
                categoryId = 1L,
                accountId = 0L,
                affectsWalletBalance = false,
                type = TransactionType.EXPENSE,
            ),
            TestFixtures.tx(
                id = 203L,
                dateEpochDay = todayEpoch - 5L,
                description = "Friend Loan",
                amountPaise = 123_456L,
                categoryId = 2L,
                accountId = -1L,
                affectsWalletBalance = false,
                isLoanRepayment = true,
                type = TransactionType.EXPENSE,
            ),
        )
        val catMap = categories.associateBy { it.id }
        val accMap = accounts.associateBy { it.id }
        val queries = listOf(
            "", "   ", "Anand", "Meera", "Non-cash", "non-ca", "cash",
            "825.50", "825", "82550", "250.00", "00450", "123456", "1234.56",
            Long.MIN_VALUE.toString(), "-92233720368547758",
            "2026-12-18", "18/12/2026", "18 Dec", "December", "Friday", "de",
            "round-off", "roundoff", "write-off", "shar", "loan", "repay", "expen", "trans",
        )

        for (rawQ in queries) {
            val matcher = PreparedTransactionQueryMatcher(
                rawQuery = rawQ,
                categoryById = catMap,
                accountById = accMap,
                nonCashOnZeroOrNonPositive = true,
            )
            val matcherEmptyAccounts = PreparedTransactionQueryMatcher(
                rawQuery = rawQ,
                categoryById = catMap,
                accountById = emptyMap(),
                nonCashOnZeroOrNonPositive = true,
            )
            for (tx in edgeTxs) {
                val expectedPopulated = transactionMatchesQueryWithMaps(tx, rawQ.trim(), catMap, accMap)
                assertEquals("Query '$rawQ' mismatch on tx#${tx.id}", expectedPopulated, matcher.matches(tx))

                val expectedEmptyAcc = transactionMatchesQueryWithMaps(tx, rawQ.trim(), catMap, emptyMap())
                assertEquals("Query '$rawQ' (empty accounts) mismatch on tx#${tx.id}", expectedEmptyAcc, matcherEmptyAccounts.matches(tx))
            }
        }
    }

    @Test
    fun primitiveAggregation_periodOptionsAndAccountCounts_matchBruteForce() {
        val mixedDays = listOf(-400L, -31L, -10L, -2L, 0L, -10L, -2L, -365L, 0L, -5L, -31L)
        val txs = (0 until 220).map { i ->
            val dayOffset = mixedDays[i % mixedDays.size]
            val isRound = i % 19 == 0
            TestFixtures.tx(
                id = i.toLong() + 1L,
                dateEpochDay = todayEpoch + dayOffset,
                description = "Tx $i",
                amountPaise = ((i % 40) + 1) * 1_000L,
                categoryId = 1L + (i % 6),
                accountId = if (isRound) 0L else 1L + (i % 2),
                destinationAccountId = if (i % 13 == 0) 2L else null,
                type = when {
                    i % 13 == 0 -> TransactionType.TRANSFER
                    i % 4 == 0 -> TransactionType.INCOME
                    else -> TransactionType.EXPENSE
                },
                recordAsIncome = i % 8 != 0,
                isSettlementRoundoff = isRound,
                affectsWalletBalance = !isRound,
                isExcludedFromCalculations = i % 23 == 0,
            )
        }.shuffled(java.util.Random(42L))

        val filter = SpendingFilterState(kindMode = SpendingKindMode.ALL, period = SpendingPeriodFilter.AllDates)
        val derived = deriveSpendingPresentation(filter, txs, categories, accounts, today = today, locale = Locale.ROOT)

        val walletEffects = buildSpendingWalletEffects(txs)
        val expectedNonCashCount = txs.count { walletEffects[it.id] == WalletEffect.NON_CASH }
        val expectedAcc1Count = txs.count { it.accountId == 1L || it.destinationAccountId == 1L }
        val expectedAcc2Count = txs.count { it.accountId == 2L || it.destinationAccountId == 2L }
        assertEquals(expectedNonCashCount, derived.accountMatchCounts[NON_CASH_ACCOUNT_FILTER_ID] ?: 0)
        assertEquals(expectedAcc1Count, derived.accountMatchCounts[1L] ?: 0)
        assertEquals(expectedAcc2Count, derived.accountMatchCounts[2L] ?: 0)

        val periodOptions = buildSpendingPeriodOptions(filter, txs, categories, accounts, today = today, locale = Locale.ROOT)
        for (option in periodOptions) {
            val range = option.filter.epochRange(today)
            val matching = txs.filter { range == null || it.dateEpochDay in range }
            val expectedSum = matching.sumOf { transactionFinancialContributionPaise(it, filter.includeRoundOffs) }
            assertEquals("Count mismatch for ${option.label}", matching.size, option.transactionCount)
            assertEquals("Total mismatch for ${option.label}", expectedSum, option.totalAmountPaise)
        }
    }

    @Test
    fun deriveSpendingPresentationCancellable_abortsMidScanWhenSupersededAt1501Plus() {
        val count = 1_501
        val txs = List(count) { i ->
            TestFixtures.tx(
                id = i.toLong() + 1L,
                dateEpochDay = todayEpoch - (i % 60),
                description = "Tx $i",
                amountPaise = 1_000L * ((i % 20) + 1),
                categoryId = 1L + (i % 3),
                accountId = 1L + (i % 2),
                type = TransactionType.EXPENSE,
            )
        }
        val filter = SpendingFilterState(kindMode = SpendingKindMode.EXPENSE, period = SpendingPeriodFilter.AllDates)
        val activeChecks = AtomicInteger(0)
        val activeResult = deriveSpendingPresentationCancellable(
            filterState = filter,
            transactions = txs,
            categories = categories,
            accounts = accounts,
            today = today,
            locale = Locale.ROOT,
            isActive = {
                activeChecks.incrementAndGet()
                true
            },
        )
        val standardResult = deriveSpendingPresentation(filter, txs, categories, accounts, today = today, locale = Locale.ROOT)
        assertEquals(standardResult.finalTransactions.size, activeResult.finalTransactions.size)
        assertEquals(standardResult.donutTotalPaise, activeResult.donutTotalPaise)
        assertTrue(activeChecks.get() >= 2)

        val stillActive = AtomicBoolean(true)
        val cancelledChecks = AtomicInteger(0)
        var cancelled = false
        try {
            deriveSpendingPresentationCancellable(
                filterState = filter,
                transactions = txs,
                categories = categories,
                accounts = accounts,
                today = today,
                locale = Locale.ROOT,
                isActive = {
                    if (cancelledChecks.incrementAndGet() >= 3) {
                        stillActive.set(false)
                    }
                    stillActive.get()
                },
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("Expected superseded scan of $count txs to cancel early", cancelled)
        assertEquals("Expected scan to abort on 3rd check (< 600 items)", 3, cancelledChecks.get())
    }

    @Test
    fun checkedAggregation_overflowUnavailableVsExactBoundaryParity_withBigIntegerOracle() {
        val exactLimitTxs = listOf(
            TestFixtures.tx(id = 1L, dateEpochDay = todayEpoch, amountPaise = Long.MAX_VALUE - 500L, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
            TestFixtures.tx(id = 2L, dateEpochDay = todayEpoch, amountPaise = 500L, categoryId = 2L, accountId = 1L, type = TransactionType.EXPENSE),
        )
        val filter = SpendingFilterState(kindMode = SpendingKindMode.ALL, period = SpendingPeriodFilter.AllDates)
        val exactOracleSum = exactLimitTxs.fold(BigInteger.ZERO) { acc, tx -> acc.subtract(BigInteger.valueOf(tx.amountPaise)) }
        assertEquals(BigInteger.valueOf(-Long.MAX_VALUE), exactOracleSum)

        val exactPres = deriveSpendingPresentation(filter, exactLimitTxs, categories, accounts, today = today, locale = Locale.ROOT)
        assertEquals(false, exactPres.summaryTotalsUnavailable)
        assertEquals(false, exactPres.donutUnavailable)
        assertEquals(-Long.MAX_VALUE, exactPres.summaryNetPaise)
        assertEquals(Long.MAX_VALUE, exactPres.donutTotalPaise)

        // Long.MAX_VALUE + 2 overflow -> must become explicitly unavailable, NEVER clamped to Long.MAX_VALUE or 0
        val overflowTxs = listOf(
            TestFixtures.tx(id = 10L, dateEpochDay = todayEpoch, amountPaise = Long.MAX_VALUE, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
            TestFixtures.tx(id = 11L, dateEpochDay = todayEpoch, amountPaise = 2L, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
        )
        val overflowOracle = overflowTxs.fold(BigInteger.ZERO) { acc, tx -> acc.add(BigInteger.valueOf(tx.amountPaise)) }
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.valueOf(2L)), overflowOracle)

        val overflowPres = deriveSpendingPresentation(filter, overflowTxs, categories, accounts, today = today, locale = Locale.ROOT)
        assertTrue(overflowPres.summaryTotalsUnavailable)
        assertTrue(overflowPres.donutUnavailable)
        assertTrue(overflowPres.donutSplits.isEmpty())
        assertTrue(overflowPres.dateGroups.single().netUnavailable)

        val overflowOptions = buildSpendingPeriodOptions(filter, overflowTxs, categories, accounts, today = today, locale = Locale.ROOT)
        val allDatesOption = overflowOptions.first { it.filter == SpendingPeriodFilter.AllDates }
        assertTrue(allDatesOption.totalUnavailable)
        assertEquals("Unavailable", formatPeriodOptionAmount(allDatesOption.totalAmountPaise, SpendingKindMode.ALL, amountsHidden = false, totalUnavailable = allDatesOption.totalUnavailable))
        assertEquals("₹••••", formatPeriodOptionAmount(allDatesOption.totalAmountPaise, SpendingKindMode.ALL, amountsHidden = true, totalUnavailable = allDatesOption.totalUnavailable))

        val overflowAnalytics = SpendingChartsCalculator.computeAnalytics(
            transactions = overflowTxs,
            categories = categories,
            period = SpendingChartPeriod.WEEK,
            offset = 0,
            today = today,
            locale = Locale.ROOT,
        )
        assertTrue(overflowAnalytics.analyticsUnavailable)

        val overflowDaily = computeDailySpendingSeries(
            transactions = overflowTxs,
            selectedMonth = YearMonth.from(today),
            today = today,
        )
        assertTrue(overflowDaily.isUnavailable)

        // Negative boundary mySharePaise == Long.MIN_VALUE -> unavailable
        val minBoundaryTxs = listOf(
            TestFixtures.tx(
                id = 20L,
                dateEpochDay = todayEpoch,
                amountPaise = 100L,
                mySharePaise = Long.MIN_VALUE,
                isShared = true,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            ),
        )
        val minBoundaryPres = deriveSpendingPresentation(filter, minBoundaryTxs, categories, accounts, today = today, locale = Locale.ROOT)
        assertTrue(minBoundaryPres.summaryTotalsUnavailable)
        assertTrue(minBoundaryPres.donutUnavailable)
    }

    @Test
    fun a5_cancellationAndPlaceholder_coverWalletEffectsGroupingAndPeriodOptions() {
        val filter = SpendingFilterState(kindMode = SpendingKindMode.ALL, period = SpendingPeriodFilter.AllDates)
        val placeholder = computingSpendingPresentation(filter, today = today, locale = Locale.ROOT)
        assertTrue(placeholder.isComputing)
        assertTrue(placeholder.finalTransactions.isEmpty())
        assertTrue(placeholder.walletEffects.isEmpty())

        val largeTxs = (1L..600L).map { idx ->
            TestFixtures.tx(id = idx, dateEpochDay = todayEpoch - (idx % 10L), amountPaise = 100L * idx, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE)
        }
        val largeAllocs = (1L..600L).map { idx ->
            com.spendtrack.app.data.local.SettlementAllocationEntity(
                id = idx,
                settlementTransactionId = idx,
                owedId = idx,
                personName = "Ava",
                appliedPaise = 100L,
                direction = com.spendtrack.app.data.local.OwedDirection.OWED_TO_ME,
                dateEpochDay = todayEpoch,
                affectedAccountBalance = idx % 2L == 0L,
            )
        }

        // Cancel inside buildSpendingWalletEffects allocation scan
        val allocChecks = AtomicInteger(0)
        var walletCancelled = false
        try {
            buildSpendingWalletEffects(largeTxs, largeAllocs, emptyList()) { allocChecks.incrementAndGet() < 2 }
        } catch (_: CancellationException) {
            walletCancelled = true
        }
        assertTrue(walletCancelled)

        // Cancel inside deriveSpendingPresentationCancellable after primary scan (during grouping/sorting)
        val deriveChecks = AtomicInteger(0)
        var deriveCancelled = false
        try {
            deriveSpendingPresentationCancellable(
                filterState = filter,
                transactions = largeTxs,
                categories = categories,
                accounts = accounts,
                today = today,
                locale = Locale.ROOT,
                walletEffects = emptyMap(),
                isActive = { deriveChecks.incrementAndGet() < 5 },
            )
        } catch (_: CancellationException) {
            deriveCancelled = true
        }
        assertTrue(deriveCancelled)

        // Cancel inside buildSpendingPeriodOptionsCancellable
        val periodActive = AtomicBoolean(true)
        val periodChecks = AtomicInteger(0)
        var periodCancelled = false
        try {
            buildSpendingPeriodOptionsCancellable(
                filterState = filter,
                transactions = largeTxs,
                categories = categories,
                accounts = accounts,
                today = today,
                locale = Locale.ROOT,
                walletEffects = emptyMap(),
                isActive = {
                    if (periodChecks.incrementAndGet() >= 2) periodActive.set(false)
                    periodActive.get()
                },
            )
        } catch (_: CancellationException) {
            periodCancelled = true
        }
        assertTrue(periodCancelled)
    }
}

private typealias TransactionEntityAlias = com.spendtrack.app.data.local.TransactionEntity
