package com.spendtrack.app.ui.ledger

import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.domain.parsePaise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerPresentationAndParityTest {

    @Test
    fun ledgerHeroStateAndSnapCarouselWidth_coverZeroActiveHiddenAndViewportRatios() {
        assertEquals(
            "Owed to you, Incoming receivable, active balance",
            resolveLedgerHeroStateDescription("Owed to you", isReceivable = true, isActive = true, amountsHidden = false),
        )
        assertEquals(
            "You owe, Outgoing payable, zero balance",
            resolveLedgerHeroStateDescription("You owe", isReceivable = false, isActive = false, amountsHidden = false),
        )
        assertEquals(
            "Owed to you, Incoming receivable, amount hidden",
            resolveLedgerHeroStateDescription("Owed to you", isReceivable = true, isActive = true, amountsHidden = true),
        )

        assertEquals(288.dp, resolveSnapCarouselCardWidth(360.dp))
        val width412 = resolveSnapCarouselCardWidth(412.dp).value
        assertTrue("Expected ~80% of 412dp, got $width412", width412 in 329.5f..329.7f)
        assertEquals(228.dp, resolveSnapCarouselCardWidth(260.dp))
    }

    @Test
    fun ledgerPersonInitials_handlesSingleMultiAndBlankNames() {
        assertEquals("?", ledgerPersonInitials("   "))
        assertEquals("M", ledgerPersonInitials("Meera"))
        assertEquals("RS", ledgerPersonInitials("  Rohan   Sharma "))
        assertEquals("AK", ledgerPersonInitials("Ananya Dev Kapoor"))
    }

    @Test
    fun formatLedgerAmount_respectsIndianFormattingAndPrivacyMasking() {
        assertEquals("₹1,54,999.99", formatLedgerAmount(154_999_99L, amountsHidden = false))
        assertEquals("₹••••", formatLedgerAmount(154_999_99L, amountsHidden = true))
        assertEquals("₹0.00", formatLedgerAmount(0L, amountsHidden = false))
        assertEquals("₹••••", formatLedgerAmount(0L, amountsHidden = true))
    }

    @Test
    fun formatPersonLedgerStatus_matchesDirectionCountsSquareOffAndMasking() {
        val entries = listOf(
            OwedEntity(id = 1L, personName = "Rohan Sharma", amountPaise = 1_000_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "Rohan Sharma", amountPaise = 500_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 3L, personName = "Meera", amountPaise = 500_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 4L, personName = "Meera", amountPaise = 500_00L, direction = OwedDirection.I_OWE),
            OwedEntity(id = 5L, personName = "Kabir", amountPaise = 400_00L, direction = OwedDirection.I_OWE),
        )
        val summaries = PersonalLedgerCalculator.consolidateByPerson(entries)
        val rohan = summaries.first { it.normalizedName == "rohan sharma" }
        val meera = summaries.first { it.normalizedName == "meera" }
        val kabir = summaries.first { it.normalizedName == "kabir" }

        assertEquals("Owes you · 2 entries", formatPersonLedgerStatus(rohan, amountsHidden = false))
        assertEquals("You owe", formatPersonLedgerStatus(kabir, amountsHidden = false))
        assertEquals("Matched · ${formatIndianMoney(500_00L)} each", formatPersonLedgerStatus(meera, amountsHidden = false))
        assertEquals("Matched · ₹•••• each", formatPersonLedgerStatus(meera, amountsHidden = true))
    }

    @Test
    fun ledgerTotalsAndRoundOffUiState_preserveAccountingParity() {
        val entries = listOf(
            OwedEntity(id = 1L, personName = "Rohan", amountPaise = 12_500_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "Priya", amountPaise = 3_400_50L, direction = OwedDirection.I_OWE),
            OwedEntity(id = 3L, personName = "Vikram", amountPaise = 0L, direction = OwedDirection.OWED_TO_ME, repaidAmountPaise = 800_00L),
        )
        val summaries = PersonalLedgerCalculator.consolidateByPerson(entries)
        val (owedToMe, iOwe) = PersonalLedgerCalculator.calculateTotals(summaries)
        assertEquals(12_500_00L, owedToMe)
        assertEquals(3_400_50L, iOwe)
        assertEquals(2, PersonalLedgerCalculator.filterActive(summaries).size)

        // Small underpayment suggests round-off without changing effective round-off until user enables toggle
        val smallDiffState = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 500_00L,
            enteredPaise = 495_00L,
            userToggleEnabled = false,
            isIncoming = true,
        )
        assertTrue(smallDiffState.differsFromPending)
        assertTrue(smallDiffState.isSmallDiffSuggested)
        assertFalse(smallDiffState.effectiveToggleEnabled)

        // Overpayment locks round-off on
        val overpayState = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 500_00L,
            enteredPaise = 550_00L,
            userToggleEnabled = false,
            isIncoming = false,
        )
        assertTrue(overpayState.isOverpayment)
        assertTrue(overpayState.isToggleLocked)
        assertTrue(overpayState.effectiveToggleEnabled)

        // Negative or zero amount remains non-positive under parsePaise
        assertTrue((parsePaise("-250") ?: 0L) <= 0L)
        assertEquals(0L, parsePaise("0"))
    }
}
