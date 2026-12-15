package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AddEditTransactionUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun stickySaveVisibleAboveFold_supportsExpenseIncomeTransfer_andPreservesSavedAmounts() {
        val savedTransactions = mutableListOf<TransactionEntity>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            defaultAccountId = 1L,
                            owedParticipants = listOf("Vikram", "Priya"),
                            onSaved = { savedTransactions.add(it) },
                            onCancel = {},
                            onSaveRecurring = {},
                        )
                    }
                }
            }
        }

        // Sticky Save CTA visible above the fold even before entering amount
        val disabledSave = compose.onNodeWithText("Save Transaction")
        disabledSave.assertIsDisplayed()
        disabledSave.assertIsNotEnabled()
        disabledSave.assertHeightIsAtLeast(48.dp)

        // Touch targets on back button and connected type segments >= 48dp
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Expense").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Income").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Transfer").assertHeightIsAtLeast(48.dp)

        // Enter amount & description, verify Save CTA stays sticky and shows exact amount
        compose.onNode(hasSetTextAction() and hasContentDescription("Amount (₹)")).performTextInput("1250.50")
        compose.onNode(hasSetTextAction() and hasText("Description")).performTextInput("Weekly Groceries")

        val activeSave = compose.onNodeWithText("Save Expense · ₹1,250.50")
        activeSave.assertIsDisplayed()
        activeSave.assertIsEnabled()

        // Searchable Category sheet filters, clears, and selects
        compose.onNodeWithText("Category").performClick()
        compose.onNodeWithText("Choose Category").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasContentDescription("Search categories...")).performTextInput("Dining")
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Groceries")).assertDoesNotExist()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Dining Out")).assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear search").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Groceries")).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasContentDescription("Search categories...")).performTextInput("Dining")
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Dining Out")).performClick()
        compose.onNodeWithText("Choose Category").assertDoesNotExist()
        compose.onNodeWithText("Dining Out").assertIsDisplayed()

        // Searchable Account sheet shows balances and selects
        compose.onNodeWithText("Account").performClick()
        compose.onNodeWithText("Choose Account").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasContentDescription("Search accounts...")).performTextInput("Slice")
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("HDFC Savings")).assertDoesNotExist()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Slice Savings")).performClick()

        // Switch to Income, then back to Expense and save
        compose.onNodeWithText("Income").performClick()
        compose.onNodeWithText("Credit to").assertIsDisplayed()
        compose.onNodeWithText("Save Income · ₹1,250.50").assertIsDisplayed()

        // Switch to Transfer -> verifies From/To pickers & Transfer save
        compose.onNodeWithText("Transfer").performClick()
        compose.onNodeWithText("From account").assertIsDisplayed()
        compose.onNodeWithText("To account").assertIsDisplayed()
        compose.onNodeWithText("Save Transfer · ₹1,250.50").performClick()

        assertEquals(1, savedTransactions.size)
        val saved = savedTransactions.single()
        assertEquals(TransactionType.TRANSFER, saved.type)
        assertEquals(125_050L, saved.amountPaise)
        assertEquals("Weekly Groceries", saved.description)
    }

    @Test
    fun editMode_sharedExpenseCustomSplit_andRecurringSchedule_preserveSemantics() {
        val savedRec = mutableListOf<RecurringTransactionEntity>()
        val editedTxList = mutableListOf<TransactionEntity>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            initial = UiScreenshotFixtures.sampleExpense,
                            defaultAccountId = 1L,
                            owedParticipants = listOf("Vikram", "Priya"),
                            onSaved = {},
                            onCancel = {},
                            onSaveEditWithRecurring = { tx, rec ->
                                editedTxList.add(tx)
                                savedRec.add(rec)
                            },
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Edit Transaction").assertIsDisplayed()
        compose.onNodeWithText("Save Changes").assertIsDisplayed().assertIsEnabled()

        // Enable Shared expense and verify Equal & Custom split validation
        compose.onNodeWithText("Shared expense").performScrollTo().performClick()
        compose.onNodeWithText("Calculated Shares (2 people):").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Custom Split").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("You's share")).performScrollTo().performTextInput("1000")
        compose.onNode(hasSetTextAction() and hasText("Vikram's share")).performScrollTo().performTextInput("480")
        compose.onNodeWithText("Shares must equal the transaction amount.").assertDoesNotExist()

        // Toggle Exclude and Make Recurring
        compose.onNodeWithText("Exclude from calculations").performScrollTo().performClick()
        compose.onNodeWithText("Make Recurring").performScrollTo().performClick()
        compose.onNodeWithText("Set End Date").performScrollTo().performClick()
        compose.onNodeWithText("End Date").performScrollTo().assertIsDisplayed()

        // Update amount on Edit and save recurring schedule
        compose.onNode(hasSetTextAction() and hasContentDescription("Amount (₹)")).performScrollTo()
            .performTextReplacement("1500.00")
        // Custom shares now mismatched (1480 != 1500) -> Save disabled!
        compose.onNodeWithText("Save Recurring Schedule").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Vikram's share")).performScrollTo()
            .performTextReplacement("500")
        compose.onNodeWithText("Save Recurring Schedule").assertIsEnabled().performClick()

        assertEquals(1, editedTxList.size)
        assertEquals(1, savedRec.size)
        val tx = editedTxList.single()
        val rec = savedRec.single()
        assertEquals(150_000L, tx.amountPaise)
        assertTrue(tx.isShared)
        assertTrue(tx.isExcludedFromCalculations)
        assertEquals(100_000L, tx.mySharePaise)
        assertEquals("Vikram", tx.sharedWith)
        assertEquals(150_000L, rec.amountPaise)
    }

    @Test
    fun narrow360dpAndLarge200PercentFont_noClippingOnControlsOrBottomBar() {
        val widthDp = mutableStateOf(360.dp)
        val scaleState = mutableStateOf(1.0f)
        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, scaleState.value),
                LocalReducedMotion provides false,
            ) {
                SpendTrackTheme(darkTheme = false, dynamicColor = true, trueBlack = false) {
                    Box(Modifier.requiredWidth(widthDp.value)) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            defaultAccountId = 1L,
                            onSaved = {},
                            onCancel = {},
                            onSaveRecurring = {},
                        )
                    }
                }
            }
        }

        for ((w, scale) in listOf(360.dp to 1.0f, 360.dp to 1.5f, 360.dp to 2.0f, 412.dp to 2.0f)) {
            compose.runOnIdle {
                widthDp.value = w
                scaleState.value = scale
            }
            compose.waitForIdle()
            for (label in listOf("Expense", "Income", "Transfer", "Save Transaction")) {
                val node = compose.onNodeWithText(label, useUnmergedTree = true)
                node.assertIsDisplayed()
                val bounds = node.getUnclippedBoundsInRoot()
                assertTrue("$label width positive at $w / $scale", bounds.right > bounds.left)
                assertTrue("$label fits inside viewport $w", bounds.right <= w + 1.dp)
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.firstOrNull()
                assertNotNull(layout)
                assertFalse("$label clipped at $w/$scale", layout!!.hasVisualOverflow)
            }
        }
    }
}
