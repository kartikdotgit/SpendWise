package com.spendtrack.app.data.repository

import com.spendtrack.app.data.backup.PortableRecoveryFixtures.identity
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedDirection.I_OWE
import com.spendtrack.app.data.local.OwedDirection.OWED_TO_ME
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.MoneyOracle
import com.spendtrack.app.testutil.Paise
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class CarryForwardSettlementTest {
    private val day = LocalDate.of(2026, 11, 5).toEpochDay()
    private val person = "Fixture Rowan"
    private val key = "fixture rowan"
    private val openingBank = 100_000L
    private val originalAmounts = listOf(400L, 4_650L, 10_000L, 10_000L)
    private val initialDirections = listOf(OWED_TO_ME, OWED_TO_ME, OWED_TO_ME, I_OWE)

    @Before
    fun isolateSync() = SyncCoordinatorProvider.reset()

    @Test
    fun currentWriterCreatesOpenOppositeDirectionCarryAndClosesItViaNetSettlement() = runTest {
        val s = overpayment()
        assertOpeningCarry(s)
        val later = addOrdinaryObligations(s.db)
        val oracle = MoneyOracle(Paise(bank = openingBank, due = 65_050))
        assertEquals(55_050L, oracle.post("original receipt", Paise.settlement(10_000)).due)
        assertSuggestion(s.db, 55_050, OWED_TO_ME)
        val before = s.db.bank()
        val tx = confirmSuggested(s.db)
        val expected = oracle.post("net receipt", Paise.settlement(55_050))
        assertEquals(55_050L, s.db.bank() - before)
        assertEquals(expected.bank, s.db.bank())
        assertEquals(expected.due, s.db.signedDue())
        assertPosting(s.db, tx, 55_050, TransactionType.INCOME)
        assertNetAllocations(s, later, tx)
        assertSuggestion(s.db, 0, null)
        assertRejectedUnchanged(s.db) { repo(s.db).settlePersonNet(key, 1, 1, day + 3) }
    }

    @Test
    fun currentMirrorOverpaymentCreatesReceivableAndCollectsIt() = runTest {
        val db = fresh()
        val payable = db.addOwed(1, I_OWE, 5_050)
        val oracle = MoneyOracle(Paise(bank = openingBank, due = -5_050))
        val before = db.bank()
        val tx = linkCash(db, 10_000, TransactionType.EXPENSE)
        assertConservation(-5_050, db.signedDue(), db.bank() - before)
        assertEquals(oracle.post("advance", Paise.settlement(-10_000)).bank, db.bank())
        val carry = db.owed().getBySourceTransactionId(tx).single()
        assertEquals(listOf(4_950L, 4_950L, 0L), amounts(carry))
        assertEquals(OWED_TO_ME, carry.direction)
        assertEquals(listOf(0L, 5_050L, 5_050L), amounts(db.owed().getById(payable)!!))
        assertSuggestion(db, 4_950, OWED_TO_ME)
        val receipt = confirmSuggested(db)
        assertPosting(db, receipt, 4_950, TransactionType.INCOME)
        assertAllocation(db, receipt, carry.id, OWED_TO_ME, 4_950)
        assertEquals(oracle.post("return advance", Paise.settlement(4_950)).bank, db.bank())
        assertEquals(0L, db.signedDue())
    }

    @Test
    fun ir21_legacyPayableCarryReducesTheSuggestedReceipt() = runTest {
        val s = overpayment(legacy = true)
        assertOpeningCarry(s)
        addOrdinaryObligations(s.db)
        assertEquals(55_050L, s.db.signedDue())
        assertSuggestion(s.db, 55_050, OWED_TO_ME)
    }

    @Test
    fun ir21_legacyCarryAloneSuggestsOutgoingAndCountsAsPending() = runTest {
        val s = overpayment(legacy = true)
        assertOpeningCarry(s)
        assertSuggestion(s.db, -4_950, I_OWE)
        assertEquals(1, summary(s.db).pendingEntryCount)
        assertEquals(4_950L, summary(s.db).pendingIOwePaise)
    }

    @Test
    fun ir21_correctAmountMustConsumeLegacyCarryByIdentity() = runTest {
        val s = overpayment(legacy = true)
        val later = addOrdinaryObligations(s.db)
        val beforeDue = s.db.signedDue()
        val beforeBank = s.db.bank()
        val tx = repo(s.db).settlePersonNet(key, 55_050, 1, day + 2)
        assertConservation(beforeDue, s.db.signedDue(), s.db.bank() - beforeBank)
        assertEquals(55_050L, s.db.bank() - beforeBank)
        assertPosting(s.db, tx, 55_050, TransactionType.INCOME)
        assertNetAllocations(s, later, tx)
        assertTrue(s.db.owed().getAll().none { it.amountPaise > 0 })
    }

    @Test
    fun ir21_suggestedConfirmationConservesCashAndLeavesNoSecondPayment() = runTest {
        val s = overpayment(legacy = true)
        val db = s.db
        addOrdinaryObligations(db)
        val before = db.bank()
        val beforeN = db.signedDue()
        val firstSuggestion = summary(db)
        val receipt = confirmSuggested(db)
        val firstBalance = db.bank()
        val firstN = db.signedDue()
        val firstAllocations = db.settlementAllocations().getByTransactionId(receipt)
        val firstRows = db.owed().getAll()
        val checkpoint = db.captureSnapshot()
        val repeatSuggestion = summary(db)
        // Follow the real amount suggestion when the ledger still offers a confirmation.
        // When it offers none, try a positive repository command to check the zero-net guard.
        val repeat = runCatching {
            repo(db).settlePersonNet(key, repeatSuggestion.netAmountPaise.coerceAtLeast(1L), 1, day + 3)
        }
        val second = repeat.getOrNull()
        val firstDelta = firstBalance - before
        val secondDelta = db.bank() - firstBalance
        val oracle = MoneyOracle(Paise(bank = before, due = 55_050))
        val expected = oracle.post("first net confirmation", Paise.settlement(55_050))
        val evidence = "N=$beforeN→$firstN→${db.signedDue()}, " +
            "suggestion=${firstSuggestion.netSignedPaise}→${repeatSuggestion.netSignedPaise}, " +
            "first tx=${db.transactions().getById(receipt)}, allocation effects=${signedAllocation(firstAllocations)}, " +
            "allocations=${describeAllocations(firstAllocations)}, open=${firstRows.filter { it.amountPaise > 0 }.map { it.id to it.amountPaise }}, " +
            "second tx=${second?.let { db.transactions().getById(it) }}, " +
            "second allocations=${second?.let { describeAllocations(db.settlementAllocations().getByTransactionId(it)) }}, " +
            "closed audit rows=${db.owed().getAll().filter { it.isSettlement && it.amountPaise == 0L }.map {
                listOf(it.id, it.linkedTransactionId, it.originalAmountPaise, it.repaidAmountPaise)
            }}, wallet deltas=$firstDelta,$secondDelta, excess=${firstDelta + secondDelta - 55_050}"
        assertEquals(
            evidence,
            listOf(55_050L, 0L, 55_050L, 0L, 0L, expected.bank, true),
            listOf(firstDelta, secondDelta, beforeN - firstN, firstN, db.signedDue(), db.bank(),
                repeat.isFailure && checkpoint == db.captureSnapshot()),
        )
    }

    @Test
    fun ir21_partialSettlementAgainstLegacyPayableMustAllocateToCarry() = runTest {
        val s = overpayment(legacy = true)
        val before = s.db.bank()
        val tx = repo(s.db).settlePersonNet(key, 2_000, 1, day + 2)
        val expected = MoneyOracle(Paise(bank = before, due = -4_950)).post("partial return", Paise.settlement(-2_000))
        assertEquals(
            "transaction=${s.db.transactions().getById(tx)}, carry=${s.db.owed().getById(s.carry)}",
            listOf(expected.bank, expected.due), listOf(s.db.bank(), s.db.signedDue()),
        )
        assertPosting(s.db, tx, 2_000, TransactionType.EXPENSE)
        assertAllocation(s.db, tx, s.carry, I_OWE, 2_000)
        assertEquals(listOf(2_950L, 4_950L, 2_000L), amounts(s.db.owed().getById(s.carry)!!))
        assertConservation(-4_950, s.db.signedDue(), s.db.bank() - before)
    }

    @Test
    fun ir21_multipleLegacyCarriesAndOrdinaryRowsSettleWithTheirOwnDirections() = runTest {
        val db = fresh()
        val first = addLegacyCarry(db, 201, 200)
        val second = addLegacyCarry(db, 202, 300)
        val owed = db.addOwed(11, OWED_TO_ME, 900)
        val payable = db.addOwed(12, I_OWE, 100)
        val before = db.bank()
        val after = MoneyOracle(Paise(bank = before, due = 300)).post("net", Paise.settlement(300))
        val tx = confirmSuggested(db)
        assertEquals("suggested receipt and signed due", listOf(after.bank, after.due), listOf(db.bank(), db.signedDue()))
        assertPosting(db, tx, 300, TransactionType.INCOME)
        assertAllocation(db, tx, first, I_OWE, 200)
        assertAllocation(db, tx, second, I_OWE, 300)
        assertAllocation(db, tx, owed, OWED_TO_ME, 900)
        assertAllocation(db, tx, payable, I_OWE, 100)
        assertConservation(300, db.signedDue(), db.bank() - before)
    }

    @Test
    fun ir21_zeroNetWithEqualOrdinaryReceivableAndLegacyPayableRejectsWithoutWrites() = runTest {
        val s = overpayment(legacy = true)
        s.db.addOwed(11, OWED_TO_ME, 4_950)
        assertEquals(0L, s.db.signedDue())
        assertRejectedUnchanged(s.db) { repo(s.db).settlePersonNet(key, 4_950, 1, day + 2) }
        assertSuggestion(s.db, 0, null)
    }

    @Test
    fun control_closedSettlementRecordHasNoBalanceAndCannotProduceCashOrAuditRows() = runTest {
        val db = fresh()
        val source = linkFreeCash(db, 400)
        db.owed().insert(OwedEntity(
            personName = person, amountPaise = 0, direction = OWED_TO_ME,
            originalAmountPaise = 400, repaidAmountPaise = 400,
            linkedTransactionId = source, isSettlement = true, dateEpochDay = day,
        ))
        assertSuggestion(db, 0, null)
        assertRejectedUnchanged(db) { repo(db).settlePersonNet(key, 1, 1, day + 1) }
        assertRejectedUnchanged(db) { repo(db).settlePersonWithRoundOff(key, 0, null, day + 1) }
    }

    @Test
    fun control_deleteSubsequentSettlementRestoresCarryAndOrdinaryObligations() = runTest {
        val s = overpayment()
        val later = addOrdinaryObligations(s.db)
        val oldRows = s.db.owed().getAll().associateBy { it.id }.mapValues { amounts(it.value) }
        val beforeCash = s.db.bank()
        val tx = confirmSuggested(s.db)
        assertNetAllocations(s, later, tx)
        repo(s.db).deleteTransaction(tx)
        assertEquals(beforeCash, s.db.bank())
        assertEquals(55_050L, s.db.signedDue())
        assertEquals(oldRows, s.db.owed().getAll().associateBy { it.id }.mapValues { amounts(it.value) })
        assertEquals(listOf(s.originalTx), s.db.transactions().getAll().map { it.id })
        assertTrue(s.db.settlementAllocations().getByTransactionId(tx).isEmpty())
        val restored = s.db.captureSnapshot()
        repo(s.db).deleteTransaction(tx)
        assertEquals(restored, s.db.captureSnapshot())
    }

    @Test
    fun ir21_deletingOriginalWithDependentsMustRejectOrPreserveTheirFinancialEffects() = runTest {
        val s = overpayment()
        val db = s.db
        val later = addOrdinaryObligations(db)
        val subsequent = confirmSuggested(db)
        assertNetAllocations(s, later, subsequent)
        val before = db.captureSnapshot()
        val beforeCash = db.bank()
        val operation = runCatching { repo(db).deleteTransaction(s.originalTx) }
        if (operation.isFailure) {
            assertTrue("Unexpected deletion failure: ${operation.exceptionOrNull()}",
                operation.exceptionOrNull() is IllegalArgumentException || operation.exceptionOrNull() is IllegalStateException)
            assertEquals(before, db.captureSnapshot())
        } else {
            assertNull(db.transactions().getById(s.originalTx))
            assertNotNull(db.transactions().getById(subsequent))
            assertEquals(beforeCash - 10_000, db.bank())
            assertEquals(
                "Dependent receipt=$subsequent allocations=${describeAllocations(db.settlementAllocations().getByTransactionId(subsequent))}",
                10_000L, db.signedDue(),
            )
            assertTrue(db.settlementAllocations().getAll().all {
                db.owed().getById(it.owedId) != null && db.transactions().getById(it.settlementTransactionId) != null
            })
        }
    }

    @Test
    fun ir21_editingOriginWithDependentsMustRejectOrReconcileBothCashEffects() = runTest {
        val s = overpayment()
        val db = s.db
        val later = addOrdinaryObligations(db)
        val subsequent = confirmSuggested(db)
        assertNetAllocations(s, later, subsequent)
        val before = db.captureSnapshot()
        val beforeCash = db.bank()
        val original = db.transactions().getById(s.originalTx)!!
        val edit = runCatching { repo(db).updateTransaction(original.copy(amountPaise = 9_000)) }
        if (edit.isFailure) {
            assertTrue("Unexpected edit failure: ${edit.exceptionOrNull()}",
                edit.exceptionOrNull() is IllegalArgumentException || edit.exceptionOrNull() is IllegalStateException)
            assertEquals(before, db.captureSnapshot())
        } else {
            assertEquals(9_000L, db.transactions().getById(s.originalTx)?.amountPaise)
            assertEquals(55_050L, db.transactions().getById(subsequent)?.amountPaise)
            assertEquals(beforeCash - 1_000L, db.bank())
            assertEquals("Both receipts remain posted and the obligation must reflect their net effect.",
                1_000L, db.signedDue())
        }
    }

    @Test
    fun control_editSubsequentSettlementReallocatesAgainstCurrentCarry() = runTest {
        val s = overpayment()
        val db = s.db
        val later = addOrdinaryObligations(db)
        val oracle = MoneyOracle(Paise(bank = db.bank(), due = 55_050))
        val receipt = confirmSuggested(db)
        assertNetAllocations(s, later, receipt)
        oracle.post("net", Paise.settlement(55_050))
        val expected = oracle.edit("net", Paise.settlement(50_000))
        val previous = db.transactions().getById(receipt)!!
        repo(db).updateTransaction(previous.copy(amountPaise = 50_000))
        assertEquals(expected.bank, db.bank())
        assertEquals(expected.due, db.signedDue())
        assertAllocation(db, receipt, s.carry, I_OWE, 4_950)
        assertAllocation(db, receipt, later.first, I_OWE, 10_000)
        assertAllocation(db, receipt, later.second, OWED_TO_ME, 64_950)
        assertPosting(db, receipt, 50_000, TransactionType.INCOME)
        assertEquals(listOf(5_050L, 70_000L, 64_950L), amounts(db.owed().getById(later.second)!!))
        assertConservation(55_050, db.signedDue(), db.bank() - (openingBank + 10_000))
    }

    @Test
    fun ir21_editingLegacyFollowupUsesTheCarryAndPreservesCashProvenance() = runTest {
        val s = overpayment(legacy = true)
        val db = s.db
        val later = addOrdinaryObligations(db)
        val receipt = repo(db).settlePersonNet(key, 55_050, 1, day + 2)
        val before = db.bank()
        repo(db).updateTransaction(db.transactions().getById(receipt)!!.copy(amountPaise = 50_000))
        assertEquals(-5_050L, db.bank() - before)
        assertPosting(db, receipt, 50_000, TransactionType.INCOME)
        assertAllocation(db, receipt, later.first, I_OWE, 10_000)
        assertAllocation(db, receipt, s.carry, I_OWE, 4_950)
        assertAllocation(db, receipt, later.second, OWED_TO_ME, 64_950)
        assertEquals(5_050L, db.signedDue())
    }

    @Test
    fun control_explicitRoundOffIsNonCashAndReversibleWhenItAloneClosesAnObligation() = runTest {
        val db = fresh()
        val id = db.addOwed(1, I_OWE, 100)
        val before = db.bank()
        val expected = MoneyOracle(Paise(bank = before, due = -100)).post("waive payable", Paise.settlement(0, -100))
        val result = repo(db).settlePersonWithRoundOff(key, 0, null, day + 2)
        assertNull(result.cashTransactionId)
        val roundOff = db.transactions().getById(result.roundOffTransactionId!!)!!
        assertEquals(100L, roundOff.amountPaise)
        assertEquals(0L, roundOff.accountId)
        assertTrue(roundOff.isSettlementRoundoff)
        assertFalse(roundOff.affectsWalletBalance)
        assertFalse(roundOff.keepInAccountBalance)
        assertAllocation(db, roundOff.id, id, I_OWE, 100, wallet = false)
        assertEquals(expected.bank, db.bank())
        assertEquals(expected.due, db.signedDue())
        assertConservation(-100, db.signedDue(), db.bank() - before, -100)
        repo(db).deleteTransaction(roundOff.id)
        assertEquals(-100L, db.signedDue())
        assertEquals(before, db.bank())
    }

    @Test
    fun control_explicitOverpaymentRoundOffIsDistinctFromCreatingCarry() = runTest {
        val db = fresh()
        val owed = db.addOwed(1, OWED_TO_ME, 5_050)
        val before = db.bank()
        val result = repo(db).settlePersonWithRoundOff(key, 10_000, 1, day + 2)
        val cash = result.cashTransactionId!!
        val adjustment = db.transactions().getById(result.roundOffTransactionId!!)!!
        assertPosting(db, cash, 10_000, TransactionType.INCOME)
        assertEquals(4_950L, adjustment.amountPaise)
        assertFalse(adjustment.affectsWalletBalance)
        assertEquals(result.settlementGroupId, adjustment.settlementGroupId)
        assertEquals(result.settlementGroupId, db.transactions().getById(cash)!!.settlementGroupId)
        assertAllocation(db, cash, owed, OWED_TO_ME, 5_050)
        assertEquals(listOf(owed), db.owed().getAll().map { it.id })
        val expected = MoneyOracle(Paise(bank = before, due = 5_050))
            .post("explicit adjustment", Paise.settlement(10_000, -4_950))
        assertEquals(expected.bank, db.bank())
        assertEquals(expected.due, db.signedDue())
        assertConservation(5_050, db.signedDue(), db.bank() - before, -4_950)
    }

    @Test
    fun ir21_nonCashRoundOffOnLegacyCarryUsesCorrectDirectionAndAllocation() = runTest {
        val db = fresh()
        val id = addLegacyCarry(db, 201, 100)
        val before = db.bank()
        val result = repo(db).settlePersonWithRoundOff(key, 0, null, day + 2)
        assertNull(result.cashTransactionId)
        val tx = db.transactions().getById(result.roundOffTransactionId!!)!!
        assertFalse(tx.affectsWalletBalance)
        assertEquals(before, db.bank())
        assertConservation(-100, db.signedDue(), db.bank() - before, -100)
        assertAllocation(db, tx.id, id, I_OWE, 100, wallet = false)
    }

    @Test
    fun ir21_checkedWalletArithmeticRejectsOverflowWithoutWritingAnything() = runTest {
        val db = fresh(Long.MAX_VALUE)
        db.addOwed(1, OWED_TO_ME, 1)
        assertThrows(ArithmeticException::class.java) {
            MoneyOracle(Paise(bank = Long.MAX_VALUE, due = 1)).post("overflow", Paise.settlement(1))
        }
        assertRejectedUnchanged(db, "wallet overflow") { repo(db).settlePersonNet(key, 1, 1, day + 2) }
    }

    @Test
    fun ir21_checkedSignedAggregationRejectsOverflowBeforeChoosingDirection() = runTest {
        val db = fresh()
        db.addOwed(1, OWED_TO_ME, Long.MAX_VALUE)
        db.addOwed(2, OWED_TO_ME, 1)
        assertRejectedUnchanged(db, "signed due overflow") { repo(db).settlePersonNet(key, 1, 1, day + 2) }
        val result = runCatching { summary(db) }
        assertTrue("Expected checked rejection for out-of-range projection, got $result",
            result.exceptionOrNull() is ArithmeticException || result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun f15_lostAcknowledgementRetryAfterBalanceRefreshAndSaveRestore_neverDoublePosts() = runTest {
        val db = fresh()
        db.addOwed(1, OWED_TO_ME, 4_000)
        val cache = com.spendtrack.app.ui.ledger.SettlementRetryTokenCache()
        val fp = com.spendtrack.app.ui.ledger.SettlementSubmissionFingerprint(
            SettlementTarget.Person(key), OWED_TO_ME, 1_000, 1, 100_000, 4_000, false,
        )
        val cmd = cache.commandFor(fp, day + 1)
        cache.markAttemptDispatched()
        val firstReceipt = repo(db).confirmSettlement(cmd)
        assertEquals(101_000L, db.bank())
        assertEquals(3_000L, db.signedDue())

        // Simulate lost ack + refreshed balances in same cache
        val retrySameCache = cache.commandFor(fp.copy(accountBalancePaise = db.bank(), pendingAmountPaise = db.signedDue()), day + 2)
        assertEquals(cmd.nonce, retrySameCache.nonce)
        val replay1 = repo(db).confirmSettlement(retrySameCache)
        assertEquals(firstReceipt.cashTransactionId, replay1.cashTransactionId)
        assertEquals(101_000L, db.bank())
        assertEquals(3_000L, db.signedDue())

        // Simulate Activity recreation using saved state
        val restored = com.spendtrack.app.ui.ledger.SettlementRetryTokenCache.restoreState(cache.saveState())
        val retryRestored = restored.commandFor(fp.copy(accountBalancePaise = db.bank(), pendingAmountPaise = db.signedDue()), day + 3)
        assertEquals(cmd.nonce, retryRestored.nonce)
        val replay2 = repo(db).confirmSettlement(retryRestored)
        assertEquals(firstReceipt.cashTransactionId, replay2.cashTransactionId)
        assertEquals(101_000L, db.bank())
        assertEquals(3_000L, db.signedDue())

        // After confirmed success clears cache, a second intentional equal-value receipt creates a distinct posting
        restored.clear()
        val secondCmd = restored.commandFor(fp.copy(accountBalancePaise = db.bank(), pendingAmountPaise = db.signedDue()), day + 3)
        assertNotEquals(cmd.nonce, secondCmd.nonce)
        val secondReceipt = repo(db).confirmSettlement(secondCmd)
        assertNotEquals(firstReceipt.cashTransactionId, secondReceipt.cashTransactionId)
        assertEquals(102_000L, db.bank())
        assertEquals(2_000L, db.signedDue())

        // Reversing receipt #1 and replaying its original command must refuse instead of recreating it
        repo(db).deleteTransaction(firstReceipt.cashTransactionId!!)
        assertEquals(101_000L, db.bank())
        assertEquals(3_000L, db.signedDue())
        assertThrows(SettlementReversedException::class.java) {
            kotlinx.coroutines.runBlocking { repo(db).confirmSettlement(cmd) }
        }
        assertEquals(101_000L, db.bank())
        assertEquals(3_000L, db.signedDue())
    }

    @Test
    fun control_v1RoundTripPreservesLegacyOriginAndAllocationIdentity() = runTest {
        val s = overpayment(legacy = true)
        val original = JSONObject(BackupRepository(s.db).export())
        val restored = FakeSpendTrackDatabase()
        BackupRepository(restored).restore(original.toString())
        val copy = JSONObject(BackupRepository(restored).export())
        for (collection in listOf("accounts", "owed", "transactions", "settlementAllocations")) {
            assertEquals(collection, Json.parseToJsonElement(original.getJSONArray(collection).toString()),
                Json.parseToJsonElement(copy.getJSONArray(collection).toString()))
        }
        assertOpeningCarry(s.copy(db = restored))
    }

    private data class Scenario(val db: FakeSpendTrackDatabase, val originalTx: Long, val carry: Long)

    private suspend fun overpayment(legacy: Boolean = false): Scenario {
        val db = fresh()
        originalAmounts.zip(initialDirections).forEachIndexed { index, (amount, direction) ->
            db.addOwed(index + 1L, direction, amount)
        }
        val opening = Paise(bank = db.bank(), due = db.signedDue())
        assertEquals(Paise(bank = openingBank, due = 5_050), opening)
        assertSuggestion(db, 5_050, OWED_TO_ME)
        val tx = linkCash(db, 10_000, TransactionType.INCOME)
        val carry = db.owed().getBySourceTransactionId(tx).single()
        val expected = MoneyOracle(opening).post("overpayment", Paise.settlement(10_000))
        assertEquals(expected.bank, db.bank())
        assertEquals(expected.due, db.signedDue())
        assertConservation(opening.due, db.signedDue(), db.bank() - opening.bank)
        assertFalse(carry.isSettlement)
        assertNull(carry.linkedTransactionId)
        if (!legacy) return Scenario(db, tx, carry.id)

        // v2.6.1's allocateSettlementFifo wrote the same obligation as linked settlement provenance.
        // Exercise the current portable reader before presenting that legacy row to the current code.
        val payload = JSONObject(BackupRepository(db).export())
        val owed = payload.getJSONArray("owed")
        val portableCarry = (0 until owed.length()).map { owed.getJSONObject(it) }.single { it.getLong("id") == carry.id }
        portableCarry.remove("source")
        portableCarry.put("isSettlement", true).put("linkedTransactionId", tx)
        val restored = FakeSpendTrackDatabase()
        BackupRepository(restored).restore(payload.toString())
        return Scenario(restored, tx, carry.id)
    }

    private suspend fun assertOpeningCarry(s: Scenario) {
        val db = s.db
        val carry = db.owed().getById(s.carry)!!
        assertEquals(110_000L, db.bank())
        assertEquals(-4_950L, db.signedDue())
        assertEquals(I_OWE, carry.direction)
        assertEquals(listOf(4_950L, 4_950L, 0L), amounts(carry))
        assertEquals(s.originalTx, carry.sourceTransactionId ?: carry.linkedTransactionId)
        assertEquals(carry.isSettlement, carry.linkedTransactionId != null)
        val cash = db.transactions().getById(s.originalTx)!!
        assertEquals(10_000L, cash.amountPaise)
        assertEquals(TransactionType.INCOME, cash.type)
        assertTrue(cash.affectsWalletBalance)
        assertTrue(cash.isExcludedFromCalculations)
        assertFalse(cash.recordAsIncome)
        for ((index, original) in originalAmounts.withIndex()) {
            val row = db.owed().getById(index + 1L)!!
            val direction = initialDirections[index]
            assertEquals(direction, row.direction)
            assertEquals(listOf(0L, original, original), amounts(row))
            assertAllocation(db, s.originalTx, row.id, direction, original)
        }
    }

    private suspend fun addOrdinaryObligations(db: FakeSpendTrackDatabase) =
        db.addOwed(11, I_OWE, 10_000) to db.addOwed(12, OWED_TO_ME, 70_000)

    private suspend fun assertNetAllocations(s: Scenario, ordinary: Pair<Long, Long>, tx: Long) {
        assertNotEquals(s.originalTx, tx)
        val db = s.db
        val rows = db.settlementAllocations().getByTransactionId(tx)
        assertEquals("Allocation identities/directions/applied: ${describeAllocations(rows)}", 3, rows.size)
        assertAllocation(db, tx, s.carry, I_OWE, 4_950)
        assertAllocation(db, tx, ordinary.first, I_OWE, 10_000)
        assertAllocation(db, tx, ordinary.second, OWED_TO_ME, 70_000)
        assertEquals(55_050L, signedAllocation(rows))
        for ((id, original) in listOf(s.carry to 4_950L, ordinary.first to 10_000L, ordinary.second to 70_000L)) {
            assertEquals(listOf(0L, original, original), amounts(db.owed().getById(id)!!))
        }
    }

    private suspend fun fresh(bank: Long = openingBank) = FakeSpendTrackDatabase().apply {
        accounts().insert(AccountEntity(1, "Fixture bank", balancePaise = bank, syncId = identity(701)))
        people().insert(PersonEntity(1, person, key, syncId = identity(702)))
    }

    private suspend fun FakeSpendTrackDatabase.addOwed(id: Long, direction: OwedDirection, amount: Long) =
        owed().insert(OwedEntity(
            id = id, personName = person, direction = direction, amountPaise = amount, originalAmountPaise = amount,
            dateEpochDay = day, syncId = identity(800 + id),
        ))

    private suspend fun addLegacyCarry(db: FakeSpendTrackDatabase, id: Long, amount: Long): Long {
        val origin = linkFreeCash(db, amount)
        return db.owed().insert(OwedEntity(
            id = id, personName = person, amountPaise = amount, originalAmountPaise = amount,
            direction = I_OWE, linkedTransactionId = origin, isSettlement = true,
            dateEpochDay = day, syncId = identity(id),
        ))
    }

    private suspend fun linkFreeCash(db: FakeSpendTrackDatabase, amount: Long, type: TransactionType = TransactionType.INCOME) =
        repo(db).addTransaction(TestFixtures.tx(
            dateEpochDay = day + 1, description = "Synthetic cash", amountPaise = amount,
            accountId = 1, categoryId = 0, type = type,
        ))

    private suspend fun linkCash(db: FakeSpendTrackDatabase, amount: Long, type: TransactionType): Long {
        val id = linkFreeCash(db, amount, type)
        repo(db).linkTransactionToSettlement(id, 1, excludeFromCalculations = true)
        return id
    }

    private fun repo(db: FakeSpendTrackDatabase) = FinanceRepository(db)

    private suspend fun FakeSpendTrackDatabase.bank() = accounts().getById(1)!!.balancePaise

    private suspend fun FakeSpendTrackDatabase.signedDue() = owed().getAll().fold(0L) { total, row ->
        Math.addExact(total, if (row.direction == OWED_TO_ME) row.amountPaise else Math.negateExact(row.amountPaise))
    }

    private fun amounts(row: OwedEntity) = listOf(row.amountPaise, row.originalAmountPaise, row.repaidAmountPaise)

    private suspend fun summary(db: FakeSpendTrackDatabase) =
        PersonalLedgerCalculator.consolidateByPerson(db.owed().getAll(), db.settlementAllocations().getAll()).single()

    private suspend fun assertSuggestion(db: FakeSpendTrackDatabase, signed: Long, direction: OwedDirection?) {
        val view = summary(db)
        assertEquals("sheet net / amount / direction",
            listOf(signed, kotlin.math.abs(signed), direction),
            listOf(view.netSignedPaise, view.netAmountPaise, view.netDirection))
    }

    private suspend fun confirmSuggested(db: FakeSpendTrackDatabase) =
        repo(db).settlePersonNet(key, summary(db).netAmountPaise, 1, day + 2)

    private suspend fun assertPosting(db: FakeSpendTrackDatabase, id: Long, amount: Long, type: TransactionType) {
        val tx = db.transactions().getById(id)!!
        assertEquals(id, tx.id)
        assertEquals(amount, tx.amountPaise)
        assertEquals(type, tx.type)
        assertEquals(1L, tx.accountId)
        assertTrue(tx.isExcludedFromCalculations)
        assertTrue(tx.keepInAccountBalance)
        assertTrue(tx.affectsWalletBalance)
        assertFalse(tx.isSettlementRoundoff)
    }

    private suspend fun assertAllocation(db: FakeSpendTrackDatabase, tx: Long, owed: Long, direction: OwedDirection,
                                         amount: Long, wallet: Boolean = true) {
        val rows = db.settlementAllocations().getByTransactionId(tx)
        val allocation = rows.singleOrNull { it.owedId == owed }
        assertNotNull("Missing owed $owed from tx $tx allocations ${describeAllocations(rows)}", allocation)
        allocation!!
        assertEquals(tx, allocation.settlementTransactionId)
        assertEquals(person, allocation.personName)
        assertEquals(direction, allocation.direction)
        assertEquals(amount, allocation.appliedPaise)
        assertEquals(wallet, allocation.affectedAccountBalance)
        assertTrue(allocation.id > 0)
    }

    private fun signedAllocation(rows: List<SettlementAllocationEntity>) =
        rows.fold(0L) { total, row ->
            Math.addExact(total, if (row.direction == OWED_TO_ME) row.appliedPaise else Math.negateExact(row.appliedPaise))
        }

    private fun describeAllocations(rows: List<SettlementAllocationEntity>) =
        rows.map { listOf(it.id, it.settlementTransactionId, it.owedId, it.direction, it.appliedPaise, it.affectedAccountBalance) }

    private fun assertConservation(before: Long, after: Long, walletDelta: Long, adjustment: Long = 0) {
        assertEquals("N(before)=$before N(after)=$after, wallet=$walletDelta adjustment=$adjustment",
            Math.subtractExact(before, after), Math.addExact(walletDelta, adjustment))
    }

    private suspend fun assertRejectedUnchanged(db: FakeSpendTrackDatabase, label: String = "zero net",
                                                operation: suspend () -> Any?) {
        val before = db.captureSnapshot()
        val result = runCatching { operation() }
        val after = db.captureSnapshot()
        val rejection = result.exceptionOrNull()
        val rejected = rejection is ArithmeticException || rejection is IllegalArgumentException
        assertEquals(
            "$label: $result; wallet=${before.accounts.single().balancePaise}→${after.accounts.single().balancePaise}, " +
                "transactions=${after.transactions.map { it.id }}; allocations=${describeAllocations(after.allocations)}",
            listOf(true, true), listOf(rejected, before == after),
        )
    }
}
