package com.spendtrack.app.data.reliability

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.Paise
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomWriterTest {
    @Test fun twoWritersKeepBothWalletEffects() = roomTest {
        val tx = expense(1_200)
        val id = race(bankAfterFirst = 9_300, first = { repo.addTransaction(transfer()) }) { addTransaction(tx) }
        oracle.post("transfer", Paise(bank = -700, cardDebt = -700))
        oracle.post("expense", Paise(bank = -1_200, spent = 1_200))
        reopen(db.snapshot())
        val rows = db.transactions().getAll()
        assertEquals(2, rows.size)
        assertEquals(2L, rows.single { it.id == id }.destinationAccountId)
        assertEquals(tx.syncId, rows.single { it.id != id }.syncId)
        checkMoney()
    }

    @Test fun settlementAndExpenseKeepAllocationAndCash() = roomTest {
        val owed = dinner()
        val tx = expense(300)
        val id = race(bankAfterFirst = 6_000, first = { collect(owed) }) { addTransaction(tx) }
        oracle.post("receipt", Paise.settlement(2_000))
        oracle.post("expense", Paise(bank = -300, spent = 300))
        reopen(db.snapshot())
        assertEquals(3, db.transactions().getAll().size)
        val link = db.settlementAllocations().getAll().single()
        assertEquals(id, link.settlementTransactionId)
        assertEquals(owed, link.owedId)
        assertEquals(2_000L, link.appliedPaise)
        checkMoney()
    }

    @Test fun invalidTransferDoesNotUndoCommittedWriter() = roomTest {
        val invalid = transfer().copy(destinationAccountId = 1)
        val tx = expense(1_200)
        val id = race(bankAfterFirst = 8_800, secondRejected = { true }, first = { repo.addTransaction(tx) }) {
            try {
                addTransaction(invalid)
                fail("Accepted self-transfer")
            } catch (failure: IllegalArgumentException) {
                assertTrue(failure.message.orEmpty().contains("different"))
            }
        }
        oracle.post("expense", Paise(bank = -1_200, spent = 1_200))
        reopen(db.snapshot())
        assertEquals(id, db.transactions().getAll().single().id)
        checkMoney()
    }

    @Test fun sw03_metadataSavePreservesConcurrentExpense() = roomTest {
        val edit = db.accounts().getById(1)!!.copy(name = "Renamed")
        val tx = expense(1_200)
        val id = race(bankAfterFirst = 8_800, first = { repo.addTransaction(tx) }) { updateAccount(edit) }
        oracle.post("expense", Paise(bank = -1_200, spent = 1_200))
        reopen(db.snapshot())
        assertEquals("Renamed", db.accounts().getById(1)!!.name)
        assertEquals(id, db.transactions().getAll().single().id)
        assertEquals(1_200L, db.transactions().getById(id)!!.amountPaise)
        checkMoney()
    }
}

// Separate Room pools avoid mistaking one instance's transaction executor for SQLite exclusion.
// Hold A after its bank write until B dispatches BEGIN. The third pool never joins either writer.
internal suspend fun RoomLab.race(
    bankAfterFirst: Long,
    secondRejected: () -> Boolean = { false },
    expectReplay: Boolean = false,
    firstReplay: Boolean = false,
    onFirstBarrier: (com.spendtrack.app.data.local.SpendTrackDatabase.() -> Unit)? = null,
    first: suspend FinanceRepository.() -> Long,
    second: suspend FinanceRepository.() -> Unit,
): Long = coroutineScope {
    val paused = CountDownLatch(1)
    val attempted = CountDownLatch(1)
    val release = CountDownLatch(1)
    val peer = open { if (paused.count == 0L) attempted.countDown() }
    val reader = open()
    val before = reader.snapshot()
    var observedBank: Long? = null
    // A successful replay has no mutation callback. Hold its indexed lookup after BEGIN
    // instead, and require the entire pre-state to remain visible until the inverse.
    val replayPool = if (firstReplay) open(onReceiptLookup = {
        paused.countDown()
        check(release.await(15, TimeUnit.SECONDS)) { "Replay not released" }
    }) else null
    var firstPost: Snapshot? = before.takeIf { firstReplay }
    var secondPost: Snapshot? = null
    try {
        onWrite { table ->
            if (db.openHelper.writableDatabase.inTransaction()) {
                if (table == SyncTables.ACCOUNTS && paused.count != 0L) {
                    assertNotEquals(before, db.snapshot())
                    paused.countDown()
                    check(release.await(15, TimeUnit.SECONDS)) { "A not released" }
                }
                // Last mutation includes all preceding rows on A's own connection.
                firstPost = db.snapshot()
                if (onFirstBarrier != null && table == SyncTables.OWED) {
                    db.onFirstBarrier()
                }
            } else {
                check(peer.openHelper.writableDatabase.inTransaction())
                assertEquals(requireNotNull(firstPost), reader.snapshot())
                val balance = reader.scalar("SELECT balancePaise FROM accounts WHERE id=1")
                observedBank?.let { assertEquals(it, balance) }
                observedBank = balance
                secondPost = peer.snapshot()
            }
        }
        val a = async(Dispatchers.IO) { FinanceRepository(replayPool ?: db).first() }
        check(paused.await(15, TimeUnit.SECONDS)) { "A did not reach its barrier" }
        val b = async(Dispatchers.IO) { FinanceRepository(peer).second() }
        check(attempted.await(15, TimeUnit.SECONDS)) { "B did not attempt BEGIN" }
        assertFalse(b.isCompleted)
        assertEquals(before, reader.snapshot())
        release.countDown()
        val id = a.await()
        b.await()
        val committed = requireNotNull(firstPost)
        val final = if (secondRejected()) {
            assertNull(secondPost)
            committed
        } else if (expectReplay) {
            secondPost ?: committed
        } else requireNotNull(secondPost)
        assertEquals(final, reader.snapshot())
        val bank = reader.scalar("SELECT balancePaise FROM accounts WHERE id=1")
        val firstBank = observedBank ?: bank
        report("writer A bank=$firstBank final=$bank snapshots ${before.digest()} -> ${committed.digest()} -> ${final.digest()}")
        reopen(final)
        if (expectReplay) {
            ledger().mark("oracle A/A after second writer")
            assertEquals("Replay changed committed state", committed.digest(), final.digest())
            assertEquals(committed, final)
        }
        if (firstBank != bankAfterFirst) ledger().mark("unexpected first bank=$firstBank")
        assertEquals("first committed wallet", bankAfterFirst, firstBank)
        id
    } finally {
        release.countDown()
        SyncCoordinatorProvider.reset()
        replayPool?.close()
        reader.close()
        peer.close()
    }
}
