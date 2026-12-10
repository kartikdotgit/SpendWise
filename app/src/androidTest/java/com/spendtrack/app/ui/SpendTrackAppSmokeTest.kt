package com.spendtrack.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.ui.theme.ThemePreferences
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpendTrackAppSmokeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun unpinnedSpendingWidgetActionOpensSpending() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val originalRoutes = ThemePreferences.navBarDestinationIds(context)
        ThemePreferences.setNavBarDestinationIds(
            context,
            listOf(
                TopLevelDestination.Home.route,
                TopLevelDestination.LoansOwed.route,
                TopLevelDestination.Budgets.route,
            ),
        )
        try {
            assertFalse(TopLevelDestination.Spending in ThemePreferences.navBarDestinations(context))
            compose.setContent {
                SpendTrackApp(widgetAction = "spending")
            }

            compose.onNodeWithText("Spending").assertIsDisplayed()
            compose.onNodeWithText("Workspace & preferences").assertDoesNotExist()
        } finally {
            ThemePreferences.setNavBarDestinationIds(context, originalRoutes)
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
}
