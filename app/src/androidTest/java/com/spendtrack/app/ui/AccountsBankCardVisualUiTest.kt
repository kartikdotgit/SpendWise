package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.screens.AccountsScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import kotlin.math.abs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountsBankCardVisualUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun sampleAccounts(): List<AccountEntity> = listOf(
        AccountEntity(
            id = 1L,
            name = "HDFC Savings",
            maskedNumber = "4821",
            balancePaise = 1_42_850_00L,
            minimumBalancePaise = 10_000_00L,
            interestRateBps = 300,
        ),
        AccountEntity(
            id = 2L,
            name = "Slice Savings",
            maskedNumber = "1017",
            balancePaise = 68_420_50L,
            interestRateBps = 550,
        ),
        AccountEntity(
            id = 4L,
            name = "Amazon Pay ICICI",
            maskedNumber = "9012",
            balancePaise = 14_280_00L,
            isCreditCard = true,
            creditLimitPaise = 1_50_000_00L,
            statementCycleDay = 20,
            dueDay = 5,
        ),
        AccountEntity(
            id = 5L,
            name = "Axis Atlas",
            maskedNumber = "3344",
            balancePaise = 38_400_00L,
            isCreditCard = true,
            creditLimitPaise = 1_20_000_00L,
            statementCycleDay = 25,
            dueDay = 12,
        ),
    )

    private fun assertNoVisualOverflow(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        node.performScrollTo().assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val result = layouts.first()
        assertFalse("Expected '$text' not to exceed maxLines", result.multiParagraph.didExceedMaxLines)
        for (lineIdx in 0 until result.lineCount) {
            assertFalse("Expected '$text' line $lineIdx not ellipsized", result.isLineEllipsized(lineIdx))
            assertTrue(
                "Expected '$text' line $lineIdx (${result.getLineRight(lineIdx)}) <= width (${result.size.width})",
                result.getLineRight(lineIdx) <= result.size.width + 1f,
            )
        }
    }

    @Test
    fun cashBankAndCreditCardsSharePhysicalBankCardDimensionsAndProportions() {
        var paidAccount: AccountEntity? = null
        compose.setContent {
            SpendTrackTheme(darkTheme = false, dynamicColor = false, trueBlack = false) {
                Box(modifier = Modifier.requiredWidth(360.dp)) {
                    AccountsScreen(
                        accounts = sampleAccounts(),
                        defaultAccountId = 1L,
                        onBack = {},
                        onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                        onEditAccount = {},
                        onPayCard = { paidAccount = it },
                        amountsHiddenOverride = false,
                    )
                }
            }
        }

        val cashBounds = compose.onNodeWithTag("CashBankCard_1").getUnclippedBoundsInRoot()
        compose.onNodeWithTag("AccountsLazyColumn").performScrollToNode(hasTestTag("CreditCardsCarousel"))
        val cardBounds = compose.onNodeWithTag("CreditCardCard_4").getUnclippedBoundsInRoot()

        val cashWidth = cashBounds.right.value - cashBounds.left.value
        val cashHeight = cashBounds.bottom.value - cashBounds.top.value
        val ccWidth = cardBounds.right.value - cardBounds.left.value
        val ccHeight = cardBounds.bottom.value - cardBounds.top.value

        assertTrue("Expected equal carousel card widths ($cashWidth vs $ccWidth)", abs(cashWidth - ccWidth) <= 1.0f)
        assertTrue("Expected consistent heights between Cash & Bank ($cashHeight) and Credit Cards ($ccHeight)", abs(cashHeight - ccHeight) <= 24.0f)

        val cashRatio = cashWidth / cashHeight
        val ccRatio = ccWidth / ccHeight
        assertTrue("Expected Cash & Bank near 1.586:1 ratio (was $cashRatio)", cashRatio in 1.30f..1.75f)
        assertTrue("Expected Credit Card near 1.586:1 ratio (was $ccRatio)", ccRatio in 1.25f..1.75f)

        compose.onNodeWithTag("AccountsLazyColumn").performScrollToNode(hasTestTag("CashBankCarousel"))
        compose.onNode(
            hasText("AVAILABLE BALANCE") and hasAnyAncestor(hasTestTag("CashBankCard_1")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNodeWithTag("AccountsLazyColumn").performScrollToNode(hasTestTag("CreditCardsCarousel"))
        compose.onNode(
            hasText("OUTSTANDING") and hasAnyAncestor(hasTestTag("CreditCardCard_4")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNode(hasText("Pay Bill") and hasAnyAncestor(hasTestTag("CreditCardCard_4")))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertTrue(paidAccount?.id == 4L)
    }

    @Test
    fun bankCardsAdaptAt200PercentFontScaleAnd360DpWidthWithoutClipping() {
        compose.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = currentDensity.density, fontScale = 2.0f),
                LocalReducedMotion provides true,
            ) {
                SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = true) {
                    Box(modifier = Modifier.requiredWidth(360.dp)) {
                        AccountsScreen(
                            accounts = listOf(
                                AccountEntity(
                                    id = 1L,
                                    name = "Primary Household Treasury Savings Account",
                                    maskedNumber = "4821",
                                    balancePaise = 12_34_567_89L,
                                    minimumBalancePaise = 10_000_00L,
                                    interestRateBps = 450,
                                ),
                                AccountEntity(
                                    id = 2L,
                                    name = "Backup Salary Account",
                                    maskedNumber = "1017",
                                    balancePaise = 2_45_000_00L,
                                ),
                                AccountEntity(
                                    id = 11L,
                                    name = "Premier Travel Rewards Sapphire Card",
                                    maskedNumber = "7788",
                                    balancePaise = 82_000_00L,
                                    isCreditCard = true,
                                    creditLimitPaise = 1_00_000_00L,
                                    statementCycleDay = 15,
                                    dueDay = 4,
                                ),
                                AccountEntity(
                                    id = 12L,
                                    name = "Everyday Cashback Card",
                                    maskedNumber = "9900",
                                    balancePaise = 5_000_00L,
                                    isCreditCard = true,
                                    creditLimitPaise = 1_00_000_00L,
                                ),
                            ),
                            defaultAccountId = 1L,
                            onBack = {},
                            onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                            onEditAccount = {},
                            onPayCard = {},
                            amountsHiddenOverride = false,
                        )
                    }
                }
            }
        }

        assertNoVisualOverflow("Primary Household Treasury Savings Account")
        assertNoVisualOverflow("₹12,34,567.89")

        compose.onNodeWithTag("AccountsLazyColumn").performScrollToNode(hasTestTag("CreditCardsCarousel"))
        assertNoVisualOverflow("Premier Travel Rewards Sapphire Card")
        assertNoVisualOverflow("82% used")
        compose.onNode(hasText("Pay Bill") and hasAnyAncestor(hasTestTag("CreditCardCard_11")))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun bankCardsRespectPrivacyMaskingAcrossDarkTheme() {
        compose.setContent {
            SpendTrackTheme(darkTheme = true, dynamicColor = false, trueBlack = false) {
                Box(modifier = Modifier.requiredWidth(360.dp)) {
                    AccountsScreen(
                        accounts = sampleAccounts(),
                        defaultAccountId = 1L,
                        onBack = {},
                        onAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                        onEditAccount = {},
                        onPayCard = {},
                        amountsHiddenOverride = true,
                    )
                }
            }
        }

        compose.onNodeWithTag("CashBankCarousel").assertIsDisplayed()
        compose.onNodeWithText("₹1,42,850.00").assertDoesNotExist()
        compose.onNodeWithTag("AccountsLazyColumn").performScrollToNode(hasTestTag("CreditCardsCarousel"))
        compose.onNodeWithText("10% used").assertDoesNotExist()
        compose.onNodeWithText("₹14,280.00").assertDoesNotExist()
    }
}
