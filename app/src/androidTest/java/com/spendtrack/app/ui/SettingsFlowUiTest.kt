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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.sync.remote.CloudAuthManagerProvider
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.screens.AboutScreen
import com.spendtrack.app.ui.screens.AppearanceScreen
import com.spendtrack.app.ui.screens.DataScreen
import com.spendtrack.app.ui.screens.RemindersScreen
import com.spendtrack.app.ui.screens.Settings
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
    fun settingsHome_displaysSimplifiedGroups_filtersAndSearchesWithoutRemovedTiles() {
        var biometric by mutableStateOf(false)
        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    Box(Modifier.requiredWidth(360.dp).fillMaxSize()) {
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
        }

        // Hero footer renders cleanly at 360dp
        compose.onNodeWithText("Offline-first").assertIsDisplayed()
        compose.onNodeWithText("On-device PDFs").assertIsDisplayed()

        val list = compose.onNodeWithTag("SettingsLazyColumn")
        val sectionHeaders = listOf(
            "Appearance & Personalisation",
            "Financial Preferences",
            "Notifications & Automation",
            "Security & Privacy",
            "Backup & Data Management",
            "Application Information",
        )
        for (header in sectionHeaders) {
            list.performScrollToNode(hasText(header))
            compose.onNodeWithText(header).assertIsDisplayed()
        }

        // Removed sections & tiles must be absent
        compose.onNodeWithText("Navigation & Interactions").assertDoesNotExist()
        compose.onNodeWithText("Navigation Bar & Tabs").assertDoesNotExist()
        compose.onNodeWithText("Hide Amounts").assertDoesNotExist()
        compose.onNodeWithText("Cloud Sync").assertDoesNotExist()
        compose.onNodeWithText("Backup & Synchronisation").assertDoesNotExist()

        // Retained controls remain accessible
        list.performScrollToNode(hasText("Biometric Authentication"))
        compose.onNodeWithText("Biometric Authentication").assertIsDisplayed()
        list.performScrollToNode(hasText("Data Health & Balance Audit"))
        compose.onNodeWithText("Data Health & Balance Audit").assertIsDisplayed()
        list.performScrollToNode(hasText("Data, Import & Backups"))
        compose.onNodeWithText("Data, Import & Backups").assertIsDisplayed()

        // Filter chips work without removed Cloud Sync / Backup & Sync labels
        list.performScrollToNode(hasText("All"))
        compose.onNodeWithText("Financial").assertHeightIsAtLeast(48.dp).performClick()
        list.performScrollToNode(hasText("Financial Preferences"))
        compose.onNodeWithText("Financial Preferences").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("About SpendWise").fetchSemanticsNodes().size)

        list.performScrollToNode(hasText("Backup & Data"))
        compose.onNodeWithText("Backup & Data").performClick()
        list.performScrollToNode(hasText("Backup & Data Management"))
        compose.onNodeWithText("Backup & Data Management").assertIsDisplayed()
        list.performScrollToNode(hasText("Application Information"))
        compose.onNodeWithText("Application Information").assertIsDisplayed()
        list.performScrollToNode(hasText("About SpendWise"))
        compose.onNodeWithText("About SpendWise").assertIsDisplayed()

        // Removed controls must yield zero search results
        for (obsoleteQuery in listOf("Navigation Bar", "Hide Amounts", "Cloud Sync")) {
            list.performScrollToNode(hasSetTextAction())
            compose.onNode(hasSetTextAction()).performTextInput(obsoleteQuery)
            compose.onNodeWithText("No settings found").assertIsDisplayed()
            compose.onNodeWithContentDescription("Clear").assertHeightIsAtLeast(48.dp).performClick()
        }

        list.performScrollToNode(hasTestTag("SettingsFilterChipsRow"))
        compose.onNodeWithTag("SettingsFilterChipsRow").performScrollToNode(hasText("All"))
        compose.onNodeWithText("All").performClick()
        list.performScrollToNode(hasText("Appearance & Personalisation"))
        compose.onNodeWithText("Appearance & Personalisation").assertIsDisplayed()
    }

    @Test
    fun appearanceScreen_retainsThemeAndTrueBlack_withoutNavBarControlsAt360dpLargeFont() {
        var mode by mutableStateOf(AppThemeMode.DARK)
        var trueBlack by mutableStateOf(true)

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
                                onThemeModeChange = { mode = it },
                                onTrueBlackChange = { trueBlack = it },
                                onBack = {},
                            )
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Navigation bar").assertDoesNotExist()
        compose.onNodeWithText("Floating pill").assertDoesNotExist()
        compose.onNodeWithText("Material bar").assertDoesNotExist()
        compose.onNodeWithText("Customize nav bar icons").assertDoesNotExist()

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
    fun dataScreen_retainsImportBackupRestore_withoutDuplicateDataHealthEntry() {
        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        DataScreen(
                            viewModel = viewModel(),
                            restoreBackupUri = null,
                            onRestoreBackupUriConsumed = {},
                            onPickRestoreBackup = {},
                            onCreateBackup = {},
                            onBack = {},
                            onImportStatement = {},
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Data & backup").assertIsDisplayed()
        compose.onNodeWithText("Import statement").assertIsDisplayed()
        compose.onNodeWithText("Create backup").assertIsDisplayed()
        compose.onNodeWithText("Restore backup").assertIsDisplayed()
        compose.onNodeWithText("Data Health & Balance Audit").assertDoesNotExist()
    }

    @Test
    fun remindersAndAboutScreens_renderExpressiveRowsLauncherIconAndAccessibleButtons() {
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
        compose.onNodeWithTag("AboutLauncherIcon").assertIsDisplayed()
        compose.onNodeWithText("SpendWise").assertIsDisplayed()
        compose.onAllNodesWithText("Copy").onFirst().assertHeightIsAtLeast(48.dp).assertIsDisplayed()
    }

    @Test
    fun settingsHome_lightTheme360dpLargeFont_rendersHeroFooterAndSectionsWithoutErrors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previousName = UserProfilePreferences.get(context).displayName
        UserProfilePreferences.setDisplayName(context, "")
        try {
            compose.setContent {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale = 2.0f),
                    LocalReducedMotion provides true,
                ) {
                    SpendTrackTheme(darkTheme = false, trueBlack = false, dynamicColor = false) {
                        Box(Modifier.requiredWidth(360.dp).fillMaxSize()) {
                            Surface(color = MaterialTheme.colorScheme.background) {
                                Settings(
                                    accounts = 2,
                                    categories = 6,
                                    activeFdCount = 1,
                                    activeRecurringCount = 2,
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
                                    biometricEnabled = false,
                                    onBiometricPreferenceChange = {},
                                    themeMode = AppThemeMode.LIGHT,
                                    trueBlack = false,
                                    pendingDraftCount = 0,
                                )
                            }
                        }
                    }
                }
            }

            val settingsList = compose.onNodeWithTag("SettingsLazyColumn")
            settingsList.performScrollToNode(hasText("Local Profile"))
            compose.onAllNodesWithText("Local Profile").onFirst().assertIsDisplayed()
            compose.onNodeWithText("Offline-first").assertIsDisplayed()
            compose.onNodeWithText("On-device PDFs").assertIsDisplayed()
            val expectedActionText = when (CloudAuthManagerProvider.get(context.applicationContext).authState.value) {
                is CloudAuthState.SignedIn -> "Sync"
                CloudAuthState.SignedOut,
                CloudAuthState.Disabled -> "Log In"
                CloudAuthState.Unconfigured,
                is CloudAuthState.CrossAccountConflict -> "Profile"
            }
            settingsList.performScrollToNode(hasText(expectedActionText))
            compose.onNodeWithText(expectedActionText).assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        } finally {
            UserProfilePreferences.setDisplayName(context, previousName)
        }
    }
}
