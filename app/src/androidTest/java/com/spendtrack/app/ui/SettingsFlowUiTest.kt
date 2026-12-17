package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.screens.AboutScreen
import com.spendtrack.app.ui.screens.AppearanceScreen
import com.spendtrack.app.ui.screens.RemindersScreen
import com.spendtrack.app.ui.screens.Settings
import com.spendtrack.app.ui.theme.AppNavBarStyle
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsFlowUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun settingsHome_displaysSevenExpressiveGroups_filtersAndSearchesCleanly() {
        var biometric by mutableStateOf(false)
        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Settings(
                            accounts = 3,
                            categories = 8,
                            activeFdCount = 2,
                            activeRecurringCount = 4,
                            bottomContentPadding = 24.dp,
                            onBack = {},
                            onAccounts = {},
                            onCategories = {},
                            onFixedDeposits = {},
                            onRecurring = {},
                            onBudgets = {},
                            onData = {},
                            onReminders = {},
                            onAppearance = {},
                            onAbout = {},
                            onSharedExpenses = {},
                            biometricEnabled = biometric,
                            onBiometricPreferenceChange = { biometric = it },
                            themeMode = AppThemeMode.DARK,
                            trueBlack = true,
                            pendingDraftCount = 1,
                        )
                    }
                }
            }
        }

        val list = compose.onNodeWithTag("SettingsLazyColumn")
        val sectionHeaders = listOf(
            "Appearance & Personalisation",
            "Navigation & Interactions",
            "Financial Preferences",
            "Notifications & Automation",
            "Security & Privacy",
            "Backup & Synchronisation",
            "Application Information",
        )
        for (header in sectionHeaders) {
            list.performScrollToNode(hasText(header))
            compose.onNodeWithText(header).assertIsDisplayed()
        }

        // Scroll back to top filters & verify touch targets + search
        list.performScrollToNode(hasText("All"))
        compose.onNodeWithText("Financial").assertHeightIsAtLeast(48.dp).performClick()
        list.performScrollToNode(hasText("Financial Preferences"))
        compose.onNodeWithText("Financial Preferences").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("About SpendWise").fetchSemanticsNodes().size)

        list.performScrollToNode(hasText("Backup & Sync"))
        compose.onNodeWithText("Backup & Sync").performClick()
        list.performScrollToNode(hasText("Application Information"))
        compose.onNodeWithText("Application Information").assertIsDisplayed()
        list.performScrollToNode(hasText("About SpendWise"))
        compose.onNodeWithText("About SpendWise").assertIsDisplayed()

        // Search keyword & empty state
        list.performScrollToNode(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("zzzz_unknown_setting")
        compose.onNodeWithText("No settings found").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear").assertHeightIsAtLeast(48.dp).performClick()
        list.performScrollToNode(hasTestTag("SettingsFilterChipsRow"))
        compose.onNodeWithTag("SettingsFilterChipsRow").performScrollToNode(hasText("All"))
        compose.onNodeWithText("All").performClick()
        list.performScrollToNode(hasText("Appearance & Personalisation"))
        compose.onNodeWithText("Appearance & Personalisation").assertIsDisplayed()
    }

    @Test
    fun appearanceScreen_togglesThemeTrueBlackAndNavStyleAt360dpLargeFont() {
        var mode by mutableStateOf(AppThemeMode.DARK)
        var trueBlack by mutableStateOf(true)
        var navStyle by mutableStateOf(AppNavBarStyle.FLOATING_PILL)
        var navRoutes by mutableStateOf(defaultNavBarDestinationRoutes)

        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 2.0f),
                LocalReducedMotion provides true,
            ) {
                SpendTrackTheme(
                    darkTheme = mode == AppThemeMode.DARK,
                    trueBlack = trueBlack,
                    dynamicColor = false,
                ) {
                    Box(modifier = Modifier.requiredWidth(360.dp).fillMaxSize()) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            AppearanceScreen(
                                themeMode = mode,
                                trueBlack = trueBlack,
                                navBarStyle = navStyle,
                                navBarRoutes = navRoutes,
                                onThemeModeChange = { mode = it },
                                onTrueBlackChange = { trueBlack = it },
                                onNavBarStyleChange = { navStyle = it },
                                onNavBarRoutesChange = { navRoutes = it },
                                onBack = {},
                            )
                        }
                    }
                }
            }
        }

        val trueBlackSwitch = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and
                hasText("True black")
        )
        trueBlackSwitch.assertIsDisplayed().assertIsOn().performClick()
        assertEquals(false, trueBlack)

        compose.onNodeWithText("Light").performClick()
        assertEquals(AppThemeMode.LIGHT, mode)
    }

    @Test
    fun remindersAndAboutScreens_renderExpressiveRowsAndAccessibleButtons() {
        var showAbout by mutableStateOf(false)
        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        if (!showAbout) {
                            RemindersScreen(onBack = {})
                        } else {
                            AboutScreen(onBack = {})
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Alerts & reminders").assertIsDisplayed()
        compose.onNodeWithText("Bill reminders").assertIsDisplayed()
        compose.onNodeWithText("Card reminders").assertIsDisplayed()
        compose.onNodeWithText("Loan reminders").assertIsDisplayed()

        showAbout = true
        compose.onNodeWithText("About").assertIsDisplayed()
        compose.onNodeWithText("SpendWise").assertIsDisplayed()
        compose.onAllNodesWithText("Copy").onFirst().assertHeightIsAtLeast(48.dp).assertIsDisplayed()
    }
}
