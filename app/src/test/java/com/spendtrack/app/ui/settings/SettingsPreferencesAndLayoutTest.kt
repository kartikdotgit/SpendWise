package com.spendtrack.app.ui.settings

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.UserProfile
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.reminders.ReminderLeadTimes
import com.spendtrack.app.ui.MAX_NAV_BAR_TABS
import com.spendtrack.app.ui.MIN_NAV_BAR_TABS
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.moveNavBarDestination
import com.spendtrack.app.ui.sanitizeNavBarDestinationRoutes
import com.spendtrack.app.ui.theme.AppNavBarStyle
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.toggleNavBarDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPreferencesAndLayoutTest {

    @Test
    fun sanitizeNavBarDestinationRoutes_keepsHomeAnchoredEnforcesBoundsAndDeduplicates() {
        val sanitized = sanitizeNavBarDestinationRoutes(
            listOf(
                TopLevelDestination.Spending.route,
                TopLevelDestination.Home.route,
                TopLevelDestination.Spending.route,
                "unknown_route",
                TopLevelDestination.LoansOwed.route,
                TopLevelDestination.Analytics.route,
                TopLevelDestination.Budgets.route,
                TopLevelDestination.Settings.route,
            )
        )
        assertEquals(TopLevelDestination.Home.route, sanitized.first())
        assertEquals(MAX_NAV_BAR_TABS, sanitized.size)
        assertEquals(sanitized.distinct().size, sanitized.size)
        assertTrue("unknown_route" !in sanitized)

        val tooShort = sanitizeNavBarDestinationRoutes(listOf(TopLevelDestination.Home.route))
        assertTrue(tooShort.size >= MIN_NAV_BAR_TABS)
        assertEquals(TopLevelDestination.Home.route, tooShort.first())
    }

    @Test
    fun toggleAndMoveNavBarDestination_preserveAnchorAndRespectLimits() {
        val minList = listOf(
            TopLevelDestination.Home.route,
            TopLevelDestination.Spending.route,
            TopLevelDestination.LoansOwed.route,
        )
        assertEquals(
            minList,
            toggleNavBarDestination(minList, TopLevelDestination.Home.route),
        )
        assertEquals(
            minList,
            toggleNavBarDestination(minList, TopLevelDestination.Spending.route),
        )

        val fourTabs = toggleNavBarDestination(minList, TopLevelDestination.Analytics.route)
        assertEquals(4, fourTabs.size)
        val movedUp = moveNavBarDestination(fourTabs, TopLevelDestination.Analytics.route, -2)
        assertEquals(
            listOf(
                TopLevelDestination.Home.route,
                TopLevelDestination.Analytics.route,
                TopLevelDestination.Spending.route,
                TopLevelDestination.LoansOwed.route,
            ),
            movedUp,
        )
        // Moving Home or pushing non-Home to index 0 must leave Home pinned first
        assertEquals(movedUp, moveNavBarDestination(movedUp, TopLevelDestination.Home.route, +1))
        assertEquals(movedUp, moveNavBarDestination(movedUp, TopLevelDestination.Analytics.route, -1))
    }

    @Test
    fun expressiveSegmentShape_mapsSingleAndGroupedCornerRadiiCorrectly() {
        assertEquals(RoundedCornerShape(24.dp), expressiveSegmentShape(0, 1))
        assertEquals(
            RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp),
            expressiveSegmentShape(0, 3),
        )
        assertEquals(RoundedCornerShape(6.dp), expressiveSegmentShape(1, 3))
        assertEquals(
            RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 24.dp, bottomEnd = 24.dp),
            expressiveSegmentShape(2, 3),
        )
    }

    @Test
    fun reminderLeadTimesProfileInitialsAndThemeEnums_behaveDeterministically() {
        assertEquals("10 and 5 days before due date", ReminderLeadTimes(10, 5).summary())
        assertEquals("RS", UserProfilePreferences.initialsFor("Rohan Sharma", null))
        assertEquals("Local Profile", UserProfile(displayName = "").resolvedDisplayName)
        assertEquals("Meera Nair", UserProfile(displayName = "  Meera Nair ").resolvedDisplayName)
        assertEquals(3, AppThemeMode.entries.size)
        assertEquals(2, AppNavBarStyle.entries.size)
    }
}
