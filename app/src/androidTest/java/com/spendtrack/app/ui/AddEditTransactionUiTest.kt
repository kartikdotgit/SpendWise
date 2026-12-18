package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredHeight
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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SplitDetails
import com.spendtrack.app.data.local.SplitMethod
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.UserProfilePreferences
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
    fun restoredProductionLayout_supportsExpenseIncomeTransfer_andPreservesFieldOrderAndAmounts() {
        val savedTransactions = mutableListOf<TransactionEntity>()
        var cancelledCount = 0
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
                            onCancel = { cancelledCount++ },
                            onSaveRecurring = {},
                        )
                    }
                }
            }
        }

        // Restored original header & inline save button at bottom of form
        compose.onNodeWithText("Add Transaction").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Expense").assertIsDisplayed()
        compose.onNodeWithText("Income").assertIsDisplayed()
        compose.onNodeWithText("Transfer").assertIsDisplayed()

        // Verify original vertical field arrangement:
        // Type -> Amount -> Date -> Description -> Account -> Category
        val amountBounds = compose.onNode(hasSetTextAction() and hasText("Amount (₹)")).getUnclippedBoundsInRoot()
        val dateBounds = compose.onNodeWithText("Date", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val descBounds = compose.onNode(hasSetTextAction() and hasText("Description")).getUnclippedBoundsInRoot()
        val accountBounds = compose.onNodeWithText("Account", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val categoryBounds = compose.onNodeWithText("Category", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(amountBounds.bottom <= dateBounds.top + 4.dp)
        assertTrue(dateBounds.bottom <= descBounds.top + 4.dp)
        assertTrue(descBounds.bottom <= accountBounds.top + 4.dp)
        assertTrue(accountBounds.bottom <= categoryBounds.top + 4.dp)

        // Inline Save CTA disabled before entering valid amount
        val saveButton = compose.onNodeWithText("Save Transaction")
        saveButton.performScrollTo().assertIsDisplayed().assertIsNotEnabled().assertHeightIsAtLeast(48.dp)

        // Back callback cancels cleanly
        compose.onNodeWithContentDescription("Back").performScrollTo().performClick()
        assertEquals(1, cancelledCount)

        // Enter amount & description, open DatePickerDialog, and confirm OK
        compose.onNode(hasSetTextAction() and hasText("Amount (₹)")).performScrollTo().performTextInput("1250.50")
        compose.onNode(hasSetTextAction() and hasText("Description")).performScrollTo().performTextInput("Weekly Groceries")
        compose.onNodeWithText("Date", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("OK")).performClick()

        // Account dropdown selection (Account before Category)
        compose.onNodeWithText("Account", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasAnyAncestor(isPopup()) and hasText("Slice Savings")).performClick()
        compose.onNodeWithText("Slice Savings").assertIsDisplayed()

        // Category dropdown selection
        compose.onNodeWithText("Category", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasAnyAncestor(isPopup()) and hasText("Dining Out")).performClick()
        compose.onNodeWithText("Dining Out").assertIsDisplayed()

        // Add Transaction controls use Phase 2.7 labels with accessible roles & checked-state semantics
        val isSharedNode = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox) and hasText("Is Shared?"),
        )
        isSharedNode.performScrollTo().assertIsDisplayed().assertIsOff().assertHeightIsAtLeast(48.dp)
        val isExcludedNode = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox) and hasText("Is Excluded?"),
        )
        isExcludedNode.performScrollTo().assertIsDisplayed().assertIsOff().assertHeightIsAtLeast(48.dp)
        val isRecurringNode = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and hasText("Is Recurring?"),
        )
        isRecurringNode.performScrollTo().assertIsDisplayed().assertIsOff().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Automatically creates transactions on schedule").performScrollTo().assertIsDisplayed()

        // Switch to Income -> shows "Credit to" and keeps "Save Transaction"
        compose.onNodeWithText("Income").performScrollTo().performClick()
        compose.onNodeWithText("Credit to", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Save Transaction").performScrollTo().assertIsEnabled()

        // Switch to Transfer -> verifies From/To pickers, same-account validation, and Transfer save
        compose.onNodeWithText("Transfer").performScrollTo().performClick()
        compose.onNodeWithText("From account", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("To account", useUnmergedTree = true).assertIsDisplayed()
        // Selecting From = Slice Savings clears identical To account, excludes self in To dropdown, & disables Save
        compose.onNodeWithText("From account", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasAnyAncestor(isPopup()) and hasText("Slice Savings")).performClick()
        compose.onNodeWithText("Select destination account", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save Transaction").performScrollTo().assertIsNotEnabled()

        // Select distinct destination account and save Transfer
        compose.onNodeWithText("To account", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasAnyAncestor(isPopup()) and hasText("Slice Savings")).assertDoesNotExist()
        compose.onNode(hasAnyAncestor(isPopup()) and hasText("HDFC Savings")).performClick()
        compose.onNodeWithText("Save Transaction").performScrollTo().assertIsEnabled().performClick()

        assertEquals(1, savedTransactions.size)
        val saved = savedTransactions.single()
        assertEquals(TransactionType.TRANSFER, saved.type)
        assertEquals(125_050L, saved.amountPaise)
        assertEquals("Weekly Groceries", saved.description)
    }

    @Test
    fun expenseCreation_validatesZeroAmount_andGuardsDoubleSubmit() {
        val savedExpenses = mutableListOf<TransactionEntity>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            defaultAccountId = 1L,
                            onSaved = { savedExpenses.add(it) },
                            onCancel = {},
                        )
                    }
                }
            }
        }

        // Invalid 0 amount keeps Save disabled
        compose.onNode(hasSetTextAction() and hasText("Amount (₹)")).performTextInput("0")
        compose.onNodeWithText("Save Transaction").performScrollTo().assertIsNotEnabled()

        // Valid expense amount & description
        compose.onNode(hasSetTextAction() and hasText("Amount (₹)")).performScrollTo().performTextReplacement("425.75")
        compose.onNode(hasSetTextAction() and hasText("Description")).performScrollTo().performTextInput("Coffee Beans")
        val saveBtn = compose.onNodeWithText("Save Transaction")
        saveBtn.performScrollTo().assertIsEnabled().performClick()
        // Double-submit guard disables Save after first submission
        saveBtn.assertIsNotEnabled()

        assertEquals(1, savedExpenses.size)
        assertEquals(TransactionType.EXPENSE, savedExpenses.single().type)
        assertEquals(42_575L, savedExpenses.single().amountPaise)
        assertEquals("Coffee Beans", savedExpenses.single().description)
    }

    @Test
    fun incomeCreation_usesCreditToSelector_andPreservesAmount() {
        val savedIncomes = mutableListOf<TransactionEntity>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            initialType = TransactionType.INCOME,
                            defaultAccountId = 1L,
                            onSaved = { savedIncomes.add(it) },
                            onCancel = {},
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Credit to", useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("Amount (₹)")).performTextInput("55000")
        compose.onNode(hasSetTextAction() and hasText("Description")).performTextInput("Monthly Retainer")
        compose.onNodeWithText("Save Transaction").performScrollTo().assertIsEnabled().performClick()

        assertEquals(1, savedIncomes.size)
        assertEquals(TransactionType.INCOME, savedIncomes.single().type)
        assertEquals(5_500_000L, savedIncomes.single().amountPaise)
        assertEquals("Monthly Retainer", savedIncomes.single().description)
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
        compose.onNodeWithText("Save Changes").performScrollTo().assertIsDisplayed().assertIsEnabled()

        // Enable Is Shared? and verify Equal & Custom split validation
        val editSharedNode = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox) and hasText("Is Shared?"),
        )
        editSharedNode.performScrollTo().assertIsOff().performClick()
        editSharedNode.assertIsOn()
        compose.onNodeWithText("Calculated Shares (2 people):").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Custom Split").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("You's share (₹)")).performScrollTo().performTextInput("1000")
        compose.onNode(hasSetTextAction() and hasText("Vikram's share (₹)")).performScrollTo().performTextInput("480")
        compose.onNodeWithText("Shares must equal the transaction amount.").assertDoesNotExist()

        // Toggle Is Excluded? and Is Recurring?
        val editExcludedNode = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox) and hasText("Is Excluded?"),
        )
        editExcludedNode.performScrollTo().assertIsOff().performClick()
        editExcludedNode.assertIsOn()
        val editRecurringNode = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and hasText("Is Recurring?"),
        )
        editRecurringNode.performScrollTo().assertIsOff().performClick()
        editRecurringNode.assertIsOn()
        compose.onNodeWithText("Set End Date").performScrollTo().performClick()
        compose.onNodeWithText("End Date", useUnmergedTree = true).performScrollTo().assertIsDisplayed()

        // Update amount on Edit and save recurring schedule
        compose.onNode(hasSetTextAction() and hasText("Amount (₹)")).performScrollTo()
            .performTextReplacement("1500.00")
        // Custom shares now mismatched (1480 != 1500) -> Save disabled!
        compose.onNodeWithText("Save Recurring Schedule").performScrollTo().assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Vikram's share (₹)")).performScrollTo()
            .performTextReplacement("500")
        compose.onNodeWithText("Save Recurring Schedule").performScrollTo().assertIsEnabled().performClick()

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
    fun privacyAmountsHidden_masksSharedAndSettlementReadouts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = UserProfilePreferences.isAmountsHidden(context)
        UserProfilePreferences.setAmountsHidden(context, true)
        try {
            compose.setContent {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            AddTransactionScreen(
                                accounts = UiScreenshotFixtures.accounts,
                                categories = UiScreenshotFixtures.categories,
                                initial = UiScreenshotFixtures.sampleExpense.copy(isShared = true, mySharePaise = 740_00L, sharedWith = "Vikram"),
                                defaultAccountId = 1L,
                                owedParticipants = listOf("Vikram"),
                                people = listOf(PersonEntity(id = 1L, name = "Vikram", normalizedName = "vikram")),
                                owedEntries = listOf(
                                    OwedEntity(
                                        id = 5L,
                                        personName = "Vikram",
                                        amountPaise = 1_200_00L,
                                        direction = OwedDirection.I_OWE,
                                        note = "Dinner split",
                                    ),
                                ),
                                onSaved = {},
                                onCancel = {},
                            )
                        }
                    }
                }
            }

            compose.onNodeWithText("Calculated Shares (2 people):").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("₹740.00").assertDoesNotExist()
            compose.onNodeWithText("₹1,200.00", substring = true).assertDoesNotExist()
            compose.onAllNodesWithText("₹••••", substring = true).onLast().performScrollTo().assertIsDisplayed()
        } finally {
            UserProfilePreferences.setAmountsHidden(context, previous)
        }
    }

    @Test
    fun narrow360dpAndLarge200PercentFont_longLabelsAndLargeAmounts_noClipping() {
        val widthDp = mutableStateOf(360.dp)
        val scaleState = mutableStateOf(1.0f)
        val darkTheme = mutableStateOf(false)
        val trueBlack = mutableStateOf(false)
        val longAccounts = listOf(
            AccountEntity(
                id = 1L,
                name = "HDFC Imperia Corporate Salary Account — Primary Branch",
                maskedNumber = "4821",
                balancePaise = 9_87_65_432_50L,
            ),
            AccountEntity(
                id = 2L,
                name = "ICICI Emerald Private Wealth Metal Credit Card",
                maskedNumber = "9012",
                balancePaise = 1_25_000_00L,
                isCreditCard = true,
                creditLimitPaise = 10_00_000_00L,
            ),
        )
        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, scaleState.value),
                LocalReducedMotion provides false,
            ) {
                SpendTrackTheme(darkTheme = darkTheme.value, dynamicColor = false, trueBlack = trueBlack.value) {
                    Box(Modifier.requiredWidth(widthDp.value)) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            AddTransactionScreen(
                                accounts = longAccounts,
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
        }

        // Large amount input & long account label fit cleanly across Light, Dark, and OLED
        compose.onNode(hasSetTextAction() and hasText("Amount (₹)")).performTextInput("98765432.50")
        compose.onNodeWithText("HDFC Imperia Corporate Salary Account — Primary Branch", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

        val matrix = listOf(
            Triple(360.dp, 1.0f, false to false), // Light
            Triple(360.dp, 1.5f, true to false),  // Dark 150%
            Triple(360.dp, 2.0f, true to true),   // OLED 200%
            Triple(412.dp, 2.0f, true to false),  // Dark 412dp 200%
        )
        for ((w, scale, theme) in matrix) {
            compose.runOnIdle {
                widthDp.value = w
                scaleState.value = scale
                darkTheme.value = theme.first
                trueBlack.value = theme.second
            }
            compose.waitForIdle()
            for (label in listOf("Expense", "Income", "Transfer", "Save Transaction")) {
                val node = compose.onNodeWithText(label, useUnmergedTree = true)
                node.performScrollTo()
                node.assertIsDisplayed()
                val bounds = node.getUnclippedBoundsInRoot()
                assertTrue("$label width positive at $w / $scale", bounds.right > bounds.left)
                assertTrue("$label fits inside viewport $w", bounds.right <= w + 1.dp)
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.firstOrNull()
                assertNotNull(layout)
                assertFalse("$label exceeded maxLines at $w/$scale", layout!!.multiParagraph.didExceedMaxLines)
                assertFalse("$label ellipsized at $w/$scale", layout.isLineEllipsized(0))
                assertTrue(
                    "$label line width ${layout.getLineRight(0)} > size ${layout.size.width} at $w/$scale",
                    layout.getLineRight(0) <= layout.size.width + 1f,
                )
            }
        }
    }

    @Test
    fun draftReviewAndCompressedKeyboardHeight_scrollsToSaveAndPreservesSettlementUi() {
        val approved = mutableListOf<TransactionEntity>()
        val draftSample = UiScreenshotFixtures.sampleExpense.copy(id = 0L, description = "UPI Transfer Vikram", amountPaise = 850_00L)
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    // Simulate reduced viewport height when soft keyboard is open
                    Box(Modifier.requiredWidth(360.dp).requiredHeight(440.dp)) {
                        AddTransactionScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            categories = UiScreenshotFixtures.categories,
                            initial = draftSample,
                            defaultAccountId = 1L,
                            draftId = 77L,
                            originalNotificationTitle = "Paid ₹850.00 to Vikram",
                            originalNotificationText = "UPI Ref 432198765432 via HDFC Bank",
                            originalNotificationApp = "GPay",
                            originalNotificationRef = "432198765432",
                            people = listOf(PersonEntity(id = 1L, name = "Vikram", normalizedName = "vikram")),
                            owedEntries = listOf(
                                OwedEntity(
                                    id = 5L,
                                    personName = "Vikram",
                                    amountPaise = 1_200_00L,
                                    direction = OwedDirection.I_OWE,
                                    note = "Dinner split",
                                ),
                            ),
                            onSaved = { approved.add(it) },
                            onCancel = {},
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Review Draft").assertIsDisplayed()
        compose.onNodeWithText("Approve & Save").performScrollTo().assertIsDisplayed().assertIsEnabled()

        // Expand Original Notification card
        compose.onNodeWithText("Original Notification").performScrollTo().performClick()
        compose.onNodeWithText("Paid ₹850.00 to Vikram").performScrollTo().assertIsDisplayed()

        // Focus & type into Amount and Description in compressed keyboard viewport
        val amountField = compose.onNode(hasSetTextAction() and hasText("Amount (₹)"))
        amountField.performScrollTo().performClick()
        amountField.assertIsFocused()
        amountField.performTextReplacement("900.00")

        val descField = compose.onNode(hasSetTextAction() and hasText("Description"))
        descField.performScrollTo().performClick()
        descField.assertIsFocused()

        // Auto-matched settlement link shows "Linked to Vikram", supports unlink -> re-link via sheet, and scrolls cleanly to Approve & Save
        compose.onNodeWithText("Linked to Vikram").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Unlink").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Choose person...").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Link to Person").assertIsDisplayed()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Vikram")).performClick()
        compose.onNodeWithText("Linked to Vikram").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Approve & Save").performScrollTo().assertIsDisplayed().performClick()

        assertEquals(1, approved.size)
        assertEquals(90_000L, approved.single().amountPaise)
        assertEquals("UPI Transfer Vikram", approved.single().description)
    }

    @Test
    fun customShares_provenRenamePreservesDirtyShares_andReplacementRaisesConflictWithoutOverwrite() {
        val equalSplitJson = SharedExpenseHelper.serialize(
            SplitDetails(
                splitMethod = SplitMethod.EQUAL,
                participants = listOf("You", "Ava"),
                shares = mapOf("You" to 500_00L, "Ava" to 500_00L),
            )
        )
        val initialTx = UiScreenshotFixtures.sampleExpense.copy(
            id = 42L,
            description = "Team Dinner",
            amountPaise = 1_000_00L,
            isShared = true,
            mySharePaise = 500_00L,
            sharedWith = "Ava",
            splitDetails = equalSplitJson,
        )
        var initialState by mutableStateOf(initialTx)
        var peopleState by mutableStateOf(listOf(PersonEntity(id = 7L, name = "Ava", normalizedName = "ava")))
        var participantsState by mutableStateOf(listOf("Ava"))
        val savedList = mutableListOf<TransactionEntity>()

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    AddTransactionScreen(
                        accounts = UiScreenshotFixtures.accounts,
                        categories = UiScreenshotFixtures.categories,
                        initial = initialState,
                        owedParticipants = participantsState,
                        people = peopleState,
                        onSaved = {},
                        onSavedResult = { tx ->
                            savedList += tx
                            Result.success(Unit)
                        },
                        onCancel = {},
                    )
                }
            }
        }

        // Switch to Custom Split and enter unequal dirty shares (700 + 300 = 1000).
        compose.onNodeWithText("Custom Split").performScrollTo().performClick()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().performTextReplacement("700")
        compose.onNodeWithTag("CustomShareInput_Ava").performScrollTo().performTextReplacement("300")

        // Proven PersonEntity.id rename (id=7 Ava -> Bea) migrates key while preserving dirty unequal shares.
        val renamedSplitJson = SharedExpenseHelper.serialize(
            SplitDetails(
                splitMethod = SplitMethod.EQUAL,
                participants = listOf("You", "Bea"),
                shares = mapOf("You" to 500_00L, "Bea" to 500_00L),
            )
        )
        compose.runOnIdle {
            peopleState = listOf(PersonEntity(id = 7L, name = "Bea", normalizedName = "bea"))
            participantsState = listOf("Bea")
            initialState = initialState.copy(sharedWith = "Bea", splitDetails = renamedSplitJson)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("SplitConflictBanner").assertDoesNotExist()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().assert(hasText("700"))
        compose.onNodeWithTag("CustomShareInput_Bea").performScrollTo().assert(hasText("300"))

        // Participant replacement (Bea still exists; Cara id=9 added) raises conflict without overwriting draft.
        val replacedSplitJson = SharedExpenseHelper.serialize(
            SplitDetails(
                splitMethod = SplitMethod.EQUAL,
                participants = listOf("You", "Cara"),
                shares = mapOf("You" to 500_00L, "Cara" to 500_00L),
            )
        )
        compose.runOnIdle {
            peopleState = listOf(
                PersonEntity(id = 7L, name = "Bea", normalizedName = "bea"),
                PersonEntity(id = 9L, name = "Cara", normalizedName = "cara"),
            )
            participantsState = listOf("Bea", "Cara")
            initialState = initialState.copy(sharedWith = "Cara", splitDetails = replacedSplitJson)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("SplitConflictBanner").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save Changes").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().assert(hasText("700"))
        compose.onNodeWithTag("CustomShareInput_Bea").performScrollTo().assert(hasText("300"))

        // Resolve conflict by keeping dirty custom split -> Save submits 700 / 300 shares for Bea.
        compose.onNodeWithText("Keep My Split").performScrollTo().performClick()
        compose.onNodeWithTag("SplitConflictBanner").assertDoesNotExist()
        compose.onNodeWithText("Save Changes").performScrollTo().assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(1, savedList.size)
        val saved = savedList.single()
        assertEquals(700_00L, saved.mySharePaise)
        assertEquals("Bea", saved.sharedWith)
        val parsedSplit = SharedExpenseHelper.deserialize(saved.splitDetails)!!
        assertEquals(SplitMethod.CUSTOM, parsedSplit.splitMethod)
        assertEquals(mapOf("You" to 700_00L, "Bea" to 300_00L), parsedSplit.shares)
    }

    @Test
    fun customShares_rotationAndSaveRefusal_keepDirtyCustomSplitAndConflictEditable() {
        val restorationTester = StateRestorationTester(compose)
        val equalSplitJson = SharedExpenseHelper.serialize(
            SplitDetails(
                splitMethod = SplitMethod.EQUAL,
                participants = listOf("You", "Ava"),
                shares = mapOf("You" to 500_00L, "Ava" to 500_00L),
            )
        )
        var initialState by mutableStateOf(
            UiScreenshotFixtures.sampleExpense.copy(
                id = 55L,
                description = "Cab Ride",
                amountPaise = 1_000_00L,
                isShared = true,
                mySharePaise = 500_00L,
                sharedWith = "Ava",
                splitDetails = equalSplitJson,
            )
        )
        var peopleState by mutableStateOf(listOf(PersonEntity(id = 7L, name = "Ava", normalizedName = "ava")))
        var participantsState by mutableStateOf(listOf("Ava"))
        var failSave by mutableStateOf(true)
        val savedList = mutableListOf<TransactionEntity>()

        restorationTester.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    AddTransactionScreen(
                        accounts = UiScreenshotFixtures.accounts,
                        categories = UiScreenshotFixtures.categories,
                        initial = initialState,
                        owedParticipants = participantsState,
                        people = peopleState,
                        onSaved = {},
                        onSavedResult = { tx ->
                            if (failSave) {
                                Result.failure(IllegalStateException("Concurrent conflict refused save"))
                            } else {
                                savedList += tx
                                Result.success(Unit)
                            }
                        },
                        onCancel = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Custom Split").performScrollTo().performClick()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().performTextReplacement("700")
        compose.onNodeWithTag("CustomShareInput_Ava").performScrollTo().performTextReplacement("300")

        // Simulate external share update while dirty -> conflict banner appears.
        val externalCustomJson = SharedExpenseHelper.serialize(
            SplitDetails(
                splitMethod = SplitMethod.CUSTOM,
                participants = listOf("You", "Ava"),
                shares = mapOf("You" to 400_00L, "Ava" to 600_00L),
            )
        )
        compose.runOnIdle {
            initialState = initialState.copy(splitDetails = externalCustomJson)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("SplitConflictBanner").performScrollTo().assertIsDisplayed()

        // Rotate / emulate SavedInstanceState recreation -> dirty unequal custom shares + conflict survive.
        restorationTester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("SplitConflictBanner").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().assert(hasText("700"))
        compose.onNodeWithTag("CustomShareInput_Ava").performScrollTo().assert(hasText("300"))

        // Resolve conflict by keeping user's draft, trigger save refusal -> error banner appears, form stays editable.
        compose.onNodeWithText("Keep My Split").performScrollTo().performClick()
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("TransactionSaveErrorBanner").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Concurrent conflict refused save").assertIsDisplayed()

        // Refine custom shares while still open after refusal, then retry save successfully.
        failSave = false
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().performTextReplacement("650")
        compose.onNodeWithTag("CustomShareInput_Ava").performScrollTo().performTextReplacement("350")
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(1, savedList.size)
        val saved = savedList.single()
        assertEquals(650_00L, saved.mySharePaise)
        val parsedSplit = SharedExpenseHelper.deserialize(saved.splitDetails)!!
        assertEquals(mapOf("You" to 650_00L, "Ava" to 350_00L), parsedSplit.shares)
    }

    @Test
    fun settlementLink_mixedDirectionAndUnavailable_renderExactRemainingAndBlockSave() {
        val ava = PersonEntity(id = 7L, name = "Ava", normalizedName = "ava")
        val cashTx = UiScreenshotFixtures.sampleExpense.copy(
            id = 91L,
            type = TransactionType.INCOME,
            accountId = 1L,
            categoryId = 7L,
            amountPaise = 550_50L,
            description = "Net settlement from Ava",
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
            recordAsIncome = false,
        )
        val day = cashTx.dateEpochDay
        val initialOwed = listOf(
            OwedEntity(id = 1L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 700_00L, repaidAmountPaise = 700_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 100_00L, repaidAmountPaise = 100_00L, direction = OwedDirection.I_OWE),
            OwedEntity(id = 3L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 49_50L, repaidAmountPaise = 49_50L, direction = OwedDirection.I_OWE),
        )
        val allocs = listOf(
            SettlementAllocationEntity(id = 1L, settlementTransactionId = 91L, owedId = 1L, personName = "Ava", appliedPaise = 700_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 2L, settlementTransactionId = 91L, owedId = 2L, personName = "Ava", appliedPaise = 100_00L, direction = OwedDirection.I_OWE, dateEpochDay = day, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 3L, settlementTransactionId = 91L, owedId = 3L, personName = "Ava", appliedPaise = 49_50L, direction = OwedDirection.I_OWE, dateEpochDay = day, affectedAccountBalance = true),
        )
        var owedState by mutableStateOf(initialOwed)

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    AddTransactionScreen(
                        accounts = UiScreenshotFixtures.accounts,
                        categories = UiScreenshotFixtures.categories,
                        initial = cashTx,
                        people = listOf(ava),
                        owedEntries = owedState,
                        linkedSettlementAllocations = allocs,
                        initialLinkPersonId = ava.id,
                        hasExplicitInitialLinkChoice = true,
                        allTransactions = listOf(cashTx),
                        allSettlementAllocations = allocs,
                        onSaved = {},
                        onCancel = {},
                    )
                }
            }
        }

        // Mixed-direction net: +700.00 - 100.00 - 49.50 = 550.50 collected -> 0 remaining ("Paid in full")
        compose.onNodeWithText("Settles ₹550.50 of ₹550.50 (Paid in full)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save Changes").performScrollTo().assertIsEnabled()

        // Missing obligation history -> Unavailable preview & Save blocked
        compose.runOnIdle { owedState = emptyList() }
        compose.waitForIdle()
        compose.onNodeWithText("Unavailable · Review linked balances").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save Changes").performScrollTo().assertIsNotEnabled()
    }
}
