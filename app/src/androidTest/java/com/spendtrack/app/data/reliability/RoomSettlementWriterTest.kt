package com.spendtrack.app.data.reliability

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.OwedDirection.*
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.TransactionType.EXPENSE
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementReversedException
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.MoneyOracle
import com.spendtrack.app.testutil.Paise
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomSettlementWriterTest {
    private fun receipt(owed: Long) =
        SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = day + 1)

    @Test fun ir02_concurrentDistinctReceipts() = roomTest {
        val owed = dinner()
        val first = receipt(owed)
        val second = receipt(owed)
        var b = 0L
        val a = race(6_000, first = { confirmSettlement(first).cashTransactionId!! }) {
            b = confirmSettlement(second).cashTransactionId!!
        }
        ledger().mark("concurrent A=$a B=$b")
        oracle.post("A", Paise.settlement(2_000))
        oracle.post("B", Paise.settlement(2_000))
        checkMoney()
        assertNotEquals(a, b)
        ledger().allocations(a, owed to 2_000L)
        ledger().allocations(b, owed to 2_000L)
    }

    // Keep the original TEST-04 method identities. FIN-01 now carries the same real key
    // through both deliveries, with the original oracle and full-state assertions.
    @Test fun ir02_unkeyedRedeliveryAfterReopen() = roomTest {
        val owed = dinner()
        val command = receipt(owed)
        val a = repo.confirmSettlement(command)
        val once = db.snapshot()
        reopen(once)
        val effect = Paise.settlement(2_000)
        oracle.post("A", effect)
        val expected = oracle.snapshot
        val retry = repo.confirmSettlement(command)
        assertEquals(a, retry)
        oracle.post("A", effect)
        assertEquals(expected, oracle.snapshot)
        val after = ledger().mark("oracle A/A, keyed results=$a,$retry")
        checkMoney()
        assertEquals(once, after)
    }

    @Test fun ir02_concurrentUnkeyedRedelivery() = roomTest {
        val owed = dinner()
        val effect = Paise.settlement(2_000)
        oracle.post("A", effect)
        val once = oracle.snapshot
        oracle.post("A", effect)
        assertEquals(once, oracle.snapshot)
        val command = receipt(owed)
        var retry = 0L
        val a = race(6_000, expectReplay = true, first = { confirmSettlement(command).cashTransactionId!! }) {
            retry = confirmSettlement(command).cashTransactionId!!
        }
        assertEquals(a, retry)
        ledger().mark("concurrent oracle A/A, keyed results=$a,$retry")
        checkMoney()
        ledger().allocations(a, owed to 2_000L)
    }

    @Test fun ir02_abortAfterAllocationThenRetry() = roomTest {
        val owed = dinner()
        val command = receipt(owed)
        interrupt(SyncTables.SETTLEMENT_ALLOCATIONS, {
            assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(2_000L, db.scalar("SELECT appliedPaise FROM settlement_allocations WHERE owedId=$owed"))
        }) { repo.confirmSettlement(command) }
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))
        val id = repo.confirmSettlement(command).cashTransactionId!!
        oracle.post("A", Paise.settlement(2_000))
        checkMoney()
        ledger().allocations(id, owed to 2_000L)
        val once = db.snapshot()
        reopen(once)
        assertEquals(id, repo.confirmSettlement(command).cashTransactionId)
        assertEquals(once, db.snapshot())
    }

    @Test fun ir02_concurrentConflictingPayloadRejected() = roomTest {
        val owed = dinner()
        val command = receipt(owed)
        var rejected = false
        val id = race(6_000, secondRejected = { rejected }, first = {
            confirmSettlement(command).cashTransactionId!!
        }) {
            try {
                confirmSettlement(command.copy(amountPaise = 1_000))
                fail("Conflicting amount accepted")
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
        }
        assertTrue(rejected)
        ledger().money(6_000, 2_000)
        ledger().allocations(id, owed to 2_000L)
    }

    @Test fun currentCashAbort() = abort(false, SyncTables.ACCOUNTS)
    @Test fun legacyCashAbort() = abort(true, SyncTables.ACCOUNTS)
    @Test fun currentAllocationAbort() = abort(false, SyncTables.SETTLEMENT_ALLOCATIONS)
    @Test fun legacyAllocationAbort() = abort(true, SyncTables.SETTLEMENT_ALLOCATIONS)

    private fun abort(legacy: Boolean, target: String) = roomTest {
        val l = ledger()
        l.advance(legacy, mixed = true)
        interrupt(target, {
            assertEquals(165_050L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(2L, db.scalar("SELECT count(*) FROM transactions"))
            val count = db.scalar("SELECT count(*) FROM settlement_allocations WHERE settlementTransactionId=2")
            if (target == SyncTables.ACCOUNTS) {
                assertEquals(0L, count)
                assertEquals(4_950L, db.scalar("SELECT amountPaise FROM owed WHERE id=5"))
            } else {
                assertEquals(1L, count)
                val applied = db.scalar("SELECT appliedPaise FROM settlement_allocations WHERE settlementTransactionId=2")
                val owed = db.scalar("SELECT owedId FROM settlement_allocations WHERE settlementTransactionId=2")
                assertTrue((owed == 5L && applied == 4_950L) || (owed == 11L && applied == 10_000L))
                report("allocation barrier owed=$owed applied=$applied")
            }
        }, verifyRollback = {
            l.money(110_000, 55_050)
            l.row(5, 4_950, 0, I_OWE)
        }) { l.net(55_050) }
    }

    @Test fun currentReceiveThenRejectStale() = stale(false, false)
    @Test fun currentPayThenRejectStale() = stale(false, true)
    @Test fun ir21_legacyReceiveThenRejectStale() = stale(true, false)
    @Test fun ir21_legacyPayThenRejectStale() = stale(true, true)

    private fun stale(legacy: Boolean, outgoing: Boolean) = roomTest {
        val l = ledger()
        l.advance(legacy, outgoing, mixed = true)
        val expected = if (outgoing) 34_950L else 165_050L
        var rejected = false
        val id = race(expected, secondRejected = { rejected }, first = { l.net(55_050) }) {
            try {
                settlePersonNet("ava", 1, 1, day + 3)
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("already settled"))
                rejected = true
            }
        }
        l.mark("zero race rejected=$rejected")
        l.money(expected)
        assertTrue(rejected)
        if (outgoing) l.allocations(id, 5L to 4_950L, 11L to 10_000L, 12L to -70_000L)
        else l.allocations(id, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
    }

    @Test fun currentPayThenReceive() = opposing(false, false)
    @Test fun currentReceiveThenPay() = opposing(false, true)
    @Test fun ir21_legacyPayThenReceive() = opposing(true, false)
    @Test fun ir21_legacyReceiveThenPay() = opposing(true, true)

    private fun opposing(legacy: Boolean, receiveFirst: Boolean) = roomTest {
        val l = ledger()
        l.advance(legacy)
        val bea = repo.createPerson("Bea")
        db.owed().insert(OwedEntity(id = 6, personName = "Bea", amountPaise = 1_000,
            originalAmountPaise = 1_000, direction = I_OWE, dateEpochDay = day))
        val paid = repo.addTransaction(l.entry(4_000, EXPENSE))
        repo.linkTransactionToSettlement(paid, bea)
        val carry = db.owed().getBySourceTransactionId(paid).single()
        if (legacy) l.restoreLegacy(carry.id to paid)
        l.row(carry.id, 3_000, 0, OWED_TO_ME, "Bea")
        l.money(106_000, -1_950)
        var b = 0L
        val a = race(if (receiveFirst) 109_000 else 101_050, first = {
            if (receiveFirst) repo.settlePersonNet("bea", 3_000, 1, day + 2) else l.net(4_950)
        }) {
            b = if (receiveFirst) settlePersonNet("ava", 4_950, 1, day + 2)
            else settlePersonNet("bea", 3_000, 1, day + 2)
        }
        l.mark("opposing A=$a B=$b")
        l.money(104_050)
        assertNotEquals(a, b)
        l.allocations(if (receiveFirst) a else b, carry.id to 3_000L, name = "Bea")
        l.allocations(if (receiveFirst) b else a, 5L to -4_950L)
        l.row(5, 4_950, 4_950, I_OWE)
        l.row(carry.id, 3_000, 3_000, OWED_TO_ME, "Bea")
    }

    @Test fun currentUndoThenRedelivery() = redelivery(false, true)
    @Test fun currentRedeliveryThenUndo() = redelivery(false, false)
    @Test fun ir21_legacyUndoThenRedelivery() = redelivery(true, true)
    @Test fun ir21_legacyRedeliveryThenUndo() = redelivery(true, false)

    private fun redelivery(legacy: Boolean, undoFirst: Boolean) = roomTest {
        val l = ledger()
        l.advance(legacy, mixed = true)
        val model = MoneyOracle(Paise(bank = 110_000, due = 55_050))
        val effect = Paise.settlement(1_000)
        val command = SettlementCommand(SettlementTarget.Person("ava"), OWED_TO_ME, 1_000, 1, dateEpochDay = day + 2)
        val original = repo.confirmSettlement(command).cashTransactionId!!
        model.post("A", effect)
        l.mark("original A")
        l.money(111_000, 54_050)
        val first = if (undoFirst) model.reverse("A") else model.post("A", effect)
        val expected = if (undoFirst) model.post("A", effect) else model.reverse("A")
        assertEquals(110_000L, expected.bank)
        assertEquals(55_050L, expected.due)
        var replay = 0L
        var reversed = false
        race(first.bank, firstReplay = !undoFirst, secondRejected = { reversed }, first = {
            if (undoFirst) deleteTransaction(original) else replay = confirmSettlement(command).cashTransactionId!!
            original
        }) {
            if (undoFirst) {
                try {
                    confirmSettlement(command)
                    fail("Delayed replay recreated the settlement")
                } catch (_: SettlementReversedException) {
                    reversed = true
                }
            } else deleteTransaction(original)
        }
        assertEquals(undoFirst, reversed)
        if (!undoFirst) assertEquals(original, replay)
        l.mark("keyed replay=$replay undoFirst=$undoFirst")
        l.money(expected.bank, expected.due)
        assertEquals(1, db.transactions().getAll().size)
        assertEquals(4, db.settlementAllocations().getAll().size)
    }

    @Test fun ir21_legacyConcurrentCommandReplay() = roomTest {
        val l = ledger()
        l.advance(true, mixed = true)
        val command = SettlementCommand(SettlementTarget.Person("ava"), OWED_TO_ME, 55_050, 1, dateEpochDay = day + 2)
        var b = 0L
        val a = race(165_050, expectReplay = true, first = { confirmSettlement(command).cashTransactionId!! }) {
            b = confirmSettlement(command).cashTransactionId!!
        }
        assertEquals(a, b)
        l.mark("legacy keyed race")
        l.money(165_050)
        l.allocations(a, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
        assertEquals(2, db.transactions().getAll().size)
    }

    @Test fun ir21_legacyOriginDeleteQueuedDuringConsumption() = queuedOriginChange(true)
    @Test fun ir21_currentOriginEditQueuedDuringConsumption() = queuedOriginChange(false)

    private fun queuedOriginChange(legacy: Boolean) = roomTest {
        val l = ledger()
        val origin = l.advance(legacy)
        val original = l.tx(origin)
        var refused = false
        val payment = race(108_000, secondRejected = { refused }, first = {
            settlePersonNet("ava", 2_000, 1, day + 2)
        }) {
            try {
                if (legacy) deleteTransaction(origin) else updateTransaction(original.copy(amountPaise = 9_000))
            } catch (failure: IllegalArgumentException) {
                assertTrue(failure.message.orEmpty().contains("dependent settlements"))
                refused = true
            }
        }
        assertTrue(refused)
        l.mark("dependent committed before origin change")
        assertEquals(original, l.tx(origin))
        l.money(108_000, -2_950)
        l.row(5, 4_950, 2_000, I_OWE)
        l.allocations(payment, 5L to -2_000L)
    }

    @Test fun ir21_legacyOriginInverseRollsBackAndRetries() = roomTest {
        val l = ledger()
        val origin = l.advance(true)
        interrupt(SyncTables.ACCOUNTS, {
            assertEquals(100_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(0L, db.scalar("SELECT count(*) FROM owed WHERE id=5"))
            assertEquals(0L, db.scalar("SELECT count(*) FROM settlement_allocations"))
        }, verifyRollback = {
            l.money(110_000, -4_950)
            l.row(5, 4_950, 0, I_OWE)
            l.allocations(origin, 1L to 400L, 2L to 4_650L, 3L to 10_000L, 4L to -10_000L)
        }) { repo.deleteTransaction(origin) }
        repo.deleteTransaction(origin)
        l.mark("origin inverse retry")
        l.money(100_000, 5_050)
        l.conserved(110_000, -4_950)
        assertNull(db.owed().getById(5))
        assertTrue(db.settlementAllocations().getAll().isEmpty())
    }

    @Test fun ir04_concurrentRenameAndStaleSettlementRejectsCleanly() = roomTest {
        val l = ledger()
        val owed = dinner()
        val personId = db.people().getByNormalizedName("ava")!!.id
        var rejected = false
        raceRename(personId, "Bea", secondRejected = { rejected }) {
            try {
                confirmSettlement(SettlementCommand(SettlementTarget.Person("Ava"), OWED_TO_ME, 1_000, 1, dateEpochDay = day + 1))
                fail("Stale pre-rename settlement target should be rejected")
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
        }
        assertTrue(rejected)
        l.mark("concurrent rename rejects stale pre-rename settlement")
        checkMoney()
        assertEquals("Bea", db.people().getById(personId)!!.name)
        assertEquals("Bea", db.owed().getById(owed)!!.personName)
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        assertEquals(1, db.transactions().getAll().size)
    }

    @Test fun ir04_concurrentSettlementThenRenameUpdatesNewAllocation() = roomTest {
        val l = ledger()
        val owed = dinner()
        val personId = db.people().getByNormalizedName("ava")!!.id
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 1_000, 1, dateEpochDay = day + 1)
        var createdAllocId = 0L
        var createdAllocSyncId = ""
        val receiptId = race(
            bankAfterFirst = 5_000,
            onFirstBarrier = {
                openHelper.readableDatabase.query(
                    "SELECT id, syncId FROM settlement_allocations WHERE owedId=$owed AND deletedAt IS NULL"
                ).use { c ->
                    check(c.moveToFirst()) { "Expected allocation at writer A barrier" }
                    createdAllocId = c.getLong(0)
                    createdAllocSyncId = c.getString(1)
                    check(!c.moveToNext()) { "Expected single allocation at writer A barrier" }
                }
            },
            first = { confirmSettlement(command).cashTransactionId!! },
        ) {
            renamePerson(personId, "Bea")
        }
        oracle.post("receipt", Paise.settlement(1_000))
        l.mark("concurrent settlement then rename")
        checkMoney()
        l.allocations(receiptId, owed to 1_000L, name = "Bea")
        val updatedOwed = db.owed().getById(owed)!!
        val updatedAlloc = db.settlementAllocations().getByTransactionId(receiptId).single()
        assertEquals(owed, updatedOwed.id)
        assertTrue("Allocation must be captured at writer A barrier before rename runs", createdAllocId > 0L)
        assertEquals(createdAllocId, updatedAlloc.id)
        assertEquals(createdAllocSyncId, updatedAlloc.syncId)
        assertEquals(owed, updatedAlloc.owedId)
        assertEquals(0L, db.scalar("SELECT count(*) FROM settlement_allocations WHERE deletedAt IS NOT NULL"))
        assertEquals("Bea", db.people().getById(personId)!!.name)
        assertEquals("Bea", updatedOwed.personName)
        assertEquals("Bea", updatedAlloc.personName)
        assertEquals("Bea", db.transactions().getById(1L)!!.sharedWith)
        assertNull(db.people().observeAll().first().firstOrNull { it.normalizedName == "ava" })
    }

    @Test fun ir04_concurrentRenameThenReceiptEditResolvesBea() = roomTest {
        val l = ledger()
        val owed = dinner()
        val receiptId = repo.confirmSettlement(
            SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 1_000, 1, dateEpochDay = day + 1)
        ).cashTransactionId!!
        oracle.post("receipt", Paise.settlement(1_000))
        val initialAlloc = db.settlementAllocations().getByTransactionId(receiptId).single()
        assertEquals(owed, initialAlloc.owedId)
        val personId = db.people().getByNormalizedName("ava")!!.id
        val staleReceiptTx = l.tx(receiptId)
        var afterRenameAllocId = 0L
        var afterRenameAllocSyncId = ""
        var afterRenameAllocName = ""
        raceRename(
            targetPersonId = personId,
            newName = "Bea",
            onFirstCommitted = {
                openHelper.readableDatabase.query(
                    "SELECT id, syncId, personName FROM settlement_allocations WHERE settlementTransactionId=$receiptId AND deletedAt IS NULL"
                ).use { c ->
                    check(c.moveToFirst()) { "Expected allocation after rename commit" }
                    afterRenameAllocId = c.getLong(0)
                    afterRenameAllocSyncId = c.getString(1)
                    afterRenameAllocName = c.getString(2)
                    check(!c.moveToNext()) { "Expected single allocation after rename commit" }
                }
            },
        ) {
            updateTransaction(staleReceiptTx.copy(amountPaise = 1_500L))
        }
        assertEquals(initialAlloc.id, afterRenameAllocId)
        assertEquals(initialAlloc.syncId, afterRenameAllocSyncId)
        assertEquals("Bea", afterRenameAllocName)
        oracle.post("edit", Paise.settlement(500))
        l.mark("concurrent rename then stale receipt edit")
        checkMoney()
        l.allocations(receiptId, owed to 1_500L, name = "Bea")
        val updatedOwed = db.owed().getById(owed)!!
        val updatedAlloc = db.settlementAllocations().getByTransactionId(receiptId).single()
        assertEquals(owed, updatedOwed.id)
        assertEquals(2_500L, updatedOwed.amountPaise)
        assertEquals(1_500L, updatedOwed.repaidAmountPaise)
        assertEquals("Bea", updatedOwed.personName)
        assertEquals(owed, updatedAlloc.owedId)
        assertEquals(receiptId, updatedAlloc.settlementTransactionId)
        assertEquals("Bea", updatedAlloc.personName)
        assertEquals("Bea", db.people().getById(personId)!!.name)
        assertEquals("Bea", db.transactions().getById(1L)!!.sharedWith)
        assertNull(db.people().observeAll().first().firstOrNull { it.normalizedName == "ava" })
    }

    private suspend fun RoomLab.raceRename(
        targetPersonId: Long,
        newName: String,
        secondRejected: () -> Boolean = { false },
        onFirstCommitted: (com.spendtrack.app.data.local.SpendTrackDatabase.() -> Unit)? = null,
        second: suspend FinanceRepository.() -> Unit,
    ) = coroutineScope {
        val paused = CountDownLatch(1)
        val attempted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val firstCaptured = java.util.concurrent.atomic.AtomicBoolean(false)
        val peer = open { if (paused.count == 0L) attempted.countDown() }
        val reader = open()
        val before = reader.snapshot()
        var firstPost: Snapshot? = null
        var secondPost: Snapshot? = null
        try {
            onWrite { table ->
                if (db.openHelper.writableDatabase.inTransaction()) {
                    if (table == SyncTables.OWED && paused.count != 0L) {
                        assertNotEquals(before, db.snapshot())
                        paused.countDown()
                        check(release.await(15, TimeUnit.SECONDS)) { "Rename writer not released" }
                    }
                    firstPost = db.snapshot()
                } else {
                    check(peer.openHelper.writableDatabase.inTransaction())
                    assertEquals(requireNotNull(firstPost), reader.snapshot())
                    if (onFirstCommitted != null && firstCaptured.compareAndSet(false, true)) {
                        reader.onFirstCommitted()
                    }
                    secondPost = peer.snapshot()
                }
            }
            val a = async(Dispatchers.IO) { repo.renamePerson(targetPersonId, newName) }
            check(paused.await(15, TimeUnit.SECONDS)) { "Rename did not reach OWED barrier" }
            val b = async(Dispatchers.IO) { FinanceRepository(peer).second() }
            check(attempted.await(15, TimeUnit.SECONDS)) { "Second writer did not attempt BEGIN" }
            assertFalse(b.isCompleted)
            assertEquals(before, reader.snapshot())
            release.countDown()
            a.await()
            b.await()
            val committed = requireNotNull(firstPost)
            val final = if (secondRejected()) {
                assertNull(secondPost)
                committed
            } else {
                requireNotNull(secondPost)
            }
            assertEquals(final, reader.snapshot())
            reopen(final)
        } finally {
            release.countDown()
            SyncCoordinatorProvider.reset()
            reader.close()
            peer.close()
        }
    }
}
