package com.spendtrack.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.components.ExpressiveConfirmationDialog
import com.spendtrack.app.ui.haptics.LocalHapticDispatcher
import com.spendtrack.app.ui.haptics.LocalHapticsEnabled
import com.spendtrack.app.ui.haptics.SpendTrackHapticEvent
import com.spendtrack.app.ui.spending.TransactionDeleteConfirmationDialog
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActionSafetyDialogsUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun expressiveConfirmationDialog_ordersCancelBeforeConfirm_guardsSubmitting_andEmitsSafetyHaptic() {
        val haptics = mutableListOf<SpendTrackHapticEvent>()
        var confirmCalls by mutableIntStateOf(0)
        var dismissCalls by mutableIntStateOf(0)
        var submitting by mutableStateOf(false)

        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(
                    LocalReducedMotion provides true,
                    LocalHapticsEnabled provides true,
                    LocalHapticDispatcher provides { haptics += it },
                ) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        ExpressiveConfirmationDialog(
                            title = "Delete person?",
                            confirmLabel = "Delete",
                            message = "This removes the contact permanently.",
                            isDestructive = true,
                            isSubmitting = submitting,
                            onDismiss = { dismissCalls++ },
                            onConfirm = {
                                confirmCalls++
                                submitting = true
                            },
                        )
                    }
                }
            }
        }

        val cancelNode = compose.onNodeWithText("Cancel")
        val deleteNode = compose.onNodeWithText("Delete")
        cancelNode.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        deleteNode.assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        // Material 3 consistent dialog button order: dismiss on left, destructive confirm on right
        val cancelBounds = cancelNode.getUnclippedBoundsInRoot()
        val deleteBounds = deleteNode.getUnclippedBoundsInRoot()
        assertTrue(cancelBounds.left < deleteBounds.left)

        deleteNode.performClick()
        assertEquals(1, confirmCalls)
        assertEquals(listOf(SpendTrackHapticEvent.REJECT), haptics)

        // Submitting state locks both confirm and dismiss controls against double-tap
        deleteNode.assertIsNotEnabled()
        cancelNode.assertIsNotEnabled()
        assertEquals(0, dismissCalls)
    }

    @Test
    fun transactionDeleteConfirmationDialog_preventsDuplicateSubmission() {
        var confirmCount = 0
        val tx = TransactionEntity(
            id = 44L,
            dateEpochDay = 20_000L,
            description = "Dinner",
            amountPaise = 450_00L,
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
        )

        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    TransactionDeleteConfirmationDialog(
                        transaction = tx,
                        linkedPersonName = null,
                        deletePolicy = SettlementRoundOffPolicy.resolveDeletePolicy(tx, listOf(tx), null),
                        amountsHidden = false,
                        onConfirm = { _, _ -> confirmCount++ },
                        onDismiss = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Delete Transaction?").assertIsDisplayed()
        compose.onNodeWithTag("CancelDeleteButton").assertHeightIsAtLeast(48.dp)
        val confirmBtn = compose.onNodeWithTag("ConfirmDeleteButton").assertHeightIsAtLeast(48.dp)
        confirmBtn.performClick()
        confirmBtn.assertIsNotEnabled()
        assertEquals(1, confirmCount)
    }
}
