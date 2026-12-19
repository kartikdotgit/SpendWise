package com.spendtrack.app.ui.ledger

import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementLinkPreview
import com.spendtrack.app.domain.SettlementLinkPreviewCalculator
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.testutil.TestFixtures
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

    @Test
    fun resolveBoundAccount_bindsByStableIdAcrossReorderAndNeverSubstitutesOnRemoval() {
        val checking = AccountEntity(id = 10L, name = "Checking", balancePaise = 50_000L)
        val savings = AccountEntity(id = 20L, name = "Savings", balancePaise = 120_000L)
        val wallet = AccountEntity(id = 30L, name = "Wallet", balancePaise = 5_000L)

        // Reorder checking & savings: binding remains on id = 20L even when list index shifts
        val reordered = resolveBoundAccount(listOf(wallet, savings, checking), selectedAccountId = 20L)
        assertEquals(20L, reordered.selectedAccount?.id)
        assertFalse(reordered.wasSelectedAccountRemoved)

        // Selected account removed/ineligible: returns null and flags removal rather than picking wallet/checking
        val removed = resolveBoundAccount(listOf(wallet, checking), selectedAccountId = 20L)
        assertEquals(null, removed.selectedAccount)
        assertTrue(removed.wasSelectedAccountRemoved)
    }

    @Test
    fun detectSettlementMeaningChanges_flagsMaterialChangesRespectingHideAmounts() {
        val base = SettlementMaterialContext(
            tab = SettlementSheetTab.RECORD_NEW,
            isIncoming = true,
            pendingAmountPaise = 5_000_00L,
            accountId = 10L,
            accountBalancePaise = 10_000_00L,
            accountRemoved = false,
            selectedTxId = null,
            selectedTxAmountPaise = null,
            selectedTxAccountId = null,
            selectedTxAccountBalancePaise = null,
        )
        assertTrue(detectSettlementMeaningChanges(base, base, amountsHidden = false).isEmpty())

        val mutated = base.copy(
            isIncoming = false,
            pendingAmountPaise = 6_000_00L,
            accountBalancePaise = 8_000_00L,
        )
        val visibleReasons = detectSettlementMeaningChanges(base, mutated, amountsHidden = false)
        assertTrue(visibleReasons.any { "direction reversed" in it })
        assertTrue(visibleReasons.any { "₹5,000.00" in it && "₹6,000.00" in it })
        assertTrue(visibleReasons.any { "₹8,000.00" in it })

        val maskedReasons = detectSettlementMeaningChanges(base, mutated, amountsHidden = true)
        assertTrue(maskedReasons.any { "direction reversed" in it })
        assertTrue(maskedReasons.none { it.contains('₹') || it.contains("5,000") || it.contains("8,000") })

        val removedReasons = detectSettlementMeaningChanges(
            base,
            base.copy(accountId = null, accountRemoved = true),
            amountsHidden = false,
        )
        assertTrue(removedReasons.any { "no longer available" in it })

        val linkBase = base.copy(
            tab = SettlementSheetTab.LINK_EXISTING,
            selectedTxId = 99L,
            selectedTxAmountPaise = 4_000_00L,
            selectedTxAccountId = 10L,
            selectedTxAccountBalancePaise = 10_000_00L,
        )
        val linkChanged = detectSettlementMeaningChanges(
            linkBase,
            linkBase.copy(selectedTxAccountBalancePaise = 7_000_00L),
            amountsHidden = false,
        )
        assertEquals(listOf("Selected transaction details or account balance changed."), linkChanged)
    }

    @Test
    fun settlementRetryTokenCache_preservesSyncIdOnRetryAndMintsNewOnChangedTerms() {
        val cache = SettlementRetryTokenCache()
        val fp1 = SettlementSubmissionFingerprint(
            target = SettlementTarget.Person("ava"),
            direction = OwedDirection.OWED_TO_ME,
            amountPaise = 5_000_00L,
            accountId = 1L,
            accountBalancePaise = 20_000_00L,
            pendingAmountPaise = 5_000_00L,
            roundOff = false,
        )
        val first = cache.commandFor(fp1, dateEpochDay = 20_000L)
        val retry = cache.commandFor(fp1, dateEpochDay = 20_001L)
        assertEquals(first.syncId, retry.syncId)
        assertEquals(20_000L, retry.dateEpochDay)

        // Volatile balance refresh after a lost acknowledgement MUST preserve the same nonce/syncId.
        cache.markAttemptDispatched()
        val retryAfterBalanceRefresh = cache.commandFor(
            fp1.copy(accountBalancePaise = 15_000_00L, pendingAmountPaise = 0L),
            dateEpochDay = 20_001L,
        )
        assertEquals(first.syncId, retryAfterBalanceRefresh.syncId)
        assertEquals(first.nonce, retryAfterBalanceRefresh.nonce)

        // Saved state restoration (Activity recreation) preserves the exact command and uncertain flag.
        val restored = SettlementRetryTokenCache.restoreState(cache.saveState())
        assertTrue(restored.hasUncertainAttempt)
        assertEquals(first.syncId, restored.commandFor(fp1.copy(accountBalancePaise = 25_000_00L), dateEpochDay = 20_002L).syncId)

        // While uncertain, changing payload (amount, account, direction, or roundOff) must NOT silently reuse or replace the nonce.
        assertFalse(restored.matchesPendingIntent(fp1.copy(amountPaise = 4_000_00L)))
        assertFalse(restored.matchesPendingIntent(fp1.copy(accountId = 2L)))
        assertFalse(restored.matchesPendingIntent(fp1.copy(direction = OwedDirection.I_OWE)))
        assertFalse(restored.matchesPendingIntent(fp1.copy(roundOff = true)))
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            restored.commandFor(fp1.copy(amountPaise = 4_000_00L), dateEpochDay = 20_002L)
        }

        // After confirmed success (clear), an identical intentional new receipt receives a fresh nonce.
        restored.clear()
        assertFalse(restored.hasUncertainAttempt)
        val intentionalSecond = restored.commandFor(fp1, dateEpochDay = 20_002L)
        assertTrue(intentionalSecond.syncId != first.syncId)
        assertTrue(intentionalSecond.nonce != first.nonce)

        // Before an attempt is dispatched, changing material payload mints a fresh nonce cleanly.
        val changedPayload = restored.commandFor(fp1.copy(accountId = 2L), dateEpochDay = 20_002L)
        assertTrue(changedPayload.syncId != intentionalSecond.syncId)
    }

    @Test
    fun detectSettlementMeaningChanges_preservesWarningsWhenUpdatingOnlySelectedAccount() {
        val initial = SettlementMaterialContext(
            tab = SettlementSheetTab.RECORD_NEW,
            isIncoming = true,
            pendingAmountPaise = 4_000L,
            accountId = 1L,
            accountBalancePaise = 5_000L,
            accountRemoved = false,
            selectedTxId = null,
            selectedTxAmountPaise = null,
            selectedTxAccountId = null,
            selectedTxAccountBalancePaise = null,
        )
        val afterAccountPickOnly = initial.copy(accountId = 2L, accountBalancePaise = 9_000L)
        val live = afterAccountPickOnly.copy(isIncoming = false, pendingAmountPaise = 3_000L)
        val warnings = detectSettlementMeaningChanges(afterAccountPickOnly, live, amountsHidden = true)
        assertTrue(warnings.contains("Settlement direction reversed."))
        assertTrue(warnings.contains("Pending settlement balance updated."))
    }

    @Test
    fun settlementLinkPreview_mixedDirectionAuditedFixture_carriesAndUnavailableGuards() {
        val ava = PersonEntity(id = 1L, name = "Ava", normalizedName = "ava")
        val day = TestFixtures.FIXED_EPOCH_DAY
        val cashTx = TestFixtures.tx(
            id = 50L,
            type = TransactionType.INCOME,
            amountPaise = 55_050L,
            description = "Net settlement from Ava",
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
        )
        // Audited F02 fixture: receivable +70,000, payable -10,000, carry-forward payable -4,950 -> pre = +55,050, collect 55,050 -> remaining = 0
        val auditedOwed = listOf(
            OwedEntity(id = 1L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 70_000L, repaidAmountPaise = 70_000L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 10_000L, repaidAmountPaise = 10_000L, direction = OwedDirection.I_OWE),
            OwedEntity(id = 3L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 4_950L, repaidAmountPaise = 4_950L, direction = OwedDirection.I_OWE),
        )
        val auditedAllocs = listOf(
            SettlementAllocationEntity(id = 1L, settlementTransactionId = 50L, owedId = 1L, personName = "Ava", appliedPaise = 70_000L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 2L, settlementTransactionId = 50L, owedId = 2L, personName = "Ava", appliedPaise = 10_000L, direction = OwedDirection.I_OWE, dateEpochDay = day, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 3L, settlementTransactionId = 50L, owedId = 3L, personName = "Ava", appliedPaise = 4_950L, direction = OwedDirection.I_OWE, dateEpochDay = day, affectedAccountBalance = true),
        )
        val exactPreview = SettlementLinkPreviewCalculator.calculate(
            tx = cashTx,
            isIncome = true,
            paise = 55_050L,
            amountsHidden = false,
            linkedPerson = ava,
            allOwedEntries = auditedOwed,
            linkedSettlementAllocations = auditedAllocs,
            linkedSettlement = null,
            allSettlementAllocations = auditedAllocs,
            allTransactions = listOf(cashTx),
            hasActiveDbLink = true,
        ) as SettlementLinkPreview.Computed
        assertEquals(55_050L, exactPreview.preEditSignedPaise)
        assertEquals(0L, exactPreview.postRemainingPaise)
        assertFalse(exactPreview.exceedsPreEdit)
        assertFalse(exactPreview.directionMismatch)

        // Carry-forward principal row (-4,950) generated by an excess receipt (+64,950 against +70k / -10k = +60k),
        // followed by later partial repayment (2,000 -> 2,950 left live), reconstructs exact preEdit = +60,000
        val carryPrincipalTx = TestFixtures.tx(
            id = 52L,
            type = TransactionType.INCOME,
            amountPaise = 64_950L,
            description = "Net settlement from Ava",
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
        )
        val carryOwed = listOf(
            OwedEntity(id = 1L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 70_000L, repaidAmountPaise = 70_000L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 10_000L, repaidAmountPaise = 10_000L, direction = OwedDirection.I_OWE),
            OwedEntity(id = 4L, personName = "Ava", amountPaise = 2_950L, originalAmountPaise = 4_950L, repaidAmountPaise = 2_000L, direction = OwedDirection.I_OWE, isSettlement = true, linkedTransactionId = 52L),
        )
        val carryAllocs = listOf(
            SettlementAllocationEntity(id = 1L, settlementTransactionId = 52L, owedId = 1L, personName = "Ava", appliedPaise = 70_000L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 2L, settlementTransactionId = 52L, owedId = 2L, personName = "Ava", appliedPaise = 10_000L, direction = OwedDirection.I_OWE, dateEpochDay = day, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 4L, settlementTransactionId = 51L, owedId = 4L, personName = "Ava", appliedPaise = 2_000L, direction = OwedDirection.I_OWE, dateEpochDay = day + 1, affectedAccountBalance = true),
        )
        val laterRepayTx = TestFixtures.tx(id = 51L, type = TransactionType.EXPENSE, amountPaise = 2_000L, isExcludedFromCalculations = true)
        val carryReconstructPreview = SettlementLinkPreviewCalculator.calculate(
            tx = carryPrincipalTx,
            isIncome = true,
            paise = 64_950L,
            amountsHidden = false,
            linkedPerson = ava,
            allOwedEntries = carryOwed,
            linkedSettlementAllocations = carryAllocs.take(2),
            linkedSettlement = null,
            allSettlementAllocations = carryAllocs,
            allTransactions = listOf(carryPrincipalTx, laterRepayTx),
            hasActiveDbLink = true,
        ) as SettlementLinkPreview.Computed
        assertEquals(60_000L, carryReconstructPreview.preEditSignedPaise)
        assertTrue(carryReconstructPreview.exceedsPreEdit)
        assertEquals(4_950L, carryReconstructPreview.excessPaise)

        // Direction mismatch blocks silent sign inversion
        val mismatchPreview = SettlementLinkPreviewCalculator.calculate(
            tx = cashTx,
            isIncome = false,
            paise = 55_050L,
            amountsHidden = false,
            linkedPerson = ava,
            allOwedEntries = auditedOwed,
            linkedSettlementAllocations = auditedAllocs,
            linkedSettlement = null,
            allSettlementAllocations = auditedAllocs,
            allTransactions = listOf(cashTx),
            hasActiveDbLink = true,
        ) as SettlementLinkPreview.Computed
        assertTrue(mismatchPreview.directionMismatch)

        // Opposite sign net (I_OWE 55,050)
        val payableOwed = listOf(
            OwedEntity(id = 10L, personName = "Ava", amountPaise = 55_050L, direction = OwedDirection.I_OWE),
        )
        val payablePartial = SettlementLinkPreviewCalculator.calculate(
            tx = null,
            isIncome = false,
            paise = 20_050L,
            amountsHidden = false,
            linkedPerson = ava,
            allOwedEntries = payableOwed,
            linkedSettlementAllocations = emptyList(),
            linkedSettlement = null,
            hasActiveDbLink = false,
        ) as SettlementLinkPreview.Computed
        assertEquals(-55_050L, payablePartial.preEditSignedPaise)
        assertEquals(35_000L, payablePartial.postRemainingPaise)

        // Grouped underpayment waiver counted once (pre = +10,000, cash 9,200 + sibling waiver 800 -> remaining 0)
        val groupCash = TestFixtures.tx(
            id = 60L,
            type = TransactionType.INCOME,
            amountPaise = 9_200L,
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
            settlementGroupId = "grp_under",
            originalPendingPaise = 10_000L,
            actualSettledPaise = 9_200L,
        )
        val groupWaiver = TestFixtures.tx(
            id = 61L,
            type = TransactionType.INCOME,
            amountPaise = 800L,
            isExcludedFromCalculations = true,
            isSettlementRoundoff = true,
            affectsWalletBalance = false,
            settlementGroupId = "grp_under",
        )
        val groupedOwed = listOf(
            OwedEntity(id = 20L, personName = "Ava", amountPaise = 0L, originalAmountPaise = 10_000L, repaidAmountPaise = 10_000L, direction = OwedDirection.OWED_TO_ME),
        )
        val groupAllocs = listOf(
            SettlementAllocationEntity(id = 10L, settlementTransactionId = 60L, owedId = 20L, personName = "Ava", appliedPaise = 9_200L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, affectedAccountBalance = true),
            SettlementAllocationEntity(id = 11L, settlementTransactionId = 61L, owedId = 20L, personName = "Ava", appliedPaise = 800L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, affectedAccountBalance = false),
        )
        val underGroupPreview = SettlementLinkPreviewCalculator.calculate(
            tx = groupCash,
            isIncome = true,
            paise = 9_200L,
            amountsHidden = false,
            linkedPerson = ava,
            allOwedEntries = groupedOwed,
            linkedSettlementAllocations = listOf(groupAllocs[0]),
            linkedSettlement = null,
            allSettlementAllocations = groupAllocs,
            allTransactions = listOf(groupCash, groupWaiver),
            hasActiveDbLink = true,
        ) as SettlementLinkPreview.Computed
        assertEquals(10_000L, underGroupPreview.preEditSignedPaise)
        assertEquals(0L, underGroupPreview.postRemainingPaise)

        // Grouped overpayment round-off counted once (pre = +10,000, cash 10,500, overpay roundoff 500 -> remaining 0 at 10,500)
        val overGroupCash = TestFixtures.tx(
            id = 70L,
            type = TransactionType.INCOME,
            amountPaise = 10_500L,
            isExcludedFromCalculations = true,
            keepInAccountBalance = true,
            settlementGroupId = "grp_over",
            originalPendingPaise = 10_000L,
            actualSettledPaise = 10_500L,
        )
        val overGroupRoundOff = TestFixtures.tx(
            id = 71L,
            type = TransactionType.EXPENSE,
            amountPaise = 500L,
            isExcludedFromCalculations = true,
            isSettlementRoundoff = true,
            affectsWalletBalance = false,
            settlementGroupId = "grp_over",
        )
        val overGroupAlloc = listOf(
            SettlementAllocationEntity(id = 12L, settlementTransactionId = 70L, owedId = 20L, personName = "Ava", appliedPaise = 10_000L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, affectedAccountBalance = true),
        )
        val overGroupPreview = SettlementLinkPreviewCalculator.calculate(
            tx = overGroupCash,
            isIncome = true,
            paise = 10_500L,
            amountsHidden = false,
            linkedPerson = ava,
            allOwedEntries = groupedOwed,
            linkedSettlementAllocations = overGroupAlloc,
            linkedSettlement = null,
            allSettlementAllocations = overGroupAlloc,
            allTransactions = listOf(overGroupCash, overGroupRoundOff),
            hasActiveDbLink = true,
        ) as SettlementLinkPreview.Computed
        assertEquals(10_000L, overGroupPreview.preEditSignedPaise)
        assertEquals(0L, overGroupPreview.postRemainingPaise)

        // Legacy deduction settlement row linked directly without allocations
        val legacyTx = TestFixtures.tx(id = 80L, type = TransactionType.INCOME, amountPaise = 4_000L, isExcludedFromCalculations = true)
        val legacyRows = listOf(
            OwedEntity(id = 30L, personName = "Ava", amountPaise = 10_000L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 31L, personName = "Ava", amountPaise = 4_000L, direction = OwedDirection.OWED_TO_ME, linkedTransactionId = 80L, isSettlement = true),
        )
        val legacyPreview = SettlementLinkPreviewCalculator.calculate(
            tx = legacyTx,
            isIncome = true,
            paise = 4_000L,
            amountsHidden = true,
            linkedPerson = ava,
            allOwedEntries = legacyRows,
            linkedSettlementAllocations = emptyList(),
            linkedSettlement = legacyRows[1],
            allTransactions = listOf(legacyTx),
            hasActiveDbLink = true,
        ) as SettlementLinkPreview.Computed
        assertEquals(10_000L, legacyPreview.preEditSignedPaise)
        assertEquals(6_000L, legacyPreview.postRemainingPaise)
        assertFalse(legacyPreview.statusText.contains('6'))

        // Missing owed history for active DB allocation -> Unavailable instead of fabricated number
        val unavailablePreview = SettlementLinkPreviewCalculator.calculate(
            tx = cashTx,
            isIncome = true,
            paise = 55_050L,
            amountsHidden = false,
            linkedPerson = ava,
            allOwedEntries = emptyList(),
            linkedSettlementAllocations = auditedAllocs,
            linkedSettlement = null,
            hasActiveDbLink = true,
        )
        assertTrue(unavailablePreview is SettlementLinkPreview.Unavailable)
    }

    @Test
    fun settlementLinkPreview_rejectsCorruptGroupedCashAllocationInBothDirections() {
        val who = PersonEntity(id = 1L, name = "A", normalizedName = "a")
        val day = TestFixtures.FIXED_EPOCH_DAY
        for (income in listOf(true, false)) {
            val dir = if (income) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
            val sign = if (income) 1L else -1L
            val tx = TestFixtures.tx(
                id = 1L,
                type = if (income) TransactionType.INCOME else TransactionType.EXPENSE,
                amountPaise = 9_200L,
                dateEpochDay = day,
                settlementGroupId = "g",
                originalPendingPaise = 10_000L,
                actualSettledPaise = 9_200L,
            )
            val sibling = tx.copy(id = 2L, amountPaise = 800L, isSettlementRoundoff = true, affectsWalletBalance = false)
            val owed = OwedEntity(id = 1L, personName = "A", amountPaise = 0L, direction = dir, originalAmountPaise = 10_000L, repaidAmountPaise = 10_000L)
            val validCash = SettlementAllocationEntity(1L, 1L, 1L, 9_200L, "A", dir, day, true)
            val waiver = validCash.copy(id = 2L, settlementTransactionId = 2L, appliedPaise = 800L, affectedAccountBalance = false)

            val validResult = SettlementLinkPreviewCalculator.calculate(
                tx, income, 9_200L, false, who, listOf(owed), listOf(validCash), null, listOf(validCash, waiver), listOf(tx, sibling), true
            ) as SettlementLinkPreview.Computed
            assertEquals(sign * 10_000L, validResult.preEditSignedPaise)
            assertEquals(0L, validResult.signedPostBalancePaise)

            val corruptCash = validCash.copy(appliedPaise = 8_200L)
            val corruptResult = SettlementLinkPreviewCalculator.calculate(
                tx, income, 9_200L, false, who, listOf(owed), listOf(corruptCash), null, listOf(corruptCash, waiver), listOf(tx, sibling), true
            )
            assertTrue("Expected Unavailable for corrupt grouped cash leg (income=$income)", corruptResult is SettlementLinkPreview.Unavailable)
        }
    }
}
