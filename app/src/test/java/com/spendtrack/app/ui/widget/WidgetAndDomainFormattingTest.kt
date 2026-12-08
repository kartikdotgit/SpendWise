package com.spendtrack.app.ui.widget

import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.MAX_NAV_BAR_TABS
import com.spendtrack.app.ui.MIN_NAV_BAR_TABS
import com.spendtrack.app.ui.TOP_LEVEL_PAGER_ROUTE
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.defaultNavBarDestinationRoutes
import com.spendtrack.app.ui.destinationForRoute
import com.spendtrack.app.ui.isTopLevelTabRoute
import com.spendtrack.app.ui.moveNavBarDestination
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.sanitizeNavBarDestinationRoutes
import com.spendtrack.app.ui.toggleNavBarDestination
import com.spendtrack.app.ui.topLevelIndexForRoute
import com.spendtrack.app.ui.topLevelRouteForIndex
import com.spendtrack.app.widget.WidgetBudgetItem
import com.spendtrack.app.widget.WidgetDataProvider
import com.spendtrack.app.widget.WidgetTransaction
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
    fun widgetDataProvider_formatsLockedAndCompactMoneyAndModelDefaults() {
        assertEquals("₹••••", WidgetDataProvider.formatMoney(50_000_00L, isLocked = true))
        assertEquals("₹••••", WidgetDataProvider.formatCompactMoney(50_000_00L, isLocked = true))

        assertEquals("₹1,500", WidgetDataProvider.formatMoney(1_499_60L, isLocked = false))
        assertEquals("−₹250", WidgetDataProvider.formatMoney(-250_00L, isLocked = false))

        assertEquals("₹1.5Cr", WidgetDataProvider.formatCompactMoney(1_50_00_000_00L))
        assertEquals("₹2.5L", WidgetDataProvider.formatCompactMoney(2_50_000_00L))
        assertEquals("−₹12.5K", WidgetDataProvider.formatCompactMoney(-12_500_00L))
        assertEquals("₹999", WidgetDataProvider.formatCompactMoney(999_00L))

        val overBudget = WidgetBudgetItem("Dining", spentPaise = 1_200_00L, budgetPaise = 1_000_00L, progress = 1f, percentFormatted = "120%")
        assertTrue(overBudget.isOverBudget)
        val widgetTx = WidgetTransaction(1L, "Coffee", "Dining", 250_00L, isExpense = true, dateText = "Today")
        assertEquals(TransactionType.EXPENSE, widgetTx.transactionType)
    }

    @Test
    fun navigationHelpers_sanitizeToggleMoveAndResolveTopLevelRoutes() {
        // Empty/unknown inputs sanitize to home + defaults of length MIN_NAV_BAR_TABS (3)
        val sanitizedEmpty = sanitizeNavBarDestinationRoutes(listOf("unknown", " ", TopLevelDestination.Spending.route))
        assertEquals(MIN_NAV_BAR_TABS, sanitizedEmpty.size)
        assertEquals(TopLevelDestination.Home.route, sanitizedEmpty.first())
        assertTrue(TopLevelDestination.Spending.route in sanitizedEmpty)

        // Caps at MAX_NAV_BAR_TABS (5) and deduplicates while anchoring Home first
        val tooMany = listOf(
            TopLevelDestination.Budgets.route,
            TopLevelDestination.Accounts.route,
            TopLevelDestination.Budgets.route,
            TopLevelDestination.Analytics.route,
            TopLevelDestination.Settings.route,
            TopLevelDestination.Health.route,
        )
        val capped = sanitizeNavBarDestinationRoutes(tooMany)
        assertEquals(MAX_NAV_BAR_TABS, capped.size)
        assertEquals(TopLevelDestination.Home.route, capped.first())

        val resolved = resolveNavBarDestinations(capped)
        assertEquals(MAX_NAV_BAR_TABS, resolved.size)
        assertEquals(TopLevelDestination.Home, destinationForRoute("home"))
        assertNull(destinationForRoute("nonexistent"))

        // Toggle protects anchored Home and respects MIN/MAX bounds
        val current = defaultNavBarDestinationRoutes
        assertEquals(current, toggleNavBarDestination(current, TopLevelDestination.Home.route))
        assertEquals(current, toggleNavBarDestination(current, TopLevelDestination.Spending.route)) // already at MIN (3)

        val added4 = toggleNavBarDestination(current, TopLevelDestination.Drafts.route)
        assertEquals(4, added4.size)
        val added5 = toggleNavBarDestination(added4, TopLevelDestination.Budgets.route)
        assertEquals(MAX_NAV_BAR_TABS, added5.size)
        // Refuses 6th tab
        assertEquals(added5, toggleNavBarDestination(added5, TopLevelDestination.Accounts.route))

        // Move cannot displace Home at index 0 and clamps cleanly within 1..lastIndex
        val movedUp = moveNavBarDestination(added4, TopLevelDestination.Drafts.route, delta = -2)
        assertEquals(TopLevelDestination.Home.route, movedUp[0])
        assertEquals(TopLevelDestination.Drafts.route, movedUp[1])
        assertEquals(movedUp, moveNavBarDestination(movedUp, TopLevelDestination.Home.route, delta = 1))

        assertEquals(1, topLevelIndexForRoute("spending"))
        assertNull(topLevelIndexForRoute("settings"))
        assertEquals("home", topLevelRouteForIndex(-5))
        assertEquals("loans_owed", topLevelRouteForIndex(99))
        assertTrue(isTopLevelTabRoute("home"))
        assertFalse(isTopLevelTabRoute("settings"))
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
