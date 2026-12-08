package com.spendtrack.app.sync

import com.spendtrack.app.sync.engine.SyncIdMapper
import com.spendtrack.app.sync.remote.SyncErrorSanitizer
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.InMemorySharedPreferences
import com.spendtrack.app.testutil.RecordingSyncWorkScheduler
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

class SyncFoundationAndIdMapperTest {

    @Before
    fun setUp() {
        SyncCoordinatorProvider.reset()
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun uuidV7_generatesUniqueRfc9562MonotonicIdsAtSameTimestamp() {
        val fixedMs = TestFixtures.FIXED_NOW_MS
        val generated = (1..2500).map { UuidV7.generate(fixedMs) }

        assertEquals(2500, generated.toSet().size)
        for (i in 1 until generated.size) {
            assertTrue("Expected monotonic increase at $i", generated[i] > generated[i - 1])
        }
        val parsed = UUID.fromString(generated.first())
        assertEquals(7, parsed.version())
        assertEquals(2, parsed.variant())
    }

    @Test
    fun syncStatusTransitions_preserveDirtyStatesUntilSynced() {
        assertEquals(SyncStatus.PENDING_CREATE, SyncStatus.PENDING_CREATE.nextOnLocalUpdate())
        assertEquals(SyncStatus.PENDING_UPDATE, SyncStatus.PENDING_UPDATE.nextOnLocalUpdate())
        assertEquals(SyncStatus.PENDING_DELETE, SyncStatus.PENDING_DELETE.nextOnLocalUpdate())
        assertEquals(SyncStatus.PENDING_UPDATE, SyncStatus.SYNCED.nextOnLocalUpdate())
    }

    @Test
    fun syncPreferences_defaultsToDisabled_andTracksRevisionAndUserId() {
        val prefs = InMemorySharedPreferences()
        val initialRev = SyncPreferences.stateRevision.value

        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertFalse(SyncPreferences.isInitialPullCompleted(prefs))
        assertNull(SyncPreferences.getLastSyncedUserId(prefs))

        SyncPreferences.setCloudSyncEnabled(prefs, true)
        SyncPreferences.setInitialPullCompleted(prefs, true)
        SyncPreferences.setLastSyncedUserId(prefs, "user-abc")

        assertTrue(SyncPreferences.isCloudSyncEnabled(prefs))
        assertTrue(SyncPreferences.isInitialPullCompleted(prefs))
        assertEquals("user-abc", SyncPreferences.getLastSyncedUserId(prefs))
        assertTrue(SyncPreferences.stateRevision.value >= initialRev + 3L)

        SyncPreferences.setLastSyncedUserId(prefs, "   ")
        assertNull(SyncPreferences.getLastSyncedUserId(prefs))
    }

    @Test
    fun workManagerSyncCoordinator_respectsEnabledGateForAllSchedulingOperations() {
        val scheduler = RecordingSyncWorkScheduler()
        var enabled = false
        val coordinator = WorkManagerSyncCoordinator(isEnabledCheck = { enabled }, scheduler = scheduler)

        coordinator.onLocalMutation(SyncTables.TRANSACTIONS)
        coordinator.requestImmediateSync()
        coordinator.ensurePeriodicScheduled()
        assertEquals(0, scheduler.debouncedCount)
        assertEquals(0, scheduler.immediateCount)
        assertEquals(0, scheduler.periodicCount)

        enabled = true
        coordinator.onLocalMutation(SyncTables.TRANSACTIONS)
        coordinator.requestImmediateSync()
        coordinator.ensurePeriodicScheduled()
        coordinator.cancelAll()

        assertEquals(1, scheduler.debouncedCount)
        assertEquals(1, scheduler.cancelDebouncedCount)
        assertEquals(1, scheduler.immediateCount)
        assertEquals(1, scheduler.periodicCount)
        assertEquals(1, scheduler.cancelAllCount)
    }

    @Test
    fun syncIdMapper_preloadsActiveAndTombstoneRowsAndResolvesBidirectionally() = runTest {
        val db = FakeSpendTrackDatabase()
        val catId = db.categories().insert(
            com.spendtrack.app.data.local.CategoryEntity(
                name = "Deleted Cat",
                isIncomeCategory = false,
                deletedAt = 999L,
                syncId = "cat-tombstone-sync",
            ),
        )
        val accId = db.accounts().insert(TestFixtures.account(name = "HDFC", syncId = "acc-sync-1"))
        val txId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = catId).copy(syncId = "tx-sync-1"),
        )

        val mapper = SyncIdMapper(db.syncQueries())
        mapper.preloadReferencedTables()

        assertEquals("cat-tombstone-sync", mapper.resolveSyncId(SyncTables.CATEGORIES, catId))
        assertEquals(catId, mapper.resolveLocalId(SyncTables.CATEGORIES, "cat-tombstone-sync"))
        assertEquals("acc-sync-1", mapper.resolveSyncId(SyncTables.ACCOUNTS, accId))
        assertEquals("tx-sync-1", mapper.resolveSyncId(SyncTables.TRANSACTIONS, txId))
        assertNull(mapper.resolveSyncId(SyncTables.ACCOUNTS, 9999L))
        assertNull(mapper.resolveLocalId(SyncTables.ACCOUNTS, "missing-sync-id"))
    }

    @Test
    fun syncErrorSanitizer_redactsInlineAuthorizationBearerAndPreservesFailureReason() {
        val msg = "Sync error Authorization: Bearer eyJ123.abc.xyz occurred while uploading"
        val cleaned = SyncErrorSanitizer.sanitize(msg, table = SyncTables.ACCOUNTS)
        assertFalse(cleaned.contains("eyJ123.abc.xyz"))
        assertFalse(cleaned.contains("Bearer"))
        assertTrue(cleaned.startsWith("accounts:"))
        assertTrue(cleaned.contains("occurred while uploading"))
    }
}
