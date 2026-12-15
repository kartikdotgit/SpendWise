package com.spendtrack.app.sync

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.SyncMetadataEntity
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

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

    @Test
    fun twoPhasePush_pushesAllTombstonesBeforeActiveRowsAcross150RowChunksReusingNaturalKey() = runTest {
        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val foodCat = cats.getValue("default_expense_food_dining")
        val bankId = db.accounts().insert(
            TestFixtures.account(name = "HDFC", syncId = "acc-1", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L),
        )
        val transport = FakeSyncRemoteTransport(enforcePartialUniqueIndexes = true).apply {
            seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(syncId = foodCat.syncId, userId = "u1", name = foodCat.name, externalKey = foodCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.ACCOUNTS,
                AccountRemoteDto(syncId = "acc-1", userId = "u1", name = "HDFC", updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.PEOPLE,
                PersonRemoteDto(syncId = "p-old-reused", userId = "u1", name = "Reused Name", normalizedName = "reused name", updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.TRANSACTIONS,
                TransactionRemoteDto(
                    syncId = "tx-old-reused", userId = "u1", dateEpochDay = 20_800L,
                    description = "Old Imported", amountPaise = 500L, categorySyncId = foodCat.syncId,
                    accountSyncId = "acc-1", type = TransactionType.EXPENSE.name,
                    externalHash = "reused-ext-hash", updatedAt = 100L, serverUpdatedAt = 100L,
                ),
            )
        }

        // The replacement is in the first active chunk and its tombstone has a higher local ID than every active row.
        for (i in 1..155) {
            val isReused = i == 2
            db.people().insert(
                PersonEntity(
                    name = if (isReused) "Reused Name" else "Person $i",
                    normalizedName = if (isReused) "reused name" else "person $i",
                    syncId = "p-new-$i",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 2_000L + i,
                ),
            )
        }
        db.people().insert(
            PersonEntity(
                name = "Reused Name",
                normalizedName = "reused name",
                syncId = "p-old-reused",
                syncStatus = SyncStatus.PENDING_DELETE,
                updatedAt = 3_000L,
                serverUpdatedAt = 100L,
                deletedAt = 3_000L,
            ),
        )

        // Same across 155 active transactions reusing externalHash="reused-ext-hash" while tombstone has higher id
        for (i in 1..155) {
            db.transactions().insert(
                TestFixtures.tx(
                    accountId = bankId,
                    categoryId = foodCat.id,
                    description = "Tx $i",
                    amountPaise = 100L + i,
                    externalHash = if (i == 1) "reused-ext-hash" else "hash-$i",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 2_000L + i,
                ).copy(syncId = "tx-new-$i"),
            )
        }
        db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = foodCat.id,
                description = "Old Imported",
                amountPaise = 500L,
                externalHash = "reused-ext-hash",
                syncStatus = SyncStatus.PENDING_DELETE,
                updatedAt = 3_000L,
                serverUpdatedAt = 100L,
                deletedAt = 3_000L,
            ).copy(syncId = "tx-old-reused"),
        )

        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 9_000L })
        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        val pushedRows = transport.upsertCalls.flatMap { it.second }
        assertEquals(listOf("p-old-reused", "tx-old-reused"), pushedRows.take(2).map { it.syncId })
        assertTrue(pushedRows.drop(2).all { it.deletedAt == null })

        val peopleCalls = transport.upsertCalls.filter { it.first == SyncTables.PEOPLE }.map { it.second }
        assertTrue(peopleCalls.size >= 3) // Phase A tombstone + 2 active chunks (150 + 5)
        assertTrue(peopleCalls.first().all { it.deletedAt != null })
        assertTrue(peopleCalls.drop(1).flatten().all { it.deletedAt == null })

        val txCalls = transport.upsertCalls.filter { it.first == SyncTables.TRANSACTIONS }.map { it.second }
        assertTrue(txCalls.size >= 3) // Phase A tombstone + 2 active chunks (150 + 5)
        assertTrue(txCalls.first().all { it.deletedAt != null })
        assertTrue(txCalls.drop(1).flatten().all { it.deletedAt == null })

        assertTrue(transport.remoteTables[SyncTables.PEOPLE]?.get("p-old-reused")?.deletedAt != null)
        assertNull(transport.remoteTables[SyncTables.PEOPLE]?.get("p-new-2")?.deletedAt)
        assertTrue(transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-old-reused")?.deletedAt != null)
        assertNull(transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-new-1")?.deletedAt)
        assertTrue(db.syncQueries().getDirtyPeople().isEmpty())
        assertTrue(db.syncQueries().getDirtyTransactions().isEmpty())
    }

    @Test
    fun twoPhasePush_waitsForTombstoneAcknowledgementsBeforePushingActiveRows() = runTest {
        db.people().insert(PersonEntity(name = "Replacement", normalizedName = "replacement"))
        val deletedId = db.people().insert(
            PersonEntity(
                name = "Deleted",
                normalizedName = "deleted",
                syncId = "person-deleted",
                syncStatus = SyncStatus.PENDING_DELETE,
                deletedAt = 500L,
            ),
        )
        val remote = FakeSyncRemoteTransport()
        var acknowledge = false
        val transport = object : SyncRemoteTransport by remote {
            override suspend fun upsertBatch(table: String, rows: List<SyncRemoteDto>): List<UpsertAck> {
                val acks = remote.upsertBatch(table, rows)
                return if (acknowledge) acks else emptyList()
            }
        }
        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"))

        assertTrue(engine.syncNow() is SyncOutcome.RetryableFailure)
        assertEquals(listOf("person-deleted"), remote.upsertCalls.flatMap { it.second }.map { it.syncId })
        assertEquals(deletedId, db.syncQueries().getPersonBySyncId("person-deleted")?.id)
        assertEquals(SyncStatus.PENDING_DELETE, db.syncQueries().getPersonBySyncId("person-deleted")?.syncStatus)

        acknowledge = true
        assertTrue(engine.syncNow() is SyncOutcome.Success)
        assertTrue(db.syncQueries().getDirtyPeople().isEmpty())
        assertTrue(remote.remoteTables.getValue(SyncTables.PEOPLE).values.any { it.deletedAt == null })
    }

    @Test
    fun exact500RowPagination_advancesCursorOnEmptyFinalPage_andGlobalErrorsUseDedicatedRow() = runTest {
        db.syncMetadata().upsert(
            SyncMetadataEntity(tableName = SyncTables.ACCOUNTS, lastServerUpdatedAt = 7_777L, lastSyncedAtEpochMs = 1_000L),
        )
        val transport = FakeSyncRemoteTransport()
        val exact500 = (1..500).map { i ->
            PersonRemoteDto(
                syncId = "exact-${i.toString().padStart(4, '0')}",
                userId = "u1",
                name = "Person $i",
                normalizedName = "person $i",
                updatedAt = 100L + i,
                serverUpdatedAt = 100L + i,
            )
        }.toTypedArray()
        transport.seedRemote(SyncTables.PEOPLE, *exact500)

        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 9_000L })
        val firstOutcome = engine.syncNow()
        assertTrue(firstOutcome is SyncOutcome.Success)
        assertEquals(500, db.people().observeAll().first().size)
        // Exact 500 rows + empty final page must advance persisted cursor to 600L
        assertEquals(600L, db.syncMetadata().getByTable(SyncTables.PEOPLE)!!.lastServerUpdatedAt)

        transport.pullCalls.clear()
        val secondOutcome = engine.syncNow()
        assertTrue(secondOutcome is SyncOutcome.Success)
        val secondPeoplePulls = transport.pullCalls.filter { it.first == SyncTables.PEOPLE }
        assertEquals(1, secondPeoplePulls.size)
        assertEquals(600L, secondPeoplePulls.single().second)

        // Global error writes to __global__, never corrupting ACCOUNTS metadata
        transport.forceAuthFailure = true
        val failOutcome = engine.syncNow()
        assertTrue(failOutcome is SyncOutcome.PermanentFailure)
        assertNotNull(db.syncMetadata().getByTable("__global__")?.lastError)
        val accountsMeta = db.syncMetadata().getByTable(SyncTables.ACCOUNTS)!!
        assertEquals(7_777L, accountsMeta.lastServerUpdatedAt)
        assertNull(accountsMeta.lastError)

        // Subsequent success clears __global__.lastError
        transport.forceAuthFailure = false
        assertTrue(engine.syncNow() is SyncOutcome.Success)
        assertNull(db.syncMetadata().getByTable("__global__")?.lastError)
    }

    @Test
    fun pass2AndPostPullFixups_preserveLocalPendingUpdateUnlinks() = runTest {
        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val foodCat = cats.getValue("default_expense_food_dining")
        val mainId = db.accounts().insert(
            TestFixtures.account(name = "Slice Main", syncId = "acc-main", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L),
        )
        // Locally unlinked atom (PENDING_UPDATE with newer updatedAt than server)
        val atomId = db.accounts().insert(
            TestFixtures.account(
                name = "Atom",
                isSliceAtom = false,
                parentAccountId = null,
                syncId = "acc-atom",
                syncStatus = SyncStatus.PENDING_UPDATE,
                updatedAt = 5_000L,
                serverUpdatedAt = 100L,
            ),
        )
        val parentTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = mainId, categoryId = foodCat.id, description = "Original",
                amountPaise = 2_000L, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L,
            ).copy(syncId = "tx-parent"),
        )
        // Locally unlinked child tx (PENDING_UPDATE)
        val childTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = mainId, categoryId = foodCat.id, description = "Recovery",
                type = TransactionType.INCOME, amountPaise = 500L,
                originalExpenseId = null, isLoanRepayment = false,
                syncStatus = SyncStatus.PENDING_UPDATE, updatedAt = 5_000L, serverUpdatedAt = 100L,
            ).copy(syncId = "tx-child"),
        )

        val transport = FakeSyncRemoteTransport().apply {
            seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(syncId = foodCat.syncId, userId = "u1", name = foodCat.name, externalKey = foodCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
            )
            // Seed child BEFORE parent in server_updated_at order to exercise postPullLinkFixups AND same-page Pass 2
            seedRemote(
                SyncTables.ACCOUNTS,
                AccountRemoteDto(syncId = "acc-atom", userId = "u1", name = "Atom", isSliceAtom = true, parentAccountSyncId = "acc-main", updatedAt = 200L, serverUpdatedAt = 150L),
                AccountRemoteDto(syncId = "acc-main", userId = "u1", name = "Slice Main", updatedAt = 100L, serverUpdatedAt = 200L),
            )
            seedRemote(
                SyncTables.TRANSACTIONS,
                TransactionRemoteDto(syncId = "tx-child", userId = "u1", dateEpochDay = 20_800L, description = "Recovery", amountPaise = 500L, categorySyncId = foodCat.syncId, accountSyncId = "acc-main", type = "INCOME", originalExpenseSyncId = "tx-parent", updatedAt = 200L, serverUpdatedAt = 150L),
                TransactionRemoteDto(syncId = "tx-parent", userId = "u1", dateEpochDay = 20_800L, description = "Original", amountPaise = 2_000L, categorySyncId = foodCat.syncId, accountSyncId = "acc-main", type = "EXPENSE", updatedAt = 100L, serverUpdatedAt = 200L),
            )
        }

        val outcome = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 8_000L }).syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        val localAtom = db.accounts().getById(atomId)!!
        assertNull(localAtom.parentAccountId)
        assertEquals(SyncStatus.SYNCED, localAtom.syncStatus)
        val remoteAtom = transport.remoteTables[SyncTables.ACCOUNTS]?.get("acc-atom") as AccountRemoteDto
        assertNull(remoteAtom.parentAccountSyncId)

        val localChild = db.transactions().getById(childTxId)!!
        assertNull(localChild.originalExpenseId)
        assertEquals(SyncStatus.SYNCED, localChild.syncStatus)
        val remoteChild = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-child") as TransactionRemoteDto
        assertNull(remoteChild.originalExpenseSyncId)
    }

    @Test
    fun pullUnknownEnum_returnsPermanentFailureWithoutInsertingCorruptRow() = runTest {
        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val foodCat = cats.getValue("default_expense_food_dining")
        val transport = FakeSyncRemoteTransport().apply {
            seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(syncId = foodCat.syncId, userId = "u1", name = foodCat.name, externalKey = foodCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.ACCOUNTS,
                AccountRemoteDto(syncId = "acc-1", userId = "u1", name = "HDFC", updatedAt = 100L, serverUpdatedAt = 100L),
            )
            seedRemote(
                SyncTables.TRANSACTIONS,
                TransactionRemoteDto(
                    syncId = "tx-corrupt-enum", userId = "u1", dateEpochDay = 20_800L,
                    description = "Corrupt", amountPaise = 100L, categorySyncId = foodCat.syncId,
                    accountSyncId = "acc-1", type = "UNSUPPORTED_ENUM", updatedAt = 200L, serverUpdatedAt = 200L,
                ),
            )
        }

        val outcome = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1")).syncNow()
        assertTrue(outcome is SyncOutcome.PermanentFailure)
        assertTrue(db.transactions().observeAll().first().isEmpty())
        assertNotNull(SyncRuntimeStatus.state.value.lastError)
        assertNotNull(db.syncMetadata().getByTable("__global__")?.lastError)
    }

    @Test
    fun ir03_localWinningWalletWaitsForAllocationEvidence() = runTest {
        val account = db.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 4_000,
            syncId = "bank", syncStatus = SyncStatus.PENDING_UPDATE, updatedAt = 9_000, serverUpdatedAt = 100))
        val source = db.transactions().insert(TestFixtures.tx(accountId = account, amountPaise = 6_000,
            syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100).copy(syncId = "source"))
        val transport = FakeSyncRemoteTransport().apply {
            seedRemote(SyncTables.ACCOUNTS, AccountRemoteDto(syncId = "bank", userId = "u1", name = "Bank",
                balancePaise = 10_000, updatedAt = 1_000, serverUpdatedAt = 200))
            seedRemote(SyncTables.OWED, OwedRemoteDto(syncId = "owed", userId = "u1", personName = "Ava",
                amountPaise = 0, originalAmountPaise = 1_750, repaidAmountPaise = 1_750, direction = "OWED_TO_ME",
                sourceTransactionSyncId = "source", updatedAt = 300, serverUpdatedAt = 300))
            for ((index, cash) in listOf(false, true).withIndex()) {
                val amount = if (cash) 750L else 1_000L
                val stamp = 300L + index
                seedRemote(SyncTables.TRANSACTIONS, TransactionRemoteDto(syncId = "tx-$index", userId = "u1",
                    accountSyncId = "bank", dateEpochDay = 20_800, description = "Receipt", type = "INCOME",
                    amountPaise = amount, originalExpenseSyncId = "source", isExcludedFromReports = true,
                    updatedAt = stamp, serverUpdatedAt = stamp))
                seedRemote(SyncTables.SETTLEMENT_ALLOCATIONS, SettlementAllocationRemoteDto(
                    syncId = "link-$index", userId = "u1", settlementTransactionSyncId = "tx-$index",
                    owedSyncId = "owed", appliedPaise = amount, personName = "Ava", direction = "OWED_TO_ME",
                    dateEpochDay = 20_800, affectedAccountBalance = cash, updatedAt = stamp, serverUpdatedAt = stamp))
            }
        }
        val engine = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 10_000L })
        repeat(2) {
            assertTrue(engine.syncNow() is SyncOutcome.Success)
            assertEquals(4_750L, db.accounts().getById(account)!!.balancePaise)
            assertEquals(4_750L, (transport.remoteTables[SyncTables.ACCOUNTS]!!["bank"] as AccountRemoteDto).balancePaise)
        }
        val repo = FinanceRepository(db)
        for ((index, cash) in listOf(false, true).withIndex()) {
            val tx = db.syncQueries().getTransactionBySyncId("tx-$index")!!
            assertEquals(source, tx.originalExpenseId)
            val link = db.settlementAllocations().getByTransactionId(tx.id).single()
            assertEquals("link-$index", link.syncId)
            assertEquals(cash, link.affectedAccountBalance)
            repo.deleteTransaction(tx.id)
            assertEquals(if (cash) 4_000L else 4_750L, db.accounts().getById(account)!!.balancePaise)
            assertEquals(if (cash) 1_750L else 1_000L, db.owed().getById(link.owedId)!!.amountPaise)
            assertEquals(if (cash) 0L else 750L, db.owed().getById(link.owedId)!!.repaidAmountPaise)
        }
    }

    @Test
    fun localWinningAccount_reconcilesRemoteFixedDepositAndSettlementAllocationAndPushesUpdatedBalance() = runTest {
        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val incCat = cats.getValue("default_income_transfer")
        val accId = db.accounts().insert(
            TestFixtures.account(
                name = "HDFC Winning",
                balancePaise = 50_000L,
                syncId = "acc-win",
                syncStatus = SyncStatus.PENDING_UPDATE,
                updatedAt = 9_000L,
                serverUpdatedAt = 100L,
            ),
        )
        val transport = FakeSyncRemoteTransport().apply {
            seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(syncId = incCat.syncId, userId = "u1", name = incCat.name, isIncomeCategory = true, externalKey = incCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
            )
            // Stale remote account loses LWW to local (50,000)
            seedRemote(
                SyncTables.ACCOUNTS,
                AccountRemoteDto(syncId = "acc-win", userId = "u1", name = "HDFC Winning", balancePaise = 40_000L, updatedAt = 1_000L, serverUpdatedAt = 200L),
            )
            seedRemote(
                SyncTables.TRANSACTIONS,
                TransactionRemoteDto(
                    syncId = "tx-settle", userId = "u1", dateEpochDay = 20_800L,
                    description = "Settlement Inflow", amountPaise = 5_000L,
                    categorySyncId = incCat.syncId, accountSyncId = "acc-win",
                    type = TransactionType.INCOME.name, isExcludedFromReports = true,
                    keepInAccountBalance = false, updatedAt = 300L, serverUpdatedAt = 300L,
                ),
            )
            seedRemote(
                SyncTables.OWED,
                OwedRemoteDto(
                    syncId = "owed-1", userId = "u1", personName = "Rohan",
                    amountPaise = 0L, direction = OwedDirection.OWED_TO_ME.name,
                    originalAmountPaise = 5_000L, repaidAmountPaise = 5_000L,
                    updatedAt = 305L, serverUpdatedAt = 305L,
                ),
            )
            seedRemote(
                SyncTables.SETTLEMENT_ALLOCATIONS,
                SettlementAllocationRemoteDto(
                    syncId = "alloc-1", userId = "u1",
                    settlementTransactionSyncId = "tx-settle", owedSyncId = "owed-1",
                    appliedPaise = 5_000L, personName = "Rohan", direction = OwedDirection.OWED_TO_ME.name,
                    dateEpochDay = 20_800L, affectedAccountBalance = true,
                    updatedAt = 310L, serverUpdatedAt = 310L,
                ),
            )
            seedRemote(
                SyncTables.FIXED_DEPOSITS,
                FixedDepositRemoteDto(
                    syncId = "fd-1", userId = "u1", name = "FD New",
                    linkedAccountSyncId = "acc-win", principalPaise = 10_000L,
                    interestRateBps = 700, startDateEpochDay = 20_800L,
                    maturityDateEpochDay = 21_165L, maturityAmountPaise = 10_700L,
                    status = FixedDepositStatus.ACTIVE.name, isExisting = false,
                    updatedAt = 320L, serverUpdatedAt = 320L,
                ),
            )
        }

        val outcome = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1"), clock = { 10_000L }).syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        // 50,000 + 5,000 (settlement allocation) - 10,000 (non-existing active FD) = 45,000
        val finalAcc = db.accounts().getById(accId)!!
        assertEquals(45_000L, finalAcc.balancePaise)
        assertEquals(SyncStatus.SYNCED, finalAcc.syncStatus)
        val remoteAcc = transport.remoteTables[SyncTables.ACCOUNTS]?.get("acc-win") as AccountRemoteDto
        assertEquals(45_000L, remoteAcc.balancePaise)
    }

    @Test
    fun syncEngine_pullsNewActivePersonAndOccurrenceAlongsideTombstonesUnderV28() = runTest {
        val cats = TestFixtures.seedStandardCategories(db, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val foodCat = cats.getValue("default_expense_food_dining")
        val accId = db.accounts().insert(TestFixtures.account(syncId = "acc-1", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L))
        val txId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = foodCat.id, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L).copy(syncId = "tx-1"),
        )
        val schedId = db.recurringTransactions().insert(
            RecurringTransactionEntity(
                description = "Gym", amountPaise = 1_500L, categoryId = foodCat.id, accountId = accId,
                startDateEpochDay = 20_800L, nextOccurrenceEpochDay = 20_830L,
                syncId = "sched-1", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L,
            ),
        )
        db.people().insert(
            PersonEntity(
                name = "Rohan", normalizedName = "rohan",
                syncId = "person-tombstone", syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L, serverUpdatedAt = 100L, deletedAt = 100L,
            ),
        )
        db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(
                scheduleId = schedId, occurrenceEpochDay = 20_800L, transactionId = txId,
                syncId = "occ-tombstone", syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L, serverUpdatedAt = 100L, deletedAt = 100L,
            ),
        )
        db.people().insert(
            PersonEntity(
                name = "Dev", normalizedName = "dev",
                syncId = "person-pending-delete", syncStatus = SyncStatus.PENDING_DELETE,
                updatedAt = 1_000L, serverUpdatedAt = 100L, deletedAt = 1_000L,
            ),
        )
        db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(
                scheduleId = schedId, occurrenceEpochDay = 20_801L, transactionId = txId,
                syncId = "occ-pending-delete", syncStatus = SyncStatus.PENDING_DELETE,
                updatedAt = 1_000L, serverUpdatedAt = 100L, deletedAt = 1_000L,
            ),
        )

        val transport = FakeSyncRemoteTransport().apply {
            seedRemote(SyncTables.CATEGORIES, CategoryRemoteDto(syncId = foodCat.syncId, userId = "u1", name = foodCat.name, externalKey = foodCat.externalKey, updatedAt = 100L, serverUpdatedAt = 100L))
            seedRemote(SyncTables.ACCOUNTS, AccountRemoteDto(syncId = "acc-1", userId = "u1", name = "HDFC Savings", updatedAt = 100L, serverUpdatedAt = 100L))
            seedRemote(SyncTables.TRANSACTIONS, TransactionRemoteDto(syncId = "tx-1", userId = "u1", dateEpochDay = 20_800L, description = "Gym", amountPaise = 1_500L, categorySyncId = foodCat.syncId, accountSyncId = "acc-1", type = "EXPENSE", updatedAt = 100L, serverUpdatedAt = 100L))
            seedRemote(SyncTables.RECURRING_TRANSACTIONS, RecurringTransactionRemoteDto(syncId = "sched-1", userId = "u1", description = "Gym", amountPaise = 1_500L, categorySyncId = foodCat.syncId, accountSyncId = "acc-1", startDateEpochDay = 20_800L, nextOccurrenceEpochDay = 20_830L, updatedAt = 100L, serverUpdatedAt = 100L))
            seedRemote(SyncTables.PEOPLE, PersonRemoteDto(syncId = "person-active-new", userId = "u1", name = "Rohan Kumar", normalizedName = "rohan", updatedAt = 500L, serverUpdatedAt = 500L, deletedAt = null))
            seedRemote(SyncTables.RECURRING_OCCURRENCES, RecurringOccurrenceRemoteDto(syncId = "occ-active-new", userId = "u1", scheduleSyncId = "sched-1", occurrenceEpochDay = 20_800L, transactionSyncId = "tx-1", updatedAt = 500L, serverUpdatedAt = 500L, deletedAt = null))
            seedRemote(SyncTables.PEOPLE, PersonRemoteDto(syncId = "person-replacement", userId = "u1", name = "Dev", normalizedName = "dev", updatedAt = 600L, serverUpdatedAt = 600L))
            seedRemote(SyncTables.RECURRING_OCCURRENCES, RecurringOccurrenceRemoteDto(syncId = "occ-replacement", userId = "u1", scheduleSyncId = "sched-1", occurrenceEpochDay = 20_801L, transactionSyncId = "tx-1", updatedAt = 600L, serverUpdatedAt = 600L))
        }

        val outcome = SyncEngine(db, transport, TestSyncEnvironment(userId = "u1")).syncNow()
        assertTrue(outcome is SyncOutcome.Success)
        assertEquals("Rohan Kumar", db.people().getByNormalizedName("rohan")?.name)
        assertEquals("occ-active-new", db.syncQueries().getRecurringOccurrenceByScheduleAndDay(schedId, 20_800L)?.syncId)
        assertEquals("person-replacement", db.people().getByNormalizedName("dev")?.syncId)
        assertEquals("occ-replacement", db.syncQueries().getRecurringOccurrenceByScheduleAndDay(schedId, 20_801L)?.syncId)
        assertNotNull(transport.remoteTables.getValue(SyncTables.PEOPLE)["person-pending-delete"]?.deletedAt)
        assertNotNull(transport.remoteTables.getValue(SyncTables.RECURRING_OCCURRENCES)["occ-pending-delete"]?.deletedAt)
    }

    @Test
    fun ir04_renameAndOldNameReuseConvergeAcrossReplicasAndRepeatedPulls() = runTest {
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))
        val deviceA = db
        val deviceB = FakeSpendTrackDatabase()
        val transport = FakeSyncRemoteTransport()
        val envA = TestSyncEnvironment(userId = "u1")
        val envB = TestSyncEnvironment(userId = "u1")
        var tick = 1_000L
        val clock = { tick += 100L; tick }

        val catsA = TestFixtures.seedStandardCategories(deviceA, syncStatus = SyncStatus.PENDING_CREATE)
        val foodIdA = catsA.getValue("default_expense_food_dining").id
        val bankIdA = deviceA.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 10_000L))
        val repoA = FinanceRepository(deviceA)
        val repoB = FinanceRepository(deviceB)

        val day = LocalDate.of(2026, 11, 5).toEpochDay()
        val dinnerIdA = repoA.addTransaction(
            TestFixtures.tx(
                accountId = bankIdA, categoryId = foodIdA, dateEpochDay = day,
                description = "Dinner", amountPaise = 6_000L,
                isShared = true, mySharePaise = 2_000L, sharedWith = "Ava",
            ),
        )
        val owedIdA = deviceA.owed().getBySourceTransactionId(dinnerIdA).single().id
        val receiptIdA = repoA.settleOwed(owedIdA, 1_000L, bankIdA, day + 1)
        val schedIdA = repoA.addRecurringTransaction(
            RecurringTransactionEntity(
                description = "Club", amountPaise = 500L, categoryId = foodIdA, accountId = bankIdA,
                startDateEpochDay = day + 5, nextOccurrenceEpochDay = day + 5,
                isShared = true, mySharePaise = 250L, sharedWith = "Ava",
            ),
            todayEpochDay = day,
        )

        val engineA = SyncEngine(deviceA, transport, envA, clock = clock)
        val engineB = SyncEngine(deviceB, transport, envB, clock = clock)
        assertTrue(engineA.syncNow() is SyncOutcome.Success)
        assertTrue(engineB.syncNow() is SyncOutcome.Success)

        val avaSyncId = deviceA.people().getByNormalizedName("ava")!!.syncId
        val owedSyncId = deviceA.owed().getById(owedIdA)!!.syncId
        val allocSyncId = deviceA.settlementAllocations().getByTransactionId(receiptIdA).single().syncId
        val receiptSyncId = deviceA.transactions().getById(receiptIdA)!!.syncId
        val schedSyncId = deviceA.recurringTransactions().getById(schedIdA)!!.syncId

        // On A: rename Ava -> Bea, then reuse "Ava" for a brand-new person with a separate 2,000 obligation
        val avaIdA = deviceA.people().getByNormalizedName("ava")!!.id
        repoA.renamePerson(avaIdA, "Bea")
        val newAvaIdA = repoA.createPerson("Ava")
        assertNotEquals(avaIdA, newAvaIdA)
        val newAvaSyncId = deviceA.people().getById(newAvaIdA)!!.syncId
        assertNotEquals(avaSyncId, newAvaSyncId)
        val newAvaOwedIdA = repoA.addOwed(
            OwedEntity(
                personName = "Ava", amountPaise = 2_000L, originalAmountPaise = 2_000L,
                direction = OwedDirection.OWED_TO_ME, dateEpochDay = day + 2,
            ),
        )
        assertTrue(newAvaOwedIdA > 0L)

        assertTrue(engineA.syncNow() is SyncOutcome.Success)
        // Repeated pulls on B must preserve exact identities and converge without merging Bea and new Ava
        repeat(2) {
            assertTrue(engineB.syncNow() is SyncOutcome.Success)
        }

        val beaB = deviceB.people().getByNormalizedName("bea")!!
        val newAvaB = deviceB.people().getByNormalizedName("ava")!!
        assertEquals(avaSyncId, beaB.syncId)
        assertEquals(newAvaSyncId, newAvaB.syncId)
        assertEquals("Bea", beaB.name)
        assertEquals("Ava", newAvaB.name)
        val owedB = deviceB.syncQueries().getOwedBySyncId(owedSyncId)!!
        assertEquals("Bea", owedB.personName)
        assertEquals(3_000L, owedB.amountPaise)
        val allocB = deviceB.syncQueries().getSettlementAllocationBySyncId(allocSyncId)!!
        assertEquals("Bea", allocB.personName)
        assertEquals(owedB.id, allocB.owedId)
        assertEquals("Bea", deviceB.syncQueries().getRecurringTransactionBySyncId(schedSyncId)!!.sharedWith)

        // Edit Bea's receipt on B from 1,000 -> 1,500 and sync back to A
        val receiptB = deviceB.syncQueries().getTransactionBySyncId(receiptSyncId)!!
        repoB.updateTransaction(receiptB.copy(amountPaise = 1_500L))
        assertTrue(engineB.syncNow() is SyncOutcome.Success)
        assertTrue(engineA.syncNow() is SyncOutcome.Success)

        for (replica in listOf(deviceA, deviceB)) {
            assertEquals(5_500L, replica.accounts().getAll().single().balancePaise)
            val beaOwed = replica.syncQueries().getOwedBySyncId(owedSyncId)!!
            assertEquals("Bea", beaOwed.personName)
            assertEquals(2_500L, beaOwed.amountPaise)
            assertEquals(1_500L, beaOwed.repaidAmountPaise)
            val replicaAlloc = replica.settlementAllocations().getByTransactionId(
                replica.syncQueries().getTransactionBySyncId(receiptSyncId)!!.id
            ).single()
            assertEquals("Bea", replicaAlloc.personName)
            assertEquals(1_500L, replicaAlloc.appliedPaise)
            assertEquals(beaOwed.id, replicaAlloc.owedId)
            val separateAvaOwed = replica.owed().getAll().single { it.personName == "Ava" }
            assertEquals(2_000L, separateAvaOwed.amountPaise)
            assertEquals(0L, separateAvaOwed.repaidAmountPaise)
        }
    }

    @Test
    fun ir04_crossPageRenameAndOldNameReusePreservesDistinctIdentitiesAcrossInterruptionAndReplay() = runTest {
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))
        val deviceA = db
        val deviceB = FakeSpendTrackDatabase()
        val transport = FakeSyncRemoteTransport(enforcePartialUniqueIndexes = true)
        val envA = TestSyncEnvironment(userId = "u1")
        val envB = TestSyncEnvironment(userId = "u1")
        var tick = 1_000L
        val clock = { tick += 100L; tick }

        val repoA = FinanceRepository(deviceA)
        val avaIdA = repoA.createPerson("Ava")
        val engineA = SyncEngine(deviceA, transport, envA, clock = clock)
        val engineB = SyncEngine(deviceB, transport, envB, clock = clock)
        assertTrue(engineA.syncNow() is SyncOutcome.Success)
        assertTrue(engineB.syncNow() is SyncOutcome.Success)

        val avaSyncId = deviceA.people().getById(avaIdA)!!.syncId
        val initialBPersonId = deviceB.people().getByNormalizedName("ava")!!.id
        assertEquals(avaSyncId, deviceB.people().getById(initialBPersonId)!!.syncId)

        // Step 1 on A: rename Ava -> Bea and push.
        repoA.renamePerson(avaIdA, "Bea")
        assertTrue(engineA.syncNow() is SyncOutcome.Success)

        // Step 2 on A: reuse old name "Ava" for a brand-new person and push (arrives on Page 1).
        val newAvaIdA = repoA.createPerson("Ava")
        val newAvaSyncId = deviceA.people().getById(newAvaIdA)!!.syncId
        assertNotEquals(avaSyncId, newAvaSyncId)
        assertTrue(engineA.syncNow() is SyncOutcome.Success)

        // Step 3: add 500 filler people so newAvaSyncId sits on Page 1 and a later update to avaSyncId sits on Page 2 (reversed arrival order across pages).
        for (i in 1..500) {
            repoA.createPerson("Filler $i")
        }
        assertTrue(engineA.syncNow() is SyncOutcome.Success)
        repoA.renamePerson(avaIdA, "Bea M")
        assertTrue(engineA.syncNow() is SyncOutcome.Success)

        // Interrupt B's PEOPLE pull between Page 1 (which contains newAvaSyncId="Ava" without avaSyncId) and Page 2 (which contains avaSyncId="Bea M").
        var peoplePullCount = 0
        transport.onPullPageHook = { table ->
            if (table == SyncTables.PEOPLE) {
                peoplePullCount++
                if (peoplePullCount == 2) {
                    throw IllegalStateException("Simulated interruption between PEOPLE pages")
                }
            }
        }
        val interrupted = engineB.syncNow()
        assertTrue("Expected RetryableFailure on page-2 interruption, got $interrupted", interrupted is SyncOutcome.RetryableFailure)
        transport.onPullPageHook = null

        val persistedCursorAfterPage1 = deviceB.syncMetadata().getByTable(SyncTables.PEOPLE)?.lastServerUpdatedAt ?: 0L
        assertTrue("Cursor must advance past 0 after Page 1 commit", persistedCursorAfterPage1 > 0L)

        // Even mid-sync between Page 1 and Page 2, local avaSyncId must not be overwritten or stolen by newAvaSyncId!
        val midSyncOldAvaRow = deviceB.syncQueries().getPersonBySyncId(avaSyncId)
        val midSyncNewAvaRow = deviceB.syncQueries().getPersonBySyncId(newAvaSyncId)
        assertNotNull("Original person syncId=$avaSyncId must survive Page 1 containing reused name 'Ava'", midSyncOldAvaRow)
        assertNotNull("Reused-name person syncId=$newAvaSyncId must be inserted distinctly on Page 1", midSyncNewAvaRow)
        assertEquals(initialBPersonId, midSyncOldAvaRow!!.id)
        assertNotEquals(midSyncOldAvaRow.id, midSyncNewAvaRow!!.id)

        // Resume from persisted cursor and also replay from cursor=0 to verify page replay idempotency.
        assertTrue(engineB.syncNow() is SyncOutcome.Success)
        deviceB.syncMetadata().upsert(
            SyncMetadataEntity(tableName = SyncTables.PEOPLE, lastServerUpdatedAt = 0L, lastSyncedAtEpochMs = clock())
        )
        assertTrue(engineB.syncNow() is SyncOutcome.Success)

        val finalBeaB = deviceB.syncQueries().getPersonBySyncId(avaSyncId)!!
        val finalNewAvaB = deviceB.syncQueries().getPersonBySyncId(newAvaSyncId)!!
        assertEquals(initialBPersonId, finalBeaB.id)
        assertEquals("Bea M", finalBeaB.name)
        assertEquals("Ava", finalNewAvaB.name)
        assertNotEquals(finalBeaB.id, finalNewAvaB.id)
    }
}
