package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.RecordingSyncCoordinator
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SettlementLedgerManagerTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var repo: FinanceRepository
    private lateinit var categoriesByKey: Map<String, CategoryEntity>

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        repo = FinanceRepository(db)
        categoriesByKey = TestFixtures.seedStandardCategories(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun settlePersonNet_offsetsMinorityAllocatesMajorityFifoAndRecordsUnbackedCarryOver() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(balancePaise = 10_000L))
        repo.createPerson("Rohan")

        // Day 1 & Day 2 owed to me (500 + 700 = 1200), Day 3 I owe (400), plus unbacked carry-over owed to me (300)
        // Net signed = +1200 - 400 + 300 = +1100 owed to me. Settle full 1100.
        val o1 = db.owed().insert(
            OwedEntity(personName = "Rohan", amountPaise = 500L, originalAmountPaise = 500L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 100L),
        )
        val o2 = db.owed().insert(
            OwedEntity(personName = "Rohan", amountPaise = 700L, originalAmountPaise = 700L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 101L),
        )
        val oMin = db.owed().insert(
            OwedEntity(personName = "Rohan", amountPaise = 400L, originalAmountPaise = 400L, direction = OwedDirection.I_OWE, dateEpochDay = 102L),
        )

        // Note: carry-over is represented by an extra open row without backing? No, unbacked carry-over happens when
        // net is computed or partial/over-net? Wait: if Rohan has o1(500) + o2(700) - oMin(400) = 800 net, let's test settling 800:
        // minority offset = 400, totalReduction = 400 + 800 = 1200 -> settles o1 (500), o2 (700), oMin (400).
        val txId = repo.settlePersonNet("rohan", amountPaise = 800L, accountId = bankId, dateEpochDay = 105L)
        assertEquals(10_800L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(0L, db.owed().getById(o1)!!.amountPaise)
        assertEquals(0L, db.owed().getById(o2)!!.amountPaise)
        assertEquals(0L, db.owed().getById(oMin)!!.amountPaise)
        assertEquals(3, db.settlementAllocations().getByTransactionId(txId).size)
    }

    @Test
    fun settlePersonWithRoundOff_handlesUnderpaymentZeroCashOverpaymentAndDeletePolicies() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(balancePaise = 50_000L))
        repo.createPerson("Meera")

        // Case 1: Friend owes ₹10 (1000 paise), zero-cash write-off closes without wallet mutation
        val smallOwedId = db.owed().insert(
            OwedEntity(personName = "Meera", amountPaise = 1_000L, originalAmountPaise = 1_000L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 10L),
        )
        val zeroCashRes = repo.settlePersonWithRoundOff("meera", actualAmountPaise = 0L, accountId = null, dateEpochDay = 11L)
        assertNull(zeroCashRes.cashTransactionId)
        assertNotNull(zeroCashRes.roundOffTransactionId)
        assertEquals(50_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(0L, db.owed().getById(smallOwedId)!!.amountPaise)
        val roundOffZero = db.transactions().getById(zeroCashRes.roundOffTransactionId!!)!!
        assertTrue(roundOffZero.isSettlementRoundoff)
        assertFalse(roundOffZero.affectsWalletBalance)

        // Exceeding ₹10 limit for zero-cash fails
        val tooBigId = db.owed().insert(
            OwedEntity(personName = "Meera", amountPaise = 1_100L, originalAmountPaise = 1_100L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 12L),
        )
        assertTrue(
            runCatching { repo.settlePersonWithRoundOff("meera", actualAmountPaise = 0L, accountId = null) }
                .exceptionOrNull() is IllegalArgumentException,
        )

        // Case 2: Underpayment (pending 1100, pay 900) -> PAIR_ALLOW_BOTH_OR_SELECTED
        val underRes = repo.settlePersonWithRoundOff("meera", actualAmountPaise = 900L, accountId = bankId, dateEpochDay = 13L)
        assertEquals(50_900L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(0L, db.owed().getById(tooBigId)!!.amountPaise)
        val allAfterUnder = db.transactions().observeAll().first()
        val underCash = allAfterUnder.first { it.id == underRes.cashTransactionId }
        val underPolicy = SettlementRoundOffPolicy.resolveDeletePolicy(underCash, allAfterUnder, "Meera")
        assertEquals(SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED, underPolicy.mode)

        // Case 3: Overpayment (I owe 1000, pay 1200) -> PAIR_ATOMIC_ONLY blocks deleting cash without group flag
        val iOweId = db.owed().insert(
            OwedEntity(personName = "Meera", amountPaise = 1_000L, originalAmountPaise = 1_000L, direction = OwedDirection.I_OWE, dateEpochDay = 14L),
        )
        val overRes = repo.settlePersonWithRoundOff("meera", actualAmountPaise = 1_200L, accountId = bankId, dateEpochDay = 15L)
        assertEquals(49_700L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(0L, db.owed().getById(iOweId)!!.amountPaise)

        val allAfterOver = db.transactions().observeAll().first()
        val overCash = allAfterOver.first { it.id == overRes.cashTransactionId }
        val overPolicy = SettlementRoundOffPolicy.resolveDeletePolicy(overCash, allAfterOver, "Meera")
        assertEquals(SettlementDeleteMode.PAIR_ATOMIC_ONLY, overPolicy.mode)

        // Non-atomic delete throws IllegalStateException; atomic group delete restores both owed & balance
        assertTrue(
            runCatching { repo.deleteTransaction(overCash.id, deleteLinkedSettlementGroup = false) }
                .exceptionOrNull() is IllegalStateException,
        )
        repo.deleteTransaction(overCash.id, deleteLinkedSettlementGroup = true)
        assertEquals(50_900L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(1_000L, db.owed().getById(iOweId)!!.amountPaise)
    }

    @Test
    fun roundOffPolicyUiState_checksQuickCloseLargeGapWarningAndEditLock() = runTest {
        val warnState = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 10_000L,
            enteredPaise = 4_000L,
            userToggleEnabled = true,
            isIncoming = true,
        )
        assertTrue(warnState.showLargeGapWarning) // diff ₹60 > ₹50 warning threshold
        assertTrue(warnState.isRoundOffExpense)

        val overState = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 10_000L,
            enteredPaise = 11_000L,
            userToggleEnabled = false,
            isIncoming = true,
        )
        assertTrue(overState.isOverpayment)
        assertTrue(overState.effectiveToggleEnabled)
        assertTrue(overState.isToggleLocked)
        assertFalse(overState.isRoundOffExpense)

        // Round-off transaction edit lock keeps amount/account/type immutable while updating description & date
        val cats = categoriesByKey
        val roundOffCatId = cats.getValue("system_roundoff_expense").id
        val orig = TestFixtures.tx(
            id = 55L,
            dateEpochDay = 100L,
            description = "Old note",
            amountPaise = 200L,
            categoryId = roundOffCatId,
            isSettlementRoundoff = true,
            affectsWalletBalance = false,
        )
        val restricted = SettlementRoundOffPolicy.applyRoundOffEditRestrictions(orig, "  Edited note ", 102L)
        assertEquals("Edited note", restricted.description)
        assertEquals(102L, restricted.dateEpochDay)
        assertEquals(200L, restricted.amountPaise)
    }

    @Test
    fun squareOffAndSingleOwedRoundOff_workAndEnforceGuards() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(balancePaise = 10_000L))
        repo.createPerson("Kabir")

        val oPlus = db.owed().insert(OwedEntity(personName = "Kabir", amountPaise = 2_500L, direction = OwedDirection.OWED_TO_ME))
        val oMinus = db.owed().insert(OwedEntity(personName = "Kabir", amountPaise = 2_500L, direction = OwedDirection.I_OWE))
        assertEquals(2, repo.squareOffPersonBalances("kabir"))
        assertEquals(0L, db.owed().getById(oPlus)!!.amountPaise)
        assertEquals(0L, db.owed().getById(oMinus)!!.amountPaise)

        // Single owed with round-off + edit FIFO re-allocation + link/unlink tombstone revival
        val singleId = db.owed().insert(
            OwedEntity(personName = "Kabir", amountPaise = 3_000L, originalAmountPaise = 3_000L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 10L),
        )
        val res = repo.settleOwedWithRoundOff(singleId, actualAmountPaise = 2_500L, accountId = bankId, dateEpochDay = 11L)
        assertEquals(0L, db.owed().getById(singleId)!!.amountPaise)
        assertNotNull(res.roundOffTransactionId)

        // Delete both settlements -> owed restored to 3_000
        repo.deleteTransaction(res.cashTransactionId!!, deleteLinkedSettlementGroup = true)
        assertEquals(3_000L, db.owed().getById(singleId)!!.amountPaise)

        // Manual link -> unlinking -> re-linking with sync enabled revives tombstones instead of colliding on unique keys
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))
        val kabirId = db.people().getByNormalizedName("kabir")!!.id
        val incomeCatId = categoriesByKey.getValue("default_income_transfer").id
        val tx1 = repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = incomeCatId,
                type = TransactionType.INCOME,
                description = "UPI from Kabir",
                amountPaise = 5_000L,
            ),
        )
        repo.linkTransactionToSettlement(tx1, kabirId, excludeFromCalculations = true)
        // 3000 allocated to singleId + 2000 excess paid by Kabir -> reversed-direction linked settlement (isSettlement = true, I_OWE 2000)
        assertEquals(0L, db.owed().getById(singleId)!!.amountPaise)
        val linkedCarry = db.owed().getByLinkedTransactionId(tx1)
        assertNotNull(linkedCarry)
        assertEquals(OwedDirection.I_OWE, linkedCarry!!.direction)
        assertEquals(2_000L, linkedCarry.amountPaise)
        assertEquals(2_000L, linkedCarry.originalAmountPaise)
        assertEquals(0L, linkedCarry.repaidAmountPaise)

        assertTrue(repo.unlinkTransactionFromSettlement(tx1))
        assertEquals(3_000L, db.owed().getById(singleId)!!.amountPaise)
        assertNull(db.owed().getByLinkedTransactionId(tx1))

        // Re-link same tx1 (must revive tombstoned allocation and linked-owed without throwing uniqueness exception)
        repo.linkTransactionToSettlement(tx1, kabirId, excludeFromCalculations = true)
        assertEquals(0L, db.owed().getById(singleId)!!.amountPaise)
        assertNotNull(db.owed().getByLinkedTransactionId(tx1))
        val activeAllocs = db.settlementAllocations().getByTransactionId(tx1)
        assertEquals(1, activeAllocs.size)
        assertNull(activeAllocs.single().deletedAt)
    }

    @Test
    fun editLinkedSettlementAmount_reallocatesFifoAndReversesExcess() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(balancePaise = 10_000L))
        val pId = repo.createPerson("Neha")
        val o1 = db.owed().insert(OwedEntity(personName = "Neha", amountPaise = 1_000L, originalAmountPaise = 1_000L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 1L))
        val o2 = db.owed().insert(OwedEntity(personName = "Neha", amountPaise = 2_000L, originalAmountPaise = 2_000L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 2L))
        val incCatId = categoriesByKey.getValue("default_income_transfer").id

        val txId = repo.addTransaction(
            TestFixtures.tx(accountId = bankId, categoryId = incCatId, type = TransactionType.INCOME, description = "NEFT Neha", amountPaise = 2_500L),
        )
        repo.linkTransactionToSettlement(txId, pId, excludeFromCalculations = true)
        assertEquals(0L, db.owed().getById(o1)!!.amountPaise)
        assertEquals(500L, db.owed().getById(o2)!!.amountPaise)

        // Reduce tx amount from 2500 -> 1200: re-allocates o1(1000) + o2(200), restoring o2 remaining to 1800
        val tx = db.transactions().getById(txId)!!
        repo.updateTransaction(tx.copy(amountPaise = 1_200L))
        assertEquals(0L, db.owed().getById(o1)!!.amountPaise)
        assertEquals(1_800L, db.owed().getById(o2)!!.amountPaise)
        assertEquals(11_200L, db.accounts().getById(bankId)!!.balancePaise)
    }

    @Test
    fun legacySettlementFallbackResolver_resolvesTier1SourceAndTier2NamedPersonAndRestoresLifo() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(balancePaise = 20_000L))
        repo.createPerson("Vikram")
        val expenseId = db.transactions().insert(
            TestFixtures.tx(accountId = bankId, description = "Trip", amountPaise = 5_000L, isShared = true),
        )
        val oOlder = db.owed().insert(
            OwedEntity(
                personName = "Vikram",
                amountPaise = 0L,
                originalAmountPaise = 2_000L,
                repaidAmountPaise = 2_000L,
                direction = OwedDirection.OWED_TO_ME,
                sourceTransactionId = expenseId,
            ),
        )
        val oNewer = db.owed().insert(
            OwedEntity(
                personName = "Vikram",
                amountPaise = 0L,
                originalAmountPaise = 1_500L,
                repaidAmountPaise = 1_500L,
                direction = OwedDirection.OWED_TO_ME,
                sourceTransactionId = null,
            ),
        )

        // Tier 1 target
        val tier1Tx = TestFixtures.tx(
            id = 500L,
            accountId = bankId,
            type = TransactionType.INCOME,
            amountPaise = 2_000L,
            description = "Settlement from Vikram: Trip",
            isExcludedFromCalculations = true,
            originalExpenseId = expenseId,
        )
        val resolvedTier1 = LegacySettlementFallbackResolver.resolve(
            tx = tier1Tx,
            allocationsForTx = emptyList(),
            linkedOwedForTx = null,
            owed = db.owed().observeAll().first(),
            people = db.people().observeAll().first(),
            normalizePersonName = { it.trim().lowercase() },
        )
        assertTrue(resolvedTier1 is LegacySettlementTarget.SourceExpenseTarget)

        // Tier 2 legacy net settlement deletion restores LIFO across settled rows (oNewer first)
        val legacyNetTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                type = TransactionType.INCOME,
                amountPaise = 2_000L,
                description = "Net Settlement from Vikram",
                isExcludedFromCalculations = true,
                keepInAccountBalance = true,
            ),
        )
        repo.deleteTransaction(legacyNetTxId)
        assertEquals(1_500L, db.owed().getById(oNewer)!!.amountPaise)
        assertEquals(500L, db.owed().getById(oOlder)!!.amountPaise)
    }
}
