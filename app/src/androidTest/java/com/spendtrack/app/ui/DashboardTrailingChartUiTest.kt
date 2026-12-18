package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class DashboardTrailingChartUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun assertBoldText(text: String) {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.firstOrNull()
        assertNotNull("Expected TextLayoutResult for $text", layout)
        assertEquals(
            "Expected FontWeight.Bold on $text",
            FontWeight.Bold,
            layout!!.layoutInput.style.fontWeight,
        )
    }

    @Test
    fun trailingSevenDaysChart_rendersBoldDateRangeAndSelectedDayPills_andPreservesSelectionReset() {
        val today = LocalDate.now()
        val firstDay = today.minusDays(6)
        val labelFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        val expectedRangeLabel = "${firstDay.format(labelFormatter)} – ${today.format(labelFormatter)}"
        val expectedFirstDayLabel = firstDay.format(labelFormatter)

        val txns = listOf(
            TransactionEntity(
                id = 1L,
                accountId = 1L,
                categoryId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 450_00L,
                dateEpochDay = firstDay.toEpochDay(),
                description = "Groceries",
            ),
            TransactionEntity(
                id = 2L,
                accountId = 1L,
                categoryId = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 1_200_00L,
                dateEpochDay = today.toEpochDay(),
                description = "Dinner",
            ),
        )
        val series = computeDailySpendingSeries(txns, YearMonth.from(today), today = today)

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.requiredWidth(360.dp).padding(16.dp)) {
                            DailyTransactionBarChart(
                                transactions = txns,
                                selectedMonth = YearMonth.from(today),
                                precomputedSeries = series,
                                reducedMotion = true,
                                modifier = Modifier.testTag("Trailing7DaysChartCard"),
                            )
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Trailing 7 Days Spending").assertIsDisplayed()
        compose.onNodeWithText("₹1,650.00").assertIsDisplayed()
        assertBoldText(expectedRangeLabel)

        // Tap first slot in chart plot area to select firstDay and verify bold selected-day pill
        compose.onNodeWithTag("Trailing7DaysChartCard").performTouchInput {
            click(Offset(width * 0.12f, height * 0.62f))
        }
        compose.waitForIdle()

        compose.onNodeWithText("₹450.00").assertIsDisplayed()
        assertBoldText(expectedFirstDayLabel)

        // Tapping Reset selection restores 7-day total and removes selected-day pill
        compose.onNodeWithContentDescription("Reset selection").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("₹1,650.00").assertIsDisplayed()
        compose.onNodeWithText(expectedFirstDayLabel).assertDoesNotExist()
    }
}
