package com.spendtrack.app.data.reliability

import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementReversedException
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.Paise
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomRestartTest {
    // Normal invocation exercises two complete reopens. The external driver additionally runs
    // this method in pairs, with the digest held by the host across process termination.
    @Test fun committedGraphSurvivesRestart() {
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("test03phase") ?: "reopen"
        val token = args.getString("test03token") ?: UUID.randomUUID().toString()
        val resume = phase == "verify"
        val boundary = if (resume) args.getString("test03boundary")!! else phase
        roomTest(token, resume) {
            if (boundary.startsWith("receipt-")) {
                val owed = if (resume) db.owed().getAll().single().id else dinner()
                // The external sender retains the nonce and exact synthetic request across PIDs.
                val command = SettlementCommand(SettlementTarget.Owed(owed), OwedDirection.OWED_TO_ME,
                    2_000, 1, dateEpochDay = day + 1, nonce = UUID.fromString(token))
                val before = db.snapshot()
                if (!resume) {
                    if (boundary == "receipt-interrupt") {
                        onWrite { table ->
                            if (table == SyncTables.SETTLEMENT_ALLOCATIONS) {
                                check(db.openHelper.writableDatabase.inTransaction())
                                assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
                                assertEquals(2_000L, db.scalar("SELECT appliedPaise FROM settlement_allocations"))
                                barrier(token, phase, before)
                            }
                        }
                    }
                    val payment = repo.confirmSettlement(command).cashTransactionId!!
                    check(boundary != "receipt-interrupt")
                    if (boundary == "receipt-reversed") repo.deleteTransaction(payment)
                    // Do not acknowledge delivery to the sender.
                    barrier(token, phase, db.snapshot())
                }
                assertNotEquals(args.getString("test03pid")!!.toInt(), Process.myPid())
                assertEquals(args.getString("test03digest"), before.digest())
                oracle.post("dinner", Paise.sharedExpense(6_000, 2_000, 4_000))
                val prior = db.syncQueries().getTransactionBySyncId(command.syncId)
                if (boundary == "receipt-reversed") {
                    assertNotNull(prior!!.deletedAt)
                    try {
                        repo.confirmSettlement(command)
                        fail("A replay after restart recreated a reversed payment")
                    } catch (_: SettlementReversedException) {
                        assertEquals(before, db.snapshot())
                    }
                    checkMoney()
                    assertTrue(db.settlementAllocations().getAll().isEmpty())
                } else {
                    if (boundary == "receipt-interrupt") {
                        assertNull(prior)
                        checkMoney()
                    } else assertNotNull(prior)
                    val payment = repo.confirmSettlement(command)
                    if (boundary == "receipt-commit") {
                        assertEquals(prior!!.id, payment.cashTransactionId)
                        assertEquals(before, db.snapshot())
                    }
                    oracle.post("A", Paise.settlement(2_000))
                    verifyGraph(false)
                    val posted = db.snapshot()
                    assertEquals(payment, repo.confirmSettlement(command))
                    assertEquals(posted, db.snapshot())
                }
                val final = db.snapshot()
                repeat(2) { reopen(final) }
                report("receipt $boundary after retry ${final.digest()}")
                report("verified $token ${Process.myPid()} ${before.digest()}")
                return@roomTest
            }
            if (boundary.startsWith("carry-")) {
                val legacy = boundary.startsWith("carry-legacy-")
                val ledger = ledger()
                val reversed = boundary.endsWith("-reversed")
                if (reversed || boundary.endsWith("-commit")) {
                    val command = SettlementCommand(SettlementTarget.Person("ava"), OwedDirection.OWED_TO_ME,
                        55_050, 1, dateEpochDay = day + 2, nonce = UUID.fromString(token))
                    if (!resume) {
                        ledger.advance(legacy, mixed = true)
                        val receipt = repo.confirmSettlement(command).cashTransactionId!!
                        if (reversed) repo.deleteTransaction(receipt)
                        barrier(token, phase, db.snapshot())
                    }
                    val before = db.snapshot()
                    assertNotEquals(args.getString("test03pid")!!.toInt(), Process.myPid())
                    assertEquals(args.getString("test03digest"), before.digest())
                    if (reversed) {
                        try {
                            repo.confirmSettlement(command)
                            fail("Recreated a reversed carry settlement")
                        } catch (_: SettlementReversedException) {
                            ledger.money(110_000, 55_050)
                            ledger.row(5, 4_950, 0, OwedDirection.I_OWE)
                            assertEquals(4, db.settlementAllocations().getAll().size)
                        }
                    } else {
                        val prior = db.syncQueries().getTransactionBySyncId(command.syncId)!!
                        assertEquals(prior.id, repo.confirmSettlement(command).cashTransactionId)
                        ledger.money(165_050)
                        ledger.allocations(prior.id, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
                        ledger.row(5, 4_950, 4_950, OwedDirection.I_OWE)
                    }
                    assertEquals(before, ledger.mark("carry replay $boundary"))
                    repeat(2) { reopenIndex ->
                        reopen(before)
                        if (reversed) {
                            ledger.money(110_000, 55_050)
                            ledger.row(5, 4_950, 0, OwedDirection.I_OWE)
                            assertEquals(4, db.settlementAllocations().getAll().size)
                        } else {
                            val prior = db.syncQueries().getTransactionBySyncId(command.syncId)!!
                            ledger.money(165_050)
                            ledger.allocations(prior.id, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
                            ledger.row(5, 4_950, 4_950, OwedDirection.I_OWE)
                        }
                        report("carry-reopen $boundary #${reopenIndex + 1} ${before.digest()}")
                    }
                    report("verified $token ${Process.myPid()} ${before.digest()}")
                    return@roomTest
                }
                if (resume) {
                    assertNotEquals(args.getString("test03pid")!!.toInt(), Process.myPid())
                    assertEquals(args.getString("test03digest"), db.snapshot().digest())
                    val state = db.snapshot()
                    repeat(2) {
                        reopen(state)
                        ledger.money(110_000, 55_050)
                        val carry = ledger.row(5, 4_950, 0, OwedDirection.I_OWE)
                        assertEquals(legacy, carry.isSettlement)
                        assertEquals(1L, carry.sourceTransactionId ?: carry.linkedTransactionId)
                        assertEquals(1, db.transactions().getAll().size)
                        ledger.allocations(1, 1L to 400L, 2L to 4_650L, 3L to 10_000L, 4L to -10_000L)
                    }
                    report("verified $token ${Process.myPid()} ${state.digest()}")
                    return@roomTest
                }
                ledger.advance(legacy, mixed = true)
                val before = db.snapshot()
                val cash = boundary.endsWith("-cash")
                val target = if (cash) SyncTables.ACCOUNTS else SyncTables.SETTLEMENT_ALLOCATIONS
                onWrite { table ->
                    if (table == target) {
                        check(db.openHelper.writableDatabase.inTransaction())
                        assertEquals(165_050L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
                        assertEquals(if (cash) 0L else 1L,
                            db.scalar("SELECT count(*) FROM settlement_allocations WHERE settlementTransactionId=2"))
                        barrier(token, phase, before)
                    }
                }
                ledger.net(55_050)
                fail("Missed $target boundary")
            }
            if (resume) {
                assertNotEquals(args.getString("test03pid")!!.toInt(), Process.myPid())
                assertEquals(args.getString("test03digest"), db.snapshot().digest())
                oracle.post("dinner", Paise.sharedExpense(6_000, 2_000, 4_000))
            } else {
                collect(dinner())
            }
            oracle.post("receipt", Paise.settlement(2_000))
            val before = db.snapshot()
            if (phase == "interrupt") {
                verifyGraph(false)
                onWrite { table ->
                    if (table == SyncTables.ACCOUNTS) {
                        check(db.openHelper.writableDatabase.inTransaction())
                        assertEquals(5_300L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
                        assertEquals(10_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=2"))
                        barrier(token, phase, before)
                    }
                }
                repo.addTransaction(transfer())
                fail("Missed source debit")
            }
            val transferred = !resume || args.getString("test03boundary") == "commit"
            if (!resume) repo.addTransaction(transfer())
            if (transferred) oracle.post("transfer", Paise(bank = -700, cardDebt = -700))
            verifyGraph(transferred)
            val committed = db.snapshot()
            if (phase == "commit") barrier(token, phase, committed)
            repeat(2) {
                reopen(committed)
                verifyGraph(transferred)
            }
            report("verified $token ${Process.myPid()} ${committed.digest()}")
        }
    }

    private suspend fun RoomLab.verifyGraph(transferred: Boolean) {
        checkMoney()
        val rows = db.transactions().getAll()
        assertEquals(if (transferred) 3 else 2, rows.size)
        val source = rows.single { it.type == TransactionType.EXPENSE }
        val receipt = rows.single { it.type == TransactionType.INCOME }
        assertEquals(6_000L, source.amountPaise)
        assertEquals(2_000L, receipt.amountPaise)
        assertEquals(source.id, receipt.originalExpenseId)
        val owed = db.owed().getAll().single()
        assertEquals(source.id, owed.sourceTransactionId)
        assertEquals(2_000L, owed.repaidAmountPaise)
        val allocation = db.settlementAllocations().getAll().single()
        assertEquals(owed.id, allocation.owedId)
        assertEquals(receipt.id, allocation.settlementTransactionId)
        assertEquals(2_000L, allocation.appliedPaise)
        assertTrue(allocation.affectedAccountBalance)
        if (transferred) {
            val leg = rows.single { it.type == TransactionType.TRANSFER }
            assertEquals(700L, leg.amountPaise)
            assertEquals(1L, leg.accountId)
            assertEquals(2L, leg.destinationAccountId)
        }
    }

    private fun barrier(token: String, phase: String, expected: Snapshot): Nothing {
        report("$phase $token ${Process.myPid()} ${expected.digest()}")
        CountDownLatch(1).await(90, TimeUnit.SECONDS)
        error("External process kill not observed")
    }
}
