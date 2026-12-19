package com.spendtrack.app.ui.widget

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.domain.formatMaskedRoundOffNoteWithPayment
import com.spendtrack.app.domain.formatMaskedTransactionTitle
import com.spendtrack.app.domain.formatMaskedTrimmedMoney
import com.spendtrack.app.domain.formatMaskedZeroCashWriteOffNote
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.TOP_LEVEL_PAGER_ROUTE
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.destinationForRoute
import com.spendtrack.app.ui.fixedNavBarDestinationRoutes
import com.spendtrack.app.ui.isTopLevelTabRoute
import com.spendtrack.app.ui.normalizeNavBarDestinationRoutes
import com.spendtrack.app.ui.normalizeRestoredRoute
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.topLevelDestinations
import com.spendtrack.app.ui.topLevelIndexForRoute
import com.spendtrack.app.ui.topLevelRouteForIndex
import com.spendtrack.app.widget.formatDraftAmount
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WidgetAndDomainFormattingTest {

    @Before
    fun setUp() {
        ChartAnimationState.resetForTesting()
    }

    @After
    fun tearDown() {
        ChartAnimationState.resetForTesting()
    }

    @Test
    fun maskedFormatters_hideAmountsWhenRequested_andPreserveExactFormattingWhenVisible() {
        assertEquals("₹••••", HIDDEN_AMOUNT_MASK)
        assertEquals(HIDDEN_AMOUNT_MASK, formatMaskedMoney(8_76_543_21L, amountsHidden = true))
        assertEquals(HIDDEN_AMOUNT_MASK, formatMaskedMoney(-54_321_10L, amountsHidden = true))
        assertEquals("₹8,76,543.21", formatMaskedMoney(8_76_543_21L, amountsHidden = false))
        assertEquals("−₹54,321.10", formatMaskedMoney(-54_321_10L, amountsHidden = false))

        assertEquals(HIDDEN_AMOUNT_MASK, formatMaskedTrimmedMoney(12_345_00L, amountsHidden = true))
        assertEquals("₹12,345", formatMaskedTrimmedMoney(12_345_00L, amountsHidden = false))
        assertEquals("₹12,345.67", formatMaskedTrimmedMoney(12_345_67L, amountsHidden = false))
    }

    @Test
    fun draftAmounts_keepPaiseAndFitLargeAmounts() {
        assertEquals("₹1", formatDraftAmount(100L))
        assertEquals("₹0.50", formatDraftAmount(50L))
        assertEquals("₹99,999", formatDraftAmount(99_999_00L))
        assertEquals("₹2.5L", formatDraftAmount(2_50_000_00L))
        assertEquals("₹1.5Cr", formatDraftAmount(1_50_00_000_00L))
    }

    @Test
    fun draftSummary_usesLatestPendingIdAndFallsBackToItsAccountLabel() = runTest {
        val database = FakeSpendTrackDatabase()
        val drafts = database.pendingTransactions()
        assertNull(drafts.getPendingDraftSummary())
        val accountId = database.accounts().insert(AccountEntity(name = "Bank account"))
        val draft = PendingTransactionEntity(
            rawTitle = "",
            rawText = "",
            sourcePackage = "test",
            postedAt = 10,
            amountPaise = 100,
            merchantName = "Earlier",
        )
        drafts.insert(draft)
        drafts.insert(draft.copy(postedAt = 20, merchantName = "Same time, lower ID"))
        val latestId = drafts.insert(draft.copy(postedAt = 20, merchantName = " ", matchedAccountId = accountId))
        drafts.insert(draft.copy(postedAt = 30, status = PendingTransactionStatus.APPROVED))

        val summary = requireNotNull(drafts.getPendingDraftSummary())
        assertEquals(latestId, summary.draftId)
        assertEquals("Bank account", summary.label)
        assertEquals(3, summary.pendingCount)
        assertEquals(100L, summary.amountPaise)
    }

    @Test
    fun navigationHelpers_enforceFixedTabsAndResolveTopLevelRoutes() {
        val expected = listOf(
            TopLevelDestination.Home.route,
            TopLevelDestination.Spending.route,
            TopLevelDestination.LoansOwed.route,
        )
        assertEquals(expected, fixedNavBarDestinationRoutes)
        assertEquals(expected, normalizeNavBarDestinationRoutes(listOf("unknown", " ", TopLevelDestination.Spending.route)))
        assertEquals(
            expected,
            normalizeNavBarDestinationRoutes(
                listOf(
                    TopLevelDestination.Budgets.route,
                    TopLevelDestination.Accounts.route,
                    TopLevelDestination.Settings.route,
                )
            ),
        )
        assertEquals(topLevelDestinations, resolveNavBarDestinations(listOf("budgets", "drafts")))
        assertEquals(TopLevelDestination.Home, destinationForRoute("home"))
        assertNull(destinationForRoute("nonexistent"))

        assertEquals(0, topLevelIndexForRoute("home"))
        assertEquals(1, topLevelIndexForRoute("spending"))
        assertEquals(2, topLevelIndexForRoute("loans_owed"))
        assertNull(topLevelIndexForRoute("settings"))
        assertNull(topLevelIndexForRoute("budgets"))
        assertEquals("home", topLevelRouteForIndex(-5))
        assertEquals("loans_owed", topLevelRouteForIndex(99))
        assertTrue(isTopLevelTabRoute("home"))
        assertTrue(isTopLevelTabRoute("spending"))
        assertTrue(isTopLevelTabRoute("loans_owed"))
        assertFalse(isTopLevelTabRoute("settings"))
        assertFalse(isTopLevelTabRoute("budgets"))
        assertEquals("settings", normalizeRestoredRoute("settings"))
        assertEquals("home", normalizeRestoredRoute("analytics"))
    }

    @Test
    fun motionAndChartAnimationState_classifyDirectionsOverlaysAndPlayOnceSemantics() {
        // Forward/backward tab navigation decisions
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("home", "spending"))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("loans_owed", "home"))
        assertTrue(SpendTrackMotion.isForwardRouteNavigation(TOP_LEVEL_PAGER_ROUTE, "settings"))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("settings", TOP_LEVEL_PAGER_ROUTE))
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("home", "settings"))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("settings", "home"))

        // Overlay depth and open/dismiss/push/pop classification
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.OPEN,
            SpendTrackMotion.classifyOverlayTransition("NONE", "TRANSACTION"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.DISMISS,
            SpendTrackMotion.classifyOverlayTransition("TRANSACTION", "NONE"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("RECURRING_TRANSACTIONS", "TRANSACTION"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("TRANSACTION", "RECURRING_TRANSACTIONS"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("EDIT_ACCOUNT", "CARD_PAYMENT"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("AUTH_EMAIL_OTP", "AUTH_SIGN_UP"),
        )

        // ChartAnimationState session play-once tracking
        assertFalse(ChartAnimationState.hasAnimated("spending_bar"))
        assertTrue(ChartAnimationState.shouldAnimate("spending_bar"))
        assertTrue(ChartAnimationState.hasAnimated("spending_bar"))
        assertFalse(ChartAnimationState.shouldAnimate("spending_bar"))
        assertTrue(ChartAnimationState.shouldAnimate("donut_ring"))

        ChartAnimationState.resetForTesting()
        assertFalse(ChartAnimationState.hasAnimated("spending_bar"))
        assertTrue(ChartAnimationState.shouldAnimate("spending_bar"))
    }

    @Test
    fun maskedTransactionTitles_hideSystemRoundoffAndWriteOffValues_andPreserveStoredTextAndUserNotes() {
        val underpayRoundOffDesc = formatMaskedRoundOffNoteWithPayment(
            originalPendingPaise = 4_000L,
            actualSettledPaise = 3_700L,
            personName = "A",
            diffPaise = 300L,
            amountsHidden = false,
        )
        assertEquals("Settled ₹40 with ₹37 (A) — ₹3 round-off", underpayRoundOffDesc)
        val underpayRoundOffTx = TestFixtures.tx(
            id = 1L,
            type = com.spendtrack.app.data.local.TransactionType.EXPENSE,
            amountPaise = 300L,
            description = underpayRoundOffDesc,
            isSettlementRoundoff = true,
            affectsWalletBalance = false,
            originalPendingPaise = 4_000L,
            actualSettledPaise = 3_700L,
            settlementGroupId = "grp-underpay",
        )
        assertEquals(
            "Settled ₹•••• with ₹•••• (A) — ₹•••• round-off",
            formatMaskedTransactionTitle(underpayRoundOffTx, amountsHidden = true),
        )
        assertEquals(
            underpayRoundOffDesc,
            formatMaskedTransactionTitle(underpayRoundOffTx, amountsHidden = false),
        )

        val overpayRoundOffDesc = formatMaskedRoundOffNoteWithPayment(
            originalPendingPaise = 2_000L,
            actualSettledPaise = 2_550L,
            personName = "A (Work)",
            diffPaise = 550L,
            amountsHidden = false,
        )
        val overpayTx = TestFixtures.tx(
            id = 2L,
            type = com.spendtrack.app.data.local.TransactionType.INCOME,
            amountPaise = 550L,
            description = overpayRoundOffDesc,
            isSettlementRoundoff = true,
            affectsWalletBalance = false,
            originalPendingPaise = 2_000L,
            actualSettledPaise = 2_550L,
            settlementGroupId = "grp-overpay",
        )
        assertEquals(
            "Settled ₹•••• with ₹•••• (A (Work)) — ₹•••• round-off",
            formatMaskedTransactionTitle(overpayTx, amountsHidden = true),
        )

        val writeOffDesc = formatMaskedZeroCashWriteOffNote(
            originalPendingPaise = 500L,
            personName = "A",
            amountsHidden = false,
        )
        assertEquals("Closed pending ₹5 balance (A) — written off", writeOffDesc)
        val writeOffTx = TestFixtures.tx(
            id = 3L,
            type = com.spendtrack.app.data.local.TransactionType.EXPENSE,
            amountPaise = 500L,
            description = writeOffDesc,
            isSettlementRoundoff = true,
            affectsWalletBalance = false,
            originalPendingPaise = 500L,
            actualSettledPaise = 0L,
        )
        assertEquals(
            "Closed pending ₹•••• balance (A) — written off",
            formatMaskedTransactionTitle(writeOffTx, amountsHidden = true),
        )
        // Stored description on entity must remain unchanged.
        assertEquals("Closed pending ₹5 balance (A) — written off", writeOffTx.description)

        val blankZeroCash = writeOffTx.copy(description = "")
        assertEquals(
            "Closed pending ₹•••• balance (Bea) — written off",
            formatMaskedTransactionTitle(blankZeroCash, amountsHidden = true, linkedPersonName = "Bea"),
        )

        val userNoteTx = TestFixtures.tx(
            id = 4L,
            description = "Lunch at Cafe",
            amountPaise = 250_00L,
        )
        assertEquals("Lunch at Cafe", formatMaskedTransactionTitle(userNoteTx, amountsHidden = true))
    }

    @Test
    fun a7_widgetLabelSizingAndPrivacyMasking_fitCompactCellsAtLargeScalesAndRedactDrafts() {
        // Quick Actions compact 40dp cell (maxWidthDp=36.5, em=4.1 -> 8.90dp max effective size)
        val qa10 = com.spendtrack.app.widget.fitWidgetLabelSp(10f, 36.5f, 4.1f, 1.0f)
        val qa13 = com.spendtrack.app.widget.fitWidgetLabelSp(10f, 36.5f, 4.1f, 1.3f)
        val qa20 = com.spendtrack.app.widget.fitWidgetLabelSp(10f, 36.5f, 4.1f, 2.0f)
        assertTrue(qa10 * 4.1f * 1.0f <= 36.5f + 0.01f)
        assertTrue(qa13 * 4.1f * 1.3f <= 36.5f + 0.01f)
        assertTrue(qa20 * 4.1f * 2.0f <= 36.5f + 0.01f)

        // Review Drafts compact 60dp cookie ("To review", maxWidthDp=46, em=4.7 -> 9.79dp max effective)
        val rd10 = com.spendtrack.app.widget.fitWidgetLabelSp(11f, 46f, 4.7f, 1.0f)
        val rd13 = com.spendtrack.app.widget.fitWidgetLabelSp(11f, 46f, 4.7f, 1.3f)
        assertTrue(rd10 * 4.7f * 1.0f <= 46f + 0.01f)
        assertTrue(rd13 * 4.7f * 1.3f <= 46f + 0.01f)

        // Draft display helpers respect Hide Amounts without altering normal merchant names
        assertEquals("₹••••", com.spendtrack.app.widget.formatDraftDisplayAmount(50_000L, amountsHidden = true))
        assertEquals("₹500", com.spendtrack.app.widget.formatDraftDisplayAmount(50_000L, amountsHidden = false))
        assertEquals("Swiggy", com.spendtrack.app.widget.formatDraftDisplayLabel("Swiggy", amountsHidden = true))
        assertEquals(
            "Paid ₹•••• to Bob",
            com.spendtrack.app.widget.formatDraftDisplayLabel("Paid ₹500 to Bob", amountsHidden = true),
        )
    }

    @Test
    fun formatIndianMoney_andWholeRupees_handleLongMinValueWithoutCorruption() {
        assertEquals("−₹92,23,37,20,36,85,47,758.08", com.spendtrack.app.domain.formatIndianMoney(Long.MIN_VALUE))
        assertEquals("₹92,23,37,20,36,85,47,758.07", com.spendtrack.app.domain.formatIndianMoney(Long.MAX_VALUE))
        assertEquals("−₹92,23,37,20,36,85,47,758", com.spendtrack.app.domain.formatIndianWholeRupees(Long.MIN_VALUE, rounded = false))
        assertEquals("−₹92,23,37,20,36,85,47,758", com.spendtrack.app.domain.formatIndianWholeRupees(Long.MIN_VALUE, rounded = true))
        assertEquals("₹92,23,37,20,36,85,47,758", com.spendtrack.app.domain.formatIndianWholeRupees(Long.MAX_VALUE, rounded = false))
        assertEquals("₹92,23,37,20,36,85,47,758", com.spendtrack.app.domain.formatIndianWholeRupees(Long.MAX_VALUE, rounded = true))
    }

    @Test
    fun f17_widgetAndGeneratedMasking_coversUnicodeSpacesSignsTrailingDecimalsAndPersonSuffix() {
        val widgetCases = listOf(
            "−₹ 1,23,456.78 +₹8.50 and - ₹90",
            "₹\t42",
            "₹\u00A0123.45",
            "₹\u202F123.45",
            "₹-123.45 ₹+42",
            "INR 123 Rs. 456 $789",
            "₹1.234",
            "Settled ₹40 with ₹37 (A ₹99) — ₹3 round-off",
            "Closed pending ₹5 balance (A ₹99) — written off",
        )
        for (raw in widgetCases) {
            val masked = com.spendtrack.app.widget.formatDraftDisplayLabel(raw, amountsHidden = true)
            assertTrue("Expected no digits remaining for [$raw], got [$masked]", masked.none(Char::isDigit))
            assertEquals(raw, com.spendtrack.app.widget.formatDraftDisplayLabel(raw, amountsHidden = false))
        }
        // Ordinary user note without currency tokens remains intact.
        assertEquals("Lunch at Cafe 2", com.spendtrack.app.widget.formatDraftDisplayLabel("Lunch at Cafe 2", amountsHidden = true))
    }

    @Test
    fun estimateWidgetTextWidthEm_andFitWidgetLabelSp_scaleCompactMaskedDraftLabels() {
        val masked = "Paid ₹•••• to Bob"
        val em = com.spendtrack.app.widget.estimateWidgetTextWidthEm(masked, bold = true)
        val compactCardDp = 220f - 28f - 60f - 8f - 20f - 4f
        val fit10 = com.spendtrack.app.widget.fitWidgetLabelSp(13f, compactCardDp, em, fontScale = 1.0f)
        val fit13 = com.spendtrack.app.widget.fitWidgetLabelSp(10.5f, compactCardDp, em, fontScale = 1.3f)
        assertTrue("Expected masked label scaled down at 1.0x ($fit10)", fit10 * em <= compactCardDp + 0.01f)
        assertTrue("Expected masked label scaled down at 1.3x ($fit13)", fit13 * 1.3f * em <= compactCardDp + 0.01f)
    }
}
