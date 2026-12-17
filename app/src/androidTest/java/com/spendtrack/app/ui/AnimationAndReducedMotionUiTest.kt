package com.spendtrack.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.components.LocalSkeletonShimmerProgress
import com.spendtrack.app.ui.components.ProvideSkeletonShimmer
import com.spendtrack.app.ui.screens.CategoriesScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnimationAndReducedMotionUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun provideSkeletonShimmer_disablesInfiniteSweepWhenReducedMotionEnabled() {
        var observedProgress = 0f
        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    ProvideSkeletonShimmer(reducedMotion = true) {
                        observedProgress = LocalSkeletonShimmerProgress.current
                    }
                }
            }
        }
        assertEquals(-1f, observedProgress, 0.0001f)
    }

    @Test
    fun expandableCategoryForm_transitionsWithoutDelayUnderNormalAndReducedMotion() {
        var reduced by mutableStateOf(true)
        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(LocalReducedMotion provides reduced) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        CategoriesScreen(
                            categories = emptyList(),
                            onBack = {},
                            onAdd = { _, _, _ -> },
                            onUpdate = {},
                            onDelete = {},
                        )
                    }
                }
            }
        }

        // Expanding Add category -> Income immediately exposes Record as income option
        compose.onNodeWithContentDescription("Add category").performClick()
        compose.onNodeWithText("Income").performClick()
        compose.onNodeWithText("Record as income").assertIsDisplayed()

        // Switching to Expense hides it, and toggling back under normal motion works smoothly
        reduced = false
        compose.onNodeWithText("Expense").performClick()
        compose.onNodeWithText("Income").performClick()
        compose.onNodeWithText("Record as income").assertIsDisplayed()
    }
}
