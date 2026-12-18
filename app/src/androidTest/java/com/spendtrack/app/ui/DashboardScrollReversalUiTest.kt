package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.DailySpendingSeries
import com.spendtrack.app.ui.MetricTrend
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.dashboard.DashboardUiState
import com.spendtrack.app.ui.dashboard.NetWorthBreakdown
import com.spendtrack.app.ui.dashboard.PendingBill
import com.spendtrack.app.ui.screens.Dashboard
import com.spendtrack.app.ui.screens.rememberDashboardLazyListState
import com.spendtrack.app.ui.theme.SpendTrackTheme
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DashboardScrollReversalUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun buildRichDashboardState(): DashboardUiState.Ready {
        val today = LocalDate.now()
        val month = YearMonth.from(today)
        val accounts = UiScreenshotFixtures.accounts
        val categories = UiScreenshotFixtures.categories
        val extraTxns = (0 until 14).map { idx ->
            val day = today.minusDays((idx % 7).toLong())
            TransactionEntity(
                id = 500L + idx,
                dateEpochDay = day.toEpochDay(),
                description = "Merchant $idx",
                amountPaise = (idx + 1) * 320_00L,
                categoryId = ((idx % 4) + 1).toLong(),
                accountId = 1L,
                type = TransactionType.EXPENSE,
            )
        }
        val txns = UiScreenshotFixtures.transactions + extraTxns
        val dailySeries = computeDailySpendingSeries(txns, month, today = today)
        val bills = (1..2).map { idx ->
            val card = AccountEntity(
                id = 20L + idx,
                name = "Bill Card $idx",
                maskedNumber = (2000 + idx).toString(),
                balancePaise = idx * 12_000_00L,
                isCreditCard = true,
                creditLimitPaise = 1_50_000_00L,
                statementCycleDay = 15,
                dueDay = 5,
            )
            PendingBill(
                card = card,
                statementAmountPaise = idx * 12_000_00L,
                prevStatementDate = today.minusMonths(1),
                currStatementDate = today.minusDays(2),
            )
        }
        return DashboardUiState.Ready(
            selectedMonth = month,
            isCurrentMonth = true,
            netWorthBreakdown = NetWorthBreakdown(
                cashAccounts = accounts.filter { !it.isCreditCard },
                cashTotalPaise = 2_16_030_50L,
                activeFixedDeposits = emptyList(),
                activeFdPrincipalPaise = 0L,
                owedToMePeople = emptyList(),
                owedToMeTotalPaise = 0L,
                creditCards = accounts.filter { it.isCreditCard },
                creditCardDuesPaise = 52_680_00L,
                includedLoans = emptyList(),
                excludedLoans = emptyList(),
                loansOutstandingPaise = 0L,
                iOwePeople = emptyList(),
                iOweTotalPaise = 0L,
                totalAssetsPaise = 2_16_030_50L,
                totalLiabilitiesPaise = 52_680_00L,
                netWorthPaise = 1_63_350_50L,
                previousNetWorthPaise = 1_50_000_00L,
                netWorthDeltaPaise = 13_350_50L,
                comparisonDate = today.minusMonths(1),
                trend = MetricTrend(isPositive = true, isUp = true, percentage = 8, text = "+8%"),
            ),
            monthSpendingPaise = 15_000_00L,
            spendingTrend = MetricTrend(isPositive = false, isUp = true, percentage = 5, text = "+5%"),
            monthIncomePaise = 78_000_00L,
            incomeTrend = MetricTrend(isPositive = true, isUp = true, percentage = 3, text = "+3%"),
            availableSavingsPaise = 2_16_030_50L,
            savingsTrend = MetricTrend(isPositive = true, isUp = true, percentage = 4, text = "+4%"),
            cardDuesPaise = 52_680_00L,
            cardDuesTrend = MetricTrend(isPositive = true, isUp = false, percentage = 2, text = "-2%"),
            pendingBills = bills,
            pendingDraftCount = 0,
            dailySpendingSeries = dailySeries,
            allTransactions = txns,
            topBudgets = emptyList(),
            recentTransactions = txns.take(5),
            totalTransactionCount = txns.size,
            accounts = accounts,
            categories = categories,
            accountMap = accounts.associateBy { it.id },
            categoryMap = categories.associateBy { it.id },
        )
    }

    private fun absoluteScrollProgress(listState: LazyListState): Long =
        listState.firstVisibleItemIndex.toLong() * 10_000L + listState.firstVisibleItemScrollOffset

    @Test
    fun dashboardFlingInterruptionAndRapidReversalRespondsImmediatelyAcrossMotionModes() {
        lateinit var pagerState: PagerState
        lateinit var listState: LazyListState

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides false) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
                    listState = rememberDashboardLazyListState()
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .requiredWidth(360.dp)
                            .fillMaxSize(),
                    ) { page ->
                        if (page == 0) {
                            Dashboard(
                                uiState = buildRichDashboardState(),
                                bottomContentPadding = 24.dp,
                                listState = listState,
                                onMonthSelected = {},
                                onOpenNetWorthBreakdown = {},
                                onPayCard = {},
                                onSettings = {},
                            )
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Spending Tab")
                            }
                        }
                    }
                }
            }
        }

        val listNode = compose.onNodeWithTag("DashboardLazyColumn")
        // Scroll far enough down that header/Net Worth move offscreen, then reverse while active fling is live.
        compose.mainClock.autoAdvance = false
        listNode.performTouchInput {
            swipeUp(startY = bottom * 0.85f, endY = top + (bottom - top) * 0.15f, durationMillis = 100L)
        }
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        val peakScrollPos = absoluteScrollProgress(listState)
        assertTrue("Expected Dashboard to scroll downward during fling, was $peakScrollPos", peakScrollPos > 500L)

        // Immediately interrupt active downward fling with an upward-scrolling (downward finger) gesture.
        listNode.performTouchInput {
            swipeDown(startY = top + (bottom - top) * 0.25f, endY = bottom * 0.88f, durationMillis = 140L)
        }
        repeat(6) { compose.mainClock.advanceTimeByFrame() }
        val reversedPos = absoluteScrollProgress(listState)
        assertTrue(
            "Expected immediate reversal toward top ($reversedPos < $peakScrollPos)",
            reversedPos < peakScrollPos,
        )

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0, pagerState.currentPage)
    }

    @Test
    fun slowPauseOverTrailingChartYieldsToVerticalReversalWhilePreservingTapAndScrub() {
        lateinit var listState: LazyListState
        lateinit var pagerState: PagerState
        val firstDay = LocalDate.now().minusDays(6)
        val firstDayPill = firstDay.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
                    listState = rememberDashboardLazyListState()
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .requiredWidth(360.dp)
                            .fillMaxSize(),
                    ) { page ->
                        if (page == 0) {
                            Dashboard(
                                uiState = buildRichDashboardState(),
                                bottomContentPadding = 24.dp,
                                listState = listState,
                                onMonthSelected = {},
                                onOpenNetWorthBreakdown = {},
                                onPayCard = {},
                                onSettings = {},
                            )
                        } else {
                            Box(Modifier.fillMaxSize()) { Text("Other") }
                        }
                    }
                }
            }
        }

        val listNode = compose.onNodeWithTag("DashboardLazyColumn")
        val chartPlot = compose.onNodeWithTag("SmoothLineAreaChartPlot")
        // Scroll downward far enough that top items leave the viewport while keeping the chart visible
        listNode.performTouchInput {
            down(center)
            moveBy(Offset(0f, -450f))
            up()
        }
        compose.waitForIdle()
        chartPlot.assertIsDisplayed()
        val beforeScroll = absoluteScrollProgress(listState)
        assertTrue("Expected non-zero scroll offset before reversal, was $beforeScroll", beforeScroll > 0L)

        // Pause 180ms (past old 130ms scrub cutoff) on the chart before dragging downward vertically.
        chartPlot.performTouchInput {
            down(center)
            advanceEventTime(180L)
            moveBy(Offset(8f, 260f))
            up()
        }
        compose.waitForIdle()

        val afterScroll = absoluteScrollProgress(listState)
        assertTrue(
            "Slow vertical reversal starting on chart should scroll upward ($afterScroll < $beforeScroll)",
            afterScroll < beforeScroll,
        )
        compose.onNodeWithText(firstDayPill).assertDoesNotExist()
        assertEquals(0, pagerState.currentPage)

        // Tap still selects a day cleanly, and horizontal drag still scrubs without moving parent pager.
        chartPlot.performScrollTo()
        chartPlot.performTouchInput {
            click(Offset(width * 0.10f, height * 0.5f))
        }
        compose.waitForIdle()
        compose.onNodeWithText(firstDayPill).assertIsDisplayed()

        val carousel = compose.onNodeWithTag("DashboardCreditCardBillCarousel")
        carousel.performScrollTo()
        val posOnCarousel = absoluteScrollProgress(listState)
        carousel.performTouchInput {
            down(center)
            moveBy(Offset(18f, -260f))
            up()
        }
        compose.waitForIdle()
        assertTrue(
            "Diagonal vertical gesture on bill carousel must scroll Dashboard (${absoluteScrollProgress(listState)} > $posOnCarousel)",
            absoluteScrollProgress(listState) > posOnCarousel,
        )
        assertEquals(0, pagerState.currentPage)
    }

    @Test
    fun dashboardOverflowState_rendersUnavailableMetricsAndSuppressesTrends() {
        val base = buildRichDashboardState()
        val overflowState = base.copy(
            netWorthBreakdown = base.netWorthBreakdown.copy(
                needsReview = true,
                previousNetWorthNeedsReview = true,
                netWorthPaise = 0L,
            ),
            spendingNeedsReview = true,
            incomeNeedsReview = true,
            savingsNeedsReview = true,
            spendingTrendUnavailable = true,
            incomeTrendUnavailable = true,
            savingsTrendUnavailable = true,
            dailySpendingSeries = base.dailySpendingSeries.copy(isUnavailable = true),
        )
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    Dashboard(
                        uiState = overflowState,
                        bottomContentPadding = 24.dp,
                        listState = rememberDashboardLazyListState(),
                        onMonthSelected = {},
                        onOpenNetWorthBreakdown = {},
                        onPayCard = {},
                        onSettings = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        // Net Worth + Spending + Income + Savings display "Unavailable" instead of "₹0.00" and suppress invalid percentage badges
        val unavailableNodes = compose.onAllNodesWithText("Unavailable")
        assertTrue("Expected at least 4 Unavailable readouts", unavailableNodes.fetchSemanticsNodes().size >= 4)
        compose.onNodeWithText("+8%").assertDoesNotExist()
        compose.onNodeWithText("+5%").assertDoesNotExist()
        compose.onNodeWithText("+3%").assertDoesNotExist()
    }
}
