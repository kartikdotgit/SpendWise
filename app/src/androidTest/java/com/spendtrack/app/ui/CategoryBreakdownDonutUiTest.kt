package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.charts.SpendingAnalyticsCard
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class CategoryBreakdownDonutUiTest {
    @get:Rule
    val compose = createComposeRule()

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
                Box(modifier = Modifier.width(372.dp).padding(16.dp)) {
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
        compose.onNodeWithText("Expense").assertIsDisplayed()
        compose.onNodeWithText("Income").assertIsDisplayed()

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
        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.35f)) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false) {
                    Box(modifier = Modifier.width(300.dp).padding(12.dp)) {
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
        val amountNode = compose.onNodeWithText("₹1,23,45,678.90").assertIsDisplayed()
        val layoutResults = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        amountNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layoutResults) }
        assertEquals(1, layoutResults.first().lineCount)
    }
}
