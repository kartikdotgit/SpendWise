package com.spendtrack.app.data.reliability

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.OwedDirection.OWED_TO_ME
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncMetadataEntity
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.sync.engine.SyncEngine
import com.spendtrack.app.sync.engine.SyncEnvironment
import com.spendtrack.app.sync.engine.SyncOrder
import com.spendtrack.app.sync.engine.SyncOutcome
import com.spendtrack.app.sync.remote.SyncRemoteDto
import com.spendtrack.app.sync.remote.SyncRemoteTransport
import com.spendtrack.app.sync.remote.UpsertAck
import com.spendtrack.app.testutil.Paise
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

    @Test fun settlementStopsAfterWalletMutationThenRetries() = roomTest {
        val owed = dinner()
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = day + 1)
        interrupt(SyncTables.ACCOUNTS, {
            assertEquals(2L, db.scalar("SELECT count(*) FROM transactions"))
            assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals(0L, db.scalar("SELECT count(*) FROM settlement_allocations"))
            assertEquals(4_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
        }) { repo.confirmSettlement(command) }
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))
        val id = repo.confirmSettlement(command).cashTransactionId!!
        oracle.post("A", Paise.settlement(2_000))
        checkMoney()
        ledger().allocations(id, owed to 2_000L)
        val committed = db.snapshot()
        reopen(committed)
        assertEquals(id, repo.confirmSettlement(command).cashTransactionId)
        assertEquals(committed, db.snapshot())
    }

    @Test fun settlementStopsAfterObligationAndRestoresSyncStateAndCommitsOnRetry() = roomTest {
        val owed = dinner()
        markGraphSynced(5_000L)
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = day + 1)
        interrupt(SyncTables.OWED, {
            assertEquals(2L, db.scalar("SELECT count(*) FROM transactions"))
            assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
            assertEquals("PENDING_UPDATE", db.textScalar("SELECT syncStatus FROM accounts WHERE id=1"))
            assertEquals(2_000L, db.scalar("SELECT appliedPaise FROM settlement_allocations WHERE owedId=$owed"))
            assertEquals("PENDING_CREATE", db.textScalar("SELECT syncStatus FROM settlement_allocations WHERE owedId=$owed"))
            assertEquals(2_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
            assertEquals(2_000L, db.scalar("SELECT repaidAmountPaise FROM owed WHERE id=$owed"))
            assertEquals("PENDING_UPDATE", db.textScalar("SELECT syncStatus FROM owed WHERE id=$owed"))
        }) { repo.confirmSettlement(command) }
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))
        assertEquals(SyncStatus.SYNCED, db.accounts().getById(1)!!.syncStatus)
        assertEquals(SyncStatus.SYNCED, db.owed().getById(owed)!!.syncStatus)
        assertTrue(db.settlementAllocations().getAll().isEmpty())

        val id = repo.confirmSettlement(command).cashTransactionId!!
        oracle.post("A", Paise.settlement(2_000))
        checkMoney()
        assertEquals(SyncStatus.PENDING_UPDATE, db.accounts().getById(1)!!.syncStatus)
        assertEquals(SyncStatus.PENDING_UPDATE, db.owed().getById(owed)!!.syncStatus)
        assertEquals(SyncStatus.PENDING_CREATE, db.settlementAllocations().getByTransactionId(id).single().syncStatus)
        ledger().allocations(id, owed to 2_000L)
        val committed = db.snapshot()
        reopen(committed)
        assertEquals(id, repo.confirmSettlement(command).cashTransactionId)
        assertEquals(committed, db.snapshot())
    }

    @Test fun settlementWithSyncMetadataWriteAbortsAndRestoresCompleteSnapshot() = roomTest {
        val owed = dinner()
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = day + 1)
        val before = db.snapshot()
        val reader = open()
        try {
            try {
                db.withTransaction<Unit> {
                    val result = repo.confirmSettlement(command)
                    assertNotNull(result.cashTransactionId)
                    db.syncMetadata().upsert(SyncMetadataEntity(SyncTables.OWED, 9_999L, 8_888L))
                    assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
                    assertEquals(2_000L, db.scalar("SELECT appliedPaise FROM settlement_allocations WHERE owedId=$owed"))
                    assertEquals(2_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
                    assertEquals(9_999L, db.syncMetadata().getByTable(SyncTables.OWED)?.lastServerUpdatedAt)
                    assertEquals(before, reader.snapshot())
                    throw Abort()
                }
                fail("Transaction swallowed abort after sync_metadata write")
            } catch (_: Abort) {
                assertEquals(before, reader.snapshot())
            }
        } finally {
            reader.close()
        }
        reopen(before)
        checkMoney()
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))
        assertNull(db.syncMetadata().getByTable(SyncTables.OWED))

        val id = repo.confirmSettlement(command).cashTransactionId!!
        oracle.post("A", Paise.settlement(2_000))
        checkMoney()
        ledger().allocations(id, owed to 2_000L)
        reopen(db.snapshot())
    }

    @Test fun settlementCancellationLeavesNoOrphanedAllocationsOrPhantomCash() = roomTest {
        val owed = dinner()
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = day + 1)
        val before = db.snapshot()
        val reader = open()
        try {
            coroutineScope {
                val job = async(Dispatchers.IO, start = CoroutineStart.LAZY) { repo.confirmSettlement(command) }
                onWrite { table ->
                    if (table == SyncTables.SETTLEMENT_ALLOCATIONS) {
                        check(db.openHelper.writableDatabase.inTransaction())
                        assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
                        assertEquals(2_000L, db.scalar("SELECT appliedPaise FROM settlement_allocations WHERE owedId=$owed"))
                        assertEquals(4_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
                        assertEquals(before, reader.snapshot())
                        job.cancel(CancellationException("TEST03 cancel after allocation"))
                    }
                }
                job.start()
                try {
                    job.await()
                    fail("Expected CancellationException to abort settlement")
                } catch (_: CancellationException) {
                    assertEquals(before, reader.snapshot())
                }
            }
        } finally {
            SyncCoordinatorProvider.reset()
            reader.close()
        }
        reopen(before)
        checkMoney()
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))

        // Also verify a direct CancellationException thrown after obligation mutation rolls back cleanly.
        val readerAfterCancel = open()
        try {
            onWrite { table ->
                if (table == SyncTables.OWED) {
                    check(db.openHelper.writableDatabase.inTransaction())
                    assertEquals(before, readerAfterCancel.snapshot())
                    throw CancellationException("TEST03 direct cancel after owed")
                }
            }
            try {
                repo.confirmSettlement(command)
                fail("Expected direct CancellationException to abort settlement")
            } catch (_: CancellationException) {
                assertEquals(before, readerAfterCancel.snapshot())
            }
        } finally {
            SyncCoordinatorProvider.reset()
            readerAfterCancel.close()
        }
        reopen(before)
        checkMoney()
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))

        val id = repo.confirmSettlement(command).cashTransactionId!!
        oracle.post("A", Paise.settlement(2_000))
        checkMoney()
        ledger().allocations(id, owed to 2_000L)
        reopen(db.snapshot())
    }

    @Test fun observersAndSyncEngineCannotObserveUncommittedSettlementState() = roomTest {
        val owed = dinner()
        markGraphSynced(5_000L)
        val before = db.snapshot()
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = day + 1)
        val reader = open()
        val allowCommit = AtomicBoolean(false)
        val violations = CopyOnWriteArrayList<String>()
        val dbAccountEmissions = CopyOnWriteArrayList<Long>()
        val dbOwedEmissions = CopyOnWriteArrayList<Long>()
        val dbAllocationEmissions = CopyOnWriteArrayList<Int>()
        val dbTxnEmissions = CopyOnWriteArrayList<Int>()
        val dbPendingEmissions = CopyOnWriteArrayList<Int>()
        val readerAccountEmissions = CopyOnWriteArrayList<Long>()
        val readerOwedEmissions = CopyOnWriteArrayList<Long>()
        val readerAllocationEmissions = CopyOnWriteArrayList<Int>()
        val readerTxnEmissions = CopyOnWriteArrayList<Int>()
        val readerPendingEmissions = CopyOnWriteArrayList<Int>()
        val dbInitialReady = CountDownLatch(5)
        val readerInitialReady = CountDownLatch(5)
        val committedReady = CountDownLatch(5)
        val pushed = CopyOnWriteArrayList<Pair<String, Int>>()
        val transport = object : SyncRemoteTransport {
            override suspend fun pullPage(table: String, afterServerUpdatedAt: Long, afterSyncId: String?, limit: Int) =
                emptyList<SyncRemoteDto>()
            override suspend fun upsertBatch(table: String, rows: List<SyncRemoteDto>): List<UpsertAck> {
                pushed += table to rows.size
                return rows.map { UpsertAck(it.syncId, 6_000L) }
            }
            override suspend fun refreshSession(): Boolean = true
        }
        val env = object : SyncEnvironment {
            override fun isCloudSyncEnabled(): Boolean = true
            override fun isSupabaseConfigured(): Boolean = true
            override fun getLastSyncedUserId(): String = "user-1"
            override suspend fun getActiveUserId(): String = "user-1"
        }

        try {
            coroutineScope {
                // Establish writer-DB Flow observers and await trigger initialization before opening reader observers
                // so two independent Room instances never contend on BEGIN IMMEDIATE trigger setup simultaneously.
                val dbCollectors = listOf(
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.accounts().observeAll().collect { rows ->
                            val bank = rows.first { it.id == 1L }.balancePaise
                            dbAccountEmissions += bank
                            if (!allowCommit.get() && bank != 4_000L) violations += "db.accounts=$bank"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && bank == 6_000L) { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.owed().observeAll().collect { rows ->
                            val left = rows.single { it.id == owed }.amountPaise
                            dbOwedEmissions += left
                            if (!allowCommit.get() && left != 4_000L) violations += "db.owed=$left"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && left == 2_000L) { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.settlementAllocations().observeAll().collect { rows ->
                            dbAllocationEmissions += rows.size
                            if (!allowCommit.get() && rows.isNotEmpty()) violations += "db.allocs=${rows.size}"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && rows.size == 1) { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.transactions().observeAll().collect { rows ->
                            dbTxnEmissions += rows.size
                            if (!allowCommit.get() && rows.size != 1) violations += "db.txns=${rows.size}"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && rows.size == 2) { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.syncQueries().observePendingCount().collect { count ->
                            dbPendingEmissions += count
                            if (!allowCommit.get() && count != 0) violations += "db.pending=$count"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && count == 4) { done = true; committedReady.countDown() }
                        }
                    },
                )
                var readerCollectors: List<kotlinx.coroutines.Job> = emptyList()
                try {
                    check(dbInitialReady.await(15, TimeUnit.SECONDS)) { "Initial db observer emissions timed out" }
                    assertEquals(listOf(4_000L), dbAccountEmissions.toList())
                    assertEquals(listOf(4_000L), dbOwedEmissions.toList())
                    assertEquals(listOf(0), dbAllocationEmissions.toList())
                    assertEquals(listOf(1), dbTxnEmissions.toList())
                    assertEquals(listOf(0), dbPendingEmissions.toList())

                    // Establish reader-DB Flow observers and keep them active so reader Flow reads at the mid-tx
                    // barrier reuse already-synced invalidation triggers instead of calling syncTriggers() (BEGIN IMMEDIATE).
                    readerCollectors = listOf(
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.accounts().observeAll().collect { rows ->
                                val bank = rows.first { it.id == 1L }.balancePaise
                                readerAccountEmissions += bank
                                if (!allowCommit.get() && bank != 4_000L) violations += "reader.accounts=$bank"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.owed().observeAll().collect { rows ->
                                val left = rows.single { it.id == owed }.amountPaise
                                readerOwedEmissions += left
                                if (!allowCommit.get() && left != 4_000L) violations += "reader.owed=$left"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.settlementAllocations().observeAll().collect { rows ->
                                readerAllocationEmissions += rows.size
                                if (!allowCommit.get() && rows.isNotEmpty()) violations += "reader.allocs=${rows.size}"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.transactions().observeAll().collect { rows ->
                                readerTxnEmissions += rows.size
                                if (!allowCommit.get() && rows.size != 1) violations += "reader.txns=${rows.size}"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.syncQueries().observePendingCount().collect { count ->
                                readerPendingEmissions += count
                                if (!allowCommit.get() && count != 0) violations += "reader.pending=$count"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                    )
                    check(readerInitialReady.await(15, TimeUnit.SECONDS)) { "Initial reader observer emissions timed out" }
                    assertEquals(listOf(4_000L), readerAccountEmissions.toList())
                    assertEquals(listOf(4_000L), readerOwedEmissions.toList())
                    assertEquals(listOf(0), readerAllocationEmissions.toList())
                    assertEquals(listOf(1), readerTxnEmissions.toList())
                    assertEquals(listOf(0), readerPendingEmissions.toList())

                    val reachedOwed = CountDownLatch(1)
                    val releaseAbort = CountDownLatch(1)
                    onWrite { table ->
                        if (table == SyncTables.OWED) {
                            check(db.openHelper.writableDatabase.inTransaction())
                            assertEquals(6_000L, db.scalar("SELECT balancePaise FROM accounts WHERE id=1"))
                            assertEquals(2_000L, db.scalar("SELECT appliedPaise FROM settlement_allocations WHERE owedId=$owed"))
                            assertEquals(2_000L, db.scalar("SELECT amountPaise FROM owed WHERE id=$owed"))
                            reachedOwed.countDown()
                            check(releaseAbort.await(15, TimeUnit.SECONDS)) { "Barrier release timed out" }
                            throw Abort()
                        }
                    }
                    val aborted = async(Dispatchers.IO) {
                        try {
                            repo.confirmSettlement(command)
                            fail("Expected abort at OWED boundary")
                        } catch (_: Abort) {
                        }
                    }
                    check(reachedOwed.await(15, TimeUnit.SECONDS)) { "Did not reach OWED boundary" }
                    assertEquals(before, reader.snapshot())
                    assertEquals(4_000L, reader.accounts().observeAll().first().first { it.id == 1L }.balancePaise)
                    assertEquals(4_000L, reader.owed().observeAll().first().single { it.id == owed }.amountPaise)
                    assertTrue(reader.settlementAllocations().observeAll().first().isEmpty())
                    assertEquals(1, reader.transactions().observeAll().first().size)
                    assertTrue(reader.syncQueries().getDirtyTransactions().isEmpty())
                    assertTrue(reader.syncQueries().getDirtyAccounts().isEmpty())
                    assertTrue(reader.syncQueries().getDirtyOwed().isEmpty())
                    assertTrue(reader.syncQueries().getDirtySettlementAllocations().isEmpty())
                    assertNull(reader.syncQueries().getTransactionBySyncId(command.syncId))
                    assertEquals(0, reader.syncQueries().observePendingCount().first())
                    assertTrue("Observer saw uncommitted state: $violations", violations.isEmpty())

                    releaseAbort.countDown()
                    aborted.await()
                    SyncCoordinatorProvider.reset()

                    assertEquals(before, reader.snapshot())
                    assertEquals(before, db.snapshot())
                    checkMoney()
                    assertTrue(db.settlementAllocations().getAll().isEmpty())
                    assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))
                    assertTrue(dbAccountEmissions.all { it == 4_000L })
                    assertTrue(dbOwedEmissions.all { it == 4_000L })
                    assertTrue(dbAllocationEmissions.all { it == 0 })
                    assertTrue(dbTxnEmissions.all { it == 1 })
                    assertTrue(dbPendingEmissions.all { it == 0 })
                    assertTrue("Observer saw uncommitted state on rollback: $violations", violations.isEmpty())
                    val rollbackSync = SyncEngine(reader, transport, env).syncNow()
                    assertTrue(rollbackSync is SyncOutcome.Success)
                    assertTrue("Sync published uncommitted rows after rollback: $pushed", pushed.isEmpty())

                    allowCommit.set(true)
                    val id = repo.confirmSettlement(command).cashTransactionId!!
                    oracle.post("A", Paise.settlement(2_000))
                    checkMoney()
                    ledger().allocations(id, owed to 2_000L)
                    val committed = db.snapshot()
                    assertEquals(id, repo.confirmSettlement(command).cashTransactionId)
                    assertEquals(committed, db.snapshot())
                    check(committedReady.await(15, TimeUnit.SECONDS)) { "Committed observer emissions timed out" }
                    assertEquals(6_000L, dbAccountEmissions.last())
                    assertEquals(2_000L, dbOwedEmissions.last())
                    assertEquals(1, dbAllocationEmissions.last())
                    assertEquals(2, dbTxnEmissions.last())
                    assertEquals(4, dbPendingEmissions.last())
                    assertEquals(committed, reader.snapshot())
                    assertEquals(6_000L, reader.accounts().observeAll().first().first { it.id == 1L }.balancePaise)
                    assertEquals(2_000L, reader.owed().observeAll().first().single { it.id == owed }.amountPaise)
                    assertEquals(1, reader.settlementAllocations().observeAll().first().size)
                    assertEquals(2, reader.transactions().observeAll().first().size)
                    assertEquals(4, reader.syncQueries().observePendingCount().first())
                    assertTrue("Unexpected observer violations: $violations", violations.isEmpty())

                    val commitSync = SyncEngine(reader, transport, env).syncNow()
                    assertTrue(commitSync is SyncOutcome.Success)
                    assertEquals(4, pushed.size)
                    assertEquals(
                        mapOf(
                            SyncTables.ACCOUNTS to 1,
                            SyncTables.TRANSACTIONS to 1,
                            SyncTables.OWED to 1,
                            SyncTables.SETTLEMENT_ALLOCATIONS to 1,
                        ),
                        pushed.toMap(),
                    )
                    assertEquals(0, reader.syncQueries().observePendingCount().first())
                } finally {
                    readerCollectors.forEach { it.cancel() }
                    dbCollectors.forEach { it.cancel() }
                }
            }
        } finally {
            SyncCoordinatorProvider.reset()
            reader.close()
        }
    }

    @Test fun ir04_renameAbortCancellationAndObserverIsolation() = roomTest {
        val owed = dinner()
        val receiptId = repo.confirmSettlement(
            SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 1_000, 1, dateEpochDay = day + 1)
        ).cashTransactionId!!
        oracle.post("receipt", Paise.settlement(1_000))
        checkMoney()
        markGraphSynced(5_000L)
        val personId = db.people().getByNormalizedName("ava")!!.id
        val before = db.snapshot()
        val reader = open()

        val allowCommit = AtomicBoolean(false)
        val violations = CopyOnWriteArrayList<String>()
        val dbPeopleEmissions = CopyOnWriteArrayList<String>()
        val dbOwedEmissions = CopyOnWriteArrayList<String>()
        val dbAllocationEmissions = CopyOnWriteArrayList<String>()
        val dbTxnEmissions = CopyOnWriteArrayList<String>()
        val dbPendingEmissions = CopyOnWriteArrayList<Int>()
        val readerPeopleEmissions = CopyOnWriteArrayList<String>()
        val readerOwedEmissions = CopyOnWriteArrayList<String>()
        val readerAllocationEmissions = CopyOnWriteArrayList<String>()
        val readerTxnEmissions = CopyOnWriteArrayList<String>()
        val readerPendingEmissions = CopyOnWriteArrayList<Int>()
        val dbInitialReady = CountDownLatch(5)
        val readerInitialReady = CountDownLatch(5)
        val committedReady = CountDownLatch(5)
        val pushed = CopyOnWriteArrayList<Pair<String, Int>>()
        val transport = object : SyncRemoteTransport {
            override suspend fun pullPage(table: String, afterServerUpdatedAt: Long, afterSyncId: String?, limit: Int) =
                emptyList<SyncRemoteDto>()
            override suspend fun upsertBatch(table: String, rows: List<SyncRemoteDto>): List<UpsertAck> {
                pushed += table to rows.size
                return rows.map { UpsertAck(it.syncId, 6_000L) }
            }
            override suspend fun refreshSession(): Boolean = true
        }
        val env = object : SyncEnvironment {
            override fun isCloudSyncEnabled(): Boolean = true
            override fun isSupabaseConfigured(): Boolean = true
            override fun getLastSyncedUserId(): String = "user-1"
            override suspend fun getActiveUserId(): String = "user-1"
        }

        try {
            coroutineScope {
                val dbCollectors = listOf(
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.people().observeAll().collect { rows ->
                            val name = rows.single { it.id == personId }.name
                            dbPeopleEmissions += name
                            if (!allowCommit.get() && name != "Ava") violations += "db.people=$name"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && name == "Bea") { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.owed().observeAll().collect { rows ->
                            val name = rows.single { it.id == owed }.personName
                            dbOwedEmissions += name
                            if (!allowCommit.get() && name != "Ava") violations += "db.owed=$name"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && name == "Bea") { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.settlementAllocations().observeAll().collect { rows ->
                            val name = rows.single().personName
                            dbAllocationEmissions += name
                            if (!allowCommit.get() && name != "Ava") violations += "db.alloc=$name"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && name == "Bea") { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.transactions().observeAll().collect { rows ->
                            val shared = rows.first { it.id == 1L }.sharedWith.orEmpty()
                            dbTxnEmissions += shared
                            if (!allowCommit.get() && shared != "Ava") violations += "db.tx=$shared"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && shared == "Bea") { done = true; committedReady.countDown() }
                        }
                    },
                    launch(Dispatchers.IO) {
                        var seeded = false
                        var done = false
                        db.syncQueries().observePendingCount().collect { count ->
                            dbPendingEmissions += count
                            if (!allowCommit.get() && count != 0) violations += "db.pending=$count"
                            if (!seeded) { seeded = true; dbInitialReady.countDown() }
                            if (!done && allowCommit.get() && count == 4) { done = true; committedReady.countDown() }
                        }
                    },
                )
                var readerCollectors: List<kotlinx.coroutines.Job> = emptyList()
                try {
                    check(dbInitialReady.await(15, TimeUnit.SECONDS)) { "Initial db observer emissions timed out" }
                    assertEquals(listOf("Ava"), dbPeopleEmissions.toList())
                    assertEquals(listOf("Ava"), dbOwedEmissions.toList())
                    assertEquals(listOf("Ava"), dbAllocationEmissions.toList())
                    assertEquals(listOf("Ava"), dbTxnEmissions.toList())
                    assertEquals(listOf(0), dbPendingEmissions.toList())

                    readerCollectors = listOf(
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.people().observeAll().collect { rows ->
                                val name = rows.single { it.id == personId }.name
                                readerPeopleEmissions += name
                                if (!allowCommit.get() && name != "Ava") violations += "reader.people=$name"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.owed().observeAll().collect { rows ->
                                val name = rows.single { it.id == owed }.personName
                                readerOwedEmissions += name
                                if (!allowCommit.get() && name != "Ava") violations += "reader.owed=$name"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.settlementAllocations().observeAll().collect { rows ->
                                val name = rows.single().personName
                                readerAllocationEmissions += name
                                if (!allowCommit.get() && name != "Ava") violations += "reader.alloc=$name"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.transactions().observeAll().collect { rows ->
                                val shared = rows.first { it.id == 1L }.sharedWith.orEmpty()
                                readerTxnEmissions += shared
                                if (!allowCommit.get() && shared != "Ava") violations += "reader.tx=$shared"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                        launch(Dispatchers.IO) {
                            var seeded = false
                            reader.syncQueries().observePendingCount().collect { count ->
                                readerPendingEmissions += count
                                if (!allowCommit.get() && count != 0) violations += "reader.pending=$count"
                                if (!seeded) { seeded = true; readerInitialReady.countDown() }
                            }
                        },
                    )
                    check(readerInitialReady.await(15, TimeUnit.SECONDS)) { "Initial reader observer emissions timed out" }
                    assertEquals(listOf("Ava"), readerPeopleEmissions.toList())
                    assertEquals(listOf("Ava"), readerOwedEmissions.toList())
                    assertEquals(listOf("Ava"), readerAllocationEmissions.toList())
                    assertEquals(listOf("Ava"), readerTxnEmissions.toList())
                    assertEquals(listOf(0), readerPendingEmissions.toList())

                    val abortActive = AtomicBoolean(true)
                    val cancelActive = AtomicBoolean(false)
                    val abortHookCount = java.util.concurrent.atomic.AtomicInteger(0)
                    val cancelHookCount = java.util.concurrent.atomic.AtomicInteger(0)
                    var expectedCancelReaderSnapshot = before
                    val reachedAllocations = CountDownLatch(1)
                    val releaseAbort = CountDownLatch(1)
                    fun installRenameHook() {
                        onWrite { table ->
                            if (abortActive.get() && table == SyncTables.SETTLEMENT_ALLOCATIONS) {
                                check(db.openHelper.writableDatabase.inTransaction())
                                assertEquals("Bea", db.textScalar("SELECT sharedWith FROM transactions WHERE id=1"))
                                assertEquals("Bea", db.textScalar("SELECT personName FROM owed WHERE id=$owed"))
                                assertEquals("Bea", db.textScalar("SELECT personName FROM settlement_allocations WHERE owedId=$owed"))
                                abortHookCount.incrementAndGet()
                                reachedAllocations.countDown()
                                check(releaseAbort.await(15, TimeUnit.SECONDS)) { "Rename abort barrier timed out" }
                                throw Abort()
                            }
                            if (cancelActive.get() && table == SyncTables.PEOPLE) {
                                check(db.openHelper.writableDatabase.inTransaction())
                                assertEquals("Bea", db.textScalar("SELECT name FROM people WHERE id=$personId"))
                                assertSnapshotEquals("cancel.barrier.reader", expectedCancelReaderSnapshot, reader.snapshot())
                                cancelHookCount.incrementAndGet()
                                throw CancellationException("TEST03 direct rename cancel after people")
                            }
                        }
                    }
                    installRenameHook()
                    val aborted = async(Dispatchers.IO) {
                        try {
                            repo.renamePerson(personId, "Bea")
                            fail("Expected abort at SETTLEMENT_ALLOCATIONS boundary")
                        } catch (_: Abort) {
                        }
                    }
                    check(reachedAllocations.await(15, TimeUnit.SECONDS)) { "Did not reach SETTLEMENT_ALLOCATIONS boundary" }
                    assertEquals(1, abortHookCount.get())
                    assertSnapshotEquals("abort.barrier.reader", before, reader.snapshot())
                    assertEquals("Ava", reader.people().observeAll().first().single { it.id == personId }.name)
                    assertEquals("Ava", reader.owed().observeAll().first().single { it.id == owed }.personName)
                    assertEquals("Ava", reader.settlementAllocations().observeAll().first().single().personName)
                    assertEquals("Ava", reader.transactions().observeAll().first().first { it.id == 1L }.sharedWith)
                    assertTrue(reader.syncQueries().getDirtyPeople().isEmpty())
                    assertTrue(reader.syncQueries().getDirtyOwed().isEmpty())
                    assertTrue(reader.syncQueries().getDirtySettlementAllocations().isEmpty())
                    assertTrue(reader.syncQueries().getDirtyTransactions().isEmpty())
                    assertEquals(0, reader.syncQueries().observePendingCount().first())
                    assertTrue("Observer saw uncommitted rename state: $violations", violations.isEmpty())

                    releaseAbort.countDown()
                    aborted.await()
                    abortActive.set(false)
                    SyncCoordinatorProvider.reset()

                    assertSnapshotEquals("abort.post.reader", before, reader.snapshot())
                    assertSnapshotEquals("abort.post.db", before, db.snapshot())
                    assertEquals(0, db.syncQueries().observePendingCount().first())
                    assertTrue(dbPeopleEmissions.all { it == "Ava" })
                    assertTrue(dbOwedEmissions.all { it == "Ava" })
                    assertTrue(dbAllocationEmissions.all { it == "Ava" })
                    assertTrue(dbTxnEmissions.all { it == "Ava" })
                    assertTrue(dbPendingEmissions.all { it == 0 })
                    assertTrue("Observer saw uncommitted state after rename abort: $violations", violations.isEmpty())

                    val preAbortSyncMeta = reader.syncMetadata().getAll().associateBy { it.tableName }
                    assertTrue(SyncEngine(reader, transport, env).syncNow() is SyncOutcome.Success)
                    assertTrue("Sync published uncommitted rename rows after abort: $pushed", pushed.isEmpty())
                    val postAbortSyncMeta = reader.syncMetadata().getAll().associateBy { it.tableName }
                    assertCleanSyncMetadataDelta(
                        label = "abort.postsync",
                        preMeta = preAbortSyncMeta,
                        postMeta = postAbortSyncMeta,
                        expectGlobalCreated = true,
                    )
                    assertSnapshotEquals(
                        "abort.postsync.reader",
                        before,
                        reader.snapshot(),
                        excludedTables = setOf("sync_metadata"),
                    )
                    assertSnapshotEquals(
                        "abort.postsync.db",
                        before,
                        db.snapshot(),
                        excludedTables = setOf("sync_metadata"),
                    )

                    val preCancelSnapshot = db.snapshot()
                    assertSnapshotEquals("cancel.pre.reader", preCancelSnapshot, reader.snapshot())
                    expectedCancelReaderSnapshot = preCancelSnapshot
                    cancelActive.set(true)
                    // Re-attach the injector after the abort phase's reset() so cancellation reaches PEOPLE inside the active transaction.
                    installRenameHook()
                    try {
                        repo.renamePerson(personId, "Bea")
                        fail("Expected CancellationException at PEOPLE boundary")
                    } catch (_: CancellationException) {
                    }
                    cancelActive.set(false)
                    SyncCoordinatorProvider.reset()
                    assertEquals("Cancellation injector must fire exactly once at PEOPLE barrier", 1, cancelHookCount.get())

                    assertSnapshotEquals("cancel.post.reader", preCancelSnapshot, reader.snapshot())
                    assertSnapshotEquals("cancel.post.db", preCancelSnapshot, db.snapshot())
                    assertTrue(reader.syncQueries().getDirtyPeople().isEmpty())
                    assertTrue(reader.syncQueries().getDirtyOwed().isEmpty())
                    assertTrue(reader.syncQueries().getDirtySettlementAllocations().isEmpty())
                    assertTrue(reader.syncQueries().getDirtyTransactions().isEmpty())
                    assertEquals(0, reader.syncQueries().observePendingCount().first())
                    assertEquals(0, db.syncQueries().observePendingCount().first())
                    assertTrue("Observer saw uncommitted state after rename cancel: $violations", violations.isEmpty())

                    val preCancelSyncMeta = reader.syncMetadata().getAll().associateBy { it.tableName }
                    assertTrue(SyncEngine(reader, transport, env).syncNow() is SyncOutcome.Success)
                    assertTrue("Sync published uncommitted rename rows after cancel: $pushed", pushed.isEmpty())
                    val postCancelSyncMeta = reader.syncMetadata().getAll().associateBy { it.tableName }
                    assertCleanSyncMetadataDelta(
                        label = "cancel.postsync",
                        preMeta = preCancelSyncMeta,
                        postMeta = postCancelSyncMeta,
                        expectGlobalCreated = false,
                    )
                    assertSnapshotEquals(
                        "cancel.postsync.reader",
                        preCancelSnapshot,
                        reader.snapshot(),
                        excludedTables = setOf("sync_metadata"),
                    )
                    assertSnapshotEquals(
                        "cancel.postsync.db",
                        preCancelSnapshot,
                        db.snapshot(),
                        excludedTables = setOf("sync_metadata"),
                    )
                    val postCancelSnapshot = db.snapshot()
                    val freshHandle = open()
                    try {
                        assertSnapshotEquals("cancel.restart.handle", postCancelSnapshot, freshHandle.snapshot())
                    } finally {
                        freshHandle.close()
                    }

                    allowCommit.set(true)
                    repo.renamePerson(personId, "Bea")
                    val committed = db.snapshot()
                    check(committedReady.await(15, TimeUnit.SECONDS)) { "Committed rename observer emissions timed out" }
                    assertEquals("Bea", dbPeopleEmissions.last())
                    assertEquals("Bea", dbOwedEmissions.last())
                    assertEquals("Bea", dbAllocationEmissions.last())
                    assertEquals("Bea", dbTxnEmissions.last())
                    assertEquals(4, dbPendingEmissions.last())
                    assertEquals(committed, reader.snapshot())
                    assertTrue("Unexpected observer violations on rename commit: $violations", violations.isEmpty())

                    val syncOutcome = SyncEngine(reader, transport, env).syncNow()
                    assertTrue(syncOutcome is SyncOutcome.Success)
                    assertEquals(
                        mapOf(
                            SyncTables.TRANSACTIONS to 1,
                            SyncTables.OWED to 1,
                            SyncTables.SETTLEMENT_ALLOCATIONS to 1,
                            SyncTables.PEOPLE to 1,
                        ),
                        pushed.toMap(),
                    )
                    assertEquals(0, reader.syncQueries().observePendingCount().first())
                } finally {
                    readerCollectors.forEach { it.cancel() }
                    dbCollectors.forEach { it.cancel() }
                }
            }
        } finally {
            SyncCoordinatorProvider.reset()
            reader.close()
        }

        reopen(db.snapshot())
        repo.updateTransaction(db.transactions().getById(receiptId)!!.copy(amountPaise = 1_500L))
        oracle.post("editReceipt", Paise.settlement(500))
        checkMoney()
        ledger().allocations(receiptId, owed to 1_500L, name = "Bea")
        assertEquals("Bea", db.settlementAllocations().getByTransactionId(receiptId).single().personName)
        reopen(db.snapshot())
    }

    @Test fun ir04_renameCancellationNegativeControl_detectsDisconnectedInjector() = roomTest {
        dinner()
        val personId = db.people().getByNormalizedName("ava")!!.id
        val before = db.snapshot()
        val hookFired = AtomicBoolean(false)
        // Install then intentionally disconnect to prove the guard detects a dropped injector.
        onWrite { table ->
            if (table == SyncTables.PEOPLE) {
                hookFired.set(true)
                throw CancellationException("Should not fire once reset")
            }
        }
        SyncCoordinatorProvider.reset()
        repo.renamePerson(personId, "Bea")
        assertFalse("Disconnected injector must not claim to have fired", hookFired.get())
        assertEquals("Bea", db.people().getById(personId)!!.name)
        assertNotEquals(before.digest(), db.snapshot().digest())
    }

    @Test fun snapshotDiff_reportsExactRowFieldAndShapeMismatch() {
        val base = Snapshot(mapOf("t" to """[["id","value"],[1,"1",1,"4"],[1,"2",1,"5"]]"""))
        val row1ValueChanged = Snapshot(mapOf("t" to """[["id","value"],[1,"1",1,"4"],[1,"2",1,"6"]]"""))
        val diff = findFirstSnapshotDifference(base, row1ValueChanged)!!
        assertEquals("t", diff.table)
        assertEquals(1, diff.rowIndex)
        assertEquals("value", diff.field)

        val row1ShapeChanged = Snapshot(mapOf("t" to """[["id","value"],[1,"1",1,"4"],[1,"2"]]"""))
        val shapeDiff = findFirstSnapshotDifference(base, row1ShapeChanged)!!
        assertEquals("t", shapeDiff.table)
        assertEquals(1, shapeDiff.rowIndex)
        assertEquals("<row_shape_mismatch>", shapeDiff.field)
    }

    private fun assertCleanSyncMetadataDelta(
        label: String,
        preMeta: Map<String, SyncMetadataEntity>,
        postMeta: Map<String, SyncMetadataEntity>,
        expectGlobalCreated: Boolean,
    ) {
        if (expectGlobalCreated) {
            assertNull("$label: __global__ already existed before sync", preMeta["__global__"])
        } else {
            assertNotNull("$label: __global__ missing before sync", preMeta["__global__"])
        }
        assertEquals(preMeta.keys + "__global__", postMeta.keys)
        for (table in SyncOrder.TABLES) {
            assertEquals("$label: sync_metadata mutated for table $table", preMeta[table], postMeta[table])
        }
        val global = requireNotNull(postMeta["__global__"]) { "$label: missing __global__ after sync" }
        val prevGlobalTs = preMeta["__global__"]?.lastSyncedAtEpochMs ?: 0L
        assertTrue(
            "$label: __global__ timestamp did not advance monotonically ($prevGlobalTs -> ${global.lastSyncedAtEpochMs})",
            (global.lastSyncedAtEpochMs ?: 0L) > 0L && (global.lastSyncedAtEpochMs ?: 0L) >= prevGlobalTs,
        )
        assertEquals(0L, global.lastServerUpdatedAt)
        assertNull("$label: unexpected __global__ error=${global.lastError}", global.lastError)
    }

    private suspend fun RoomLab.markGraphSynced(serverTs: Long) = db.withTransaction {
        db.accounts().getAll().forEach {
            db.accounts().update(it.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverTs))
        }
        db.categories().getAll().forEach {
            db.categories().update(it.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverTs))
        }
        db.transactions().getAll().forEach {
            db.transactions().update(it.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverTs))
        }
        db.owed().getAll().forEach {
            db.owed().update(it.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverTs))
        }
        db.settlementAllocations().getAll().forEach {
            db.settlementAllocations().update(it.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverTs))
        }
        db.people().observeAll().first().forEach {
            db.people().update(it.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverTs))
        }
        for (table in SyncOrder.TABLES) {
            db.syncMetadata().upsert(
                SyncMetadataEntity(tableName = table, lastServerUpdatedAt = serverTs, lastSyncedAtEpochMs = serverTs)
            )
        }
    }
}

private fun com.spendtrack.app.data.local.SpendTrackDatabase.textScalar(sql: String): String =
    openHelper.readableDatabase.query(sql).use { check(it.moveToFirst()); it.getString(0) }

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
