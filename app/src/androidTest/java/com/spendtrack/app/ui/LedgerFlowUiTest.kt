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
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.domain.PersonalLedgerCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertNotEquals
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.screens.AddLoanScreen
import com.spendtrack.app.ui.screens.AddOwedScreen
import com.spendtrack.app.ui.screens.EditLoanScreen
import com.spendtrack.app.ui.screens.LoanOwedActionDialog
import com.spendtrack.app.ui.screens.LoansOwed
import com.spendtrack.app.ui.screens.PersonLedgerDetailScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class LedgerFlowUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.now().toEpochDay()

    private val sampleLoans = listOf(
        LoanEntity(
            id = 1L,
            name = "HDFC Home Loan With Very Long Bank Reference Title",
            originalPrincipalPaise = 25_00_000_00L,
            currentOutstandingPaise = 18_50_000_00L,
            interestRateBps = 850,
            emiPaise = 24_500_00L,
            nextDueEpochDay = today + 5L,
            remainingTenureMonths = 120,
            principalPaidPaise = 6_50_000_00L,
            interestPaidPaise = 1_20_000_00L,
            includeInNetWorth = true,
        ),
        LoanEntity(
            id = 2L,
            name = "Car Loan",
            originalPrincipalPaise = 8_00_000_00L,
            currentOutstandingPaise = 3_20_000_00L,
            interestRateBps = 925,
            emiPaise = 16_800_00L,
            nextDueEpochDay = today + 12L,
            remainingTenureMonths = 24,
            principalPaidPaise = 4_80_000_00L,
            interestPaidPaise = 45_000_00L,
            includeInNetWorth = false,
        ),
    )

    private val sampleOwed = listOf(
        OwedEntity(
            id = 11L,
            personName = "Rohan Sharma",
            amountPaise = 4_250_00L,
            originalAmountPaise = 5_000_00L,
            repaidAmountPaise = 750_00L,
            direction = OwedDirection.OWED_TO_ME,
            note = "Goa flight split",
            sourceTransactionId = 101L,
            dateEpochDay = today - 2L,
        ),
        OwedEntity(
            id = 12L,
            personName = "Ananya Krishnan-Venkatesh",
            amountPaise = 1_800_00L,
            originalAmountPaise = 1_800_00L,
            repaidAmountPaise = 0L,
            direction = OwedDirection.I_OWE,
            note = "Concert tickets",
            dateEpochDay = today - 1L,
        ),
    )

    @Test
    fun ledgerHome_zeroOneAndMultipleLoans_carouselViewportRatioSnappingAndPrivacy() {
        var loansState by mutableStateOf<List<LoanEntity>>(emptyList())
        var owedState by mutableStateOf<List<OwedEntity>>(emptyList())
        var hiddenState by mutableStateOf(false)
        var fontScaleState by mutableStateOf(1.0f)

        compose.setContent {
            CompositionLocalProvider(
                LocalReducedMotion provides true,
                LocalDensity provides Density(LocalDensity.current.density, fontScaleState),
            ) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.requiredWidth(360.dp)) {
                            LoansOwed(
                                loans = loansState,
                                owed = owedState,
                                accounts = UiScreenshotFixtures.accounts,
                                transactions = UiScreenshotFixtures.transactions,
                                bottomContentPadding = 96.dp,
                                onEditLoan = {},
                                onRepayLoan = { _, _, _ -> },
                                onOpenPersonLedger = {},
                                onSquareOffPerson = {},
                                onSettings = {},
                                amountsHiddenOverride = hiddenState,
                            )
                        }
                    }
                }
            }
        }

        // Zero state: prominent two-zone hero displays ₹0.00 side-by-side without clipping Personal Ledger
        compose.onNodeWithText("No loans tracked yet").assertIsDisplayed()
        compose.onNodeWithText("No Personal Ledger Entries").assertIsDisplayed()
        compose.onNodeWithTag("LedgerBalanceHero").assertIsDisplayed()
        val owedHeroBounds = compose.onNodeWithTag("LedgerOwedToYouCard").getUnclippedBoundsInRoot()
        val oweHeroBounds = compose.onNodeWithTag("LedgerYouOweCard").getUnclippedBoundsInRoot()
        assertTrue("Expected side-by-side hero cards at 1.0x scale", owedHeroBounds.right <= oweHeroBounds.left + 1.dp)
        assertTrue("Expected prominent hero height (>=88dp)", (owedHeroBounds.bottom - owedHeroBounds.top) >= 88.dp)
        compose.onNode(
            hasText("₹0.00") and hasAnyAncestor(hasTestTag("LedgerOwedToYouCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(
            hasText("₹0.00") and hasAnyAncestor(hasTestTag("LedgerYouOweCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // One loan -> full width without carousel; active receivable & payable balances
        compose.runOnIdle {
            loansState = listOf(sampleLoans.first())
            owedState = sampleOwed
        }
        compose.onNodeWithTag("LoansCarousel").assertDoesNotExist()
        compose.onNodeWithText("26% Paid").assertIsDisplayed()
        compose.onNode(
            hasText("Owed to you") and hasAnyAncestor(hasTestTag("LedgerOwedToYouCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(
            hasText("₹4,250.00") and hasAnyAncestor(hasTestTag("LedgerOwedToYouCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(
            hasTestTag("PersonLedgerCard_rohan sharma") and hasText("₹4,250.00"),
        ).assertIsDisplayed()
        compose.onNode(
            hasText("You owe") and hasAnyAncestor(hasTestTag("LedgerYouOweCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(
            hasText("₹1,800.00") and hasAnyAncestor(hasTestTag("LedgerYouOweCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(
            hasTestTag("PersonLedgerCard_ananya krishnan-venkatesh") and hasText("₹1,800.00"),
        ).assertIsDisplayed()
        compose.onNodeWithText("Rohan Sharma").assertIsDisplayed()

        // Multiple loans -> snapping horizontal carousel with ~80% viewport width & next-card peek
        compose.runOnIdle { loansState = sampleLoans }
        compose.onNodeWithTag("LoansCarousel").assertIsDisplayed()
        val firstCardBounds = compose.onNodeWithTag("LoanCarouselCard_1").getUnclippedBoundsInRoot()
        val firstCardWidth = firstCardBounds.right - firstCardBounds.left
        assertTrue(
            "Expected 78-82% of 360dp (~280.8..295.2dp), got $firstCardWidth",
            firstCardWidth in 278.dp..296.dp,
        )
        // Next card peeks before swipe, snaps into view on swipeLeft
        compose.onNodeWithTag("LoanCarouselCard_2").assertIsDisplayed()
        compose.onNodeWithTag("LoansCarousel").performTouchInput { swipeLeft() }
        compose.onNodeWithText("Car Loan").assertIsDisplayed()
        compose.onNodeWithText("₹3,20,000.00").assertIsDisplayed()

        // Long crore amounts fit hero without clipping or ellipsis
        compose.runOnIdle {
            owedState = listOf(
                OwedEntity(id = 31L, personName = "Aarav", amountPaise = 12_34_56_789_00L, direction = OwedDirection.OWED_TO_ME),
                OwedEntity(id = 32L, personName = "Diya", amountPaise = 9_87_65_432_10L, direction = OwedDirection.I_OWE),
            )
        }
        val longHeroVal = compose.onNode(
            hasText("₹12,34,56,789.00") and hasAnyAncestor(hasTestTag("LedgerOwedToYouCard")),
            useUnmergedTree = true,
        )
        longHeroVal.assertIsDisplayed()
        val longLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        longHeroVal.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(longLayouts) }
        val resolvedLong = longLayouts.first()
        assertFalse(resolvedLong.multiParagraph.didExceedMaxLines)
        assertFalse(resolvedLong.isLineEllipsized(0))
        assertTrue(resolvedLong.getLineRight(0) <= resolvedLong.size.width + 1f)

        // Privacy masking
        compose.runOnIdle {
            owedState = sampleOwed
            hiddenState = true
        }
        compose.onNode(
            hasText("₹••••") and hasAnyAncestor(hasTestTag("LedgerOwedToYouCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(
            hasText("₹••••") and hasAnyAncestor(hasTestTag("LedgerYouOweCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNodeWithText("₹4,250.00").assertDoesNotExist()

        // 200% font scale adapts hero cleanly into vertical stack without clipping
        compose.runOnIdle {
            hiddenState = false
            fontScaleState = 2.0f
        }
        compose.onNodeWithTag("LedgerBalanceHero").assertIsDisplayed()
        val stackedOwed = compose.onNodeWithTag("LedgerOwedToYouCard").getUnclippedBoundsInRoot()
        val stackedOwe = compose.onNodeWithTag("LedgerYouOweCard").getUnclippedBoundsInRoot()
        assertTrue("Expected stacked hero cards at 2.0x scale", stackedOwed.bottom <= stackedOwe.top + 1.dp)
        compose.onNode(
            hasText("Owed to you") and hasAnyAncestor(hasTestTag("LedgerOwedToYouCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(
            hasText("You owe") and hasAnyAncestor(hasTestTag("LedgerYouOweCard")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    @Test
    fun loanRepaySheet_useEmiPopulatesOnlyAndNeverAutoPays_andRejectsInvalidAmounts() {
        val repayments = mutableListOf<Triple<Long, Long, Long>>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        LoansOwed(
                            loans = listOf(sampleLoans.last()),
                            owed = emptyList(),
                            accounts = UiScreenshotFixtures.accounts,
                            transactions = UiScreenshotFixtures.transactions,
                            bottomContentPadding = 24.dp,
                            onEditLoan = {},
                            onRepayLoan = { loanId, accId, amount -> repayments.add(Triple(loanId, accId, amount)) },
                            onOpenPersonLedger = {},
                            onSquareOffPerson = {},
                            onSettings = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Repay").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("LoanRepaySheet").assertIsDisplayed()

        // Invalid zero/negative amount disables Pay
        val amountInput = compose.onNode(hasSetTextAction() and hasText("Principal repayment"))
        amountInput.performTextInput("-500")
        compose.onNodeWithText("Enter an amount greater than ₹0.00.").assertIsDisplayed()
        compose.onNodeWithText("Pay").assertIsNotEnabled()

        // Use EMI populates input ONLY without triggering repayment
        amountInput.performTextClearance()
        compose.onNodeWithText("Use EMI").performClick()
        assertTrue("Use EMI must never auto-trigger repayment", repayments.isEmpty())
        compose.onNodeWithText("Pay ₹16,800.00").assertIsEnabled().performClick()
        assertEquals(listOf(Triple(2L, 1L, 16_800_00L)), repayments)
    }

    @Test
    fun personDetail_settledStateAndSettleUpBothTabsWork_withoutChangingCalculations() {
        val settledSummary = PersonalLedgerCalculator.consolidateByPerson(
            listOf(
                OwedEntity(
                    id = 20L,
                    personName = "Zoya",
                    amountPaise = 0L,
                    originalAmountPaise = 600_00L,
                    repaidAmountPaise = 600_00L,
                    direction = OwedDirection.OWED_TO_ME,
                )
            )
        ).single()
        var isSettledMode by mutableStateOf(false)
        val newSettlements = mutableListOf<Pair<Long, Long>>()
        val linkedTxIds = mutableListOf<Pair<Long, Long>>()
        val activeSummary = PersonalLedgerCalculator.consolidateByPerson(listOf(sampleOwed.first())).single()
        val matchingIncomeTx = TransactionEntity(
            id = 900L,
            dateEpochDay = today,
            description = "UPI from Rohan Sharma",
            amountPaise = 4_250_00L,
            categoryId = 7L,
            accountId = 1L,
            type = TransactionType.INCOME,
        )

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        PersonLedgerDetailScreen(
                            summary = if (isSettledMode) settledSummary else activeSummary,
                            personId = 1L,
                            owedEntries = if (isSettledMode) settledSummary.entries else activeSummary.entries,
                            transactions = UiScreenshotFixtures.transactions + matchingIncomeTx,
                            accounts = UiScreenshotFixtures.accounts,
                            bottomContentPadding = 24.dp,
                            onBack = {},
                            onUpdateOwed = {},
                            onDeleteOwed = {},
                            onConfirmSettlement = { command ->
                                assertEquals(SettlementTarget.Person("rohan sharma"), command.target)
                                newSettlements.add(command.amountPaise to (command.accountId ?: 0L))
                            },
                            onLinkExistingTransaction = { txId, personId -> linkedTxIds.add(txId to personId) },
                            onUnlinkSettlement = {},
                            onSquareOffPerson = {},
                            onNavigateToOriginalTransaction = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }

        // Open Settle Up sheet
        compose.onNodeWithText("Settle Up (₹4,250.00)").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()

        // Tab 2: Link Existing Transaction
        compose.onNodeWithText("Link Existing Transaction").performClick()
        compose.onNodeWithText("Exact Match").assertIsDisplayed()
        compose.onNodeWithText("UPI from Rohan Sharma").performClick()
        compose.onNodeWithText("Link & Settle ₹4,250.00").assertIsEnabled().performClick()
        assertEquals(listOf(900L to 1L), linkedTxIds)

        // Reopen for Tab 1: Create New Entry + invalid amount guard
        compose.onNodeWithText("Settle Up (₹4,250.00)").performClick()
        val settleInput = compose.onNode(hasSetTextAction() and hasText("Amount received"))
        settleInput.performTextReplacement("0")
        compose.onNodeWithText("Enter a valid amount greater than ₹0.00.").assertIsDisplayed()
        compose.onNodeWithText("Confirm (₹0.00)").assertIsNotEnabled()
        compose.onNodeWithText("Exact").performClick()
        compose.onNodeWithText("Confirm (₹4,250.00)").assertIsEnabled().performClick()
        assertEquals(listOf(4_250_00L to 1L), newSettlements)

        // Zero / Settled hero state hides Settle Up CTA
        compose.runOnIdle { isSettledMode = true }
        compose.onNodeWithText("All Settled").assertIsDisplayed()
        compose.onNodeWithText("No pending balance").assertIsDisplayed()
        compose.onNodeWithText("Settle Up").assertDoesNotExist()
    }

    @Test
    fun chooserAddEditLoanAndAddOwed_preserveValidationIncludeInNetWorthAndCallbacks() {
        var step by mutableStateOf("chooser")
        var chooserDismissed = false
        val savedLoans = mutableListOf<LoanEntity>()
        val editedLoans = mutableListOf<LoanEntity>()
        var deletedLoan = false
        val savedOwed = mutableListOf<OwedEntity>()
        val people = listOf(PersonEntity(id = 1L, name = "Rohan Sharma", normalizedName = "rohan sharma"))

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        when (step) {
                            "chooser" -> LoanOwedActionDialog(
                                onLoan = { step = "add_loan" },
                                onOwed = { step = "add_owed" },
                                onDismiss = { chooserDismissed = true },
                            )
                            "add_loan" -> AddLoanScreen(
                                onBack = { step = "edit_loan" },
                                onSave = {
                                    savedLoans.add(it)
                                    step = "edit_loan"
                                },
                            )
                            "edit_loan" -> EditLoanScreen(
                                loan = sampleLoans.first(),
                                onBack = { step = "add_owed" },
                                onSave = {
                                    editedLoans.add(it)
                                    step = "add_owed"
                                },
                                onDelete = { deletedLoan = true },
                            )
                            "add_owed" -> AddOwedScreen(
                                people = people,
                                onBack = {},
                                onSave = { savedOwed.add(it) },
                            )
                        }
                    }
                }
            }
        }

        // Chooser sheet
        compose.onNodeWithTag("LoanOwedChooserSheet").assertIsDisplayed()
        compose.onNodeWithText("Personal Owed").assertIsDisplayed()
        compose.onNodeWithText("Loan").performClick()
        assertFalse(chooserDismissed)

        // Add Loan form + Include in net worth toggle
        compose.onNodeWithText("Add Loan").assertIsDisplayed()
        compose.onNodeWithText("Save Loan").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Loan name")).performScrollTo().performTextInput("Education Loan")
        compose.onNode(hasSetTextAction() and hasText("Original principal")).performScrollTo().performTextInput("500000")
        compose.onNode(hasSetTextAction() and hasText("Current outstanding")).performScrollTo().performTextInput("400000")
        compose.onNode(hasSetTextAction() and hasText("Interest rate (%)")).performScrollTo().performTextInput("8.5")
        compose.onNode(hasSetTextAction() and hasText("EMI")).performScrollTo().performTextInput("12000")
        compose.onNodeWithText("Include in net worth").performScrollTo().performClick()
        compose.onNodeWithText("Save Loan").assertIsEnabled().performClick()
        assertEquals(1, savedLoans.size)
        assertFalse(savedLoans.single().includeInNetWorth)
        assertEquals(100_000_00L, savedLoans.single().principalPaidPaise)

        // Edit Loan delete confirmation cancel + save changes
        compose.onNodeWithText("Edit Loan").assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete loan").performClick()
        compose.onNodeWithText("Delete loan?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertFalse(deletedLoan)
        compose.onNodeWithText("Save Changes").assertIsEnabled().performClick()
        assertEquals(1, editedLoans.size)

        // Add Owed Entry with SearchableOptionBottomSheet & both directions
        compose.onNodeWithText("Add Owed Entry").assertIsDisplayed()
        compose.onNodeWithText("Save Entry").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasContentDescription("Amount (₹)")).performTextInput("950")
        compose.onNodeWithText("You owe").performClick()
        compose.onNodeWithText("Person").performClick()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Rohan Sharma")).performClick()
        compose.onNode(hasSetTextAction() and hasText("Note")).performTextInput("Dinner share")
        compose.onNodeWithText("Save Entry").assertIsEnabled().performClick()

        assertEquals(1, savedOwed.size)
        assertEquals(OwedDirection.I_OWE, savedOwed.single().direction)
        assertEquals(95_000L, savedOwed.single().amountPaise)
        assertEquals("Rohan Sharma", savedOwed.single().personName)
    }

    @Test
    fun settleUp_accountReorderRemovalAndBalanceRefresh_preventSubstitutionAndRequireReReview() {
        val acct1 = AccountEntity(id = 1L, name = "HDFC Bank", balancePaise = 10_000_00L)
        val acct2 = AccountEntity(id = 2L, name = "ICICI Savings", balancePaise = 50_000_00L)
        val acct3 = AccountEntity(id = 3L, name = "Axis Wallet", balancePaise = 5_000_00L)
        var accountsState by mutableStateOf(listOf(acct1, acct2))
        val owedEntries = listOf(sampleOwed.first())
        val summary = PersonalLedgerCalculator.consolidateByPerson(owedEntries).single()
        val commands = mutableListOf<SettlementCommand>()

        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        PersonLedgerDetailScreen(
                            summary = summary,
                            personId = 1L,
                            owedEntries = owedEntries,
                            transactions = emptyList(),
                            accounts = accountsState,
                            bottomContentPadding = 0.dp,
                            onBack = {},
                            onUpdateOwed = {},
                            onDeleteOwed = {},
                            onConfirmSettlement = {},
                            onConfirmSettlementResult = { cmd ->
                                commands += cmd
                                Result.success(Unit)
                            },
                            onLinkExistingTransaction = { _, _ -> },
                            onUnlinkSettlement = {},
                            onSquareOffPerson = {},
                            onNavigateToOriginalTransaction = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Settle Up (₹4,250.00)").performClick()
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()

        // Explicitly bind ICICI Savings (id = 2L), initially at index 1.
        compose.onNodeWithText("HDFC Bank").performClick()
        compose.onNodeWithText("ICICI Savings (₹50,000.00)").performClick()
        compose.onNodeWithText("ICICI Savings").assertIsDisplayed()

        // Reorder accounts and insert Axis Wallet at index 1 -> binding stays on ICICI Savings (id = 2L).
        compose.runOnIdle {
            accountsState = listOf(acct2, acct3, acct1)
        }
        compose.waitForIdle()
        compose.onNodeWithText("ICICI Savings").assertIsDisplayed()
        compose.onNodeWithTag("SettlementReReviewBanner").assertDoesNotExist()

        // Balance refresh forces explicit re-review before Confirm is re-enabled.
        compose.runOnIdle {
            accountsState = listOf(acct2.copy(balancePaise = 48_000_00L), acct3, acct1)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("SettlementReReviewBanner").assertIsDisplayed()
        compose.onNodeWithText("Confirm (₹4,250.00)").assertIsNotEnabled()
        compose.onNodeWithTag("SettlementReviewUpdatedButton").performClick()
        compose.onNodeWithTag("SettlementReReviewBanner").assertDoesNotExist()
        compose.onNodeWithText("Confirm (₹4,250.00)").assertIsEnabled()

        // Removing ICICI Savings never silently switches to Axis Wallet or HDFC Bank.
        compose.runOnIdle {
            accountsState = listOf(acct3, acct1)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("SettlementReReviewBanner").assertIsDisplayed()
        compose.onNodeWithText("Select account").assertIsDisplayed()
        compose.onNodeWithText("Confirm (₹4,250.00)").assertIsNotEnabled()

        // Picking HDFC Bank explicitly binds id = 1L and confirms cleanly.
        compose.onNodeWithText("Select account").performClick()
        compose.onNodeWithText("HDFC Bank (₹10,000.00)").performClick()
        compose.onNodeWithTag("SettlementReReviewBanner").assertDoesNotExist()
        compose.onNodeWithText("Confirm (₹4,250.00)").assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(1, commands.size)
        assertEquals(1L, commands.single().accountId)
    }

    @Test
    fun settleUp_directionReversalDoubleTapInterruptionFailureAndRetry_preserveDraftAndSingleRetrySyncId() {
        val receivableEntry = sampleOwed.first() // +4,250 OWED_TO_ME
        val payableEntry = sampleOwed[1].copy(personName = "Rohan Sharma") // -1,800 I_OWE
        var owedEntriesState by mutableStateOf(listOf(receivableEntry))
        val accounts = listOf(AccountEntity(id = 1L, name = "HDFC Bank", balancePaise = 25_000_00L))
        val recordedCommands = mutableListOf<SettlementCommand>()
        var pendingGate by mutableStateOf<CompletableDeferred<Result<Unit>>?>(null)
        var interruptNext by mutableStateOf(false)

        compose.setContent {
            val currentSummary = PersonalLedgerCalculator.consolidateByPerson(owedEntriesState).single()
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        PersonLedgerDetailScreen(
                            summary = currentSummary,
                            personId = 1L,
                            owedEntries = owedEntriesState,
                            transactions = emptyList(),
                            accounts = accounts,
                            bottomContentPadding = 0.dp,
                            onBack = {},
                            onUpdateOwed = {},
                            onDeleteOwed = {},
                            onConfirmSettlement = {},
                            onConfirmSettlementResult = { cmd ->
                                recordedCommands += cmd
                                if (interruptNext) {
                                    interruptNext = false
                                    throw CancellationException("Simulated caller interruption")
                                }
                                pendingGate?.await() ?: Result.success(Unit)
                            },
                            onLinkExistingTransaction = { _, _ -> },
                            onUnlinkSettlement = {},
                            onSquareOffPerson = {},
                            onNavigateToOriginalTransaction = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Settle Up (₹4,250.00)").performClick()
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()

        // External direction reversal (receivable becomes payable) disables Confirm and requires re-review.
        compose.runOnIdle {
            owedEntriesState = listOf(payableEntry)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("SettlementReReviewBanner").assertIsDisplayed()
        compose.onNodeWithText("Settlement direction reversed.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Confirm (₹4,250.00)").assertIsNotEnabled()
        compose.onNodeWithTag("SettlementReviewUpdatedButton").performClick()
        compose.onNodeWithTag("SettlementReReviewBanner").assertDoesNotExist()

        // Edit amount to ₹1,800.00 (matching payable balance), launch suspended submission to verify
        // sheet stays open while in-flight and rapid second tap cannot submit duplicate request.
        val firstGate = CompletableDeferred<Result<Unit>>()
        pendingGate = firstGate
        compose.onNode(hasSetTextAction() and hasText("Amount paid")).performTextReplacement("1800")
        val confirmBtn = compose.onNodeWithText("Confirm (₹1,800.00)")
        confirmBtn.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1, recordedCommands.size)
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()
        confirmBtn.assertIsNotEnabled()

        // Failure keeps sheet open with editable draft & error banner.
        firstGate.complete(Result.failure(IllegalStateException("Network write refused")))
        compose.waitForIdle()
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()
        compose.onNodeWithTag("SettlementErrorBanner").assertIsDisplayed()
        compose.onNodeWithText("Network write refused").assertIsDisplayed()

        // Retry after failure uses exact same syncId; interruption surfaces error without closing sheet.
        interruptNext = true
        pendingGate = null
        confirmBtn.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(2, recordedCommands.size)
        assertEquals(recordedCommands[0].syncId, recordedCommands[1].syncId)
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()
        compose.onNodeWithTag("SettlementErrorBanner").assertIsDisplayed()

        // Final retry with identical terms reuses the same syncId and closes sheet upon Result.success.
        pendingGate = null
        confirmBtn.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(3, recordedCommands.size)
        assertEquals(recordedCommands[0].syncId, recordedCommands[2].syncId)
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertDoesNotExist()

        // Changing terms on a fresh confirmation mints a brand-new syncId.
        compose.onNodeWithText("Settle Up (₹1,800.00)").performClick()
        compose.onNode(hasSetTextAction() and hasText("Amount paid")).performTextReplacement("900")
        compose.onNodeWithText("Confirm (₹900.00)").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(4, recordedCommands.size)
        assertNotEquals(recordedCommands[0].syncId, recordedCommands[3].syncId)
    }
}
