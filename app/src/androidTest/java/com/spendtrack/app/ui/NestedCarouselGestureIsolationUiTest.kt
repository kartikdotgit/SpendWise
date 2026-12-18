package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.dashboard.DashboardUiState
import com.spendtrack.app.ui.dashboard.NetWorthBreakdown
import com.spendtrack.app.ui.dashboard.PendingBill
import com.spendtrack.app.ui.ledger.LoanCarouselSection
import com.spendtrack.app.ui.screens.AccountsScreen
import com.spendtrack.app.ui.screens.Dashboard
import com.spendtrack.app.ui.theme.SpendTrackTheme
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NestedCarouselGestureIsolationUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun buildBills(count: Int): List<PendingBill> {
        val today = LocalDate.now()
        return (1..count).map { idx ->
            val card = AccountEntity(
                id = 10L + idx,
                name = "Card $idx",
                maskedNumber = (1000 + idx).toString(),
                balancePaise = idx * 10_000_00L,
                isCreditCard = true,
                creditLimitPaise = 1_50_000_00L,
                statementCycleDay = 15,
                dueDay = 5,
            )
            PendingBill(
                card = card,
                statementAmountPaise = idx * 10_000_00L,
                prevStatementDate = today.minusMonths(1),
                currStatementDate = today.minusDays(2),
            )
        }
    }

    private fun buildDashboardState(bills: List<PendingBill>): DashboardUiState.Ready {
        val month = YearMonth.now()
        val accounts = UiScreenshotFixtures.accounts
        val categories = UiScreenshotFixtures.categories
        val txns = UiScreenshotFixtures.transactions
        val dailySeries = computeDailySpendingSeries(txns, month)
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
                comparisonDate = LocalDate.now().minusMonths(1),
                trend = MetricTrend(isPositive = true, isUp = true, percentage = 8, text = "+8%"),
            ),
            monthSpendingPaise = 1_980_00L,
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
            recentTransactions = txns,
            totalTransactionCount = txns.size,
            accounts = accounts,
            categories = categories,
            accountMap = accounts.associateBy { it.id },
            categoryMap = categories.associateBy { it.id },
        )
    }

    @Test
    fun dashboardMultiBillCarouselIsolatesBoundaryFlingsDragsDiagonalAndAllowsVerticalAndOuterSwipes() {
        lateinit var parentPagerState: PagerState
        lateinit var listState: LazyListState
        var paidCardId: Long? = null

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    parentPagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
                    listState = rememberLazyListState()
                    HorizontalPager(
                        state = parentPagerState,
                        modifier = Modifier
                            .requiredWidth(360.dp)
                            .fillMaxSize(),
                    ) { page ->
                        if (page == 0) {
                            Dashboard(
                                uiState = buildDashboardState(buildBills(2)),
                                bottomContentPadding = 24.dp,
                                listState = listState,
                                onMonthSelected = {},
                                onOpenNetWorthBreakdown = {},
                                onPayCard = { paidCardId = it.card.id },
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

        val carousel = compose.onNodeWithTag("DashboardCreditCardBillCarousel")
        carousel.performScrollTo()
        carousel.assertIsDisplayed()
        compose.onNodeWithText("1/2").assertIsDisplayed()
        assertEquals(0, parentPagerState.currentPage)

        // Move cleanly within carousel from card 1 to card 2
        carousel.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("2/2").assertIsDisplayed()
        assertEquals(0, parentPagerState.currentPage)

        // Repeated boundary swipes beyond the last card must NOT leak to parent pager
        repeat(3) {
            carousel.performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        assertEquals(0, parentPagerState.currentPage)
        compose.onNodeWithText("2/2").assertIsDisplayed()

        // Diagonal drag dominated by horizontal motion stays owned by child carousel
        carousel.performTouchInput {
            down(center)
            moveBy(Offset(-180f, -40f))
            up()
        }
        compose.waitForIdle()
        assertEquals(0, parentPagerState.currentPage)

        // Slow interrupted drag beyond last card must also stay isolated
        carousel.performTouchInput {
            down(center)
            moveBy(Offset(-80f, 0f))
            moveBy(Offset(-80f, 5f))
            cancel()
        }
        compose.waitForIdle()
        assertEquals(0, parentPagerState.currentPage)

        // Navigate back to card 1 and test start-boundary isolation
        carousel.performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("1/2").assertIsDisplayed()
        repeat(2) {
            carousel.performTouchInput { swipeRight() }
            compose.waitForIdle()
        }
        assertEquals(0, parentPagerState.currentPage)

        // Tapping Pay Now inside carousel still works
        compose.onNodeWithText("Pay Now").performClick()
        assertEquals(11L, paidCardId)

        // Vertical gesture starting over the carousel scrolls Dashboard vertically without switching tab
        val beforeItem = listState.firstVisibleItemIndex
        val beforeOffset = listState.firstVisibleItemScrollOffset
        carousel.performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals(0, parentPagerState.currentPage)
        assertTrue(
            listState.firstVisibleItemIndex > beforeItem ||
                listState.firstVisibleItemScrollOffset > beforeOffset,
        )

        // Outside the carousel, top-level horizontal swipe still navigates to page 1
        compose.onNodeWithTag("DashboardLazyColumn").performScrollToIndex(0)
        compose.onNodeWithText("Net Worth").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1, parentPagerState.currentPage)
    }

    @Test
    fun dashboardSingleBillCarouselIsolatesHorizontalSwipesBothDirections() {
        lateinit var parentPagerState: PagerState
        var paidCount = 0

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    parentPagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
                    HorizontalPager(
                        state = parentPagerState,
                        modifier = Modifier
                            .requiredWidth(360.dp)
                            .fillMaxSize(),
                    ) { page ->
                        if (page == 0) {
                            Dashboard(
                                uiState = buildDashboardState(buildBills(1)),
                                bottomContentPadding = 24.dp,
                                onMonthSelected = {},
                                onOpenNetWorthBreakdown = {},
                                onPayCard = { paidCount += 1 },
                                onSettings = {},
                            )
                        } else {
                            Box(Modifier.fillMaxSize()) { Text("Spending Tab") }
                        }
                    }
                }
            }
        }

        val carousel = compose.onNodeWithTag("DashboardCreditCardBillCarousel")
        carousel.performScrollTo()
        carousel.assertIsDisplayed()

        repeat(2) {
            carousel.performTouchInput { swipeLeft() }
            compose.waitForIdle()
            assertEquals(0, parentPagerState.currentPage)
        }
        repeat(2) {
            carousel.performTouchInput { swipeRight() }
            compose.waitForIdle()
            assertEquals(0, parentPagerState.currentPage)
        }

        compose.onNodeWithText("Pay Now").performClick()
        assertEquals(1, paidCount)
    }

    @Test
    fun dashboardMultiBillCarouselIsolatesBoundarySwipesInRtl() {
        lateinit var parentPagerState: PagerState

        compose.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalReducedMotion provides true,
            ) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    parentPagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
                    HorizontalPager(
                        state = parentPagerState,
                        modifier = Modifier
                            .requiredWidth(360.dp)
                            .fillMaxSize(),
                    ) { page ->
                        if (page == 0) {
                            Dashboard(
                                uiState = buildDashboardState(buildBills(2)),
                                bottomContentPadding = 24.dp,
                                onMonthSelected = {},
                                onOpenNetWorthBreakdown = {},
                                onPayCard = {},
                                onSettings = {},
                            )
                        } else {
                            Box(Modifier.fillMaxSize()) { Text("Spending Tab") }
                        }
                    }
                }
            }
        }

        val carousel = compose.onNodeWithTag("DashboardCreditCardBillCarousel")
        carousel.performScrollTo()
        repeat(4) {
            carousel.performTouchInput { swipeRight() }
            compose.waitForIdle()
        }
        assertEquals(0, parentPagerState.currentPage)
        repeat(4) {
            carousel.performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        assertEquals(0, parentPagerState.currentPage)
    }

    @Test
    fun loanAndAccountsCarouselsIsolateBoundarySwipesInsideParentPager() {
        lateinit var parentPagerState: PagerState
        val today = LocalDate.now().toEpochDay()
        val loans = (1..2).map { i ->
            LoanEntity(
                id = i.toLong(),
                name = "Loan $i",
                originalPrincipalPaise = 1_00_000_00L,
                currentOutstandingPaise = 50_000_00L,
                interestRateBps = 900,
                emiPaise = 5_000_00L,
                nextDueEpochDay = today + 10L,
                remainingTenureMonths = 12,
                principalPaidPaise = 50_000_00L,
                interestPaidPaise = 5_000_00L,
            )
        }

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    parentPagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
                    HorizontalPager(
                        state = parentPagerState,
                        modifier = Modifier
                            .requiredWidth(360.dp)
                            .fillMaxSize(),
                    ) { page ->
                        when (page) {
                            0 -> LoanCarouselSection(
                                loans = loans,
                                amountsHidden = false,
                                onShowHistory = {},
                                onEditDetails = {},
                                onQuickRepay = {},
                            )
                            1 -> AccountsScreen(
                                accounts = UiScreenshotFixtures.accounts,
                                defaultAccountId = 1L,
                                onBack = {},
                                onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                                onEditAccount = {},
                            )
                            else -> Box(Modifier.fillMaxSize()) { Text("Other") }
                        }
                    }
                }
            }
        }

        val loanCarousel = compose.onNodeWithTag("LoansCarousel")
        repeat(3) {
            loanCarousel.performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        assertEquals(0, parentPagerState.currentPage)
        repeat(3) {
            loanCarousel.performTouchInput { swipeRight() }
            compose.waitForIdle()
        }
        assertEquals(0, parentPagerState.currentPage)
    }
}
