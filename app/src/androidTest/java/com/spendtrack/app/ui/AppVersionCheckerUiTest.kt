package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.screens.AboutScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.update.AppUpdateCheckController
import com.spendtrack.app.ui.update.AppUpdateFetchResponse
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppVersionCheckerUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aboutScreen_displaysErrorThenRetriesToUpdateAvailableAt360dpOledLargeFont() {
        var online = false
        var attempt = 0
        val controller = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { online },
            fetchLatestRelease = {
                attempt++
                if (attempt == 1) {
                    AppUpdateFetchResponse.HttpError(503, "Unavailable")
                } else {
                    AppUpdateFetchResponse.HttpSuccess(
                        """{"tag_name": "v3.1.0", "name": "SpendWise v3.1.0", "draft": false}"""
                    )
                }
            },
            ioDispatcher = Dispatchers.Unconfined,
        )

        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale = 2.0f),
                LocalReducedMotion provides true,
            ) {
                SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                    Box(Modifier.requiredWidth(360.dp).fillMaxSize()) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            AboutScreen(onBack = {}, updateController = controller)
                        }
                    }
                }
            }
        }

        // Initially offline: never claims Up to date, shows Offline + Retry, omits redundant Installed badge
        compose.onNodeWithTag("AboutLauncherIcon").assertIsDisplayed()
        compose.onNodeWithText("Offline").assertIsDisplayed()
        compose.onNodeWithText("Up to date").assertDoesNotExist()
        compose.onNodeWithText("Installed: v3.0.2").assertDoesNotExist()
        compose.onNodeWithText("Retry").assertHeightIsAtLeast(48.dp).performClick()

        online = true
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("Unable to check").assertIsDisplayed()
        compose.onNodeWithText("Up to date").assertDoesNotExist()
        compose.onNodeWithText("Retry").assertHeightIsAtLeast(48.dp).performClick()

        compose.onNodeWithText("Update available").assertIsDisplayed()
        compose.onNodeWithText("Installed: v3.0.2").assertDoesNotExist()
        compose.onNodeWithText("Available: v3.1.0").assertIsDisplayed()
        compose.onNodeWithText("Open Release").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        compose.onNodeWithText("Check again").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        assertEquals(2, attempt)
    }

    @Test
    fun aboutScreen_upToDateState_omitsRedundantVersionBadgesAndDescription() {
        val controller = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { true },
            fetchLatestRelease = {
                AppUpdateFetchResponse.HttpSuccess(
                    """{"tag_name": "v3.0.2", "name": "SpendWise v3.0.2", "draft": false}"""
                )
            },
            ioDispatcher = Dispatchers.Unconfined,
        )

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, trueBlack = false, dynamicColor = false) {
                    Box(Modifier.requiredWidth(360.dp).fillMaxSize()) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            AboutScreen(onBack = {}, updateController = controller)
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag("AboutLauncherIcon").assertIsDisplayed()
        compose.onNodeWithText("Release Status").assertIsDisplayed()
        compose.onNodeWithText("Up to date").assertIsDisplayed()
        compose.onNodeWithText("Check again").assertHeightIsAtLeast(48.dp).assertIsDisplayed()

        compose.onNodeWithText("Installed v3.0.2 matches latest v3.0.2").assertDoesNotExist()
        compose.onNodeWithText("Installed: v3.0.2").assertDoesNotExist()
        compose.onNodeWithText("Latest: v3.0.2").assertDoesNotExist()
    }
}
