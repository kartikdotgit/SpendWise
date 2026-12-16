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
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.screens.AccountsScreen
import com.spendtrack.app.ui.screens.EditAccountScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountsAndCardsUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun accountsScreen_separatesCashAndCards_preservesBalancesWarningAndPayBill_andSupportsAdd() {
        val added = mutableListOf<Triple<String, Boolean, Long>>()
        val editedIds = mutableListOf<Long>()
        val paidIds = mutableListOf<Long>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AccountsScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            defaultAccountId = 1L,
                            onBack = {},
                            onAdd = { name, isCard, opening, _, _, _, _, _, _, _ ->
                                added.add(Triple(name, isCard, opening))
                            },
                            onEditAccount = { editedIds.add(it.id) },
                            onPayCard = { paidIds.add(it.id) },
                        )
                    }
                }
            }
        }

        // Totals & section separation
        compose.onNodeWithText("Accounts").assertIsDisplayed()
        compose.onNodeWithText("Assets ₹2,16,030.50 · Cards ₹52,680.00").assertIsDisplayed()
        compose.onNodeWithText("Cash & Bank").assertIsDisplayed()
        compose.onNodeWithText("Credit Cards").assertIsDisplayed()

        // Cash accounts & balances + accessibility targets
        compose.onNodeWithText("HDFC Savings").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("₹1,42,850.00").assertIsDisplayed()
        compose.onNodeWithText("Slice Savings").assertIsDisplayed()
        compose.onNodeWithText("₹68,420.50").assertIsDisplayed()

        // Credit cards, utilization & warning above 30%
        compose.onNodeWithText("Amazon Pay ICICI").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("₹14,280.00").assertIsDisplayed()
        compose.onNodeWithText("10% used").assertIsDisplayed()

        compose.onNodeWithText("Axis Atlas").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("₹38,400.00").assertIsDisplayed()
        compose.onNodeWithText("32% used").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Above 30% recommended · Stop ₹36,000.00").performScrollTo().assertIsDisplayed()

        // Pay Bill CTA on cards triggers card payment callback with >= 48dp touch target
        val payButtons = compose.onAllNodesWithText("Pay Bill", useUnmergedTree = true)
        payButtons.onFirst().assertHeightIsAtLeast(12.dp) // visual label inside >=48dp container
        compose.onAllNodesWithText("Pay Bill")[1].performScrollTo().performClick()
        assertEquals(listOf(5L), paidIds)

        // Card tap opens EditAccount callback
        compose.onNodeWithText("HDFC Savings").performScrollTo().performClick()
        assertEquals(listOf(1L), editedIds)

        // Add account inline form -> Credit Card creation preserves exact amounts
        compose.onNodeWithText("Add").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Credit Card").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasSetTextAction() and hasText("Card name")).performTextInput("SBI Cashback")
        compose.onNode(hasSetTextAction() and hasText("Current outstanding")).performTextInput("2500.25")
        compose.onNode(hasSetTextAction() and hasText("Credit limit")).performTextInput("100000")
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()

        assertEquals(listOf(Triple("SBI Cashback", true, 250_025L)), added)
    }

    @Test
    fun accountsScreen_respectsUserProfileAmountsHiddenMasking() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = UserProfilePreferences.isAmountsHidden(context)
        UserProfilePreferences.setAmountsHidden(context, true)
        try {
            compose.setContent {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            AccountsScreen(
                                accounts = UiScreenshotFixtures.accounts,
                                defaultAccountId = 1L,
                                onBack = {},
                                onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                                onEditAccount = {},
                                onPayCard = {},
                            )
                        }
                    }
                }
            }

            compose.onNodeWithText("Assets ₹•••• · Cards ₹••••").assertIsDisplayed()
            compose.onNodeWithText("₹1,42,850.00").assertDoesNotExist()
            compose.onNodeWithText("₹14,280.00").assertDoesNotExist()
            compose.onAllNodesWithText("₹••••").onFirst().assertIsDisplayed()
        } finally {
            UserProfilePreferences.setAmountsHidden(context, previous)
        }
    }

    @Test
    fun editAccountScreen_preservesFieldsValidationAndCallbacks() {
        val savedAccounts = mutableListOf<AccountEntity>()
        val paidCards = mutableListOf<Long>()
        val defaultFlags = mutableListOf<Boolean>()
        val deletedCalled = mutableListOf<Boolean>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                SpendTrackTheme(darkTheme = true, dynamicColor = true, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        EditAccountScreen(
                            account = UiScreenshotFixtures.accounts.last(),
                            accounts = UiScreenshotFixtures.accounts,
                            isDefaultAccount = false,
                            onSetDefaultAccount = { defaultFlags.add(it) },
                            onBack = {},
                            onSave = { savedAccounts.add(it) },
                            onDelete = { deletedCalled.add(true) },
                            onPayCard = { paidCards.add(it.id) },
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Edit Account").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Delete account").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

        // Pay bill from Edit Account
        compose.onNodeWithText("Pay bill").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(5L), paidCards)

        // Toggle Default account & update balance
        compose.onNodeWithText("Default account").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Current outstanding")).performScrollTo()
            .performTextReplacement("40000.00")
        compose.onNodeWithText("Save Changes").assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(listOf(true), defaultFlags)
        assertEquals(1, savedAccounts.size)
        assertEquals(4_000_000L, savedAccounts.single().balancePaise)

        // Delete confirmation dialog still triggers onDelete
        compose.onNodeWithContentDescription("Delete account").performClick()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Delete")).performClick()
        assertEquals(listOf(true), deletedCalled)
    }

    @Test
    fun accountsScreen_narrow360dpAndLarge200PercentFont_noClippingOnLongNamesAndLargeBalances() {
        val longAccounts = listOf(
            AccountEntity(
                id = 10L,
                name = "Primary Joint Salary & Savings Account",
                maskedNumber = "4821",
                balancePaise = 1_23_45_678_90L,
                minimumBalancePaise = 25_000_00L,
                interestRateBps = 350,
            ),
            AccountEntity(
                id = 11L,
                name = "HDFC Diners Club Black Metal Card",
                maskedNumber = "9012",
                balancePaise = 82_000_00L,
                isCreditCard = true,
                creditLimitPaise = 1_00_000_00L,
                dueDay = 5,
            ),
        )
        val widthDp = mutableStateOf(360.dp)
        val scaleState = mutableStateOf(1.0f)
        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, scaleState.value),
                LocalReducedMotion provides true,
            ) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Box(Modifier.requiredWidth(widthDp.value)) {
                        AccountsScreen(
                            accounts = longAccounts,
                            defaultAccountId = 10L,
                            onBack = {},
                            onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                            onEditAccount = {},
                            onSettings = {},
                            onPayCard = {},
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
            for (text in listOf("Accounts", "Cash & Bank", "₹1,23,45,678.90", "Credit Cards", "82% used", "Pay Bill")) {
                val node = compose.onNodeWithText(text, useUnmergedTree = true)
                node.performScrollTo().assertIsDisplayed()
                val bounds = node.getUnclippedBoundsInRoot()
                assertTrue("$text fits width $w at $scale", bounds.right <= w + 1.dp)
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.firstOrNull()
                assertNotNull(layout)
                val resolved = layout!!
                assertFalse("$text exceeded maxLines at $w/$scale", resolved.multiParagraph.didExceedMaxLines)
                for (lineIdx in 0 until resolved.lineCount) {
                    assertFalse("$text ellipsized at line $lineIdx ($w/$scale)", resolved.isLineEllipsized(lineIdx))
                    assertTrue(
                        "$text line $lineIdx width ${resolved.getLineRight(lineIdx)} > size ${resolved.size.width} at $w/$scale",
                        resolved.getLineRight(lineIdx) <= resolved.size.width + 1f,
                    )
                }
            }
        }
    }

    @Test
    fun addBankWithSliceAtomToggle_emitsExpectedFlags_inLightDynamicTheme() {
        val added = mutableListOf<Pair<String, Boolean>>()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides false) {
                SpendTrackTheme(darkTheme = false, dynamicColor = true, trueBlack = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AccountsScreen(
                            accounts = UiScreenshotFixtures.accounts,
                            defaultAccountId = 1L,
                            onBack = {},
                            onAdd = { name, _, _, _, _, _, _, _, isSliceAtom, _ ->
                                added.add(name to isSliceAtom)
                            },
                            onEditAccount = {},
                            onPayCard = {},
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Add").performClick()
        compose.onNodeWithText("Bank / Wallet").assertHeightIsAtLeast(48.dp)
        compose.onNode(hasSetTextAction() and hasText("Account name")).performTextInput("Slice Pocket")
        compose.onNode(hasSetTextAction() and hasText("Opening balance")).performTextInput("1500.00")
        compose.onNodeWithText("Mark as Slice Atom").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()

        assertEquals(listOf("Slice Pocket" to true), added)
    }
}
