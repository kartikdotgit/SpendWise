package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.charts.AnalyticsScreen
import com.spendtrack.app.ui.charts.SpendingAnalyticsCard
import com.spendtrack.app.ui.theme.SpendTrackTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CategoryBreakdownDonutUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun assertFits(text: String) {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val line = layouts.single()
        assertEquals(1, line.lineCount)
        assertFalse("$text clipped at ${line.size} vs ${line.multiParagraph.width} by ${line.multiParagraph.height}", line.hasVisualOverflow)
        assertFalse("$text ellipsized", line.isLineEllipsized(0))
    }

    private fun sampleCategories(): List<CategoryEntity> = listOf(
        CategoryEntity(id = 1L, name = "Salary", isIncomeCategory = true),
        CategoryEntity(id = 2L, name = "Interest", isIncomeCategory = true),
        CategoryEntity(id = 3L, name = "Rent", isIncomeCategory = false),
        CategoryEntity(id = 4L, name = "Shopping", isIncomeCategory = false),
    )

    private fun sampleTransactions(): List<TransactionEntity> {
        val today = LocalDate.now().toEpochDay()
        return listOf(
            TransactionEntity(id = 1L, accountId = 1L, categoryId = 1L, amountPaise = 23_350_00L, type = TransactionType.INCOME, dateEpochDay = today, description = "Payroll"),
            TransactionEntity(id = 2L, accountId = 1L, categoryId = 2L, amountPaise = 166_48L, type = TransactionType.INCOME, dateEpochDay = today, description = "Interest"),
            TransactionEntity(id = 3L, accountId = 1L, categoryId = 3L, amountPaise = 3_200_00L, type = TransactionType.EXPENSE, dateEpochDay = today, description = "Rent"),
            TransactionEntity(id = 4L, accountId = 1L, categoryId = 4L, amountPaise = 46_50L, type = TransactionType.EXPENSE, dateEpochDay = today, description = "Shop"),
        )
    }

    @Test
    fun compactCategoryBreakdown_hidesList_keepsCompactChips_andSupportsSelection() {
        compose.setContent {
            SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                Box(modifier = Modifier.requiredWidth(372.dp).padding(16.dp)) {
                    SpendingAnalyticsCard(
                        transactions = sampleTransactions(),
                        categories = sampleCategories(),
                    )
                }
            }
        }

        // Switch to Categories tab
        compose.onNodeWithText("Categories").performClick()

        // Verify stacked list & old bottom flow selector are gone
        compose.onNodeWithText("Show fewer").assertDoesNotExist()
        compose.onNodeWithText("Expenses ·", substring = true).assertDoesNotExist()

        // Verify Expense / Income compact chips render completely & track stays 32-34dp inside >=48dp touch targets
        assertFits("Expense")
        assertFits("Income")
        assertFits("Category Breakdown")
        for (side in listOf("EXPENSES", "INCOME")) {
            val pill = compose.onNodeWithTag("FlowChipVisual_$side", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertTrue("Visible pill height", pill.bottom - pill.top in 31.5.dp..34.5.dp)
        }

        val trackBounds = compose.onNodeWithTag("FlowChipTrack").getUnclippedBoundsInRoot()
        val trackHeight = trackBounds.bottom - trackBounds.top
        assertTrue("Expected compact track 32..34dp, got $trackHeight", trackHeight in 32.dp..34.5.dp)

        compose.onNodeWithTag("FlowChip_EXPENSES").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithTag("FlowChip_INCOME").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

        val expBounds = compose.onNodeWithTag("FlowChip_EXPENSES").getUnclippedBoundsInRoot()
        val incBounds = compose.onNodeWithTag("FlowChip_INCOME").getUnclippedBoundsInRoot()
        assertTrue("Adjacent touch targets must not overlap", expBounds.right <= incBounds.left)

        // Horizontal header layout at 372dp width
        val titleBounds = compose.onNodeWithTag("BreakdownHeaderMeta").getUnclippedBoundsInRoot()
        assertTrue("Expected horizontal placement at 372dp", titleBounds.right <= trackBounds.left)

        // Default center retains Total Expense & total amount
        compose.onNodeWithText("Total Expense").assertIsDisplayed()
        compose.onNodeWithText("₹3,246.50").assertIsDisplayed()

        // Switch to Income chip and verify label updates & Total Income shows
        compose.onNodeWithTag("FlowChip_INCOME").performClick()
        compose.onNodeWithText("Total Income").assertIsDisplayed()
        compose.onNodeWithText("₹23,516.48").assertIsDisplayed()

        // Cycle category via TalkBack Next category custom action (even small slices accessible!)
        val donut = compose.onNodeWithTag("CategoryDonutChart")
        val nextAction = donut.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .first { it.label == "Next category" }
        compose.runOnUiThread { nextAction.action() }
        compose.onNodeWithText("Salary").assertIsDisplayed()
        compose.onNodeWithText("₹23,350.00").assertIsDisplayed()
        compose.onNodeWithText("99.3%").assertIsDisplayed()

        // Switch back to Expense clears stale Income selection
        compose.onNodeWithTag("FlowChip_EXPENSES").performClick()
        compose.onNodeWithText("Total Expense").assertIsDisplayed()
        compose.onNodeWithText("Salary").assertDoesNotExist()
    }

    @Test
    fun narrowOrLargeFont_triggersTwoRowFallback_andLargeCurrencyFitsSingleLine() {
        val largeTx = listOf(
            TransactionEntity(
                id = 10L,
                accountId = 1L,
                categoryId = 3L,
                amountPaise = 1_23_45_678_90L,
                type = TransactionType.EXPENSE,
                dateEpochDay = LocalDate.now().toEpochDay(),
                description = "Large Expense",
            ),
        )
        val largeFont = mutableStateOf(false)
        compose.setContent {
            val baseDensity = LocalDensity.current
            val fontScale = if (largeFont.value) 2f else 1.35f
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale)) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false) {
                    Box(modifier = Modifier.requiredWidth(if (largeFont.value) 256.dp else 300.dp).padding(12.dp)) {
                        SpendingAnalyticsCard(
                            transactions = largeTx,
                            categories = sampleCategories(),
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Categories").performClick()

        val metaBounds = compose.onNodeWithTag("BreakdownHeaderMeta").getUnclippedBoundsInRoot()
        val trackBounds = compose.onNodeWithTag("FlowChipTrack").getUnclippedBoundsInRoot()
        assertTrue("Expected stacked 2-row fallback on narrow + 1.35x font", trackBounds.top >= metaBounds.bottom - 10.dp)

        // Complete 15-character Indian amount must stay single-line inside donut hole
        assertFits("₹1,23,45,678.90")
        assertFits("Total Expense")
        assertFits("Expense")
        assertFits("Income")

        // Resizing the same composition must not reuse the wider amount layout.
        compose.onNodeWithText("Month").performClick()
        compose.runOnIdle { largeFont.value = true }
        listOf("₹1,23,45,678.90", "Total Expense", "Expense", "Income", "Expenses", "Categories",
            "Week", "Month", "Year").forEach(::assertFits)
    }

    @Test
    fun sliceAndCentreTaps_periodChanges_andRemovedData_resetTheReadout() {
        val rows = mutableStateOf(sampleTransactions())
        val categories = sampleCategories()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(dynamicColor = false) {
                    SpendingAnalyticsCard(rows.value, categories)
                }
            }
        }
        compose.onNodeWithText("Categories").performClick()
        val donut = compose.onNodeWithTag("CategoryDonutChart")
        fun tapRent() = donut.performTouchInput { click(Offset(width * 0.90f, centerY)) }
        fun total() = assertFits("Total Expense")
        tapRent()
        assertFits("₹3,200.00")
        assertFits("98.6%")
        tapRent()
        total()
        tapRent()
        donut.performTouchInput { click(center) }
        total()
        tapRent()
        compose.onNodeWithText("98.6%").performTouchInput { click(center) }
        total()
        for (period in listOf("Month", "Year", "Week")) {
            tapRent()
            assertFits("Rent")
            compose.onNodeWithText(period).performClick()
            total()
        }
        tapRent()
        compose.onNodeWithContentDescription("Previous").performClick()
        total()
        assertFits("₹0.00")
        compose.onNodeWithContentDescription("Next").performClick()
        total()
        tapRent()
        compose.runOnIdle { rows.value = rows.value.filterNot { it.categoryId == 3L } }
        total()
        assertFits("₹46.50")
        compose.runOnIdle { rows.value = sampleTransactions() }
        total()
        assertFits("₹3,246.50")
    }

    @Test
    fun adjacentTinySlices_fullNamesAndLastCategoryRemainReachable() {
        val longName = "Public transport and other travel expenses during the holidays"
        val categories = (1L..16L).map {
            CategoryEntity(id = it, name = if (it == 16L) longName else "Category " + it.toString().padStart(2, '0'))
        }
        val template = sampleTransactions().first { it.type == TransactionType.EXPENSE }
        val rows = categories.map {
            template.copy(id = it.id, categoryId = it.id, amountPaise = if (it.id == 1L) 999985L else 1L)
        }
        compose.setContent {
            SpendTrackTheme(darkTheme = true, dynamicColor = true) {
                SpendingAnalyticsCard(rows, categories)
            }
        }
        compose.onNodeWithText("Categories").performClick()
        assertFits("₹10,000.00")
        val donut = compose.onNodeWithTag("CategoryDonutChart")
        donut.performTouchInput { longClick(center) }
        compose.onNodeWithText(longName).performScrollTo().performClick()
        assertFits("₹0.01")
        assertFits("<0.1%")
        assertTrue(donut.fetchSemanticsNode().config[SemanticsProperties.StateDescription].contains(longName))
        val next = donut.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Next category" }
        compose.runOnUiThread { next.action() }
        assertFits("₹9,999.85")
    }

    @Test
    fun narrow360dpViewport_triggersTwoRowFallback_andPreservesCompactChips() {
        compose.setContent {
            SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                Box(modifier = Modifier.requiredWidth(360.dp).padding(16.dp)) {
                    SpendingAnalyticsCard(
                        transactions = sampleTransactions(),
                        categories = sampleCategories(),
                    )
                }
            }
        }

        compose.onNodeWithText("Categories").performClick()

        val metaBounds = compose.onNodeWithTag("BreakdownHeaderMeta").getUnclippedBoundsInRoot()
        val trackBounds = compose.onNodeWithTag("FlowChipTrack").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected stacked 2-row fallback at 360dp viewport, got meta=$metaBounds track=$trackBounds",
            trackBounds.top >= metaBounds.bottom,
        )

        assertFits("Category Breakdown")
        assertFits("Expense")
        assertFits("Income")
        assertFits("Total Expense")
        assertFits("₹3,246.50")

        for (side in listOf("EXPENSES", "INCOME")) {
            val pill = compose.onNodeWithTag("FlowChipVisual_$side", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertTrue("Visible pill height", pill.bottom - pill.top in 31.5.dp..34.5.dp)
        }
        val trackHeight = trackBounds.bottom - trackBounds.top
        assertTrue("Expected compact track 32..34dp, got $trackHeight", trackHeight in 32.dp..34.5.dp)

        compose.onNodeWithTag("FlowChip_EXPENSES").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithTag("FlowChip_INCOME").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        val expBounds = compose.onNodeWithTag("FlowChip_EXPENSES").getUnclippedBoundsInRoot()
        val incBounds = compose.onNodeWithTag("FlowChip_INCOME").getUnclippedBoundsInRoot()
        assertTrue("Adjacent touch targets must not overlap", expBounds.right <= incBounds.left)

        compose.onNodeWithTag("FlowChip_INCOME").performClick()
        assertFits("Total Income")
        assertFits("₹23,516.48")
        compose.onNodeWithTag("FlowChip_EXPENSES").performClick()
        assertFits("Total Expense")
    }

    @Test
    fun standaloneAnalyticsScreen_preservesCategoryBreakdownSubtitle() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    AnalyticsScreen(
                        transactions = sampleTransactions(),
                        categories = sampleCategories(),
                        bottomContentPadding = 24.dp,
                        amountsHiddenOverride = false,
                        onSettings = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Analytics").assertIsDisplayed()
        compose.onNodeWithText("Categories").performClick()
        compose.onNodeWithTag("BreakdownHeaderSubtitle", useUnmergedTree = true).assertIsDisplayed()
        assertFits("Category Breakdown")
        compose.onNodeWithText("Week").assertIsDisplayed()
        compose.onNodeWithText("Month").assertIsDisplayed()
        compose.onNodeWithText("Year").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "p37_analytics_categories_dark")
    }
}
