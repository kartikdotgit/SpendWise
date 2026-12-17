package com.spendtrack.app.ui.widget

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.domain.formatMaskedTrimmedMoney
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.ui.TOP_LEVEL_PAGER_ROUTE
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.destinationForRoute
import com.spendtrack.app.ui.fixedNavBarDestinationRoutes
import com.spendtrack.app.ui.isTopLevelTabRoute
import com.spendtrack.app.ui.normalizeNavBarDestinationRoutes
import com.spendtrack.app.ui.normalizeRestoredRoute
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.topLevelDestinations
import com.spendtrack.app.ui.topLevelIndexForRoute
import com.spendtrack.app.ui.topLevelRouteForIndex
import com.spendtrack.app.widget.formatDraftAmount
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WidgetAndDomainFormattingTest {

    @Before
    fun setUp() {
        ChartAnimationState.resetForTesting()
    }

    @After
    fun tearDown() {
        ChartAnimationState.resetForTesting()
    }

    @Test
    fun maskedFormatters_hideAmountsWhenRequested_andPreserveExactFormattingWhenVisible() {
        assertEquals("₹••••", HIDDEN_AMOUNT_MASK)
        assertEquals(HIDDEN_AMOUNT_MASK, formatMaskedMoney(8_76_543_21L, amountsHidden = true))
        assertEquals(HIDDEN_AMOUNT_MASK, formatMaskedMoney(-54_321_10L, amountsHidden = true))
        assertEquals("₹8,76,543.21", formatMaskedMoney(8_76_543_21L, amountsHidden = false))
        assertEquals("−₹54,321.10", formatMaskedMoney(-54_321_10L, amountsHidden = false))

        assertEquals(HIDDEN_AMOUNT_MASK, formatMaskedTrimmedMoney(12_345_00L, amountsHidden = true))
        assertEquals("₹12,345", formatMaskedTrimmedMoney(12_345_00L, amountsHidden = false))
        assertEquals("₹12,345.67", formatMaskedTrimmedMoney(12_345_67L, amountsHidden = false))
    }

    @Test
    fun draftAmounts_keepPaiseAndFitLargeAmounts() {
        assertEquals("₹1", formatDraftAmount(100L))
        assertEquals("₹0.50", formatDraftAmount(50L))
        assertEquals("₹99,999", formatDraftAmount(99_999_00L))
        assertEquals("₹2.5L", formatDraftAmount(2_50_000_00L))
        assertEquals("₹1.5Cr", formatDraftAmount(1_50_00_000_00L))
    }

    @Test
    fun draftSummary_usesLatestPendingIdAndFallsBackToItsAccountLabel() = runTest {
        val database = FakeSpendTrackDatabase()
        val drafts = database.pendingTransactions()
        assertNull(drafts.getPendingDraftSummary())
        val accountId = database.accounts().insert(AccountEntity(name = "Bank account"))
        val draft = PendingTransactionEntity(
            rawTitle = "",
            rawText = "",
            sourcePackage = "test",
            postedAt = 10,
            amountPaise = 100,
            merchantName = "Earlier",
        )
        drafts.insert(draft)
        drafts.insert(draft.copy(postedAt = 20, merchantName = "Same time, lower ID"))
        val latestId = drafts.insert(draft.copy(postedAt = 20, merchantName = " ", matchedAccountId = accountId))
        drafts.insert(draft.copy(postedAt = 30, status = PendingTransactionStatus.APPROVED))

        val summary = requireNotNull(drafts.getPendingDraftSummary())
        assertEquals(latestId, summary.draftId)
        assertEquals("Bank account", summary.label)
        assertEquals(3, summary.pendingCount)
        assertEquals(100L, summary.amountPaise)
    }

    @Test
    fun navigationHelpers_enforceFixedTabsAndResolveTopLevelRoutes() {
        val expected = listOf(
            TopLevelDestination.Home.route,
            TopLevelDestination.Spending.route,
            TopLevelDestination.LoansOwed.route,
        )
        assertEquals(expected, fixedNavBarDestinationRoutes)
        assertEquals(expected, normalizeNavBarDestinationRoutes(listOf("unknown", " ", TopLevelDestination.Spending.route)))
        assertEquals(
            expected,
            normalizeNavBarDestinationRoutes(
                listOf(
                    TopLevelDestination.Budgets.route,
                    TopLevelDestination.Accounts.route,
                    TopLevelDestination.Settings.route,
                )
            ),
        )
        assertEquals(topLevelDestinations, resolveNavBarDestinations(listOf("budgets", "drafts")))
        assertEquals(TopLevelDestination.Home, destinationForRoute("home"))
        assertNull(destinationForRoute("nonexistent"))

        assertEquals(0, topLevelIndexForRoute("home"))
        assertEquals(1, topLevelIndexForRoute("spending"))
        assertEquals(2, topLevelIndexForRoute("loans_owed"))
        assertNull(topLevelIndexForRoute("settings"))
        assertNull(topLevelIndexForRoute("budgets"))
        assertEquals("home", topLevelRouteForIndex(-5))
        assertEquals("loans_owed", topLevelRouteForIndex(99))
        assertTrue(isTopLevelTabRoute("home"))
        assertTrue(isTopLevelTabRoute("spending"))
        assertTrue(isTopLevelTabRoute("loans_owed"))
        assertFalse(isTopLevelTabRoute("settings"))
        assertFalse(isTopLevelTabRoute("budgets"))
        assertEquals("settings", normalizeRestoredRoute("settings"))
        assertEquals("home", normalizeRestoredRoute("analytics"))
    }

    @Test
    fun motionAndChartAnimationState_classifyDirectionsOverlaysAndPlayOnceSemantics() {
        // Forward/backward tab navigation decisions
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("home", "spending"))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("loans_owed", "home"))
        assertTrue(SpendTrackMotion.isForwardRouteNavigation(TOP_LEVEL_PAGER_ROUTE, "settings"))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("settings", TOP_LEVEL_PAGER_ROUTE))
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("home", "settings"))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("settings", "home"))

        // Overlay depth and open/dismiss/push/pop classification
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.OPEN,
            SpendTrackMotion.classifyOverlayTransition("NONE", "TRANSACTION"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.DISMISS,
            SpendTrackMotion.classifyOverlayTransition("TRANSACTION", "NONE"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("RECURRING_TRANSACTIONS", "TRANSACTION"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("TRANSACTION", "RECURRING_TRANSACTIONS"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("EDIT_ACCOUNT", "CARD_PAYMENT"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("AUTH_EMAIL_OTP", "AUTH_SIGN_UP"),
        )

        // ChartAnimationState session play-once tracking
        assertFalse(ChartAnimationState.hasAnimated("spending_bar"))
        assertTrue(ChartAnimationState.shouldAnimate("spending_bar"))
        assertTrue(ChartAnimationState.hasAnimated("spending_bar"))
        assertFalse(ChartAnimationState.shouldAnimate("spending_bar"))
        assertTrue(ChartAnimationState.shouldAnimate("donut_ring"))

        ChartAnimationState.resetForTesting()
        assertFalse(ChartAnimationState.hasAnimated("spending_bar"))
        assertTrue(ChartAnimationState.shouldAnimate("spending_bar"))
    }
}
