package com.spendtrack.app.data.reliability

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.OwedDirection.*
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.TransactionType.EXPENSE
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.MoneyOracle
import com.spendtrack.app.testutil.Paise
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomSettlementWriterTest {
    @Test fun ir02_concurrentDistinctReceipts() = roomTest {
        val owed = dinner()
        var b = 0L
        val a = race(6_000, first = { collect(owed) }) {
            b = settleOwed(owed, 2_000, 1, day + 1)
        }
        ledger().mark("concurrent A=$a B=$b")
        oracle.post("A", Paise.settlement(2_000))
        oracle.post("B", Paise.settlement(2_000))
        checkMoney()
        assertNotEquals(a, b)
        ledger().allocations(a, owed to 2_000L)
        ledger().allocations(b, owed to 2_000L)
    }

    // These two deliveries have the same arguments as the distinct-confirmation test.
    // Only the oracle has a key. FIN-01 must carry A through both calls before production
    // can distinguish these tests. Do not intercept or deduplicate calls in the fixture.
    @Test fun ir02_unkeyedRedeliveryAfterReopen() = roomTest {
        val owed = dinner()
        val a = collect(owed)
        val once = db.snapshot()
        reopen(once)
        val effect = Paise.settlement(2_000)
        oracle.post("A", effect)
        val expected = oracle.snapshot
        val retry = collect(owed)
        oracle.post("A", effect)
        assertEquals(expected, oracle.snapshot)
        val after = ledger().mark("oracle A/A, unkeyed results=$a,$retry")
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
        var retry = 0L
        val a = race(6_000, expectReplay = true, first = { collect(owed) }) {
            retry = settleOwed(owed, 2_000, 1, day + 1)
        }
        ledger().mark("concurrent oracle A/A, unkeyed results=$a,$retry")
        checkMoney()
        ledger().allocations(a, owed to 2_000L)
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

    // The oracle can express same-key delivery. Production only receives another amount,
    // person, day and account. Compare the observable gap without claiming keyed execution.
    private fun redelivery(legacy: Boolean, undoFirst: Boolean) = roomTest {
        val l = ledger()
        l.advance(legacy, mixed = true)
        val model = MoneyOracle(Paise(bank = 110_000, due = 55_050))
        val effect = Paise.settlement(1_000)
        val original = l.net(1_000)
        model.post("A", effect)
        l.mark("original A")
        l.money(111_000, 54_050)
        val first = if (undoFirst) model.reverse("A") else model.post("A", effect)
        val expected = if (undoFirst) model.post("A", effect) else model.reverse("A")
        assertEquals(110_000L, expected.bank)
        assertEquals(55_050L, expected.due)
        // Capture both commits even when the first unkeyed call makes an extra posting.
        var replay = 0L
        race(first.bank, first = {
            if (undoFirst) repo.deleteTransaction(original) else replay = l.net(1_000)
            original
        }) {
            if (undoFirst) replay = settlePersonNet("ava", 1_000, 1, day + 2)
            else deleteTransaction(original)
        }
        l.mark("unkeyed replay=$replay undoFirst=$undoFirst")
        l.money(expected.bank, expected.due)
        assertEquals(1, db.transactions().getAll().size)
        assertEquals(4, db.settlementAllocations().getAll().size)
    }
}
