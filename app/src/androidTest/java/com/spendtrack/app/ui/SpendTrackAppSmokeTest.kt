package com.spendtrack.app.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.theme.ThemePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpendTrackAppSmokeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun legacyCustomNavPrefs_normalizeToFixedFloatingPillAndWidgetRoutingWorks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences(ThemePreferences.FILE_NAME, Context.MODE_PRIVATE)
        val prevStyle = prefs.getString(ThemePreferences.KEY_NAV_BAR_STYLE, null)
        val prevItems = prefs.getString(ThemePreferences.KEY_NAV_BAR_ITEMS, null)
        prefs.edit()
            .putString(ThemePreferences.KEY_NAV_BAR_STYLE, "MATERIAL")
            .putString(ThemePreferences.KEY_NAV_BAR_ITEMS, "home,budgets,drafts")
            .commit()
        try {
            assertEquals(
                listOf(TopLevelDestination.Home, TopLevelDestination.Spending, TopLevelDestination.LoansOwed),
                ThemePreferences.navBarDestinations(context),
            )
            compose.setContent {
                SpendTrackApp(widgetAction = "spending")
            }

            compose.onNodeWithText("Spending").assertIsDisplayed()
            compose.onNodeWithContentDescription("Home").assertIsDisplayed()
            compose.onNodeWithContentDescription("Transactions").assertIsDisplayed()
            compose.onNodeWithContentDescription("Ledger").assertIsDisplayed()
            compose.onNodeWithContentDescription("Add Transaction").assertIsDisplayed()
            compose.onNodeWithText("Workspace & preferences").assertDoesNotExist()
        } finally {
            prefs.edit().apply {
                if (prevStyle == null) remove(ThemePreferences.KEY_NAV_BAR_STYLE)
                else putString(ThemePreferences.KEY_NAV_BAR_STYLE, prevStyle)
                if (prevItems == null) remove(ThemePreferences.KEY_NAV_BAR_ITEMS)
                else putString(ThemePreferences.KEY_NAV_BAR_ITEMS, prevItems)
            }.commit()
        }
    }

    @Test
    fun appLockHidesTransactionEditorAndPreservesInputAfterUnlock() {
        val locked = mutableStateOf(false)
        val widgetAction = mutableStateOf<String?>("add_expense")
        compose.setContent {
            SpendTrackApp(
                isAppLocked = locked.value,
                onUnlockRequest = { locked.value = false },
                biometricEnabled = true,
                widgetAction = widgetAction.value,
                onWidgetActionConsumed = { widgetAction.value = null },
            )
        }

        val description = compose.onNode(hasSetTextAction() and hasText("Description"))
        val input = "Unsaved instrumentation expense"
        description.performTextInput(input)
        description.assertTextContains(input)

        compose.runOnIdle { locked.value = true }
        compose.onNodeWithText("SpendWise is locked").assertIsDisplayed()
        description.assertIsNotDisplayed()
        compose.onNodeWithText(input).assertIsNotDisplayed()

        compose.onNodeWithText("Unlock with biometrics").performClick()
        compose.onNodeWithText("SpendWise is locked").assertDoesNotExist()
        description.assertIsDisplayed()
        description.assertTextContains(input)
    }

    @Test
    fun fixedTabsDashboardPrivacyToggleAndSettingsBackNavigation_workEndToEnd() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val originalHidden = UserProfilePreferences.isAmountsHidden(context)
        UserProfilePreferences.setAmountsHidden(context, false)
        try {
            compose.setContent {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SpendTrackApp()
                }
            }

            // Dashboard starts active with quick amount-visibility toggle intact
            compose.onNodeWithText("Dashboard").assertIsDisplayed()
            compose.onNodeWithContentDescription("Hide amounts").performClick()
            assertTrue(UserProfilePreferences.isAmountsHidden(context))
            compose.onNodeWithContentDescription("Show amounts").assertIsDisplayed()

            // Switch across fixed Home -> Spending -> Ledger floating tabs and verify detached FAB
            compose.onNodeWithContentDescription("Add Transaction").assertIsDisplayed()
            compose.onNodeWithContentDescription("Transactions").performClick()
            compose.onNodeWithTag("SpendingLazyColumn").assertIsDisplayed()

            compose.onNodeWithContentDescription("Ledger").performClick()
            compose.onNodeWithTag("LedgerLazyColumn").assertIsDisplayed()
            compose.onNodeWithContentDescription("Add Loan or Owed Entry").assertIsDisplayed()

            // Open Settings from Ledger, verify non-tab routes & Back returning to Ledger
            compose.onNode(hasAnyAncestor(hasTestTag("LedgerLazyColumn")) and hasContentDescription("Settings")).performClick()
            compose.onNodeWithText("Workspace & preferences").assertIsDisplayed()

            val settingsList = compose.onNodeWithTag("SettingsLazyColumn")
            settingsList.performScrollToNode(hasText("Data Health & Balance Audit"))
            compose.onNodeWithText("Data Health & Balance Audit").performClick()
            compose.onNodeWithText("Data Health & Audit").assertIsDisplayed()
            compose.onNodeWithContentDescription("Back").performClick()

            settingsList.performScrollToNode(hasText("Data, Import & Backups"))
            compose.onNodeWithText("Data, Import & Backups").performClick()
            compose.onNodeWithText("Data & backup").assertIsDisplayed()
            compose.onNodeWithText("Import statement").assertIsDisplayed()
            compose.onNodeWithText("Create backup").assertIsDisplayed()
            compose.onNodeWithText("Restore backup").assertIsDisplayed()
            compose.onNodeWithContentDescription("Back").performClick()

            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText("Ledger").assertIsDisplayed()
        } finally {
            UserProfilePreferences.setAmountsHidden(context, originalHidden)
        }
    }
}
