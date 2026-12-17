package com.spendtrack.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.StandardCategories
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.screens.CategoriesScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CategoriesFlowUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun categoriesScreen_floatingDockSwitchingAddEditDeleteAndBackWorkCleanly() {
        var backCalls = 0
        val categoriesState = mutableStateOf(UiScreenshotFixtures.categories)
        val added = mutableListOf<Triple<String, Boolean, Boolean>>()
        val updated = mutableListOf<CategoryEntity>()
        val deleted = mutableListOf<CategoryEntity>()

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.requiredWidth(360.dp).fillMaxSize()) {
                            CategoriesScreen(
                                categories = categoriesState.value,
                                onBack = { backCalls++ },
                                onAdd = { name, income, rec ->
                                    added.add(Triple(name, income, rec))
                                    val nextId = (categoriesState.value.maxOfOrNull { it.id } ?: 0L) + 1L
                                    categoriesState.value = categoriesState.value + CategoryEntity(
                                        id = nextId,
                                        name = name,
                                        isIncomeCategory = income,
                                        recordAsIncome = rec,
                                    )
                                },
                                onUpdate = { edited ->
                                    updated.add(edited)
                                    categoriesState.value = categoriesState.value.map {
                                        if (it.id == edited.id) edited else it
                                    }
                                },
                                onDelete = { removed ->
                                    deleted.add(removed)
                                    categoriesState.value = categoriesState.value.filterNot { it.id == removed.id }
                                },
                            )
                        }
                    }
                }
            }
        }

        // Top bar Back target >= 48dp + total configured badge + title + uppercase primary label
        compose.onNodeWithContentDescription("Back")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, backCalls)

        compose.onNodeWithText("8 configured").assertIsDisplayed()
        compose.onNodeWithText("Categories").assertIsDisplayed()
        compose.onNodeWithText("EXPENSE CATEGORIES (6)").assertIsDisplayed()

        // Old top full-width Add category text button is removed
        compose.onNodeWithText("Add category").assertDoesNotExist()

        // Floating dock with accessible Role.Tab + selected semantics
        compose.onNodeWithTag("CategoriesFloatingDock").assertIsDisplayed()
        compose.onNodeWithTag("CategoriesFloatingToolbar").assertIsDisplayed()
        compose.onNodeWithTag("CategoriesAddFab").assertIsDisplayed()
            .assertWidthIsAtLeast(56.dp)
            .assertHeightIsAtLeast(56.dp)

        val expenseTab = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasText("Expense (6)"),
        )
        val incomeTab = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasText("Income (2)"),
        )
        expenseTab.assertIsSelected()
        incomeTab.assertIsNotSelected()

        // Switch to Income tab
        incomeTab.performClick()
        incomeTab.assertIsSelected()
        expenseTab.assertIsNotSelected()
        compose.onNodeWithText("INCOME CATEGORIES (2)").assertIsDisplayed()
        compose.onNodeWithText("Salary").assertIsDisplayed()

        // Add Category FAB preselects active Income type and exposes Record as income
        compose.onNodeWithContentDescription("Add category").performClick()
        compose.onNodeWithTag("AddCategorySheet").assertIsDisplayed()
        compose.onNodeWithText("Record as income").assertIsDisplayed()
        compose.onNodeWithText("Save category").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Category name")).performTextInput("Freelance Bonus")
        compose.onNodeWithText("Save category").assertIsEnabled().performClick()

        assertEquals(listOf(Triple("Freelance Bonus", true, true)), added)
        compose.onNodeWithText("9 configured").assertIsDisplayed()
        compose.onNodeWithText("INCOME CATEGORIES (3)").assertIsDisplayed()

        // Edit via trailing circular Edit action (>=48dp)
        compose.onNodeWithContentDescription("Edit Freelance Bonus")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithText("Manage category").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("Category name")).performTextReplacement("Consulting")
        compose.onNodeWithText("Save").performClick()
        assertEquals("Consulting", updated.single().name)
        compose.onNodeWithText("Consulting").assertIsDisplayed()

        // Edit via card tap & delete
        compose.onNodeWithTag("CategoryDeckCard_9").performClick()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(1, deleted.size)
        compose.onNodeWithText("8 configured").assertIsDisplayed()
    }

    @Test
    fun categoriesScreen_emptySingleMultipleScrollClearanceAndThemes200FontScale() {
        val longSeeded = StandardCategories.ALL.mapIndexed { idx, spec ->
            CategoryEntity(
                id = (idx + 1).toLong(),
                name = if (idx == 2) "Very Long Food Dining & Cafe Subscription Category" else spec.name,
                isIncomeCategory = spec.isIncomeCategory,
                isSystemFallback = spec.isSystemFallback,
                isSystemCategory = spec.isSystemCategory,
                recordAsIncome = spec.recordAsIncome,
                externalKey = spec.externalKey,
            )
        }
        val extraExpenses = (100L..108L).map { id ->
            CategoryEntity(id = id, name = "Custom Expense $id", isIncomeCategory = false)
        }

        val categoriesState = mutableStateOf<List<CategoryEntity>>(emptyList())
        val widthState = mutableStateOf(360.dp)
        val darkState = mutableStateOf(true)
        val oledState = mutableStateOf(true)
        val dynamicState = mutableStateOf(false)
        val fontScaleState = mutableStateOf(1.0f)
        val scrollToRightState = mutableStateOf(false)

        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalReducedMotion provides true,
                LocalDensity provides Density(baseDensity.density, fontScaleState.value),
            ) {
                SpendTrackTheme(
                    darkTheme = darkState.value,
                    dynamicColor = dynamicState.value,
                    trueBlack = oledState.value,
                ) {
                    val horizontalScroll = rememberScrollState()
                    LaunchedEffect(widthState.value, fontScaleState.value, scrollToRightState.value) {
                        if (scrollToRightState.value) {
                            horizontalScroll.scrollTo(horizontalScroll.maxValue)
                        } else {
                            horizontalScroll.scrollTo(0)
                        }
                    }
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize().horizontalScroll(horizontalScroll)) {
                            Box(Modifier.width(widthState.value).fillMaxHeight()) {
                                CategoriesScreen(
                                    categories = categoriesState.value,
                                    onBack = {},
                                    onAdd = { _, _, _ -> },
                                    onUpdate = {},
                                    onDelete = {},
                                )
                            }
                        }
                    }
                }
            }
        }

        // Empty state for Expense and Income
        compose.onNodeWithText("No Expense Categories").assertIsDisplayed()
        compose.onNodeWithTag("CategoriesTabIncome").performClick()
        compose.onNodeWithText("No Income Categories").assertIsDisplayed()
        compose.onNodeWithTag("CategoriesTabExpense").performClick()

        // Single item state
        compose.runOnIdle {
            categoriesState.value = listOf(CategoryEntity(id = 50L, name = "Solo Expense"))
        }
        compose.onNodeWithText("EXPENSE CATEGORIES (1)").assertIsDisplayed()
        compose.onNodeWithTag("CategoryDeckCard_50").assertIsDisplayed()

        // Many items -> final card scrolls cleanly above the floating dock
        compose.runOnIdle {
            categoriesState.value = longSeeded + extraExpenses
        }
        compose.onNodeWithText("EXPENSE CATEGORIES (18)").assertIsDisplayed()
        compose.onNodeWithTag("CategoriesLazyColumn").performScrollToNode(hasTestTag("CategoryDeckCard_108"))
        compose.onNodeWithTag("CategoriesLazyColumn").performTouchInput { swipeUp() }
        compose.waitForIdle()
        val lastCardBounds = compose.onNodeWithTag("CategoryDeckCard_108").getUnclippedBoundsInRoot()
        val dockBounds = compose.onNodeWithTag("CategoriesFloatingDock").getUnclippedBoundsInRoot()
        assertTrue(
            "Final category card (${lastCardBounds.bottom}) must scroll cleanly above dock (${dockBounds.top})",
            lastCardBounds.bottom <= dockBounds.top + 1.dp,
        )

        // Responsive toolbar across 360dp, 412dp, and 600dp at 100%, 150%, and 200% font scales
        // without shrinking labels below readable labelLarge size (14sp)
        val layoutMatrix = listOf(
            Triple(360.dp, 1.0f, false to false),
            Triple(360.dp, 1.5f, true to false),
            Triple(360.dp, 2.0f, false to false),
            Triple(412.dp, 1.5f, true to true),
            Triple(412.dp, 2.0f, true to false),
            Triple(600.dp, 2.0f, true to true),
        )
        for ((viewportWidth, scale, themeFlags) in layoutMatrix) {
            compose.onNodeWithTag("CategoriesLazyColumn").performScrollToIndex(0)
            compose.runOnIdle {
                widthState.value = viewportWidth
                fontScaleState.value = scale
                darkState.value = themeFlags.first
                oledState.value = themeFlags.second
                dynamicState.value = !themeFlags.first
            }
            compose.waitForIdle()
            compose.runOnIdle { scrollToRightState.value = false }
            compose.waitForIdle()
            for (text in listOf("Categories", "28 configured", "Expense (18)", "Income (9)")) {
                if (text == "28 configured") {
                    compose.runOnIdle { scrollToRightState.value = true }
                    compose.waitForIdle()
                } else if (text == "Expense (18)") {
                    compose.runOnIdle { scrollToRightState.value = false }
                    compose.waitForIdle()
                }
                val currentRootLeft = compose.onNodeWithTag("CategoriesScreenRoot").getUnclippedBoundsInRoot().left
                val node = compose.onNodeWithText(text, useUnmergedTree = true)
                node.assertIsDisplayed()
                val bounds = node.getUnclippedBoundsInRoot()
                assertTrue("$text fits $viewportWidth at ${scale}x", (bounds.right - currentRootLeft) <= viewportWidth + 1.dp)
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val resolved = layouts.firstOrNull()
                assertNotNull(resolved)
                assertFalse("$text exceeded maxLines at $viewportWidth/${scale}x", resolved!!.multiParagraph.didExceedMaxLines)
                for (lineIdx in 0 until resolved.lineCount) {
                    assertFalse("$text ellipsized at line $lineIdx ($viewportWidth/${scale}x)", resolved.isLineEllipsized(lineIdx))
                    assertTrue(resolved.getLineRight(lineIdx) <= resolved.size.width + 1f)
                }
                if (text.startsWith("Expense") || text.startsWith("Income")) {
                    assertTrue(
                        "$text fontSize=${resolved.layoutInput.style.fontSize} must remain readable (>= 13.5sp)",
                        resolved.layoutInput.style.fontSize >= 13.5.sp,
                    )
                }
            }
            compose.onNodeWithTag("CategoriesTabExpense").assertHeightIsAtLeast(48.dp)
            compose.onNodeWithTag("CategoriesTabIncome").assertHeightIsAtLeast(48.dp)
            compose.runOnIdle { scrollToRightState.value = true }
            compose.waitForIdle()
            compose.onNodeWithTag("CategoriesAddFab").assertIsDisplayed().assertHeightIsAtLeast(56.dp)
            compose.runOnIdle { scrollToRightState.value = false }
            compose.waitForIdle()
        }
    }

    @Test
    fun categoryDialogs_ordinaryAndProtectedAlignmentAcrossThemesAnd200FontScale() {
        val protectedCategory = CategoryEntity(
            id = 900L,
            name = "Net Settlement Round-off",
            isIncomeCategory = false,
            isSystemCategory = true,
            isSystemFallback = true,
        )
        val editableIncomeCategory = CategoryEntity(
            id = 901L,
            name = "Consulting Income",
            isIncomeCategory = true,
            recordAsIncome = true,
        )
        val categoriesState = mutableStateOf(listOf(editableIncomeCategory, protectedCategory))
        val darkState = mutableStateOf(false)
        val oledState = mutableStateOf(false)
        val fontScaleState = mutableStateOf(1.0f)

        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalReducedMotion provides true,
                LocalDensity provides Density(baseDensity.density, fontScaleState.value),
            ) {
                SpendTrackTheme(
                    darkTheme = darkState.value,
                    dynamicColor = false,
                    trueBlack = oledState.value,
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.requiredWidth(360.dp).fillMaxSize()) {
                            CategoriesScreen(
                                categories = categoriesState.value,
                                onBack = {},
                                onAdd = { _, _, _ -> },
                                onUpdate = {},
                                onDelete = {},
                            )
                        }
                    }
                }
            }
        }

        val themeAndScaleMatrix = listOf(
            Triple(false, false, 1.0f), // Light 100%
            Triple(true, false, 1.5f),  // Dark 150%
            Triple(true, true, 2.0f),   // OLED 200%
        )
        for ((dark, oled, scale) in themeAndScaleMatrix) {
            compose.runOnIdle {
                darkState.value = dark
                oledState.value = oled
                fontScaleState.value = scale
            }
            compose.waitForIdle()

            // Verify Add Category sheet Record as income alignment
            compose.onNodeWithTag("CategoriesAddFab").performClick()
            compose.onNodeWithTag("AddCategorySheet").assertIsDisplayed()
            compose.onNodeWithText("Income").performClick()
            val addRecordRow = compose.onNodeWithTag("AddCategoryRecordAsIncomeRow")
            addRecordRow.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            val addTitleBounds = compose.onNodeWithText("Record as income", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val addSupportBounds = compose.onNodeWithText(
                "Count towards monthly income (turn off for returns or refunds)",
                useUnmergedTree = true,
            ).getUnclippedBoundsInRoot()
            assertTrue(
                "Supporting text left (${addSupportBounds.left}) must align with label (${addTitleBounds.left})",
                abs(addTitleBounds.left.value - addSupportBounds.left.value) <= 1f,
            )
            compose.onNodeWithContentDescription("Cancel").performClick()

            // Verify ordinary Income category Manage dialog alignment across all 3 rows + supporting text
            compose.onNodeWithTag("CategoriesTabIncome").performClick()
            compose.onNodeWithTag("CategoryDeckCard_901").performClick()
            compose.onNodeWithText("Manage category").assertIsDisplayed()
            compose.onNodeWithTag("ManageCategoryIncomeRow").assertHeightIsAtLeast(48.dp)
            compose.onNodeWithTag("ManageCategoryRecordAsIncomeRow").assertHeightIsAtLeast(48.dp)
            compose.onNodeWithTag("ManageCategoryDisableRow").assertHeightIsAtLeast(48.dp)
            val incomeLabelBounds = compose.onNodeWithText("Income category", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val recordLabelBounds = compose.onNodeWithText("Record as income", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val recordSupportBounds = compose.onNodeWithText(
                "Count towards monthly income (turn off for returns or refunds)",
                useUnmergedTree = true,
            ).getUnclippedBoundsInRoot()
            val disableLabelBounds = compose.onNodeWithText(
                "Disable category (hide from new transactions)",
                useUnmergedTree = true,
            ).getUnclippedBoundsInRoot()
            assertTrue(abs(incomeLabelBounds.left.value - recordLabelBounds.left.value) <= 1f)
            assertTrue(abs(recordLabelBounds.left.value - recordSupportBounds.left.value) <= 1f)
            assertTrue(abs(incomeLabelBounds.left.value - disableLabelBounds.left.value) <= 1f)
            compose.onNodeWithText("Cancel").performClick()
        }

        // Verify protected system category dialog (disabled controls + aligned checkboxes & explanatory text)
        compose.runOnIdle {
            categoriesState.value = listOf(
                protectedCategory.copy(isIncomeCategory = true, recordAsIncome = true),
            )
        }
        compose.onNodeWithTag("CategoryDeckCard_900").performClick()
        compose.onNodeWithText("Manage category").assertIsDisplayed()
        compose.onNodeWithTag("ManageCategoryIncomeRow").assertIsNotEnabled()
        compose.onNodeWithTag("ManageCategoryRecordAsIncomeRow").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("ManageCategoryDisableRow").assertIsNotEnabled()
        val sysIncomeBounds = compose.onNodeWithText("Income category", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val sysRecordBounds = compose.onNodeWithText("Record as income", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val sysSupportBounds = compose.onNodeWithText(
            "Count towards monthly income (turn off for returns or refunds)",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        val sysDisableBounds = compose.onNodeWithText(
            "Disable category (hide from new transactions)",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        assertTrue(abs(sysIncomeBounds.left.value - sysRecordBounds.left.value) <= 1f)
        assertTrue(abs(sysRecordBounds.left.value - sysSupportBounds.left.value) <= 1f)
        assertTrue(abs(sysIncomeBounds.left.value - sysDisableBounds.left.value) <= 1f)
        val protectedText = compose.onNodeWithTag("ManageCategoryExplanatoryText")
        protectedText.assertIsDisplayed()
        val protectedBounds = protectedText.getUnclippedBoundsInRoot()
        assertTrue("Protected note fits 360dp at 200%", protectedBounds.right <= 360.dp)
        compose.onNodeWithText("Done").performClick()
    }
}
