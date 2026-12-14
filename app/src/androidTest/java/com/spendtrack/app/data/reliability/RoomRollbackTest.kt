package com.spendtrack.app.data.reliability

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.Paise
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomRollbackTest {

    @Test fun roomControlAbortsAfterMetadata() = roomTest {
        val before = db.snapshot()
        try {
            db.withTransaction<Unit> {
                db.syncMetadata().clear()
                assertTrue(db.syncMetadata().getAll().isEmpty())
                throw Abort()
            }
            fail("Room swallowed abort")
        } catch (_: Abort) {
            reopen(before)
        }
    }

    @Test fun transferStopsBetweenLegs() = roomTest {
        interrupt(SyncTables.ACCOUNTS, {
            assertEquals(1L, db.scalar("SELECT count(*) FROM transactions"))
            assertEquals(9_300L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(10_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=2"))
        }) { repo.addTransaction(transfer()) }
    }

    @Test fun sharedExpenseStopsBeforeObligation() = roomTest {
        val tx = expense(6_000).copy(isShared = true, mySharePaise = 2_000, sharedWith = "Ava")
        interrupt(SyncTables.ACCOUNTS, {
            assertEquals(4_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(0L, db.scalar("SELECT count(*) FROM owed"))
        }) { repo.addTransaction(tx) }
    }

    @Test fun settlementStopsAfterAllocation() = roomTest {
        val owed = dinner()
        interrupt(SyncTables.SETTLEMENT_ALLOCATIONS, {
            assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(2_000L, db.scalar("SELECT appliedPaise FROM settlement_allocations WHERE owedId=$owed"))
            assertEquals(4_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
        }) { collect(owed) }
    }

    @Test fun ir03_excludedLinkRollbackAndRetryAcrossReopen() = roomTest {
        val owed = dinner()
        val id = repo.addTransaction(expense(1_000).copy(
            categoryId = 0, type = com.spendtrack.app.data.local.TransactionType.INCOME,
            isExcludedFromCalculations = true, dateEpochDay = day + 1))
        val original = db.transactions().getById(id)!!
        val person = db.people().getByNormalizedName("ava")!!.id
        interrupt(SyncTables.TRANSACTIONS, {
            assertEquals(4_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(3_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
            assertEquals(0L, db.scalar("SELECT affectedAccountBalance FROM settlement_allocations"))
            assertEquals(0L, db.scalar("SELECT affectsWalletBalance FROM transactions WHERE id=$id"))
        }) { repo.linkTransactionToSettlement(id, person) }
        assertEquals(original, db.transactions().getById(id))
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        val link = repo.linkTransactionToSettlement(id, person)
        oracle.post("non-cash", Paise.settlement(0, 1_000))
        checkMoney()
        val linked = db.snapshot()
        reopen(linked)
        assertEquals(link, repo.linkTransactionToSettlement(id, person))
        assertEquals(linked, db.snapshot())
        assertEquals(original.syncId, db.transactions().getById(id)!!.syncId)
        ledger().allocations(id, owed to 1_000L, wallet = false)
        interrupt(SyncTables.SETTLEMENT_ALLOCATIONS, {
            assertEquals(0L, db.scalar("SELECT count(*) FROM settlement_allocations"))
            assertEquals(4_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
        }) { repo.deleteTransaction(id) }
        repo.deleteTransaction(id)
        oracle.reverse("non-cash")
        checkMoney()
        reopen(db.snapshot())
        ledger().inverseAgain(id)
    }

    @Test fun reversalStopsAfterDeletingReceiptBeforeWalletInverse() = roomTest {
        val owed = dinner()
        val id = collect(owed)
        oracle.post("receipt", Paise.settlement(2_000))
        interrupt(SyncTables.TRANSACTIONS, {
            assertEquals(0L, db.scalar("SELECT count(*) FROM transactions WHERE id=$id"))
            assertEquals(0L, db.scalar("SELECT count(*) FROM settlement_allocations"))
            assertEquals(4_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
            assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
        }) { repo.deleteTransaction(id) }
    }

    @Test fun replacementStopsAfterClearAndAccountInsert() = roomTest {
        collect(dinner())
        oracle.post("receipt", Paise.settlement(2_000))
        val backup = BackupRepository(db)
        val payload = JSONObject(backup.export())
        val accounts = payload.getJSONArray("accounts")
        for (index in 0 until accounts.length()) accounts.getJSONObject(index).put("name", "Replacement")
        val before = db.snapshot()
        db.openHelper.writableDatabase.execSQL("""
            CREATE TEMP TRIGGER interrupt_restore BEFORE INSERT ON transactions
            WHEN (SELECT count(*) FROM accounts WHERE name='Replacement')=2
                AND NOT EXISTS (SELECT 1 FROM sync_metadata)
                AND NOT EXISTS (SELECT 1 FROM owed)
                AND NOT EXISTS (SELECT 1 FROM settlement_allocations)
            BEGIN SELECT RAISE(ABORT, 'TEST03 replacement interrupted'); END
        """.trimIndent())
        try {
            backup.restore(payload.toString())
            fail("Replacement completed despite insert fault")
        } catch (failure: SQLiteConstraintException) {
            assertTrue(failure.toString(), failure.message.orEmpty().contains("TEST03 replacement interrupted"))
        }
        reopen(before)
        checkMoney()
    }
}

private class Abort : RuntimeException()

// Do not wrap the commands below in an outer transaction. Each must own its rollback.
internal suspend fun RoomLab.interrupt(
    target: String,
    verifyBoundary: () -> Unit,
    verifyRollback: suspend () -> Unit = { checkMoney() },
    command: suspend () -> Unit,
) {
    val before = db.snapshot()
    val reader = open()
    try {
        onWrite { table ->
            if (table == target) {
                check(db.openHelper.writableDatabase.inTransaction())
                verifyBoundary()
                assertEquals(before, reader.snapshot())
                report("abort after $target, isolated reader ${before.digest()}")
                throw Abort()
            }
        }
        try {
            command()
            fail("Missing abort at $target")
        } catch (_: Abort) {
            assertEquals(before, reader.snapshot())
        }
    } finally {
        SyncCoordinatorProvider.reset()
        reader.close()
    }
    reopen(before)
    verifyRollback()
}
