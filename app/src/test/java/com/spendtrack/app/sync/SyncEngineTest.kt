package com.spendtrack.app.sync

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.engine.SyncEngine
import com.spendtrack.app.sync.engine.SyncOutcome
import com.spendtrack.app.sync.engine.SyncRuntimeStatus
import com.spendtrack.app.sync.remote.*
import com.spendtrack.app.testutil.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SyncEngineTest {

    private lateinit var db: FakeSpendTrackDatabase

    @Before
    fun setUp() {
        SyncCoordinatorProvider.reset()
        SyncRuntimeStatus.reset()
        db = FakeSpendTrackDatabase()
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
        SyncRuntimeStatus.reset()
    }

    @Test
    fun pullReconcilesCategoriesByLegacyKey_mergesStarterCash_andResolvesSelfReferentialAtomParents() = runTest {
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        // Add a local legacy-key category without syncId matching remote
        val legacyCat = db.categories().observeAll().first().first { it.externalKey == "default_expense_food_dining" }

        val transport = FakeSyncRemoteTransport()
        val remoteCashSyncId = "remote-cash-1"
        val remoteAtomSyncId = "remote-atom-2"
        val remoteFoodSyncId = "remote-food-sync"
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = remoteFoodSyncId,
                userId = "u1",
                name = "Food and Dining",
                externalKey = "default_expense_food", // legacy externalKey should normalize & match local canonical row
                updatedAt = 900L,
            ),
        )
        // Reverse order: Atom appears BEFORE main Slice parent in the pulled page to verify 2-pass linkage
        val remoteMainSliceSyncId = "remote-slice-main"
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(
                syncId = remoteAtomSyncId,
                userId = "u1",
                name = "Goal Atom",
                bank = "Slice",
                isSliceAtom = true,
                parentAccountSyncId = remoteMainSliceSyncId,
                balancePaise = 2_000L,
                updatedAt = 500L,
            ),
            AccountRemoteDto(
                syncId = remoteMainSliceSyncId,
                userId = "u1",
                name = "Slice Savings",
                bank = "Slice",
                isSliceAtom = false,
                balancePaise = 10_000L,
                updatedAt = 501L,
            ),
            AccountRemoteDto(
                syncId = remoteCashSyncId,
                userId = "u1",
                name = "Cash",
                bank = "Wallet",
                balancePaise = 5_000L,
                updatedAt = 502L,
            ),
        )

        val env = TestSyncEnvironment(userId = "u1", initialPullCompleted = false)
        val engine = SyncEngine(db, transport, env, clock = { 2_000L })
        val outcome = engine.syncNow()

        assertTrue(outcome is SyncOutcome.Success)
        assertTrue(env.initialPullCompleted)
        val activeCats = db.categories().observeAll().first()
        val reconciledFood = activeCats.first { it.id == legacyCat.id }
        assertEquals(remoteFoodSyncId, reconciledFood.syncId)

        // Starter Cash account (updatedAt=0L) merged onto remote Cash instead of creating a duplicate
        val activeAccs = db.accounts().observeAll().first()
        assertEquals(3, activeAccs.size)
        val mergedCash = activeAccs.first { it.name == "Cash" }
        assertEquals(remoteCashSyncId, mergedCash.syncId)
        assertEquals(5_000L, mergedCash.balancePaise)

        // Self-referential Atom parent resolved on pass 2
        val mainSlice = activeAccs.first { it.syncId == remoteMainSliceSyncId }
        val atom = activeAccs.first { it.syncId == remoteAtomSyncId }
        assertEquals(mainSlice.id, atom.parentAccountId)
    }

    @Test
    fun syncEngine_recoversFrom23505UniqueConflictAndRetriesAuthAfter401Refresh() = runTest {
        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val foodCat = cats.getValue("default_expense_food_dining")
        val accId = db.accounts().insert(
            TestFixtures.account(name = "HDFC", syncId = "acc-1", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L),
        )
        // Local transaction with same natural externalHash as another device's tx pushed moments earlier
        val dupHash = "import:shared-ref-1"
        db.transactions().insert(
            TestFixtures.tx(
                accountId = accId,
                categoryId = foodCat.id,
                description = "Swiggy",
                amountPaise = 500L,
                externalHash = dupHash,
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 2_000L,
            ).copy(syncId = "local-tx-sync"),
        )

        val transport = FakeSyncRemoteTransport(failFirstPushWith23505ForTable = SyncTables.TRANSACTIONS).apply {
            seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(syncId = foodCat.syncId, userId = "u1", name = foodCat.name, externalKey = foodCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.ACCOUNTS,
                AccountRemoteDto(syncId = "acc-1", userId = "u1", name = "HDFC", updatedAt = 100L, serverUpdatedAt = 100L),
            )
            replaceRemoteOn23505(
                SyncTables.TRANSACTIONS,
                TransactionRemoteDto(
                    syncId = "remote-winner-tx",
                    userId = "u1",
                    dateEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                    description = "Swiggy",
                    amountPaise = 500L,
                    categorySyncId = foodCat.syncId,
                    accountSyncId = "acc-1",
                    externalHash = dupHash,
                    updatedAt = 3_000L,
                ),
            )
            // Also force a 401 first then refresh succeeds
            forceAuthFailure = true
            refreshSucceeds = true
        }

        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 4_000L })
        val outcome = engine.syncNow()

        assertTrue("Expected Success, got $outcome", outcome is SyncOutcome.Success)
        assertEquals(1, transport.refreshCallCount)
        // Only 1 active transaction row remains after natural-key adoption
        assertEquals(1, db.transactions().observeAll().first().size)
        assertEquals(SyncStatus.SYNCED, db.transactions().observeAll().first().single().syncStatus)
    }

    @Test
    fun markChunkSyncedIfUnchanged_guardsInFlightEditSoftDeleteAndHardDeleteWithoutResurrection() = runTest {
        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val foodCat = cats.getValue("default_expense_food_dining")
        val accId = db.accounts().insert(
            TestFixtures.account(name = "HDFC", syncId = "acc-1", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L),
        )

        val editedId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = foodCat.id, description = "Before Edit", amountPaise = 100L, updatedAt = 1_000L)
                .copy(syncId = "tx-edit"),
        )
        val softDeletedId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = foodCat.id, description = "To Soft Delete", amountPaise = 200L, updatedAt = 1_000L)
                .copy(syncId = "tx-softdel"),
        )
        val hardDeletedId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = foodCat.id, description = "To Hard Delete", amountPaise = 300L, updatedAt = 1_000L)
                .copy(syncId = "tx-harddel"),
        )

        var simulatedConcurrentMutations = false
        val transport = FakeSyncRemoteTransport(
            onBeforeUpsertAck = { table, _ ->
                if (!simulatedConcurrentMutations && table == SyncTables.TRANSACTIONS) {
                    simulatedConcurrentMutations = true
                    runBlocking {
                        // Simulate concurrent UI mutations happening AFTER DTO capture but BEFORE DB ack mark
                        val curEdit = db.transactions().getById(editedId)!!
                        db.transactions().update(
                            curEdit.copy(description = "After In-Flight Edit", updatedAt = 2_000L, syncStatus = SyncStatus.PENDING_UPDATE),
                        )
                        val curSoft = db.transactions().getById(softDeletedId)!!
                        db.transactions().update(
                            curSoft.copy(deletedAt = 2_000L, updatedAt = 2_000L, syncStatus = SyncStatus.PENDING_DELETE),
                        )
                        val curHard = db.transactions().getById(hardDeletedId)!!
                        db.transactions().delete(curHard)
                    }
                }
            },
        ).apply {
            seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(syncId = foodCat.syncId, userId = "u1", name = foodCat.name, externalKey = foodCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.ACCOUNTS,
                AccountRemoteDto(syncId = "acc-1", userId = "u1", name = "HDFC", updatedAt = 100L, serverUpdatedAt = 100L),
            )
        }

        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 5_000L })
        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        // 1. In-flight edited row must remain PENDING_UPDATE with serverUpdatedAt assigned
        val editedAfter = db.transactions().getById(editedId)!!
        assertEquals(SyncStatus.PENDING_UPDATE, editedAfter.syncStatus)
        assertNotNull(editedAfter.serverUpdatedAt)

        // 2. In-flight soft-deleted row must remain PENDING_DELETE so its tombstone pushes on next sync
        val softTombstone = db.transactionsList.first { it.id == softDeletedId }
        assertEquals(SyncStatus.PENDING_DELETE, softTombstone.syncStatus)
        assertNotNull(softTombstone.deletedAt)
        assertNotNull(softTombstone.serverUpdatedAt)

        // 3. In-flight hard-deleted row must have had an orphaned deletion tombstone immediately pushed to remote
        val remoteHardDel = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-harddel")
        assertNotNull(remoteHardDel)
        assertNotNull(remoteHardDel!!.deletedAt)

        // 4. Subsequent sync pushes the deferred in-flight edit and soft-delete tombstone cleanly
        val secondOutcome = engine.syncNow()
        assertTrue(secondOutcome is SyncOutcome.Success)
        val finalEdit = db.transactions().getById(editedId)!!
        assertEquals(SyncStatus.SYNCED, finalEdit.syncStatus)
        val remoteEdited = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-edit") as TransactionRemoteDto
        assertEquals("After In-Flight Edit", remoteEdited.description)
        val finalSoft = db.transactionsList.first { it.id == softDeletedId }
        assertEquals(SyncStatus.SYNCED, finalSoft.syncStatus)
        val remoteSoftDel = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-softdel")
        assertNotNull(remoteSoftDel?.deletedAt)
    }

    @Test
    fun offlineCreateAndDeleteWithSyncEnabled_andPostSyncCategoryEdit_preserveSyncIdsWithoutDuplicates() = runTest {
        val repo = FinanceRepository(db)
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))

        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val foodCat = cats.getValue("default_expense_food_dining")
        val bankId = db.accounts().insert(
            TestFixtures.account(name = "HDFC", syncId = "acc-1", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L, balancePaise = 20_000L),
        )

        val transport = FakeSyncRemoteTransport().apply {
            seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(syncId = foodCat.syncId, userId = "u1", name = foodCat.name, externalKey = foodCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.ACCOUNTS,
                AccountRemoteDto(syncId = "acc-1", userId = "u1", name = "HDFC", balancePaise = 20_000L, updatedAt = 100L, serverUpdatedAt = 100L),
            )
        }
        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 6_000L })

        // Scenario 4: Offline create + delete while sync is enabled retains syncId tombstone and pushes it cleanly
        val createdId = repo.addTransaction(
            TestFixtures.tx(accountId = bankId, categoryId = foodCat.id, description = "Quick Snack", amountPaise = 250L),
        )
        val createdSyncId = db.transactions().getById(createdId)!!.syncId
        repo.deleteTransaction(createdId)
        val localTombstone = db.transactionsList.first { it.id == createdId }
        assertEquals(SyncStatus.PENDING_DELETE, localTombstone.syncStatus)
        assertNotNull(localTombstone.deletedAt)

        // Scenario 5: Post-sync category edit preserves syncId even if caller passes stale copy, without remote duplication
        val originalRemoteCount = transport.remoteTables[SyncTables.CATEGORIES]?.size ?: 0
        repo.updateCategory(
            foodCat.copy(
                name = "Dining & Cafes",
                syncId = "stale-or-mismatched-sync-id",
                syncStatus = SyncStatus.PENDING_CREATE,
                serverUpdatedAt = null,
            ),
        )
        val locallyEditedCat = db.categories().getById(foodCat.id)!!
        assertEquals(foodCat.syncId, locallyEditedCat.syncId)
        assertEquals(SyncStatus.PENDING_UPDATE, locallyEditedCat.syncStatus)

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        // Tombstone pushed cleanly to remote and transitioned locally to SYNCED
        val pushedTombstone = transport.remoteTables[SyncTables.TRANSACTIONS]?.get(createdSyncId)
        assertNotNull(pushedTombstone)
        assertNotNull(pushedTombstone!!.deletedAt)
        assertEquals(SyncStatus.SYNCED, db.transactionsList.first { it.id == createdId }.syncStatus)
        assertTrue(db.transactions().observeAll().first().isEmpty())

        // Category updated in-place under original syncId with zero duplicate remote rows
        assertEquals(originalRemoteCount, transport.remoteTables[SyncTables.CATEGORIES]?.size)
        val remoteCat = transport.remoteTables[SyncTables.CATEGORIES]?.get(foodCat.syncId) as CategoryRemoteDto
        assertEquals("Dining & Cafes", remoteCat.name)
        assertEquals(SyncStatus.SYNCED, db.categories().getById(foodCat.id)!!.syncStatus)
    }

    @Test
    fun keysetPagination_pullsOver500RowsCleanly_andCrossAccountConflictFailsPermanently() = runTest {
        val transport = FakeSyncRemoteTransport()
        // Seed 520 People rows across 2 pull pages (PULL_PAGE_SIZE = 500)
        val dtos = (1..520).map { i ->
            PersonRemoteDto(
                syncId = "p-${i.toString().padStart(4, '0')}",
                userId = "u1",
                name = "Person $i",
                normalizedName = "person $i",
                updatedAt = 100L + i,
            )
        }.toTypedArray()
        transport.seedRemote(SyncTables.PEOPLE, *dtos)

        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 9_000L })
        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)
        assertEquals(520, db.people().observeAll().first().size)

        // Cross-account guard blocks sync when lastSyncedUserId != activeUserId
        val conflictEngine = SyncEngine(
            db,
            transport,
            TestSyncEnvironment(userId = "user-B", lastSyncedUserId = "user-A"),
        )
        val conflictOutcome = conflictEngine.syncNow()
        assertTrue(conflictOutcome is SyncOutcome.PermanentFailure)
        assertFalse(SyncRuntimeStatus.state.value.lastError.isNullOrBlank())
    }
}
