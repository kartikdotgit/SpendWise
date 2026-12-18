package com.spendtrack.app.ui.settings

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.UserProfile
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.reminders.ReminderLeadTimes
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.testutil.InMemorySharedPreferences
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.fixedNavBarDestinationRoutes
import com.spendtrack.app.ui.normalizeNavBarDestinationRoutes
import com.spendtrack.app.ui.normalizeRestoredRoute
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.resolveSafeBackTarget
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.ThemePreferences
import com.spendtrack.app.ui.topLevelDestinations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPreferencesAndLayoutTest {

    @Test
    fun fixedNavigation_normalizesAllLegacyCustomRoutesToHomeSpendingLedger() {
        val expectedRoutes = listOf(
            TopLevelDestination.Home.route,
            TopLevelDestination.Spending.route,
            TopLevelDestination.LoansOwed.route,
        )
        assertEquals(expectedRoutes, fixedNavBarDestinationRoutes)
        assertEquals(
            listOf(TopLevelDestination.Home, TopLevelDestination.Spending, TopLevelDestination.LoansOwed),
            topLevelDestinations,
        )

        val legacyCustom = listOf(
            TopLevelDestination.Budgets.route,
            TopLevelDestination.Drafts.route,
            TopLevelDestination.Analytics.route,
            TopLevelDestination.Accounts.route,
            TopLevelDestination.Settings.route,
        )
        assertEquals(expectedRoutes, normalizeNavBarDestinationRoutes(legacyCustom))
        assertEquals(topLevelDestinations, resolveNavBarDestinations(legacyCustom))
        assertEquals(expectedRoutes, normalizeNavBarDestinationRoutes(listOf("unknown_route")))
        assertEquals(expectedRoutes, normalizeNavBarDestinationRoutes(emptyList()))
    }

    @Test
    fun obsoleteNavigationPreferences_normalizeWithoutDestroyingUnrelatedSettings() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putString("theme_mode", AppThemeMode.DARK.name)
            .putBoolean("true_black", true)
            .putString(ThemePreferences.KEY_NAV_BAR_STYLE, "MATERIAL")
            .putString(ThemePreferences.KEY_NAV_BAR_ITEMS, "home,budgets,drafts,accounts,settings")
            .apply()

        assertTrue(ThemePreferences.isFloatingPillNavigationActive(prefs))
        assertEquals(fixedNavBarDestinationRoutes, ThemePreferences.navBarDestinationIds(prefs))
        assertEquals(topLevelDestinations, ThemePreferences.navBarDestinations(prefs))

        // Unrelated appearance preferences and legacy keys remain preserved (non-destructive).
        assertEquals(AppThemeMode.DARK, ThemePreferences.mode(prefs))
        assertTrue(ThemePreferences.isTrueBlackEnabled(prefs))
        assertEquals("MATERIAL", prefs.getString(ThemePreferences.KEY_NAV_BAR_STYLE, null))
        assertEquals(
            "home,budgets,drafts,accounts,settings",
            prefs.getString(ThemePreferences.KEY_NAV_BAR_ITEMS, null),
        )

        // Malformed or reordered legacy values also normalise cleanly.
        assertTrue(ThemePreferences.normalizeNavBarStyleToFloatingPill("UNKNOWN_STYLE"))
        assertEquals(
            fixedNavBarDestinationRoutes,
            ThemePreferences.parseNavBarDestinationIds("loans_owed,home,unknown"),
        )
    }

    @Test
    fun restoredRoutesAndBackTargets_fallBackSafelyForRetiredTabRoutes() {
        assertEquals("home", normalizeRestoredRoute(null))
        assertEquals("home", normalizeRestoredRoute(""))
        assertEquals("home", normalizeRestoredRoute("home"))
        assertEquals("spending", normalizeRestoredRoute("spending"))
        assertEquals("loans_owed", normalizeRestoredRoute("loans_owed"))
        assertEquals("settings", normalizeRestoredRoute("settings"))
        assertEquals("accounts", normalizeRestoredRoute("accounts"))

        // Legacy customizable tabs safely fall back to Home on restoration.
        assertEquals("home", normalizeRestoredRoute("budgets"))
        assertEquals("home", normalizeRestoredRoute("drafts"))
        assertEquals("home", normalizeRestoredRoute("analytics"))
        assertEquals("home", normalizeRestoredRoute("fixed_deposits"))
        assertEquals("home", normalizeRestoredRoute("data_health"))

        assertEquals("home", resolveSafeBackTarget("settings"))
        assertEquals("home", resolveSafeBackTarget("budgets"))
        assertEquals("spending", resolveSafeBackTarget("spending"))
        assertEquals("loans_owed", resolveSafeBackTarget("loans_owed"))
        assertEquals("accounts", resolveSafeBackTarget("accounts"))
    }

    @Test
    fun hideAmountsAndCloudSyncPreferences_remainIntactOutsideSettingsUi() {
        val profilePrefs = InMemorySharedPreferences()
        assertFalse(UserProfilePreferences.isAmountsHidden(profilePrefs))
        UserProfilePreferences.setAmountsHidden(profilePrefs, true)
        assertTrue(UserProfilePreferences.isAmountsHidden(profilePrefs))

        val syncPrefs = InMemorySharedPreferences()
        assertFalse(SyncPreferences.isCloudSyncEnabled(syncPrefs))
        SyncPreferences.setCloudSyncEnabled(syncPrefs, true)
        assertTrue(SyncPreferences.isCloudSyncEnabled(syncPrefs))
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
    }
}
