package com.spendtrack.app.sync.engine

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.*
import com.spendtrack.app.sync.remote.*
import com.spendtrack.app.sync.worker.SyncWorkScheduler
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import io.github.jan.supabase.exceptions.HttpRequestException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.url
import io.ktor.http.HttpMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.util.concurrent.Executor

class SyncEngineTest {

    @After
    fun resetSyncCoordinator() {
        SyncCoordinatorProvider.reset()
    }

    private fun enabledSyncCoordinator(): SyncCoordinator = object : SyncCoordinator {
        override fun onLocalMutation(table: String) = Unit
        override fun requestImmediateSync() = Unit
        override fun isEnabled(): Boolean = true
    }

    @Test
    fun topologicalPushOrder_parentAccountAndOriginalExpensePushedFirst() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 1_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Seed default-like category, person, parent+child accounts (child id < parent id),
        // and original expense + refund tx (refund id < original id), plus owed + allocation.
        db.categories().insert(
            CategoryEntity(
                id = 10L,
                name = "Dining",
                externalKey = "default_expense_food",
                syncId = "cat-sync-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        // Child account inserted with id=1 referencing parent id=2
        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Slice Atom",
                isSliceAtom = true,
                parentAccountId = 2L,
                syncId = "acc-child-sync",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 101L,
            )
        )
        db.accounts().insert(
            AccountEntity(
                id = 2L,
                name = "Slice Savings",
                parentAccountId = null,
                syncId = "acc-parent-sync",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 102L,
            )
        )
        db.people().insert(
            PersonEntity(
                id = 3L,
                name = "Alex",
                normalizedName = "alex",
                syncId = "person-sync-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 103L,
            )
        )
        // Refund tx (id=5) inserted BEFORE original expense (id=20)
        db.transactions().insert(
            TransactionEntity(
                id = 5L,
                dateEpochDay = 20_005L,
                description = "Refund",
                amountPaise = 2_500L,
                categoryId = 10L,
                accountId = 1L,
                type = TransactionType.INCOME,
                originalExpenseId = 20L,
                syncId = "tx-refund-sync",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 104L,
            )
        )
        db.transactions().insert(
            TransactionEntity(
                id = 20L,
                dateEpochDay = 20_001L,
                description = "Dinner",
                amountPaise = 5_000L,
                categoryId = 10L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                syncId = "tx-orig-sync",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 105L,
            )
        )
        db.owed().insert(
            OwedEntity(
                id = 30L,
                personName = "Alex",
                amountPaise = 2_500L,
                direction = OwedDirection.OWED_TO_ME,
                sourceTransactionId = 20L,
                syncId = "owed-sync-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 106L,
            )
        )
        db.settlementAllocations().insert(
            SettlementAllocationEntity(
                id = 40L,
                settlementTransactionId = 5L,
                owedId = 30L,
                appliedPaise = 2_500L,
                personName = "Alex",
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = 20_005L,
                syncId = "alloc-sync-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 107L,
            )
        )

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        // Verify table push order follows SyncOrder.TABLES (with two-pass TRANSACTIONS push)
        val pushedTables = transport.upsertCalls.map { it.first }
        assertEquals(
            listOf(
                SyncTables.CATEGORIES,
                SyncTables.ACCOUNTS,
                SyncTables.PEOPLE,
                SyncTables.TRANSACTIONS,
                SyncTables.TRANSACTIONS,
                SyncTables.OWED,
                SyncTables.SETTLEMENT_ALLOCATIONS,
            ),
            pushedTables,
        )

        // Inside ACCOUNTS push, parent account (parentAccountId == null) must precede child account
        val pushedAccounts = transport.upsertCalls
            .first { it.first == SyncTables.ACCOUNTS }
            .second
            .map { it as AccountRemoteDto }
        assertEquals(listOf("acc-parent-sync", "acc-child-sync"), pushedAccounts.map { it.syncId })
        assertEquals("acc-parent-sync", pushedAccounts[1].parentAccountSyncId)

        // Inside TRANSACTIONS push, Pass 1 pushes original expense before Pass 2 pushes child refund
        val txBatches = transport.upsertCalls
            .filter { it.first == SyncTables.TRANSACTIONS }
            .map { batch -> batch.second.map { it as TransactionRemoteDto } }
        assertEquals(2, txBatches.size)
        assertEquals(listOf("tx-orig-sync"), txBatches[0].map { it.syncId })
        assertEquals(listOf("tx-refund-sync"), txBatches[1].map { it.syncId })
        assertEquals("tx-orig-sync", txBatches[1].single().originalExpenseSyncId)

        // Every dirty row should now be marked SYNCED locally
        assertEquals(0, db.syncQueries().getDirtyAccounts().size)
        assertEquals(0, db.syncQueries().getDirtyTransactions().size)
        assertEquals(0, db.syncQueries().getDirtySettlementAllocations().size)
    }

    @Test
    fun naturalKeyPullReconciliation_preservesLocalPrimaryKeys() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 2_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Pre-populate local rows with local auto-generated PKs and local syncIds
        db.categories().insert(
            CategoryEntity(
                id = 42L,
                name = "Food",
                externalKey = "default_expense_food",
                syncId = "local-cat-42",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        db.accounts().insert(
            AccountEntity(
                id = 11L,
                name = "Primary Bank",
                syncId = "shared-acc-11",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )
        db.recurringTransactions().insert(
            RecurringTransactionEntity(
                id = 12L,
                description = "Rent",
                amountPaise = 15_000_00L,
                categoryId = 42L,
                accountId = 11L,
                startDateEpochDay = 20_000L,
                nextOccurrenceEpochDay = 20_030L,
                syncId = "shared-rec-12",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )
        db.transactions().insert(
            TransactionEntity(
                id = 77L,
                dateEpochDay = 20_010L,
                description = "Imported UPI",
                amountPaise = 499_00L,
                categoryId = 42L,
                accountId = 11L,
                externalHash = "ext-hash-upi-77",
                syncId = "local-tx-77",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(
                id = 88L,
                scheduleId = 12L,
                occurrenceEpochDay = 20_010L,
                transactionId = 77L,
                syncId = "local-occ-88",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        db.merchantRules().upsert(
            MerchantRuleEntity(
                normalizedMerchant = "swiggy",
                categoryId = 42L,
                matchCount = 2,
                lastUpdatedAt = 100L,
                syncId = "local-mr-swiggy",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )

        // Remote rows from another device carry different syncIds but matching natural keys & newer updatedAt
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = "remote-cat-uuid",
                userId = "user-1",
                name = "Food & Dining",
                externalKey = "default_expense_food",
                updatedAt = 500L,
                serverUpdatedAt = 500L,
            ),
        )
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(
                syncId = "remote-tx-uuid",
                userId = "user-1",
                dateEpochDay = 20_010L,
                description = "Swiggy Order",
                amountPaise = 499_00L,
                categorySyncId = "remote-cat-uuid",
                accountSyncId = "shared-acc-11",
                externalHash = "ext-hash-upi-77",
                updatedAt = 600L,
                serverUpdatedAt = 600L,
            ),
        )
        transport.seedRemote(
            SyncTables.RECURRING_OCCURRENCES,
            RecurringOccurrenceRemoteDto(
                syncId = "remote-occ-uuid",
                userId = "user-1",
                scheduleSyncId = "shared-rec-12",
                occurrenceEpochDay = 20_010L,
                transactionSyncId = "remote-tx-uuid",
                updatedAt = 650L,
                serverUpdatedAt = 650L,
            ),
        )
        transport.seedRemote(
            SyncTables.MERCHANT_RULES,
            MerchantRuleRemoteDto(
                syncId = "remote-mr-uuid",
                userId = "user-1",
                normalizedMerchant = "swiggy",
                categorySyncId = "remote-cat-uuid",
                matchCount = 7,
                lastUpdatedAt = 700L,
                updatedAt = 700L,
                serverUpdatedAt = 700L,
            ),
        )

        val outcome = engine.syncNow()
        assertEquals(SyncOutcome.Success(widgetTablesMutated = true), outcome)

        // Local primary keys and row counts are preserved (no duplicates created)
        assertEquals(1, db.categoriesList.size)
        assertEquals(42L, db.categoriesList.single().id)
        assertEquals("remote-cat-uuid", db.categoriesList.single().syncId)
        assertEquals("Food & Dining", db.categoriesList.single().name)
        assertEquals(SyncStatus.SYNCED, db.categoriesList.single().syncStatus)

        assertEquals(1, db.transactionsList.size)
        assertEquals(77L, db.transactionsList.single().id)
        assertEquals("remote-tx-uuid", db.transactionsList.single().syncId)
        assertEquals("Swiggy Order", db.transactionsList.single().description)
        assertEquals(42L, db.transactionsList.single().categoryId)

        assertEquals(1, db.recurringOccurrencesList.size)
        assertEquals(88L, db.recurringOccurrencesList.single().id)
        assertEquals("remote-occ-uuid", db.recurringOccurrencesList.single().syncId)
        assertEquals(77L, db.recurringOccurrencesList.single().transactionId)

        assertEquals(1, db.merchantRulesList.size)
        assertEquals(7, db.merchantRulesList.single().matchCount)
        assertEquals(42L, db.merchantRulesList.single().categoryId)
        assertEquals("remote-mr-uuid", db.merchantRulesList.single().syncId)
    }

    @Test
    fun lwwConflictAndSoftDeletePropagation_resolvesCorrectWinner() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 3_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.categories().insert(
            CategoryEntity(
                id = 1L,
                name = "General",
                syncId = "cat-1",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )
        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Wallet",
                syncId = "acc-1",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )
        // Tx A: local PENDING_UPDATE (ts=200) loses to remote newer (ts=500)
        db.transactions().insert(
            TransactionEntity(
                id = 1L,
                dateEpochDay = 20_000L,
                description = "Local Stale Edit",
                amountPaise = 1_000L,
                categoryId = 1L,
                accountId = 1L,
                syncId = "tx-a",
                syncStatus = SyncStatus.PENDING_UPDATE,
                updatedAt = 200L,
                serverUpdatedAt = 100L,
            )
        )
        // Tx B: local PENDING_UPDATE (ts=900) beats remote older (ts=400)
        db.transactions().insert(
            TransactionEntity(
                id = 2L,
                dateEpochDay = 20_000L,
                description = "Local Newer Edit",
                amountPaise = 2_000L,
                categoryId = 1L,
                accountId = 1L,
                syncId = "tx-b",
                syncStatus = SyncStatus.PENDING_UPDATE,
                updatedAt = 900L,
                serverUpdatedAt = 100L,
            )
        )
        // Tx C: local SYNCED deleted remotely via deletedAt tombstone
        db.transactions().insert(
            TransactionEntity(
                id = 3L,
                dateEpochDay = 20_000L,
                description = "To Delete",
                amountPaise = 3_000L,
                categoryId = 1L,
                accountId = 1L,
                syncId = "tx-c",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )

        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(
                syncId = "tx-a",
                userId = "user-1",
                dateEpochDay = 20_000L,
                description = "Remote Newer Wins",
                amountPaise = 1_500L,
                categorySyncId = "cat-1",
                accountSyncId = "acc-1",
                updatedAt = 500L,
                serverUpdatedAt = 500L,
            ),
            TransactionRemoteDto(
                syncId = "tx-b",
                userId = "user-1",
                dateEpochDay = 20_000L,
                description = "Remote Older Stale",
                amountPaise = 2_100L,
                categorySyncId = "cat-1",
                accountSyncId = "acc-1",
                updatedAt = 400L,
                serverUpdatedAt = 400L,
            ),
            TransactionRemoteDto(
                syncId = "tx-c",
                userId = "user-1",
                dateEpochDay = 20_000L,
                description = "To Delete",
                amountPaise = 3_000L,
                categorySyncId = "cat-1",
                accountSyncId = "acc-1",
                updatedAt = 800L,
                serverUpdatedAt = 800L,
                deletedAt = 800L,
            ),
        )

        val outcome = engine.syncNow()
        assertEquals(SyncOutcome.Success(widgetTablesMutated = true), outcome)

        val txA = db.transactionsList.first { it.id == 1L }
        assertEquals("Remote Newer Wins", txA.description)
        assertEquals(1_500L, txA.amountPaise)
        assertEquals(SyncStatus.SYNCED, txA.syncStatus)

        val txB = db.transactionsList.first { it.id == 2L }
        assertEquals("Local Newer Edit", txB.description)
        assertEquals(SyncStatus.SYNCED, txB.syncStatus)
        val remoteB = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-b") as TransactionRemoteDto
        assertEquals("Local Newer Edit", remoteB.description)

        val txC = db.transactionsList.first { it.id == 3L }
        assertEquals(800L, txC.deletedAt)
        assertEquals(SyncStatus.SYNCED, txC.syncStatus)
        assertNull(db.transactions().getById(3L))

        // Second run with only non-widget remote change (budget) does not mark widgetTablesMutated
        transport.seedRemote(
            SyncTables.BUDGETS,
            BudgetRemoteDto(
                syncId = "budget-1",
                userId = "user-1",
                categorySyncId = "cat-1",
                monthKey = "2026-12",
                limitPaise = 10_000_00L,
                updatedAt = 950L,
                serverUpdatedAt = 950L,
            ),
        )
        val secondOutcome = engine.syncNow()
        assertEquals(SyncOutcome.Success(widgetTablesMutated = false), secondOutcome)
    }

    @Test
    fun inflightEditDuringPush_preservesDirtyStatusAndRepushesOnNextSync() = runBlocking {
        val db = InMemorySyncDatabase()
        var injectedInFlightEdit = false
        val transport = FakeRemoteTransport(
            onBeforeUpsertAck = { table, rows ->
                if (table == SyncTables.ACCOUNTS && !injectedInFlightEdit) {
                    injectedInFlightEdit = true
                    val targetSyncId = rows.first().syncId
                    val cur = db.accountsList.first { it.syncId == targetSyncId }
                    db.accounts().update(
                        cur.copy(
                            name = "Edited While Uploading",
                            updatedAt = 2_000L,
                            syncStatus = SyncStatus.PENDING_UPDATE,
                        )
                    )
                }
            },
        )
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 4_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Initial Name",
                syncId = "acc-inflight",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 1_000L,
            )
        )

        engine.syncNow()

        // In-flight edit bumped updatedAt from 1_000L -> 2_000L, so Push must NOT mark it SYNCED
        val afterFirst = db.accountsList.single()
        assertEquals("Edited While Uploading", afterFirst.name)
        assertEquals(SyncStatus.PENDING_UPDATE, afterFirst.syncStatus)

        // Second sync uploads the newer version and marks it SYNCED
        engine.syncNow()
        val afterSecond = db.accountsList.single()
        assertEquals(SyncStatus.SYNCED, afterSecond.syncStatus)
        val remoteAcc = transport.remoteTables[SyncTables.ACCOUNTS]?.get("acc-inflight") as AccountRemoteDto
        assertEquals("Edited While Uploading", remoteAcc.name)
    }

    @Test
    fun optInIsolation_disabledCoordinatorNeverSchedulesWorkManager() {
        var enabled = false
        val scheduler = RecordingSyncWorkScheduler()
        val coordinator = WorkManagerSyncCoordinator(
            isEnabledCheck = { enabled },
            scheduler = scheduler,
        )

        assertFalse(coordinator.isEnabled())
        coordinator.onLocalMutation(SyncTables.TRANSACTIONS)
        coordinator.onLocalMutation(SyncTables.ACCOUNTS)
        coordinator.requestImmediateSync()
        coordinator.ensurePeriodicScheduled()

        assertEquals(0, scheduler.debouncedCount)
        assertEquals(0, scheduler.immediateCount)
        assertEquals(0, scheduler.periodicCount)

        enabled = true
        assertTrue(coordinator.isEnabled())
        coordinator.onLocalMutation(SyncTables.TRANSACTIONS)
        coordinator.requestImmediateSync()
        coordinator.ensurePeriodicScheduled()
        coordinator.cancelAll()

        assertEquals(1, scheduler.debouncedCount)
        assertEquals(1, scheduler.immediateCount)
        assertEquals(1, scheduler.periodicCount)
        assertEquals(1, scheduler.cancelCount)
    }

    @Test
    fun uniqueConflict23505RetriesAfterPull_andAuth401RefreshFailureIsPermanent() = runBlocking {
        // 1. 23505 unique conflict triggers Pull -> Reconcile -> retry Push once and succeeds
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(failFirstPushWith23505ForTable = SyncTables.CATEGORIES)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 5_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.categories().insert(
            CategoryEntity(
                id = 1L,
                name = "Food",
                externalKey = "default_expense_food",
                syncId = "local-cat-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 200L,
            )
        )
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = "remote-cat-1",
                userId = "user-1",
                name = "Food",
                externalKey = "default_expense_food",
                updatedAt = 100L,
                serverUpdatedAt = 5_100L,
            ),
        )
        // Advance pull cursor past 0 so initial pull returns empty and force 23505 on first push
        db.syncMetadata().upsert(SyncMetadataEntity(SyncTables.CATEGORIES, lastServerUpdatedAt = 5_100L))
        // Inject newer remote row that only gets discovered when conflict retry resets or pulls after 23505
        transport.replaceRemoteOn23505(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = "remote-cat-1",
                userId = "user-1",
                name = "Food Remote",
                externalKey = "default_expense_food",
                updatedAt = 150L,
                serverUpdatedAt = 5_200L,
            ),
        )

        val conflictOutcome = engine.syncNow()
        assertTrue(conflictOutcome is SyncOutcome.Success)
        assertEquals("remote-cat-1", db.categoriesList.single().syncId)
        assertEquals(SyncStatus.SYNCED, db.categoriesList.single().syncStatus)

        // 2. 401 -> single refreshSession attempt -> still unauthorized => PermanentFailure
        transport.forceAuthFailure = true
        transport.refreshSucceeds = false
        val authOutcome = engine.syncNow()
        assertTrue(authOutcome is SyncOutcome.PermanentFailure)
        assertEquals(1, transport.refreshCallCount)
        assertNotNull(db.syncMetadata().getByTable(SyncTables.ACCOUNTS)?.lastError)
    }

    @Test
    fun pullPagination_handles500RowBoundaryWithDuplicateServerTimestamps() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 6_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.categories().insert(
            CategoryEntity(
                id = 1L,
                name = "General",
                syncId = "cat-page",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )
        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Bank",
                syncId = "acc-page",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )

        // Seed 505 transactions where boundary rows around index 500 share identical serverUpdatedAt = 5_000L
        val seeded = (1..505).map { i ->
            val ts = when {
                i in 495..503 -> 5_000L
                i > 503 -> 5_000L + (i - 503)
                else -> 4_000L + i
            }
            TransactionRemoteDto(
                syncId = "tx-page-${i.toString().padStart(4, '0')}",
                userId = "user-1",
                dateEpochDay = 20_000L,
                description = "Row $i",
                amountPaise = 100L * i,
                categorySyncId = "cat-page",
                accountSyncId = "acc-page",
                updatedAt = ts,
                serverUpdatedAt = ts,
            )
        }
        transport.seedRemote(SyncTables.TRANSACTIONS, *seeded.toTypedArray())

        val outcome = engine.syncNow()
        assertEquals(SyncOutcome.Success(widgetTablesMutated = true), outcome)
        assertEquals(505, db.transactionsList.size)
        assertEquals(505, db.transactionsList.map { it.syncId }.toSet().size)
        // Persisted cursor advances to the final pulled row's timestamp once last page (< 500) completes
        assertEquals(5_002L, db.syncMetadata().getByTable(SyncTables.TRANSACTIONS)?.lastServerUpdatedAt)
    }

    @Test
    fun blankExternalKeysAndHashes_normalizedToNullAcrossDtosAndPush() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 7_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Wallet",
                syncId = "acc-blank-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        db.categories().insertAll(
            listOf(
                CategoryEntity(
                    id = 1L,
                    name = "Coffee",
                    externalKey = "",
                    syncId = "cat-blank-1",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 101L,
                ),
                CategoryEntity(
                    id = 2L,
                    name = "Snacks",
                    externalKey = "   ",
                    syncId = "cat-blank-2",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 102L,
                ),
            )
        )
        db.transactions().insertAll(
            listOf(
                TransactionEntity(
                    id = 1L,
                    dateEpochDay = 20_000L,
                    description = "Tx 1",
                    amountPaise = 100L,
                    categoryId = 1L,
                    accountId = 1L,
                    externalHash = "",
                    settlementGroupId = "  ",
                    syncId = "tx-blank-1",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 103L,
                ),
                TransactionEntity(
                    id = 2L,
                    dateEpochDay = 20_000L,
                    description = "Tx 2",
                    amountPaise = 200L,
                    categoryId = 2L,
                    accountId = 1L,
                    externalHash = "\t",
                    syncId = "tx-blank-2",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 104L,
                ),
            )
        )

        val mappedCat = SyncEntityMapper.categoryToDto(db.categoriesList.first(), "user-1")
        assertNull(mappedCat.externalKey)
        val mappedTx = SyncEntityMapper.transactionToDto(
            db.transactionsList.first(),
            "user-1",
            SyncIdMapper(db.syncQueries()).apply { preloadReferencedTables() },
        ) as MappedPushRow.Ready
        assertNull((mappedTx.dto as TransactionRemoteDto).externalHash)

        val outcome = engine.syncNow()
        assertEquals(SyncOutcome.Success(widgetTablesMutated = false), outcome)
        assertTrue(db.categoriesList.all { it.externalKey == null && it.syncStatus == SyncStatus.SYNCED })
        assertTrue(db.transactionsList.all { it.externalHash == null && it.syncStatus == SyncStatus.SYNCED })
    }

    @Test
    fun duplicateLocalExternalKeys_prePushDeduplicationPreventsDeadlock() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 8_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Pre-seed remote with canonical expense Food already synced
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = "cat-food-canonical",
                userId = "user-1",
                name = "Food",
                externalKey = "default_expense_food",
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            ),
        )
        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Cash",
                syncId = "acc-dup-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        // Local has TWO active Other categories sharing default_expense_other AND a duplicate Food alongside synced Food
        db.categories().insertAll(
            listOf(
                CategoryEntity(
                    id = 1L,
                    name = "Food",
                    externalKey = "default_expense_food",
                    syncId = "cat-food-canonical",
                    syncStatus = SyncStatus.SYNCED,
                    updatedAt = 100L,
                    serverUpdatedAt = 100L,
                ),
                CategoryEntity(
                    id = 2L,
                    name = "Other",
                    isSystemFallback = true,
                    externalKey = "default_expense_other",
                    syncId = "cat-other-fallback",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 200L,
                ),
                CategoryEntity(
                    id = 3L,
                    name = "Other Duplicate",
                    isSystemFallback = false,
                    externalKey = "default_expense_other",
                    syncId = "cat-other-dup",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 201L,
                ),
                CategoryEntity(
                    id = 4L,
                    name = "Food Custom Dup",
                    externalKey = "default_expense_food",
                    syncId = "cat-food-dup",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 202L,
                ),
            )
        )
        // Also duplicate local transactions sharing externalHash
        db.transactions().insertAll(
            listOf(
                TransactionEntity(
                    id = 1L,
                    dateEpochDay = 20_010L,
                    description = "UPI 1",
                    amountPaise = 500L,
                    categoryId = 2L,
                    accountId = 1L,
                    externalHash = "dup-upi-hash",
                    syncId = "tx-dup-1",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 300L,
                ),
                TransactionEntity(
                    id = 2L,
                    dateEpochDay = 20_010L,
                    description = "UPI 2",
                    amountPaise = 500L,
                    categoryId = 2L,
                    accountId = 1L,
                    externalHash = "dup-upi-hash",
                    syncId = "tx-dup-2",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 301L,
                ),
            )
        )

        val outcome = engine.syncNow()
        assertTrue("Expected Success even with duplicate local keys, got $outcome", outcome is SyncOutcome.Success)

        // Canonical rows keep their keys; duplicate local rows had keys cleared and synced cleanly
        assertEquals("default_expense_food", db.categoriesList.first { it.id == 1L }.externalKey)
        assertEquals("default_expense_other", db.categoriesList.first { it.id == 2L }.externalKey)
        assertNull(db.categoriesList.first { it.id == 3L }.externalKey)
        assertNull(db.categoriesList.first { it.id == 4L }.externalKey)
        assertTrue(db.categoriesList.all { it.syncStatus == SyncStatus.SYNCED })

        assertEquals("dup-upi-hash", db.transactionsList.first { it.id == 1L }.externalHash)
        assertNull(db.transactionsList.first { it.id == 2L }.externalHash)
        assertTrue(db.transactionsList.all { it.syncStatus == SyncStatus.SYNCED })
    }

    @Test
    fun defaultCategoryKeys_expenseVsIncomeDistinctAndCustomCategoriesStayNull() = runBlocking {
        // 1. All 19 canonical categories produce strictly disjoint keys, and legacy aliases normalize cleanly
        val keys = StandardCategories.ALL.map { spec ->
            DefaultCategoryKeys.externalKeyFor(spec.name, spec.isIncomeCategory)
                ?: fail("Expected canonical key for (${spec.name}, income=${spec.isIncomeCategory})")
        }
        assertEquals(19, keys.size)
        assertEquals(19, keys.toSet().size)

        // Legacy names consolidate cleanly onto their canonical keys
        assertEquals("default_expense_food_dining", DefaultCategoryKeys.externalKeyFor("Food", isIncomeCategory = false))
        assertEquals("default_expense_bills_utilities", DefaultCategoryKeys.externalKeyFor("Bills", isIncomeCategory = false))
        assertEquals("default_income_refund", DefaultCategoryKeys.externalKeyFor("Refunds", isIncomeCategory = true))
        assertEquals("default_income_interest", DefaultCategoryKeys.externalKeyFor("FD Interest", isIncomeCategory = true))
        assertEquals("default_expense_food_dining", DefaultCategoryKeys.normalizeExternalKey("default_expense_food"))
        assertEquals("default_income_refund", DefaultCategoryKeys.normalizeExternalKey("default_income_refunds"))
        assertEquals("default_income_interest", DefaultCategoryKeys.normalizeExternalKey("system_income_fd_interest"))

        // Retired legacy-only names and non-canonical pairs return null
        assertNull(DefaultCategoryKeys.externalKeyFor("Other", isIncomeCategory = true))
        assertNull(DefaultCategoryKeys.externalKeyFor("Other income", isIncomeCategory = true))
        assertNull(DefaultCategoryKeys.externalKeyFor("Freelance", isIncomeCategory = true))
        assertNull(DefaultCategoryKeys.externalKeyFor("Freelance Income", isIncomeCategory = true))
        assertNotEquals(
            DefaultCategoryKeys.externalKeyFor("Other", isIncomeCategory = false),
            DefaultCategoryKeys.externalKeyFor("Transfer", isIncomeCategory = true),
        )

        // Non-system round-off or non-fallback "Other" must not claim system canonical keys
        assertNull(
            DefaultCategoryKeys.canonicalKeyFor(
                name = "Net Settlement Round-off",
                isIncomeCategory = false,
                isSystemFallback = false,
                isSystemCategory = false,
            )
        )
        assertNull(
            DefaultCategoryKeys.canonicalKeyFor(
                name = "Other",
                isIncomeCategory = false,
                isSystemFallback = false,
                isSystemCategory = false,
            )
        )
        assertEquals(
            "system_roundoff_expense",
            DefaultCategoryKeys.canonicalKeyFor(
                name = "Net Settlement Round-off",
                isIncomeCategory = false,
                isSystemFallback = false,
                isSystemCategory = true,
            )
        )

        // 2. FinanceRepository.addCategory leaves custom categories with externalKey = null,
        // and BackupRepository.restore deduplicates duplicate categories and normalizes keys
        val db = InMemorySyncDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        assertEquals(19, db.categoriesList.size) // All 19 canonical categories (10 Expense + 9 Income)
        repo.addCategory(name = "Hobby Club", income = false)
        val addedCustom = db.categoriesList.last()
        assertEquals("Hobby Club", addedCustom.name)
        assertNull(addedCustom.externalKey)

        val backupJson = """
            {
              "format": "spendtrack-backup",
              "version": 1,
              "accounts": [{"id": 1, "name": "Cash", "bank": "", "masked": "", "balance": 0, "card": false}],
              "categories": [
                {"id": 1, "name": "Other", "income": false, "fallback": false},
                {"id": 2, "name": "Other", "income": false, "fallback": true},
                {"id": 3, "name": "Transfer", "income": true, "fallback": true},
                {"id": 4, "name": "Other", "income": true, "fallback": false}
              ],
              "transactions": [], "budgets": [], "loans": [], "owed": [],
              "settlementAllocations": [], "people": [], "cardPayments": [],
              "fixedDeposits": [], "recurringTransactions": [], "recurringOccurrences": []
            }
        """.trimIndent()
        BackupRepository(db).restore(backupJson)
        val restoredOtherExpense = db.categoriesList.filter { !it.isIncomeCategory && it.name == "Other" }
        assertEquals(2, restoredOtherExpense.size)
        assertNull(restoredOtherExpense.first { !it.isSystemFallback }.externalKey)
        assertEquals("default_expense_other", restoredOtherExpense.first { it.isSystemFallback }.externalKey)
        assertEquals(
            "default_income_transfer",
            db.categoriesList.first { it.isIncomeCategory && it.name == "Transfer" }.externalKey,
        )
        assertNull(db.categoriesList.first { it.isIncomeCategory && it.name == "Other" }.externalKey)
    }

    @Test
    fun syncErrorSanitizer_stripsHttpUrlAndAuthorizationHeaders() {
        val rawSupabaseError = """
            duplicate key value violates unique constraint "uidx_categories_user_external_key" (Code: 23505)
            URL: https://abcd1234.supabase.co/rest/v1/categories?on_conflict=sync_id&select=*
            Headers: {Authorization=[Bearer eyJhbGciOi.secret.token], apikey=[eyJhbGciOi.anon.key]}
        """.trimIndent()

        val clean = SyncErrorSanitizer.sanitize(rawSupabaseError)
        assertTrue(clean.contains("uidx_categories_user_external_key"))
        assertTrue(clean.contains("23505"))
        assertFalse(clean.contains("URL:", ignoreCase = true))
        assertFalse(clean.contains("Headers:", ignoreCase = true))
        assertFalse(clean.contains("https://"))
        assertFalse(clean.contains("Authorization", ignoreCase = true))
        assertFalse(clean.contains("apikey", ignoreCase = true))
        assertFalse(clean.contains("Bearer", ignoreCase = true))
    }

    @Test
    fun httpRequestException_sanitizesLongUrlAndExtractsReasonWithTableName() {
        val longQuery = "a=".repeat(200)
        val requestBuilder = HttpRequestBuilder().apply {
            method = HttpMethod.Post
            url("https://abcd1234.supabase.co/rest/v1/categories?on_conflict=sync_id&$longQuery%22is_")
        }
        val httpException = HttpRequestException("SocketTimeoutException", requestBuilder)

        val sanitized = SyncErrorSanitizer.sanitize(
            raw = httpException.message,
            throwable = httpException,
            table = SyncTables.CATEGORIES,
        )
        assertEquals("categories: SocketTimeoutException", sanitized)
        assertFalse(sanitized.contains("https://"))
        assertFalse(sanitized.contains("HTTP request to"))

        // Also verifies direct long "HTTP request to https://... failed with message: SocketTimeoutException" string
        val rawMsg = "HTTP request to https://abcd1234.supabase.co/rest/v1/categories?$longQuery (POST) " +
            "failed with message: SocketTimeoutException"
        assertEquals(
            "categories: SocketTimeoutException",
            SyncErrorSanitizer.sanitize(rawMsg, table = SyncTables.CATEGORIES),
        )

        // Also handles previously stored truncated URL strings gracefully with zero URL leak
        val truncatedLegacy = "HTTP request to https://abcd1234.supabase.co/rest/v1/categories?on_conflict=sync_id&columns=%22is_"
        val cleanLegacy = SyncErrorSanitizer.sanitize(truncatedLegacy)
        assertEquals("categories: Network request failed", cleanLegacy)
        assertFalse(cleanLegacy.contains("https://"))
    }

    @Test
    fun softDeletedParent_childResolvesParentSyncIdAndPushesCleanly() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 9_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Soft-deleted parent account & soft-deleted category (still present in Room mappings)
        db.accounts().insert(
            AccountEntity(
                id = 2L,
                name = "Closed Slice Savings",
                syncId = "acc-parent-del",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
                deletedAt = 100L,
            )
        )
        db.categories().insert(
            CategoryEntity(
                id = 5L,
                name = "Archived Category",
                syncId = "cat-del",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
                deletedAt = 100L,
            )
        )
        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Child Pocket",
                isSliceAtom = true,
                parentAccountId = 2L,
                syncId = "acc-child-active",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 200L,
            )
        )
        db.budgets().insert(
            BudgetEntity(
                id = 10L,
                categoryId = 5L,
                monthKey = "2026-12",
                limitPaise = 50_000L,
                syncId = "budget-with-del-cat",
                syncStatus = SyncStatus.PENDING_DELETE,
                updatedAt = 210L,
                serverUpdatedAt = 100L,
                deletedAt = 210L,
            )
        )

        val outcome = engine.syncNow()
        assertEquals(SyncOutcome.Success(widgetTablesMutated = false, deferredCount = 0, deferredSummary = null), outcome)

        val remoteChild = transport.remoteTables[SyncTables.ACCOUNTS]?.get("acc-child-active") as AccountRemoteDto
        assertEquals("acc-parent-del", remoteChild.parentAccountSyncId)
        val remoteBudget = transport.remoteTables[SyncTables.BUDGETS]?.get("budget-with-del-cat") as BudgetRemoteDto
        assertEquals("cat-del", remoteBudget.categorySyncId)
        assertEquals(SyncStatus.SYNCED, db.accountsList.first { it.id == 1L }.syncStatus)
        assertEquals(SyncStatus.SYNCED, db.budgetsList.first { it.id == 10L }.syncStatus)
    }

    @Test
    fun failClosedForeignKeys_defersMissingPositiveParentsAndMapsSentinelsToNull() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 10_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.categories().insert(
            CategoryEntity(
                id = 5L,
                name = "Bills and Utilities",
                externalKey = "default_expense_bills_utilities",
                syncId = "cat-valid-5",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        // Account with missing positive parentAccountId (999) defers fail-closed; sentinel 0L maps to null
        db.accounts().insertAll(
            listOf(
                AccountEntity(
                    id = 1L,
                    name = "Dangling Child",
                    isSliceAtom = true,
                    parentAccountId = 999L,
                    syncId = "acc-dangling-parent",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 101L,
                ),
                AccountEntity(
                    id = 2L,
                    name = "Credit Card",
                    isCreditCard = true,
                    parentAccountId = 0L,
                    syncId = "acc-zero-parent",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 102L,
                ),
            )
        )
        // Missing positive parent FKs defer fail-closed instead of writing nulled FKs to Supabase
        db.transactions().insert(
            TransactionEntity(
                id = 10L,
                dateEpochDay = 20_050L,
                description = "Transfer w/ missing optional FKs",
                amountPaise = 1_000L,
                categoryId = 0L,
                accountId = 999L,
                type = TransactionType.TRANSFER,
                destinationAccountId = 888L,
                originalExpenseId = 777L,
                syncId = "tx-dangling-fks",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 103L,
            )
        )
        db.owed().insertAll(
            listOf(
                OwedEntity(
                    id = 20L,
                    personName = "Sam",
                    amountPaise = 500L,
                    direction = OwedDirection.OWED_TO_ME,
                    sourceTransactionId = 777L,
                    linkedTransactionId = -1L,
                    syncId = "owed-dangling-tx",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 104L,
                ),
                // Standalone owed with no sourceTransactionId and sentinel -1L linkedTransactionId pushes cleanly
                OwedEntity(
                    id = 21L,
                    personName = "Alex",
                    amountPaise = 600L,
                    direction = OwedDirection.OWED_TO_ME,
                    sourceTransactionId = null,
                    linkedTransactionId = -1L,
                    syncId = "owed-standalone-valid",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 104L,
                ),
            )
        )
        db.cardPayments().insertAll(
            listOf(
                CardPaymentEntity(
                    id = 30L,
                    cardAccountId = 2L,
                    sourceAccountId = 2L,
                    amountPaise = 2_000L,
                    dateEpochDay = 20_050L,
                    transactionId = 777L,
                    syncId = "cp-missing-opt-tx",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 105L,
                ),
                // Standalone imported card payment with sourceAccountId=0L and null transactionId pushes cleanly
                CardPaymentEntity(
                    id = 31L,
                    cardAccountId = 2L,
                    sourceAccountId = 0L,
                    amountPaise = 1_500L,
                    dateEpochDay = 20_050L,
                    transactionId = null,
                    syncId = "cp-standalone-valid",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 105L,
                ),
            )
        )
        db.recurringTransactions().insert(
            RecurringTransactionEntity(
                id = 41L,
                description = "Recurring Pocket Transfer",
                amountPaise = 5_000L,
                categoryId = 0L,
                accountId = 2L,
                type = TransactionType.TRANSFER,
                startDateEpochDay = 20_000L,
                nextOccurrenceEpochDay = 20_030L,
                destinationAccountId = 2L,
                syncId = "rec-transfer-zero-cat",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 108L,
            ),
        )
        // Orphaned merchant rule categoryId is healed to fallback categoryId=5L before push
        db.merchantRules().upsert(
            MerchantRuleEntity(
                normalizedMerchant = "uber",
                categoryId = 999L,
                syncId = "mr-dangling-cat",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 107L,
            )
        )

        val outcome = engine.syncNow() as SyncOutcome.Success
        // Exactly the 4 rows with missing positive parent FKs are deferred fail-closed (accounts, transactions, owed, card_payments)
        assertEquals(4, outcome.deferredCount)
        assertNull(transport.remoteTables[SyncTables.ACCOUNTS]?.get("acc-dangling-parent"))
        assertNull(transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-dangling-fks"))
        assertNull(transport.remoteTables[SyncTables.OWED]?.get("owed-dangling-tx"))
        assertNull(transport.remoteTables[SyncTables.CARD_PAYMENTS]?.get("cp-missing-opt-tx"))

        // Valid sentinels pushed cleanly with null remote optional FKs
        val remoteAcc = transport.remoteTables[SyncTables.ACCOUNTS]?.get("acc-zero-parent") as AccountRemoteDto
        assertNull(remoteAcc.parentAccountSyncId)
        val remoteOwed = transport.remoteTables[SyncTables.OWED]?.get("owed-standalone-valid") as OwedRemoteDto
        assertNull(remoteOwed.sourceTransactionSyncId)
        assertNull(remoteOwed.linkedTransactionSyncId)
        val remoteCp = transport.remoteTables[SyncTables.CARD_PAYMENTS]?.get("cp-standalone-valid") as CardPaymentRemoteDto
        assertNull(remoteCp.sourceAccountSyncId)
        assertNull(remoteCp.transactionSyncId)
        val remoteRecTransfer = transport.remoteTables[SyncTables.RECURRING_TRANSACTIONS]?.get("rec-transfer-zero-cat") as RecurringTransactionRemoteDto
        assertNull(remoteRecTransfer.categorySyncId)
        assertEquals("acc-zero-parent", remoteRecTransfer.destinationAccountSyncId)
        val remoteMr = transport.remoteTables[SyncTables.MERCHANT_RULES]?.get("mr-dangling-cat") as MerchantRuleRemoteDto
        assertEquals("cat-valid-5", remoteMr.categorySyncId)

        // Deferred rows remain dirty locally for retry while valid rows cleared dirty flags
        assertEquals(1, db.syncQueries().getDirtyAccounts().size)
        assertEquals(1, db.syncQueries().getDirtyTransactions().size)
        assertEquals(1, db.syncQueries().getDirtyOwed().size)
        assertEquals(1, db.syncQueries().getDirtyCardPayments().size)
        assertEquals(0, db.syncQueries().getDirtyRecurringTransactions().size)
        assertEquals(0, db.syncQueries().getDirtyMerchantRules().size)
    }

    @Test
    fun orphanedRequiredForeignKey_surfacesDiagnosticMessageInSyncUiState() = runBlocking {
        SyncRuntimeStatus.reset()
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 11_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.categories().insert(
            CategoryEntity(
                id = 1L,
                name = "Food",
                syncId = "cat-food-ok",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        // Orphaned required FK: BudgetEntity pointing to non-existent categoryId = 9999
        db.budgets().insert(
            BudgetEntity(
                id = 50L,
                categoryId = 9999L,
                monthKey = "2026-12",
                limitPaise = 20_000L,
                syncId = "budget-orphan-50",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 101L,
            )
        )

        val outcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(1, outcome.deferredCount)
        assertEquals("1 row skipped (missing parent in categories)", outcome.deferredSummary)
        assertEquals(SyncStatus.SYNCED, db.categoriesList.single().syncStatus)
        assertEquals(SyncStatus.PENDING_CREATE, db.budgetsList.single().syncStatus)

        // Runtime status surfaces the deferred diagnostic warning alongside null lastError
        val status = SyncRuntimeStatus.state.value
        assertEquals(1, status.deferredCount)
        assertEquals("1 row skipped (missing parent in categories)", status.deferredSummary)
        assertNull(status.lastError)

        // Once repaired / removed, subsequent sync clears deferredCount back to 0
        db.budgets().delete(db.budgetsList.single())
        val second = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, second.deferredCount)
        assertNull(second.deferredSummary)
        assertEquals(0, SyncRuntimeStatus.state.value.deferredCount)
        assertNull(SyncRuntimeStatus.state.value.deferredSummary)
    }

    @Test
    fun backupRestore_preservesSyncIdsAndExternalHashAndClearsCursors_preventingCloudDuplicates() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 12_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.categories().insert(
            CategoryEntity(
                id = 1L,
                name = "Food",
                externalKey = "default_expense_food",
                syncId = "cat-food-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 100L,
            )
        )
        db.accounts().insert(
            AccountEntity(
                id = 2L,
                name = "HDFC",
                balancePaise = 50_000L,
                syncId = "acc-hdfc-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 101L,
            )
        )
        db.transactions().insert(
            TransactionEntity(
                id = 3L,
                dateEpochDay = 20_000L,
                description = "Lunch",
                amountPaise = 1_500L,
                categoryId = 1L,
                accountId = 2L,
                type = TransactionType.EXPENSE,
                externalHash = "ext-hash-lunch-1",
                syncId = "tx-lunch-1",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 102L,
            )
        )

        assertTrue(engine.syncNow() is SyncOutcome.Success)
        assertEquals(1, transport.remoteTables[SyncTables.ACCOUNTS]?.size)
        assertEquals(1, transport.remoteTables[SyncTables.TRANSACTIONS]?.size)
        assertNotNull(db.syncMetadata().getByTable(SyncTables.ACCOUNTS))

        val exported = BackupRepository(db).export()

        // Simulate restoring backup onto device with stale sync_metadata cursors
        db.syncMetadata().upsert(
            SyncMetadataEntity(tableName = SyncTables.ACCOUNTS, lastServerUpdatedAt = 99_999L, lastSyncedAtEpochMs = 5_000L)
        )
        BackupRepository(db).restore(exported)

        // Cursors cleared and syncId/externalHash preserved
        assertTrue(db.syncMetadata().getAll().isEmpty())
        assertEquals("acc-hdfc-1", db.accountsList.single().syncId)
        assertEquals("tx-lunch-1", db.transactionsList.single().syncId)
        assertEquals("ext-hash-lunch-1", db.transactionsList.single().externalHash)

        // Sync after restore must reconcile without duplicating accounts or transactions remotely
        val afterRestoreOutcome = engine.syncNow()
        assertTrue(afterRestoreOutcome is SyncOutcome.Success)
        assertEquals(1, transport.remoteTables[SyncTables.ACCOUNTS]?.size)
        assertEquals(1, transport.remoteTables[SyncTables.TRANSACTIONS]?.size)
        assertEquals(SyncStatus.SYNCED, db.accountsList.single().syncStatus)
        assertEquals(SyncStatus.SYNCED, db.transactionsList.single().syncStatus)
    }

    @Test
    fun syncErrorLogging_neverPassesRawThrowableToLogE() {
        val candidates = listOf(
            java.io.File("src/main/java/com/spendtrack/app/sync/engine/SyncEngine.kt"),
            java.io.File("app/src/main/java/com/spendtrack/app/sync/engine/SyncEngine.kt"),
            java.io.File("src/main/java/com/spendtrack/app/sync/remote/SyncRemoteTransport.kt"),
            java.io.File("app/src/main/java/com/spendtrack/app/sync/remote/SyncRemoteTransport.kt"),
        ).filter { it.exists() }
        assertTrue(candidates.size == 2)
        val logECallWithTrailingArg = Regex("""Log\.e\([^)]*,\s*[^,)]+,\s*[^)]+\)""")
        for (file in candidates) {
            val content = file.readText()
            assertFalse(
                "${file.name} must never pass raw Throwable to Log.e",
                logECallWithTrailingArg.containsMatchIn(content),
            )
        }
    }

    @Test
    fun financeRepository_addSharedTransaction_restoresSoftDeletedPersonInsteadOfCrashing() = runBlocking {
        val db = InMemorySyncDatabase()
        val repo = FinanceRepository(db)

        val accountId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 10_000L))
        val catId = db.categories().insert(CategoryEntity(name = "Food"))
        db.people().insert(
            PersonEntity(
                name = "Alice",
                normalizedName = "alice",
                isActive = false,
                syncId = "person-alice-1",
                syncStatus = SyncStatus.PENDING_DELETE,
                updatedAt = 500L,
                serverUpdatedAt = 400L,
                deletedAt = 500L,
            )
        )

        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = 20_000L,
                description = "Dinner with Alice",
                amountPaise = 2_000L,
                categoryId = catId,
                accountId = accountId,
                type = TransactionType.EXPENSE,
                isShared = true,
                mySharePaise = 1_000L,
                sharedWith = "Alice",
            )
        )
        assertTrue(txId > 0L)
        assertEquals(1, db.peopleList.size)
        val restored = db.peopleList.single()
        assertNull(restored.deletedAt)
        assertTrue(restored.isActive)
        assertEquals("person-alice-1", restored.syncId)
    }

    @Test
    fun pullTable_unresolvedChildFkDoesNotAdvanceCursor_andInsertsOnceParentArrives() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 20_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Seed parent account 1 + two FDs: fd-1 references acc-1, fd-2 references acc-missing (higher serverUpdatedAt)
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-1", userId = "user-1", name = "HDFC", balancePaise = 100_000L, updatedAt = 100L, serverUpdatedAt = 1_000L),
        )
        transport.seedRemote(
            SyncTables.FIXED_DEPOSITS,
            FixedDepositRemoteDto(
                syncId = "fd-1",
                userId = "user-1",
                name = "FD 1",
                linkedAccountSyncId = "acc-1",
                principalPaise = 50_000L,
                interestRateBps = 700,
                startDateEpochDay = 20_000L,
                maturityDateEpochDay = 20_365L,
                maturityAmountPaise = 53_500L,
                updatedAt = 100L,
                serverUpdatedAt = 1_001L,
            ),
            FixedDepositRemoteDto(
                syncId = "fd-2",
                userId = "user-1",
                name = "FD 2",
                linkedAccountSyncId = "acc-missing",
                principalPaise = 60_000L,
                interestRateBps = 700,
                startDateEpochDay = 20_000L,
                maturityDateEpochDay = 20_365L,
                maturityAmountPaise = 64_200L,
                updatedAt = 101L,
                serverUpdatedAt = 1_005L,
            ),
        )

        val firstOutcome = engine.syncNow()
        assertTrue(firstOutcome is SyncOutcome.Success)
        assertEquals(listOf("fd-1"), db.fixedDepositsList.map { it.syncId })
        val cursorAfterFirst = db.syncMetadata().getByTable(SyncTables.FIXED_DEPOSITS)?.lastServerUpdatedAt
        assertNotNull(cursorAfterFirst)
        assertTrue("Expected cursor ($cursorAfterFirst) < unresolved ts (1005)", cursorAfterFirst!! < 1_005L)

        // Now parent acc-missing arrives on remote
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-missing", userId = "user-1", name = "ICICI", balancePaise = 200_000L, updatedAt = 200L, serverUpdatedAt = 1_010L),
        )

        val secondOutcome = engine.syncNow()
        assertTrue(secondOutcome is SyncOutcome.Success)
        assertEquals(listOf("fd-1", "fd-2"), db.fixedDepositsList.sortedBy { it.syncId }.map { it.syncId })
        assertEquals(1_005L, db.syncMetadata().getByTable(SyncTables.FIXED_DEPOSITS)?.lastServerUpdatedAt)
    }

    @Test
    fun pullTable_crossPageSelfReferentialParentLinks_accountsAndTransactions() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 20_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Seed 505 accounts so child (serverUpdatedAt=1) is on page 1 and parent (serverUpdatedAt=505) is on page 2 (>500)
        val accountDtos = (1..505).map { idx ->
            AccountRemoteDto(
                syncId = "acc-$idx",
                userId = "user-1",
                name = "Account $idx",
                balancePaise = 1_000L,
                isSliceAtom = idx == 1,
                parentAccountSyncId = if (idx == 1) "acc-505" else null,
                updatedAt = 100L + idx,
                serverUpdatedAt = idx.toLong(),
            )
        }
        transport.seedRemote(SyncTables.ACCOUNTS, *accountDtos.toTypedArray())

        // Seed 505 transactions so refund child (serverUpdatedAt=1, !isLoanRepayment) is on page 1 and original expense (serverUpdatedAt=505) is on page 2
        val txDtos = (1..505).map { idx ->
            TransactionRemoteDto(
                syncId = "tx-$idx",
                userId = "user-1",
                dateEpochDay = 20_100L,
                description = "Tx $idx",
                amountPaise = 500L,
                accountSyncId = "acc-1",
                type = if (idx == 1) "INCOME" else "EXPENSE",
                originalExpenseSyncId = if (idx == 1) "tx-505" else null,
                isLoanRepayment = false,
                updatedAt = 100L + idx,
                serverUpdatedAt = idx.toLong(),
            )
        }
        transport.seedRemote(SyncTables.TRANSACTIONS, *txDtos.toTypedArray())

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        val childAcc = db.syncQueries().getAccountBySyncId("acc-1")!!
        val parentAcc = db.syncQueries().getAccountBySyncId("acc-505")!!
        assertEquals(parentAcc.id, childAcc.parentAccountId)

        val childTx = db.syncQueries().getTransactionBySyncId("tx-1")!!
        val parentTx = db.syncQueries().getTransactionBySyncId("tx-505")!!
        assertEquals(parentTx.id, childTx.originalExpenseId)
    }

    @Test
    fun budgets_duplicateCategoryMonthAcrossDevices_reconcilesWithout23505() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 30_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Local device created Food category + budget before pulling remote's existing Food budget for same month
        val catId = db.categories().insert(
            CategoryEntity(
                name = "Food",
                externalKey = "expense:food",
                syncId = "cat-food-local",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 500L,
            )
        )
        db.budgets().insert(
            BudgetEntity(
                categoryId = catId,
                monthKey = "2026-12",
                limitPaise = 50_000L,
                syncId = "budget-local",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 500L,
            )
        )

        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = "cat-food-remote",
                userId = "user-1",
                name = "Food",
                externalKey = "expense:food",
                updatedAt = 1_000L,
                serverUpdatedAt = 5_000L,
            )
        )
        transport.seedRemote(
            SyncTables.BUDGETS,
            BudgetRemoteDto(
                syncId = "budget-remote",
                userId = "user-1",
                categorySyncId = "cat-food-remote",
                monthKey = "2026-12",
                limitPaise = 80_000L,
                updatedAt = 1_000L,
                serverUpdatedAt = 5_001L,
            )
        )

        val outcome = engine.syncNow()
        assertTrue("Expected Success, got $outcome", outcome is SyncOutcome.Success)

        val activeBudgets = db.budgetsList.filter { it.deletedAt == null }
        assertEquals(1, activeBudgets.size)
        assertEquals("budget-remote", activeBudgets.single().syncId)
        assertEquals(80_000L, activeBudgets.single().limitPaise)
        assertEquals(SyncStatus.SYNCED, activeBudgets.single().syncStatus)

        val remoteActiveBudgets = transport.remoteTables[SyncTables.BUDGETS]!!.values
            .map { it as BudgetRemoteDto }
            .filter { it.deletedAt == null }
        assertEquals(1, remoteActiveBudgets.size)
        assertEquals("budget-remote", remoteActiveBudgets.single().syncId)
    }

    @Test
    fun backupAndSyncIntegration_multiTableRestoreAndPostRestoreSyncConvergeCleanly() = runBlocking {
        val db1 = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 40_000L

        val accId = db1.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 100_000L, syncId = "acc-int-1", updatedAt = 100L))
        val catId = db1.categories().insert(
            CategoryEntity(name = "Food", externalKey = "default_expense_food", syncId = "cat-int-1", updatedAt = 100L)
        )
        db1.budgets().insert(
            BudgetEntity(categoryId = catId, monthKey = "2026-12", limitPaise = 50_000L, syncId = "bud-int-1", updatedAt = 100L)
        )
        val txId = db1.transactions().insert(
            TransactionEntity(
                dateEpochDay = 20_780L,
                description = "Lunch",
                amountPaise = 1_500L,
                categoryId = catId,
                accountId = accId,
                type = TransactionType.EXPENSE,
                externalHash = "hash-int-1",
                syncId = "tx-int-1",
                updatedAt = 100L,
            )
        )
        db1.owed().insert(
            OwedEntity(
                personName = "Bob",
                amountPaise = 750L,
                direction = OwedDirection.OWED_TO_ME,
                sourceTransactionId = txId,
                syncId = "owed-int-1",
                updatedAt = 100L,
            )
        )

        val firstOutcome = SyncEngine(db1, transport, env, clock = { ++now }).syncNow()
        assertTrue(firstOutcome is SyncOutcome.Success)

        val backupJson = BackupRepository(db1).export()

        // Wipe & restore into a fresh local database, then run cloud sync again
        val db2 = InMemorySyncDatabase()
        BackupRepository(db2).restore(backupJson)

        val secondOutcome = SyncEngine(db2, transport, env, clock = { ++now }).syncNow()
        assertTrue(secondOutcome is SyncOutcome.Success)

        assertEquals(1, db2.accountsList.count { it.deletedAt == null })
        assertEquals(1, db2.categoriesList.count { it.deletedAt == null })
        assertEquals(1, db2.budgetsList.count { it.deletedAt == null })
        assertEquals(1, db2.transactionsList.count { it.deletedAt == null })
        assertEquals(1, db2.owedList.count { it.deletedAt == null })

        assertEquals(1, transport.remoteTables[SyncTables.ACCOUNTS]!!.size)
        assertEquals(1, transport.remoteTables[SyncTables.BUDGETS]!!.size)
        assertEquals(1, transport.remoteTables[SyncTables.TRANSACTIONS]!!.size)
        assertEquals(1, transport.remoteTables[SyncTables.OWED]!!.size)

        // Subsequent post-restore mutation pushes cleanly without duplicates
        val restoredBudget = db2.budgetsList.single()
        db2.budgets().update(
            restoredBudget.copy(
                limitPaise = 65_000L,
                updatedAt = restoredBudget.updatedAt + 1_000L,
                syncStatus = restoredBudget.syncStatus.nextOnLocalUpdate(),
            )
        )
        val thirdOutcome = SyncEngine(db2, transport, env, clock = { System.currentTimeMillis() + 2_000L }).syncNow()
        assertTrue(thirdOutcome is SyncOutcome.Success)
        assertEquals(65_000L, (transport.remoteTables[SyncTables.BUDGETS]!!["bud-int-1"] as BudgetRemoteDto).limitPaise)
    }

    @Test
    fun freshDevice_persistsDeletedParentTombstone_soActiveChildTransactionKeepsCategory() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 50_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Remote has a deleted parent category + account and an active transaction referencing them
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = "cat-del-1",
                userId = "user-1",
                name = "Legacy Category",
                updatedAt = 100L,
                serverUpdatedAt = 1_000L,
                deletedAt = 150L,
            ),
        )
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(
                syncId = "acc-del-1",
                userId = "user-1",
                name = "Closed Bank",
                balancePaise = 0L,
                updatedAt = 100L,
                serverUpdatedAt = 1_001L,
                deletedAt = 160L,
            ),
        )
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(
                syncId = "tx-with-del-parent",
                userId = "user-1",
                dateEpochDay = 20_780L,
                description = "Historical Expense",
                amountPaise = 1_200L,
                categorySyncId = "cat-del-1",
                accountSyncId = "acc-del-1",
                type = "EXPENSE",
                updatedAt = 110L,
                serverUpdatedAt = 1_002L,
            ),
        )

        val outcome = engine.syncNow()
        assertTrue("Expected Success, got $outcome", outcome is SyncOutcome.Success)

        val localCat = db.syncQueries().getCategoryBySyncId("cat-del-1")
        val localAcc = db.syncQueries().getAccountBySyncId("acc-del-1")
        assertNotNull("Deleted parent category tombstone must be persisted", localCat)
        assertNotNull(localCat!!.deletedAt)
        assertEquals(SyncStatus.SYNCED, localCat.syncStatus)
        assertNotNull("Deleted parent account tombstone must be persisted", localAcc)
        assertNotNull(localAcc!!.deletedAt)

        val localTx = db.syncQueries().getTransactionBySyncId("tx-with-del-parent")!!
        assertEquals(localCat.id, localTx.categoryId)
        assertEquals(localAcc.id, localTx.accountId)
        assertEquals(1_002L, db.syncMetadata().getByTable(SyncTables.TRANSACTIONS)?.lastServerUpdatedAt)
    }

    @Test
    fun remoteTombstone_doesNotOverwriteActiveLocalRowViaNaturalKeyFallback() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 60_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Local active budget (PENDING_CREATE, updatedAt=200)
        val catId = db.categories().insert(
            CategoryEntity(
                name = "Food",
                externalKey = "default_expense_food",
                syncId = "cat-food-sync",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 500L,
            )
        )
        db.budgets().insert(
            BudgetEntity(
                categoryId = catId,
                monthKey = "2026-12",
                limitPaise = 40_000L,
                syncId = "bud-local-active",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 200L,
            )
        )

        // Remote has category + an older/other soft-deleted budget sharing (cat-food-sync, 2026-12) with newer updatedAt
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(
                syncId = "cat-food-sync",
                userId = "user-1",
                name = "Food",
                externalKey = "default_expense_food",
                updatedAt = 100L,
                serverUpdatedAt = 500L,
            ),
        )
        transport.seedRemote(
            SyncTables.BUDGETS,
            BudgetRemoteDto(
                syncId = "bud-old-tombstone",
                userId = "user-1",
                categorySyncId = "cat-food-sync",
                monthKey = "2026-12",
                limitPaise = 20_000L,
                updatedAt = 500L,
                serverUpdatedAt = 600L,
                deletedAt = 500L,
            ),
        )

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        val localBudget = db.syncQueries().getBudgetBySyncId("bud-local-active")
        assertNotNull("Active local budget must NOT be overwritten by remote tombstone of different syncId", localBudget)
        assertNull(localBudget!!.deletedAt)
        assertEquals(40_000L, localBudget.limitPaise)
        assertEquals(SyncStatus.SYNCED, localBudget.syncStatus)
    }

    @Test
    fun unresolvedNonNullRemoteFk_onTransactionAndSelfParent_pausesCursorInsteadOfZeroingOut() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 70_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Remote transaction arrives with non-null categorySyncId & accountSyncId not present locally,
        // and an active child account whose parent account is missing completely.
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(
                syncId = "acc-orphan-child",
                userId = "user-1",
                name = "Atom Orphan",
                isSliceAtom = true,
                parentAccountSyncId = "acc-parent-not-pulled-yet",
                updatedAt = 100L,
                serverUpdatedAt = 2_005L,
            ),
        )
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(
                syncId = "tx-missing-cat",
                userId = "user-1",
                dateEpochDay = 20_780L,
                description = "Coffee",
                amountPaise = 300L,
                categorySyncId = "cat-not-pulled-yet",
                accountSyncId = "acc-orphan-child",
                type = "EXPENSE",
                updatedAt = 100L,
                serverUpdatedAt = 2_010L,
            ),
        )

        val outcome1 = engine.syncNow()
        assertTrue(outcome1 is SyncOutcome.Success)
        assertTrue("Transaction with missing non-null categorySyncId must NOT be inserted with 0L", db.transactionsList.isEmpty())
        assertTrue(
            "Transactions cursor must pause before unresolved row (2010)",
            (db.syncMetadata().getByTable(SyncTables.TRANSACTIONS)?.lastServerUpdatedAt ?: Long.MAX_VALUE) < 2_010L,
        )
        assertTrue(
            "Accounts cursor must clamp before orphan child's self-parent link (2005)",
            (db.syncMetadata().getByTable(SyncTables.ACCOUNTS)?.lastServerUpdatedAt ?: Long.MAX_VALUE) < 2_005L,
        )

        // Now both missing parents arrive
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(syncId = "cat-not-pulled-yet", userId = "user-1", name = "Coffee", updatedAt = 200L, serverUpdatedAt = 2_020L),
        )
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-parent-not-pulled-yet", userId = "user-1", name = "Slice Parent", updatedAt = 200L, serverUpdatedAt = 2_021L),
        )

        val outcome2 = engine.syncNow()
        assertTrue(outcome2 is SyncOutcome.Success)

        val tx = db.syncQueries().getTransactionBySyncId("tx-missing-cat")!!
        val cat = db.syncQueries().getCategoryBySyncId("cat-not-pulled-yet")!!
        val parentAcc = db.syncQueries().getAccountBySyncId("acc-parent-not-pulled-yet")!!
        val childAcc = db.syncQueries().getAccountBySyncId("acc-orphan-child")!!

        assertEquals(cat.id, tx.categoryId)
        assertEquals(parentAcc.id, childAcc.parentAccountId)
        assertEquals(2_010L, db.syncMetadata().getByTable(SyncTables.TRANSACTIONS)?.lastServerUpdatedAt)
    }

    @Test
    fun cancellationException_duringSyncNow_rethrowsWithoutRecordingError() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport().apply {
            onPullPageHook = { table ->
                if (table == SyncTables.CATEGORIES) throw kotlinx.coroutines.CancellationException("Work cancelled")
            }
        }
        val env = TestSyncEnvironment(userId = "user-1")
        val engine = SyncEngine(db, transport, env)

        var caughtCancellation = false
        try {
            engine.syncNow()
        } catch (_: kotlinx.coroutines.CancellationException) {
            caughtCancellation = true
        }
        assertTrue("CancellationException must propagate instead of returning RetryableFailure", caughtCancellation)
        assertNull("Cancellation must not persist an error into sync_metadata", db.syncMetadata().getByTable(SyncTables.ACCOUNTS)?.lastError)
    }

    @Test
    fun freshInstallStarterSeeding_initialCloudSync_producesZeroDuplicatesAndConformsTo19Categories() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1", initialPullCompleted = false)
        var now = 20_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Fresh install seeds starter Cash (updatedAt = 0L) + 17 starter categories (updatedAt = 0L)
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        repo.ensureStarterData() // Second boot before pull must still leave updatedAt = 0L and single Cash
        assertEquals(1, db.accountsList.count { it.deletedAt == null })
        assertTrue(db.accountsList.all { it.updatedAt == 0L })
        assertTrue(db.categoriesList.all { it.updatedAt == 0L })

        // Remote already holds user's canonical 19 categories (plus cloud Cash wallet + HDFC + shared expense + child settlement)
        StandardCategories.ALL.forEachIndexed { idx, spec ->
            transport.seedRemote(
                SyncTables.CATEGORIES,
                CategoryRemoteDto(
                    syncId = "cloud-cat-${idx + 1}",
                    userId = "user-1",
                    name = spec.name,
                    isIncomeCategory = spec.isIncomeCategory,
                    isSystemFallback = spec.isSystemFallback,
                    isSystemCategory = spec.isSystemCategory,
                    recordAsIncome = spec.recordAsIncome,
                    externalKey = spec.externalKey,
                    updatedAt = 5_000L,
                    serverUpdatedAt = 5_000L + idx,
                ),
            )
        }
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(
                syncId = "cloud-cash-1",
                userId = "user-1",
                name = "Cash",
                balancePaise = 250_000L,
                updatedAt = 5_050L,
                serverUpdatedAt = 5_050L,
            ),
            AccountRemoteDto(
                syncId = "cloud-hdfc-2",
                userId = "user-1",
                name = "HDFC Savings",
                balancePaise = 1_500_000L,
                updatedAt = 5_051L,
                serverUpdatedAt = 5_051L,
            ),
        )
        val foodCatSyncId = (transport.remoteTables[SyncTables.CATEGORIES]!!.values.first {
            (it as CategoryRemoteDto).externalKey == "default_expense_food_dining"
        } as CategoryRemoteDto).syncId
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(
                syncId = "cloud-tx-dinner",
                userId = "user-1",
                dateEpochDay = 20_100L,
                description = "Team Dinner",
                amountPaise = 120_000L,
                categorySyncId = foodCatSyncId,
                accountSyncId = "cloud-hdfc-2",
                type = TransactionType.EXPENSE.name,
                isShared = true,
                mySharePaise = 60_000L,
                sharedWith = "Alex",
                externalHash = "imp-hash-1",
                updatedAt = 5_100L,
                serverUpdatedAt = 5_100L,
            ),
            TransactionRemoteDto(
                syncId = "cloud-tx-settle",
                userId = "user-1",
                dateEpochDay = 20_101L,
                description = "Alex paid dinner share",
                amountPaise = 60_000L,
                categorySyncId = null,
                accountSyncId = "cloud-cash-1",
                type = TransactionType.INCOME.name,
                isExcludedFromReports = true,
                originalExpenseSyncId = "cloud-tx-dinner",
                recordAsIncome = false,
                keepInAccountBalance = true,
                updatedAt = 5_101L,
                serverUpdatedAt = 5_101L,
            ),
        )

        assertFalse(env.isInitialPullCompleted())
        val outcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome.deferredCount)
        assertTrue("Initial pull flag must mark completed on sync success", env.isInitialPullCompleted())

        // Zero duplicate Cash accounts & cloud Cash balance adopted
        val activeAccounts = db.accountsList.filter { it.deletedAt == null }
        assertEquals(2, activeAccounts.size)
        val cash = activeAccounts.first { it.syncId == "cloud-cash-1" }
        assertEquals(250_000L, cash.balancePaise)
        val hdfc = activeAccounts.first { it.syncId == "cloud-hdfc-2" }
        assertEquals(1_500_000L, hdfc.balancePaise)

        // Exactly 19 canonical categories with cloud syncIds and zero duplicates
        val activeCats = db.categoriesList.filter { it.deletedAt == null }
        assertEquals(19, activeCats.size)
        assertEquals(StandardCategories.ALL.map { it.externalKey }.toSet(), activeCats.mapNotNull { it.externalKey }.toSet())

        // Zero duplicate transactions; parent originalExpenseId remapped accurately to local ID
        val activeTxs = db.transactionsList.filter { it.deletedAt == null }
        assertEquals(2, activeTxs.size)
        val localDinner = activeTxs.first { it.syncId == "cloud-tx-dinner" }
        val localSettle = activeTxs.first { it.syncId == "cloud-tx-settle" }
        assertEquals(localDinner.id, localSettle.originalExpenseId)
    }

    @Test
    fun failClosedForeignKeyMapping_defersMissingLoanOrTxParentAndTwoPassPushPreservesLinks() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 30_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        db.categories().insert(
            CategoryEntity(id = 1L, name = "Food and Dining", externalKey = "default_expense_food_dining", syncId = "cat-food-1", syncStatus = SyncStatus.SYNCED, updatedAt = 1L, serverUpdatedAt = 1L)
        )
        db.categories().insert(
            CategoryEntity(id = 2L, name = "Loan Repayment", externalKey = "default_expense_loan_repayment", syncId = "cat-loan-2", syncStatus = SyncStatus.SYNCED, updatedAt = 1L, serverUpdatedAt = 1L)
        )
        db.accounts().insert(
            AccountEntity(id = 1L, name = "HDFC", balancePaise = 100_000L, syncId = "acc-hdfc-1", syncStatus = SyncStatus.SYNCED, updatedAt = 1L, serverUpdatedAt = 1L)
        )
        db.loans().insert(
            LoanEntity(id = 50L, name = "Home Loan", originalPrincipalPaise = 500_000L, currentOutstandingPaise = 400_000L, interestRateBps = 850, emiPaise = 10_000L, nextDueEpochDay = 20_200L, remainingTenureMonths = 24, principalPaidPaise = 0L, interestPaidPaise = 0L, syncId = "loan-50-sync", syncStatus = SyncStatus.PENDING_CREATE, updatedAt = 10L)
        )

        // Settlement child whose parent originalExpenseId (888L) does NOT exist locally must defer fail-closed
        db.transactions().insertAll(
            listOf(
                TransactionEntity(
                    id = 10L,
                    dateEpochDay = 20_100L,
                    description = "Missing Parent Settlement",
                    amountPaise = 5_000L,
                    categoryId = 0L,
                    accountId = 1L,
                    type = TransactionType.INCOME,
                    isExcludedFromCalculations = true,
                    originalExpenseId = 888L,
                    isLoanRepayment = false,
                    syncId = "tx-child-orphan",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 20L,
                ),
                // Loan repayment child pointing to loan 50L (resolved in LOANS) AND normal settlement pointing to newly added tx 20L
                TransactionEntity(
                    id = 11L,
                    dateEpochDay = 20_101L,
                    description = "Home Loan EMI",
                    amountPaise = 10_000L,
                    categoryId = 2L,
                    accountId = 1L,
                    type = TransactionType.EXPENSE,
                    isExcludedFromCalculations = false,
                    originalExpenseId = 50L,
                    isLoanRepayment = true,
                    syncId = "tx-loan-repay",
                    syncStatus = SyncStatus.PENDING_CREATE,
                    updatedAt = 21L,
                ),
            )
        )

        val firstOutcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(1, firstOutcome.deferredCount)
        assertNull("Orphan child tx must not be pushed with nulled originalExpenseSyncId", transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-child-orphan"))
        val pushedLoanTx = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-loan-repay") as TransactionRemoteDto
        assertEquals("loan-50-sync", pushedLoanTx.originalExpenseSyncId)
        assertTrue(pushedLoanTx.isLoanRepayment)

        // Now insert the parent original expense id=888L and sync again: Pass 1 pushes parent, Pass 2 resolves & pushes child
        db.transactions().insert(
            TransactionEntity(
                id = 888L,
                dateEpochDay = 20_099L,
                description = "Original Group Expense",
                amountPaise = 10_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                isShared = true,
                mySharePaise = 5_000L,
                syncId = "tx-parent-888",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 30L,
            )
        )

        val secondOutcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, secondOutcome.deferredCount)
        val pushedChild = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-child-orphan") as TransactionRemoteDto
        assertEquals("tx-parent-888", pushedChild.originalExpenseSyncId)
    }

    @Test
    fun accountBalanceIntegrity_appliesPulledTxDeltasOnlyToLocalWinningDirtyAccounts() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 40_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        val foodCatSyncId = "cat-food-sync"
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(syncId = foodCatSyncId, userId = "user-1", name = "Food and Dining", externalKey = "default_expense_food_dining", updatedAt = 100L, serverUpdatedAt = 100L),
        )

        // Account 1: local dirty account with NEWER updatedAt (500 > remote 100) wins LWW locally!
        db.accounts().insert(
            AccountEntity(
                id = 1L,
                name = "Slice SFB",
                balancePaise = 100_000L,
                syncId = "acc-slice-1",
                syncStatus = SyncStatus.PENDING_UPDATE,
                updatedAt = 500L,
                serverUpdatedAt = 90L,
            )
        )
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-slice-1", userId = "user-1", name = "Slice SFB", balancePaise = 80_000L, updatedAt = 100L, serverUpdatedAt = 100L),
            // Account 2: not present locally -> freshly pulled (remoteWins=true), remote balance already includes tx!
            AccountRemoteDto(syncId = "acc-hdfc-2", userId = "user-1", name = "HDFC Card", balancePaise = 50_000L, isCreditCard = true, updatedAt = 100L, serverUpdatedAt = 101L),
        )
        // Pulled transactions for BOTH accounts
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(syncId = "tx-slice-exp", userId = "user-1", dateEpochDay = 20_100L, description = "UPI Coffee", amountPaise = 15_000L, categorySyncId = foodCatSyncId, accountSyncId = "acc-slice-1", type = TransactionType.EXPENSE.name, updatedAt = 200L, serverUpdatedAt = 200L),
            TransactionRemoteDto(syncId = "tx-hdfc-exp", userId = "user-1", dateEpochDay = 20_100L, description = "Card Dining", amountPaise = 12_000L, categorySyncId = foodCatSyncId, accountSyncId = "acc-hdfc-2", type = TransactionType.EXPENSE.name, updatedAt = 200L, serverUpdatedAt = 201L),
        )

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Success)

        val slice = db.syncQueries().getAccountBySyncId("acc-slice-1")!!
        val hdfc = db.syncQueries().getAccountBySyncId("acc-hdfc-2")!!
        // Local-winning dirty account received the remote EXPENSE delta (-15_000L -> 85_000L) and pushed updated balance
        assertEquals(85_000L, slice.balancePaise)
        assertEquals(85_000L, (transport.remoteTables[SyncTables.ACCOUNTS]?.get("acc-slice-1") as AccountRemoteDto).balancePaise)
        // Fresh/remote-winning account MUST keep exact remote balancePaise without double-applying tx delta
        assertEquals(50_000L, hdfc.balancePaise)
    }

    @Test
    fun settleOwed_standaloneDeletionReversesAccountBalance() = runBlocking {
        val db = InMemorySyncDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()

        val bankId = db.accounts().insert(
            AccountEntity(name = "Main Bank", balancePaise = 100_000L, isCreditCard = false)
        )
        val owedId = db.owed().insert(
            OwedEntity(
                personName = "Riya",
                amountPaise = 20_000L,
                originalAmountPaise = 20_000L,
                direction = OwedDirection.OWED_TO_ME,
                sourceTransactionId = null, // Standalone owed row
            )
        )

        val settleTxId = repo.settleOwed(owedId = owedId, amountPaise = 20_000L, accountId = bankId)
        val afterSettleBank = db.accounts().getById(bankId)!!
        assertEquals(120_000L, afterSettleBank.balancePaise)
        val settleTx = db.transactions().getById(settleTxId)!!
        assertTrue("settleOwed tx must set keepInAccountBalance=true", settleTx.keepInAccountBalance)
        val allocs = db.settlementAllocations().getByTransactionId(settleTxId)
        assertEquals(1, allocs.size)
        assertTrue("Allocation must record affectedAccountBalance=true", allocs.single().affectedAccountBalance)

        // Deleting the standalone settlement transaction must reverse +20_000L back to 100_000L
        repo.deleteTransaction(settleTxId)
        val afterDeleteBank = db.accounts().getById(bankId)!!
        assertEquals(100_000L, afterDeleteBank.balancePaise)
    }

    @Test
    fun pullOrphanedCategoryReference_revivesCanonicalOrRemapsCustomToFallback() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 50_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Active Other fallback exists remotely + locally; tombstoned canonical (Groceries) & tombstoned custom ("Hobby") arrive
        transport.seedRemote(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(syncId = "cat-other-exp", userId = "user-1", name = "Other", isIncomeCategory = false, isSystemFallback = true, externalKey = "default_expense_other", updatedAt = 100L, serverUpdatedAt = 100L),
            CategoryRemoteDto(syncId = "cat-groceries-tomb", userId = "user-1", name = "Groceries", isIncomeCategory = false, externalKey = "default_expense_groceries", updatedAt = 100L, serverUpdatedAt = 101L, deletedAt = 99L),
            CategoryRemoteDto(syncId = "cat-custom-tomb", userId = "user-1", name = "Custom Hobby", isIncomeCategory = false, externalKey = null, updatedAt = 100L, serverUpdatedAt = 102L, deletedAt = 99L),
        )
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-bank-1", userId = "user-1", name = "Bank", balancePaise = 50_000L, updatedAt = 100L, serverUpdatedAt = 100L),
        )
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(syncId = "tx-using-groceries", userId = "user-1", dateEpochDay = 20_100L, description = "Blinkit", amountPaise = 4_000L, categorySyncId = "cat-groceries-tomb", accountSyncId = "acc-bank-1", type = TransactionType.EXPENSE.name, updatedAt = 200L, serverUpdatedAt = 200L),
            TransactionRemoteDto(syncId = "tx-using-custom", userId = "user-1", dateEpochDay = 20_101L, description = "Paintball", amountPaise = 8_000L, categorySyncId = "cat-custom-tomb", accountSyncId = "acc-bank-1", type = TransactionType.EXPENSE.name, updatedAt = 200L, serverUpdatedAt = 201L),
        )
        transport.seedRemote(
            SyncTables.MERCHANT_RULES,
            MerchantRuleRemoteDto(syncId = "mr-custom-rule", userId = "user-1", normalizedMerchant = "paintball", categorySyncId = "cat-custom-tomb", defaultType = TransactionType.EXPENSE.name, matchCount = 2, lastUpdatedAt = 200L, updatedAt = 200L, serverUpdatedAt = 200L),
        )

        val outcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome.deferredCount)

        // Canonical Groceries revived because an active tx referenced it and no other holder held default_expense_groceries
        val groceries = db.syncQueries().getCategoryBySyncId("cat-groceries-tomb")!!
        assertNull("Canonical category referenced by active tx must be revived", groceries.deletedAt)
        val txGroceries = db.syncQueries().getTransactionBySyncId("tx-using-groceries")!!
        assertEquals(groceries.id, txGroceries.categoryId)

        // Tombstoned custom category stays tombstoned, while active tx + merchantRule remap cleanly to Other fallback and sync remotely
        val customCat = db.syncQueries().getCategoryBySyncId("cat-custom-tomb")!!
        assertNotNull(customCat.deletedAt)
        val otherCat = db.syncQueries().getCategoryBySyncId("cat-other-exp")!!
        val txCustom = db.syncQueries().getTransactionBySyncId("tx-using-custom")!!
        assertEquals(otherCat.id, txCustom.categoryId)
        val mr = db.syncQueries().getMerchantRuleBySyncId("mr-custom-rule")!!
        assertEquals(otherCat.id, mr.categoryId)
        assertEquals("cat-other-exp", (transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-using-custom") as TransactionRemoteDto).categorySyncId)
        assertEquals("cat-other-exp", (transport.remoteTables[SyncTables.MERCHANT_RULES]?.get("mr-custom-rule") as MerchantRuleRemoteDto).categorySyncId)
    }

    @Test
    fun pullOwedTombstones_sharingLinkedTransactionId_reconcilesCleanly() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 60_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-cash-1", userId = "user-1", name = "Cash", balancePaise = 10_000L, updatedAt = 100L, serverUpdatedAt = 100L),
        )
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(syncId = "tx-settle-shared", userId = "user-1", dateEpochDay = 20_100L, description = "Settlement", amountPaise = 5_000L, categorySyncId = null, accountSyncId = "acc-cash-1", type = TransactionType.INCOME.name, updatedAt = 150L, serverUpdatedAt = 150L),
        )
        transport.seedRemote(
            SyncTables.OWED,
            OwedRemoteDto(syncId = "owed-tomb-1", userId = "user-1", personName = "Alex", amountPaise = 5_000L, direction = OwedDirection.OWED_TO_ME.name, linkedTransactionSyncId = "tx-settle-shared", isSettlement = true, updatedAt = 200L, serverUpdatedAt = 200L, deletedAt = 190L),
            OwedRemoteDto(syncId = "owed-tomb-2", userId = "user-1", personName = "Alex", amountPaise = 5_000L, direction = OwedDirection.OWED_TO_ME.name, linkedTransactionSyncId = "tx-settle-shared", isSettlement = true, updatedAt = 201L, serverUpdatedAt = 201L, deletedAt = 195L),
            OwedRemoteDto(syncId = "owed-active-3", userId = "user-1", personName = "Alex", amountPaise = 5_000L, direction = OwedDirection.OWED_TO_ME.name, linkedTransactionSyncId = "tx-settle-shared", isSettlement = true, updatedAt = 202L, serverUpdatedAt = 202L, deletedAt = null),
        )

        val outcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome.deferredCount)

        val localSettleTx = db.syncQueries().getTransactionBySyncId("tx-settle-shared")!!
        val allLinkedOwed = db.owedList.filter { it.linkedTransactionId == localSettleTx.id }
        assertEquals(3, allLinkedOwed.size)
        assertEquals(2, allLinkedOwed.count { it.deletedAt != null })
        assertEquals(1, allLinkedOwed.count { it.deletedAt == null })
        assertEquals(
            "owed-active-3",
            db.syncQueries().getOwedByLinkedTransactionIncludingDeleted(localSettleTx.id)?.syncId,
        )
    }

    @Test
    fun syncExecutionLock_customMutexPreventsConcurrentOverlapWithoutDeadlock() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1", initialPullCompleted = false)
        val customMutex = kotlinx.coroutines.sync.Mutex()
        val engine = SyncEngine(db, transport, env, syncMutex = customMutex)

        // Acquiring customMutex externally models a background worker holding SyncExecutionLock;
        // syncNow() must wait cleanly without deadlocking or corrupting initialPullCompleted state.
        assertTrue(customMutex.tryLock())
        customMutex.unlock()

        val outcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome.deferredCount)
        assertTrue(env.isInitialPullCompleted())
    }

    @Test
    fun adoptSyncMetadata_owedAndSettlementAllocations_preserveDirtyStatusAndPushCleanly() = runBlocking {
        val db = InMemorySyncDatabase()
        val transport = FakeRemoteTransport(enforcePartialUniqueIndexes = true)
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 70_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        // Remote has synced account, tx, owed, and settlement allocation created with older updatedAt (100L)
        transport.seedRemote(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-1", userId = "user-1", name = "HDFC", balancePaise = 50_000L, updatedAt = 100L, serverUpdatedAt = 100L),
        )
        transport.seedRemote(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(syncId = "tx-settle-1", userId = "user-1", dateEpochDay = 20_100L, description = "Settlement", amountPaise = 5_000L, categorySyncId = null, accountSyncId = "acc-1", type = TransactionType.INCOME.name, isExcludedFromReports = true, keepInAccountBalance = true, updatedAt = 100L, serverUpdatedAt = 100L),
        )
        transport.seedRemote(
            SyncTables.OWED,
            OwedRemoteDto(syncId = "owed-remote-1", userId = "user-1", personName = "Yash", amountPaise = 5_000L, originalAmountPaise = 5_000L, repaidAmountPaise = 0L, direction = OwedDirection.OWED_TO_ME.name, linkedTransactionSyncId = "tx-settle-1", isSettlement = true, updatedAt = 100L, serverUpdatedAt = 100L),
        )
        transport.seedRemote(
            SyncTables.SETTLEMENT_ALLOCATIONS,
            SettlementAllocationRemoteDto(syncId = "alloc-remote-1", userId = "user-1", settlementTransactionSyncId = "tx-settle-1", owedSyncId = "owed-remote-1", appliedPaise = 2_000L, personName = "Yash", direction = OwedDirection.OWED_TO_ME.name, dateEpochDay = 20_100L, updatedAt = 100L, serverUpdatedAt = 100L),
        )

        // Local has newer PENDING_CREATE / PENDING_UPDATE / PENDING_DELETE mutations matching natural keys
        val accId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 50_000L, syncId = "acc-1", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L))
        val txId = db.transactions().insert(TransactionEntity(dateEpochDay = 20_100L, description = "Settlement", amountPaise = 5_000L, categoryId = 0L, accountId = accId, type = TransactionType.INCOME, isExcludedFromCalculations = true, keepInAccountBalance = true, syncId = "tx-settle-1", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L))
        val owedId = db.owed().insert(OwedEntity(personName = "Yash", amountPaise = 0L, originalAmountPaise = 5_000L, repaidAmountPaise = 5_000L, direction = OwedDirection.OWED_TO_ME, linkedTransactionId = txId, isSettlement = true, syncId = "owed-local-new", syncStatus = SyncStatus.PENDING_CREATE, updatedAt = 500L))
        db.settlementAllocations().insert(SettlementAllocationEntity(settlementTransactionId = txId, owedId = owedId, appliedPaise = 5_000L, personName = "Yash", direction = OwedDirection.OWED_TO_ME, dateEpochDay = 20_100L, syncId = "alloc-local-new", syncStatus = SyncStatus.PENDING_CREATE, updatedAt = 500L))

        // Pull adopts remote syncIds on local LWW winners, transitions to PENDING_UPDATE, and Push uploads local values cleanly
        val outcome1 = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome1.deferredCount)

        val syncedOwed = db.owed().getById(owedId)!!
        assertEquals("owed-remote-1", syncedOwed.syncId)
        assertEquals(SyncStatus.SYNCED, syncedOwed.syncStatus)
        assertEquals(5_000L, (transport.remoteTables[SyncTables.OWED]?.get("owed-remote-1") as OwedRemoteDto).repaidAmountPaise)

        val syncedAlloc = db.settlementAllocations().getByTransactionId(txId).single()
        assertEquals("alloc-remote-1", syncedAlloc.syncId)
        assertEquals(SyncStatus.SYNCED, syncedAlloc.syncStatus)
        assertEquals(5_000L, (transport.remoteTables[SyncTables.SETTLEMENT_ALLOCATIONS]?.get("alloc-remote-1") as SettlementAllocationRemoteDto).appliedPaise)

        // Now test PENDING_DELETE winning LWW against a remote update (remote updatedAt=600 < local deletedAt/updatedAt=900)
        transport.seedRemote(
            SyncTables.SETTLEMENT_ALLOCATIONS,
            SettlementAllocationRemoteDto(syncId = "alloc-remote-1", userId = "user-1", settlementTransactionSyncId = "tx-settle-1", owedSyncId = "owed-remote-1", appliedPaise = 4_000L, personName = "Yash", direction = OwedDirection.OWED_TO_ME.name, dateEpochDay = 20_100L, updatedAt = 600L, serverUpdatedAt = 600L),
        )
        db.settlementAllocations().update(syncedAlloc.copy(deletedAt = 900L, updatedAt = 900L, syncStatus = SyncStatus.PENDING_DELETE))

        val outcome2 = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome2.deferredCount)
        val remoteDeletedAlloc = transport.remoteTables[SyncTables.SETTLEMENT_ALLOCATIONS]?.get("alloc-remote-1") as SettlementAllocationRemoteDto
        assertEquals(900L, remoteDeletedAlloc.deletedAt)
        assertEquals(SyncStatus.SYNCED, db.allocationsList.single { it.id == syncedAlloc.id }.syncStatus)
    }

    @Test
    fun inflightSoftDeleteDuringPush_preservesPendingDeleteAndNextSyncPushesTombstone() = runBlocking {
        SyncCoordinatorProvider.set(enabledSyncCoordinator())
        val db = InMemorySyncDatabase()
        db.categories().insert(
            CategoryEntity(id = 1L, name = "Bills", syncId = "cat-bills", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.accounts().insert(
            AccountEntity(id = 1L, name = "Bank", balancePaise = 50_000L, syncId = "acc-bank", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.transactions().insert(
            TransactionEntity(
                id = 1L,
                dateEpochDay = 20_000L,
                description = "Accidental Bill",
                amountPaise = 4_000L,
                categoryId = 1L,
                accountId = 1L,
                syncId = "tx-inflight-soft-del",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 1_000L,
                serverUpdatedAt = null,
            )
        )

        var injectedDelete = false
        val transport = FakeRemoteTransport(
            onBeforeUpsertAck = { table, rows ->
                if (table == SyncTables.TRANSACTIONS && !injectedDelete) {
                    injectedDelete = true
                    val targetSyncId = rows.first().syncId
                    val cur = db.transactionsList.first { it.syncId == targetSyncId }
                    db.smartDeleteTransaction(cur, now = 2_000L)
                }
            }
        )
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 4_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        val first = engine.syncNow()
        assertTrue(first is SyncOutcome.Success)

        val afterFirst = db.transactionsList.single { it.syncId == "tx-inflight-soft-del" }
        assertEquals(SyncStatus.PENDING_DELETE, afterFirst.syncStatus)
        assertNotNull(afterFirst.serverUpdatedAt)
        assertEquals(2_000L, afterFirst.deletedAt)
        assertNull(db.transactions().getById(1L))
        assertTrue(db.transactions().observeAll().first().isEmpty())

        val second = engine.syncNow()
        assertTrue(second is SyncOutcome.Success)

        val afterSecond = db.transactionsList.single { it.syncId == "tx-inflight-soft-del" }
        assertEquals(SyncStatus.SYNCED, afterSecond.syncStatus)
        assertEquals(2_000L, afterSecond.deletedAt)
        val remoteTx = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-inflight-soft-del") as TransactionRemoteDto
        assertEquals(2_000L, remoteTx.deletedAt)
        assertNull(db.transactions().getById(1L))
        assertTrue(db.transactions().observeAll().first().isEmpty())
    }

    @Test
    fun inflightEditDuringPush_preservesServerUpdatedAt_andSubsequentDeleteDoesNotResurrect() = runBlocking {
        SyncCoordinatorProvider.set(enabledSyncCoordinator())
        val db = InMemorySyncDatabase()
        db.categories().insert(
            CategoryEntity(id = 1L, name = "Bills", syncId = "cat-bills", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.categories().insert(
            CategoryEntity(id = 2L, name = "Shopping", syncId = "cat-shop", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.accounts().insert(
            AccountEntity(id = 1L, name = "Bank", balancePaise = 50_000L, syncId = "acc-bank", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.transactions().insert(
            TransactionEntity(
                id = 1L,
                dateEpochDay = 20_000L,
                description = "Bill Expense",
                amountPaise = 4_000L,
                categoryId = 1L,
                accountId = 1L,
                syncId = "tx-inflight-edit-then-del",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 1_000L,
                serverUpdatedAt = null,
            )
        )

        var injectedEdit = false
        val transport = FakeRemoteTransport(
            onBeforeUpsertAck = { table, rows ->
                if (table == SyncTables.TRANSACTIONS && !injectedEdit) {
                    injectedEdit = true
                    val targetSyncId = rows.first().syncId
                    val cur = db.transactionsList.first { it.syncId == targetSyncId }
                    db.transactions().update(
                        cur.copy(
                            categoryId = 2L,
                            updatedAt = 2_000L,
                            syncStatus = SyncStatus.PENDING_UPDATE,
                        )
                    )
                }
            }
        )
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 4_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        engine.syncNow()

        val afterFirst = db.transactionsList.single { it.syncId == "tx-inflight-edit-then-del" }
        assertEquals(2L, afterFirst.categoryId)
        assertEquals(SyncStatus.PENDING_UPDATE, afterFirst.syncStatus)
        assertNotNull("In-flight edit must retain serverUpdatedAt once created remotely", afterFirst.serverUpdatedAt)

        // Even if sync is disabled right before deleting, serverUpdatedAt != null forces PENDING_DELETE tombstone
        SyncCoordinatorProvider.reset()
        db.smartDeleteTransaction(afterFirst, now = 3_000L)
        val deletedLocally = db.transactionsList.single { it.syncId == "tx-inflight-edit-then-del" }
        assertEquals(SyncStatus.PENDING_DELETE, deletedLocally.syncStatus)
        assertNull(db.transactions().getById(1L))

        SyncCoordinatorProvider.set(enabledSyncCoordinator())
        engine.syncNow()

        val remoteTx = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-inflight-edit-then-del") as TransactionRemoteDto
        assertEquals(3_000L, remoteTx.deletedAt)
        assertEquals(SyncStatus.SYNCED, db.transactionsList.single().syncStatus)
        assertTrue(db.transactions().observeAll().first().isEmpty())
    }

    @Test
    fun inflightHardDeleteDuringPush_pushesDefensiveTombstoneAndPreventsResurrection() = runBlocking {
        val db = InMemorySyncDatabase()
        db.categories().insert(
            CategoryEntity(id = 1L, name = "Bills", syncId = "cat-bills", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.accounts().insert(
            AccountEntity(id = 1L, name = "Bank", balancePaise = 50_000L, syncId = "acc-bank", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.transactions().insert(
            TransactionEntity(
                id = 1L,
                dateEpochDay = 20_000L,
                description = "Hard Deleted Mid-Push",
                amountPaise = 2_500L,
                categoryId = 1L,
                accountId = 1L,
                syncId = "tx-inflight-hard-del",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 1_000L,
                serverUpdatedAt = null,
            )
        )

        var injectedHardDelete = false
        val transport = FakeRemoteTransport(
            onBeforeUpsertAck = { table, rows ->
                if (table == SyncTables.TRANSACTIONS && !injectedHardDelete) {
                    injectedHardDelete = true
                    val targetSyncId = rows.first().syncId
                    val cur = db.transactionsList.first { it.syncId == targetSyncId }
                    db.transactions().delete(cur)
                }
            }
        )
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 4_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        engine.syncNow()

        val remoteTx = transport.remoteTables[SyncTables.TRANSACTIONS]?.get("tx-inflight-hard-del") as TransactionRemoteDto
        assertNotNull("Defensive tombstone must be pushed when row disappears during upsertBatch", remoteTx.deletedAt)
        assertTrue(db.transactionsList.isEmpty())

        // Subsequent pull from cursor 0 must never resurrect an active transaction
        db.metadataStore[SyncTables.TRANSACTIONS] = SyncMetadataEntity(SyncTables.TRANSACTIONS, lastServerUpdatedAt = 0L)
        engine.syncNow()
        assertTrue(db.transactions().observeAll().first().isEmpty())
        assertTrue(db.transactionsList.all { it.deletedAt != null && it.syncStatus == SyncStatus.SYNCED })
        assertTrue(db.syncQueries().getDirtyTransactions().isEmpty())
    }

    @Test
    fun offlineCreateAndDeleteWithSyncEnabled_pushesTombstoneCleanlyWithoutResurrectionOrLoop() = runBlocking {
        SyncCoordinatorProvider.set(enabledSyncCoordinator())
        val db = InMemorySyncDatabase()
        db.categories().insert(
            CategoryEntity(id = 1L, name = "Bills", syncId = "cat-bills", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.accounts().insert(
            AccountEntity(id = 1L, name = "Bank", balancePaise = 50_000L, syncId = "acc-bank", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )

        val repo = FinanceRepository(db)
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = 20_000L,
                description = "Created & Deleted Offline",
                amountPaise = 3_500L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            )
        )
        val created = db.transactionsList.single { it.id == txId }
        assertNull(created.serverUpdatedAt)

        repo.deleteTransaction(txId)
        val tombstoned = db.transactionsList.single { it.id == txId }
        assertEquals(SyncStatus.PENDING_DELETE, tombstoned.syncStatus)
        assertNotNull(tombstoned.deletedAt)
        assertTrue(db.transactions().observeAll().first().isEmpty())

        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 5_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        val outcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome.deferredCount)
        assertTrue(db.syncQueries().getDirtyTransactions().isEmpty())

        val syncedTombstone = db.transactionsList.single { it.id == txId }
        assertEquals(SyncStatus.SYNCED, syncedTombstone.syncStatus)
        assertNotNull(syncedTombstone.serverUpdatedAt)
        assertTrue(db.transactions().observeAll().first().isEmpty())

        val remoteTx = transport.remoteTables[SyncTables.TRANSACTIONS]?.get(created.syncId) as TransactionRemoteDto
        assertEquals(tombstoned.deletedAt, remoteTx.deletedAt)

        // Next sync & full pull from cursor 0 stays clean without re-pushing or resurrecting
        val callsBefore = transport.upsertCalls.size
        db.metadataStore[SyncTables.TRANSACTIONS] = SyncMetadataEntity(SyncTables.TRANSACTIONS, lastServerUpdatedAt = 0L)
        val second = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, second.deferredCount)
        assertEquals(callsBefore, transport.upsertCalls.size)
        assertTrue(db.transactions().observeAll().first().isEmpty())
        assertEquals(50_000L, db.accounts().getById(1L)!!.balancePaise)
    }

    @Test
    fun categoryEditThroughRepository_afterSync_preservesSyncIdAndRecalculatesBudgetsAndCharts() = runBlocking {
        SyncCoordinatorProvider.set(enabledSyncCoordinator())
        val db = InMemorySyncDatabase()
        db.categories().insert(
            CategoryEntity(id = 1L, name = "Bills", syncId = "cat-bills", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.categories().insert(
            CategoryEntity(id = 2L, name = "Other", isSystemFallback = true, syncId = "cat-other", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.accounts().insert(
            AccountEntity(id = 1L, name = "Bank", balancePaise = 100_000L, syncId = "acc-bank", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.budgets().insert(
            BudgetEntity(id = 1L, categoryId = 1L, monthKey = "2026-12", limitPaise = 50_000L, syncId = "bgt-bills", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )
        db.budgets().insert(
            BudgetEntity(id = 2L, categoryId = 2L, monthKey = "2026-12", limitPaise = 50_000L, syncId = "bgt-other", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )

        val today = LocalDate.of(2026, 12, 5)
        val repo = FinanceRepository(db)
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.toEpochDay(),
                description = "Electric Bill",
                amountPaise = 15_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                externalHash = "ext-bills-tx",
            )
        )
        val originalSyncId = db.transactionsList.single { it.id == txId }.syncId

        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 6_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })
        engine.syncNow()

        // Simulate caller passing a default-constructed TransactionEntity without sync metadata
        repo.updateTransaction(
            TransactionEntity(
                id = txId,
                dateEpochDay = today.toEpochDay(),
                description = "Moved Expense",
                amountPaise = 15_000L,
                categoryId = 2L,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            )
        )

        val edited = db.transactions().getById(txId)!!
        assertEquals(originalSyncId, edited.syncId)
        assertEquals(SyncStatus.PENDING_UPDATE, edited.syncStatus)
        assertNotNull(edited.serverUpdatedAt)
        assertEquals("ext-bills-tx", edited.externalHash)

        // Sync edit + re-pull from 0 to confirm old Bills entry never duplicates/resurrects
        engine.syncNow()
        db.metadataStore[SyncTables.TRANSACTIONS] = SyncMetadataEntity(SyncTables.TRANSACTIONS, lastServerUpdatedAt = 0L)
        engine.syncNow()

        val activeTxs = db.transactions().observeAll().first()
        assertEquals(1, activeTxs.size)
        assertEquals(2L, activeTxs.single().categoryId)
        assertEquals(originalSyncId, activeTxs.single().syncId)

        val remoteTxs = transport.remoteTables[SyncTables.TRANSACTIONS]?.values.orEmpty().map { it as TransactionRemoteDto }
        assertEquals(1, remoteTxs.size)
        assertEquals(originalSyncId, remoteTxs.single().syncId)
        assertEquals("cat-other", remoteTxs.single().categorySyncId)

        val activeCategories = db.categories().observeAll().first()
        assertEquals(0L, TopBudgetsCalculator.calculateCategorySpendingPaise(activeTxs, 1L, "2026-12"))
        assertEquals(15_000L, TopBudgetsCalculator.calculateCategorySpendingPaise(activeTxs, 2L, "2026-12"))

        val donut = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = activeTxs,
            categories = activeCategories,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = today,
        )
        assertEquals(15_000L, donut.expenseTotalPaise)
        assertEquals(1, donut.expenseSplits.size)
        assertEquals(2L, donut.expenseSplits.single().categoryId)
    }

    @Test
    fun deleteCategory_withPendingDeleteTransaction_disablesInsteadOfStrandingTombstone() = runBlocking {
        SyncCoordinatorProvider.set(enabledSyncCoordinator())
        val db = InMemorySyncDatabase()
        db.categories().insert(
            CategoryEntity(
                id = 1L,
                name = "Other",
                isSystemFallback = true,
                externalKey = "default_expense_other",
                syncId = "cat-other",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 100L,
                serverUpdatedAt = 100L,
            )
        )
        val customCatId = db.categories().insert(
            CategoryEntity(
                id = 2L,
                name = "Temporary Bills",
                syncId = "cat-temp-bills",
                syncStatus = SyncStatus.PENDING_CREATE,
                updatedAt = 200L,
                serverUpdatedAt = null,
            )
        )
        val customCat = db.categoriesList.single { it.id == customCatId }
        db.accounts().insert(
            AccountEntity(id = 1L, name = "Bank", balancePaise = 50_000L, syncId = "acc-bank", syncStatus = SyncStatus.SYNCED, updatedAt = 100L, serverUpdatedAt = 100L)
        )

        val repo = FinanceRepository(db)
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = 20_000L,
                description = "Temp Bill",
                amountPaise = 1_200L,
                categoryId = customCatId,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            )
        )
        repo.deleteTransaction(txId)

        // Even if sync is paused right before deleting the custom category, tombstone ref keeps category intact
        SyncCoordinatorProvider.reset()
        val removed = repo.deleteCategory(customCat)
        assertTrue(removed)

        val retainedCat = db.categoriesList.single { it.id == customCatId }
        assertTrue(retainedCat.isDisabled)
        assertNull(retainedCat.deletedAt)

        SyncCoordinatorProvider.set(enabledSyncCoordinator())
        val transport = FakeRemoteTransport()
        val env = TestSyncEnvironment(userId = "user-1")
        var now = 7_000L
        val engine = SyncEngine(db, transport, env, clock = { ++now })

        val outcome = engine.syncNow() as SyncOutcome.Success
        assertEquals(0, outcome.deferredCount)
        assertTrue(db.syncQueries().getDirtyTransactions().isEmpty())
        val pushedTx = db.transactionsList.single { it.id == txId }
        assertEquals(SyncStatus.SYNCED, pushedTx.syncStatus)
        assertNotNull(pushedTx.deletedAt)
        val remoteTx = transport.remoteTables[SyncTables.TRANSACTIONS]?.get(pushedTx.syncId) as TransactionRemoteDto
        assertNotNull(remoteTx.deletedAt)
    }

    private class TestSyncEnvironment(
        private val userId: String?,
        private val lastSyncedUserId: String? = null,
        private val enabled: Boolean = true,
        private val configured: Boolean = true,
        var initialPullCompleted: Boolean = true,
    ) : SyncEnvironment {
        override fun isCloudSyncEnabled(): Boolean = enabled
        override fun isSupabaseConfigured(): Boolean = configured
        override fun getLastSyncedUserId(): String? = lastSyncedUserId
        override suspend fun getActiveUserId(): String? = userId
        override fun isInitialPullCompleted(): Boolean = initialPullCompleted
        override fun markInitialPullCompleted() {
            initialPullCompleted = true
        }
    }

    private class RecordingSyncWorkScheduler : SyncWorkScheduler {
        var debouncedCount = 0
        var immediateCount = 0
        var periodicCount = 0
        var cancelCount = 0

        override fun enqueueDebouncedSync() { debouncedCount++ }
        override fun enqueueImmediateSync() { immediateCount++ }
        override fun ensurePeriodicSync() { periodicCount++ }
        override fun cancelAll() { cancelCount++ }
    }

    private class FakeRemoteTransport(
        private val onBeforeUpsertAck: (suspend (String, List<SyncRemoteDto>) -> Unit)? = null,
        private val failFirstPushWith23505ForTable: String? = null,
        private val enforcePartialUniqueIndexes: Boolean = false,
    ) : SyncRemoteTransport {
        val remoteTables = linkedMapOf<String, LinkedHashMap<String, SyncRemoteDto>>()
        val upsertCalls = mutableListOf<Pair<String, List<SyncRemoteDto>>>()
        private var serverClock = 10_000L
        private var conflict23505Triggered = false
        private var delayed23505Row: Pair<String, SyncRemoteDto>? = null

        var forceAuthFailure = false
        var refreshSucceeds = false
        var refreshCallCount = 0
        var onPullPageHook: ((String) -> Unit)? = null

        fun seedRemote(table: String, vararg dtos: SyncRemoteDto) {
            val map = remoteTables.getOrPut(table) { linkedMapOf() }
            for (dto in dtos) {
                val withServerTs = copyWithServerTs(dto, dto.serverUpdatedAt ?: (++serverClock))
                map[withServerTs.syncId] = withServerTs
            }
        }

        fun replaceRemoteOn23505(table: String, dto: SyncRemoteDto) {
            delayed23505Row = table to dto
        }

        override suspend fun pullPage(
            table: String,
            afterServerUpdatedAt: Long,
            afterSyncId: String?,
            limit: Int,
        ): List<SyncRemoteDto> {
            onPullPageHook?.invoke(table)
            if (forceAuthFailure) throw SyncAuthException("HTTP 401 Unauthorized")
            val all = remoteTables[table]?.values.orEmpty()
                .filter { row ->
                    val ts = row.serverUpdatedAt ?: 0L
                    if (afterSyncId == null) {
                        ts > afterServerUpdatedAt
                    } else {
                        ts > afterServerUpdatedAt || (ts == afterServerUpdatedAt && row.syncId > afterSyncId)
                    }
                }
                .sortedWith(compareBy<SyncRemoteDto>({ it.serverUpdatedAt ?: 0L }, { it.syncId }))
            return all.take(limit)
        }

        override suspend fun upsertBatch(table: String, rows: List<SyncRemoteDto>): List<UpsertAck> {
            if (forceAuthFailure) throw SyncAuthException("HTTP 401 Unauthorized")
            if (failFirstPushWith23505ForTable == table && !conflict23505Triggered) {
                conflict23505Triggered = true
                delayed23505Row?.let { (t, dto) -> seedRemote(t, dto) }
                throw SyncUniqueConflictException("duplicate key value violates unique constraint (23505)")
            }
            upsertCalls += table to rows
            onBeforeUpsertAck?.invoke(table, rows)

            val map = remoteTables.getOrPut(table) { linkedMapOf() }
            if (enforcePartialUniqueIndexes) {
                val simulated = LinkedHashMap(map)
                for (row in rows) {
                    simulated[row.syncId] = row
                }
                if (table == SyncTables.CATEGORIES) {
                    val activeKeys = simulated.values
                        .map { it as CategoryRemoteDto }
                        .filter { it.deletedAt == null && it.externalKey != null }
                        .groupBy { it.externalKey!! }
                    val dupKey = activeKeys.entries.firstOrNull { it.value.size > 1 }?.key
                    if (dupKey != null) {
                        throw SyncUniqueConflictException(
                            "duplicate key value violates unique constraint \"uidx_categories_user_external_key\" (Code: 23505)"
                        )
                    }
                } else if (table == SyncTables.TRANSACTIONS) {
                    val activeHashes = simulated.values
                        .map { it as TransactionRemoteDto }
                        .filter { it.deletedAt == null && it.externalHash != null }
                        .groupBy { it.externalHash!! }
                    if (activeHashes.any { it.value.size > 1 }) {
                        throw SyncUniqueConflictException(
                            "duplicate key value violates unique constraint \"uidx_transactions_user_external_hash\" (Code: 23505)"
                        )
                    }
                } else if (table == SyncTables.BUDGETS) {
                    val activeCategoryMonths = simulated.values
                        .map { it as BudgetRemoteDto }
                        .filter { it.deletedAt == null }
                        .groupBy { it.categorySyncId to it.monthKey }
                    if (activeCategoryMonths.any { it.value.size > 1 }) {
                        throw SyncUniqueConflictException(
                            "duplicate key value violates unique constraint \"uidx_budgets_user_category_month\" (Code: 23505)"
                        )
                    }
                }
            }
            val acks = mutableListOf<UpsertAck>()
            for (row in rows) {
                val serverTs = ++serverClock
                val stored = copyWithServerTs(row, serverTs)
                map[stored.syncId] = stored
                acks += UpsertAck(syncId = stored.syncId, serverUpdatedAt = serverTs)
            }
            return acks
        }

        override suspend fun refreshSession(): Boolean {
            refreshCallCount++
            if (refreshSucceeds) forceAuthFailure = false
            return refreshSucceeds
        }

        private fun copyWithServerTs(dto: SyncRemoteDto, ts: Long): SyncRemoteDto = when (dto) {
            is AccountRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is CategoryRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is TransactionRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is BudgetRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is LoanRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is OwedRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is SettlementAllocationRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is PersonRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is CardPaymentRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is FixedDepositRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is RecurringTransactionRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is RecurringOccurrenceRemoteDto -> dto.copy(serverUpdatedAt = ts)
            is MerchantRuleRemoteDto -> dto.copy(serverUpdatedAt = ts)
        }
    }

    private class InMemorySyncDatabase : SpendTrackDatabase() {
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val budgetsList = mutableListOf<BudgetEntity>()
        val loansList = mutableListOf<LoanEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val allocationsList = mutableListOf<SettlementAllocationEntity>()
        val peopleList = mutableListOf<PersonEntity>()
        val cardPaymentsList = mutableListOf<CardPaymentEntity>()
        val fixedDepositsList = mutableListOf<FixedDepositEntity>()
        val recurringTransactionsList = mutableListOf<RecurringTransactionEntity>()
        val recurringOccurrencesList = mutableListOf<RecurringOccurrenceEntity>()
        val merchantRulesList = mutableListOf<MerchantRuleEntity>()
        val metadataStore = linkedMapOf<String, SyncMetadataEntity>()
        private val pendingFlow = MutableStateFlow(0)

        private val dummyDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "inTransaction", "isOpen" -> true
                "isWriteAheadLoggingEnabled" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as SupportSQLiteDatabase

        private val dummyHelper = Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java),
        ) { _, method, _ ->
            if (method.name == "getWritableDatabase" || method.name == "getReadableDatabase") dummyDb else null
        } as SupportSQLiteOpenHelper

        override val openHelper: SupportSQLiteOpenHelper = dummyHelper

        init {
            val directExecutor = Executor { it.run() }
            RoomDatabase::class.java.declaredFields.forEach { f ->
                f.isAccessible = true
                when (f.name) {
                    "mAllowMainThreadQueries", "allowMainThreadQueries" -> runCatching { f.set(this, true) }
                    "mOpenHelper", "openHelper" -> runCatching { f.set(this, dummyHelper) }
                    "internalTransactionExecutor", "mTransactionExecutor", "transactionExecutor" -> runCatching { f.set(this, directExecutor) }
                    "internalQueryExecutor", "mQueryExecutor", "queryExecutor" -> runCatching { f.set(this, directExecutor) }
                }
            }
        }

        private fun recomputePending() {
            pendingFlow.value =
                accountsList.count { it.syncStatus != SyncStatus.SYNCED } +
                categoriesList.count { it.syncStatus != SyncStatus.SYNCED } +
                transactionsList.count { it.syncStatus != SyncStatus.SYNCED } +
                budgetsList.count { it.syncStatus != SyncStatus.SYNCED } +
                loansList.count { it.syncStatus != SyncStatus.SYNCED } +
                owedList.count { it.syncStatus != SyncStatus.SYNCED } +
                allocationsList.count { it.syncStatus != SyncStatus.SYNCED } +
                peopleList.count { it.syncStatus != SyncStatus.SYNCED } +
                cardPaymentsList.count { it.syncStatus != SyncStatus.SYNCED } +
                fixedDepositsList.count { it.syncStatus != SyncStatus.SYNCED } +
                recurringTransactionsList.count { it.syncStatus != SyncStatus.SYNCED } +
                recurringOccurrencesList.count { it.syncStatus != SyncStatus.SYNCED } +
                merchantRulesList.count { it.syncStatus != SyncStatus.SYNCED }
        }

        private val _accountsDao = object : AccountDao {
            override fun observeAll(): Flow<List<AccountEntity>> = flowOf(accountsList.filter { it.deletedAt == null })
            override suspend fun insert(entity: AccountEntity): Long {
                val id = if (entity.id == 0L) (accountsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                accountsList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<AccountEntity>) { entities.forEach { insert(it) } }
            override suspend fun getById(id: Long): AccountEntity? = accountsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun update(entity: AccountEntity) {
                val idx = accountsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) accountsList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: AccountEntity) { accountsList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { accountsList.clear(); recomputePending() }
            override suspend fun transactionCount(accountId: Long): Int = 0
            override suspend fun recurringCount(accountId: Long): Int = 0
        }

        private val _categoriesDao = object : CategoryDao {
            override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(categoriesList.filter { it.deletedAt == null })
            override suspend fun count(): Int = categoriesList.count { it.deletedAt == null }
            override suspend fun insert(entity: CategoryEntity): Long {
                val id = if (entity.id == 0L) (categoriesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                categoriesList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<CategoryEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: CategoryEntity) {
                val idx = categoriesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) categoriesList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: CategoryEntity) { categoriesList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { categoriesList.clear(); recomputePending() }
            override suspend fun transactionCount(categoryId: Long): Int = 0
            override suspend fun budgetCount(categoryId: Long): Int = 0
            override suspend fun recurringCount(categoryId: Long): Int = 0
            override suspend fun getById(id: Long): CategoryEntity? = categoriesList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getByName(name: String): CategoryEntity? = categoriesList.firstOrNull { it.name == name && it.deletedAt == null }
            override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
                categoriesList.firstOrNull {
                    it.deletedAt == null && it.name.trim().equals(name.trim(), ignoreCase = true) && it.isIncomeCategory == isIncomeCategory
                }
        }

        private val _transactionsDao = object : TransactionDao {
            override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(transactionsList.filter { it.deletedAt == null })
            override suspend fun insert(entity: TransactionEntity): Long {
                val id = if (entity.id == 0L) (transactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                transactionsList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<TransactionEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: TransactionEntity) {
                val idx = transactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) transactionsList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: TransactionEntity) { transactionsList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { transactionsList.clear(); recomputePending() }
            override suspend fun getById(id: Long): TransactionEntity? = transactionsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
                transactionsList.filter { it.originalExpenseId == originalExpenseId && it.deletedAt == null }
            override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> = flowOf(emptyList())
            override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> = emptyList()
            override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> = flowOf(emptyList())
            override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.settlementGroupId == groupId }
            override suspend fun getSharedTransactions(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
            override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> =
                transactionsList.filter { it.deletedAt == null && it.id in ids }.map { TransactionEpochDay(it.id, it.dateEpochDay) }
            override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) = Unit
        }

        private val _budgetsDao = object : BudgetDao {
            override fun observeAll(): Flow<List<BudgetEntity>> = flowOf(budgetsList.filter { it.deletedAt == null })
            override suspend fun forMonth(monthKey: String): List<BudgetEntity> = budgetsList.filter { it.monthKey == monthKey && it.deletedAt == null }
            override suspend fun latestMonthBefore(monthKey: String): String? = null
            override suspend fun find(categoryId: Long, monthKey: String): BudgetEntity? =
                budgetsList.firstOrNull { it.categoryId == categoryId && it.monthKey == monthKey && it.deletedAt == null }
            override suspend fun insert(entity: BudgetEntity): Long {
                val id = if (entity.id == 0L) (budgetsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                budgetsList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<BudgetEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: BudgetEntity) {
                val idx = budgetsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) budgetsList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: BudgetEntity) { budgetsList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { budgetsList.clear(); recomputePending() }
        }

        private val _loansDao = object : LoanDao {
            override fun observeAll(): Flow<List<LoanEntity>> = flowOf(loansList.filter { it.deletedAt == null })
            override suspend fun insert(entity: LoanEntity): Long {
                val id = if (entity.id == 0L) (loansList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                loansList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<LoanEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: LoanEntity) {
                val idx = loansList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) loansList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: LoanEntity) { loansList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { loansList.clear(); recomputePending() }
            override suspend fun getById(id: Long): LoanEntity? = loansList.firstOrNull { it.id == id && it.deletedAt == null }
        }

        private val _owedDao = object : OwedDao {
            override fun observeAll(): Flow<List<OwedEntity>> = flowOf(owedList.filter { it.deletedAt == null })
            override suspend fun insert(entity: OwedEntity): Long {
                val id = if (entity.id == 0L) (owedList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                owedList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<OwedEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: OwedEntity) {
                val idx = owedList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) owedList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: OwedEntity) { owedList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { owedList.clear(); recomputePending() }
            override suspend fun deleteForTransaction(transactionId: Long) = Unit
            override suspend fun getById(id: Long): OwedEntity? = owedList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> = emptyList()
            override suspend fun getByPerson(personName: String): List<OwedEntity> = emptyList()
            override suspend fun getAll(): List<OwedEntity> = owedList.filter { it.deletedAt == null }
            override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
                owedList.filter { it.deletedAt == null && it.personName.replace(" ", "").lowercase() == compactName }
            override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? = null
            override suspend fun deleteByLinkedTransactionId(transactionId: Long) = Unit
            override suspend fun getAllLinkedTransactionIds(): List<Long> = emptyList()
        }

        private val _allocationsDao = object : SettlementAllocationDao {
            override fun observeAll(): Flow<List<SettlementAllocationEntity>> = flowOf(allocationsList.filter { it.deletedAt == null })
            override suspend fun getAll(): List<SettlementAllocationEntity> = allocationsList.filter { it.deletedAt == null }
            override suspend fun getByTransactionId(transactionId: Long): List<SettlementAllocationEntity> =
                allocationsList.filter { it.settlementTransactionId == transactionId && it.deletedAt == null }.sortedBy { it.id }
            override suspend fun getByOwedId(owedId: Long): List<SettlementAllocationEntity> =
                allocationsList.filter { it.owedId == owedId && it.deletedAt == null }.sortedBy { it.id }
            override suspend fun getAllLinkedTransactionIds(): List<Long> =
                allocationsList.filter { it.deletedAt == null }.map { it.settlementTransactionId }.distinct()
            override suspend fun insert(entity: SettlementAllocationEntity): Long {
                val id = if (entity.id == 0L) (allocationsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                allocationsList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<SettlementAllocationEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: SettlementAllocationEntity) {
                val idx = allocationsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) allocationsList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: SettlementAllocationEntity) { allocationsList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun deleteByTransactionId(transactionId: Long) {
                allocationsList.removeAll { it.settlementTransactionId == transactionId }
                recomputePending()
            }
            override suspend fun deleteByOwedId(owedId: Long) {
                allocationsList.removeAll { it.owedId == owedId }
                recomputePending()
            }
            override suspend fun clear() { allocationsList.clear(); recomputePending() }
        }

        private val _peopleDao = object : PersonDao {
            override fun observeAll(): Flow<List<PersonEntity>> = flowOf(peopleList.filter { it.deletedAt == null })
            override fun observeActive(): Flow<List<PersonEntity>> = flowOf(peopleList.filter { it.deletedAt == null && it.isActive })
            override suspend fun getByNormalizedName(normalizedName: String): PersonEntity? =
                peopleList.firstOrNull { it.normalizedName == normalizedName && it.deletedAt == null }
            override suspend fun getById(id: Long): PersonEntity? = peopleList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun insert(person: PersonEntity): Long {
                check(peopleList.none { it.normalizedName == person.normalizedName }) {
                    "UNIQUE constraint failed: people.normalizedName (${person.normalizedName})"
                }
                val id = if (person.id == 0L) (peopleList.maxOfOrNull { it.id } ?: 0L) + 1L else person.id
                peopleList += person.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun update(person: PersonEntity) {
                val idx = peopleList.indexOfFirst { it.id == person.id }
                if (idx >= 0) peopleList[idx] = person
                recomputePending()
            }
            override suspend fun delete(person: PersonEntity) { peopleList.removeAll { it.id == person.id }; recomputePending() }
            override suspend fun clear() { peopleList.clear(); recomputePending() }
        }

        private val _cardPaymentsDao = object : CardPaymentDao {
            override fun observeAll(): Flow<List<CardPaymentEntity>> = flowOf(cardPaymentsList.filter { it.deletedAt == null })
            override suspend fun insert(entity: CardPaymentEntity): Long {
                val id = if (entity.id == 0L) (cardPaymentsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                cardPaymentsList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<CardPaymentEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: CardPaymentEntity) {
                val idx = cardPaymentsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) cardPaymentsList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: CardPaymentEntity) { cardPaymentsList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun getById(id: Long): CardPaymentEntity? = cardPaymentsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getByTransactionId(transactionId: Long): CardPaymentEntity? = null
            override suspend fun deleteById(id: Long): Int = 0
            override suspend fun deleteByTransactionId(transactionId: Long) = Unit
            override suspend fun deleteMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) = Unit
            override suspend fun clear() { cardPaymentsList.clear(); recomputePending() }
        }

        private val _fixedDepositsDao = object : FixedDepositDao {
            override fun observeAll(): Flow<List<FixedDepositEntity>> = flowOf(fixedDepositsList.filter { it.deletedAt == null })
            override suspend fun getById(id: Long): FixedDepositEntity? = fixedDepositsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getDueActiveDeposits(todayEpochDay: Long): List<FixedDepositEntity> = emptyList()
            override suspend fun activeCountForAccount(accountId: Long): Int = 0
            override suspend fun insert(entity: FixedDepositEntity): Long {
                val id = if (entity.id == 0L) (fixedDepositsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                fixedDepositsList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<FixedDepositEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: FixedDepositEntity) {
                val idx = fixedDepositsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) fixedDepositsList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: FixedDepositEntity) { fixedDepositsList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { fixedDepositsList.clear(); recomputePending() }
        }

        private val _recurringTxDao = object : RecurringTransactionDao {
            override fun observeAll(): Flow<List<RecurringTransactionEntity>> = flowOf(recurringTransactionsList.filter { it.deletedAt == null })
            override suspend fun getById(id: Long): RecurringTransactionEntity? = recurringTransactionsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getDueSchedules(todayEpochDay: Long): List<RecurringTransactionEntity> = emptyList()
            override suspend fun getSharedSchedules(): List<RecurringTransactionEntity> =
                recurringTransactionsList.filter { it.deletedAt == null && (it.isShared || it.sharedWith.isNotBlank()) }
            override suspend fun activeCount(): Int = 0
            override suspend fun insert(entity: RecurringTransactionEntity): Long {
                val id = if (entity.id == 0L) (recurringTransactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                recurringTransactionsList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<RecurringTransactionEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: RecurringTransactionEntity) {
                val idx = recurringTransactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) recurringTransactionsList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: RecurringTransactionEntity) { recurringTransactionsList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun clear() { recurringTransactionsList.clear(); recomputePending() }
        }

        private val _recurringOccDao = object : RecurringOccurrenceDao {
            override suspend fun hasOccurrence(scheduleId: Long, occurrenceEpochDay: Long): Boolean = false
            override suspend fun insert(entity: RecurringOccurrenceEntity): Long {
                val id = if (entity.id == 0L) (recurringOccurrencesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                recurringOccurrencesList += entity.copy(id = id)
                recomputePending()
                return id
            }
            override suspend fun insertAll(entities: List<RecurringOccurrenceEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: RecurringOccurrenceEntity) {
                val idx = recurringOccurrencesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) recurringOccurrencesList[idx] = entity
                recomputePending()
            }
            override suspend fun delete(entity: RecurringOccurrenceEntity) { recurringOccurrencesList.removeAll { it.id == entity.id }; recomputePending() }
            override suspend fun forSchedule(scheduleId: Long): List<RecurringOccurrenceEntity> = emptyList()
            override suspend fun getAll(): List<RecurringOccurrenceEntity> = recurringOccurrencesList.filter { it.deletedAt == null }
            override suspend fun getByTransactionId(transactionId: Long): List<RecurringOccurrenceEntity> = emptyList()
            override suspend fun deleteByTransactionId(transactionId: Long) = Unit
            override suspend fun deleteForSchedule(scheduleId: Long) = Unit
            override suspend fun clear() { recurringOccurrencesList.clear(); recomputePending() }
        }

        private val _merchantRulesDao = object : MerchantRuleDao {
            override fun observeAll(): Flow<List<MerchantRuleEntity>> = flowOf(merchantRulesList.filter { it.deletedAt == null })
            override suspend fun getByMerchant(normalizedMerchant: String): MerchantRuleEntity? =
                merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant && it.deletedAt == null }
            override suspend fun upsert(rule: MerchantRuleEntity) {
                merchantRulesList.removeAll { it.normalizedMerchant == rule.normalizedMerchant }
                merchantRulesList += rule
                recomputePending()
            }
            override suspend fun insertAll(rules: List<MerchantRuleEntity>) { rules.forEach { upsert(it) } }
            override suspend fun delete(rule: MerchantRuleEntity) { merchantRulesList.remove(rule); recomputePending() }
            override suspend fun clear() { merchantRulesList.clear(); recomputePending() }
        }

        private val _syncMetadataDao = object : SyncMetadataDao {
            override suspend fun getByTable(tableName: String): SyncMetadataEntity? = metadataStore[tableName]
            override suspend fun getAll(): List<SyncMetadataEntity> = metadataStore.values.toList()
            override fun observeAll(): Flow<List<SyncMetadataEntity>> = flowOf(metadataStore.values.toList())
            override suspend fun upsert(metadata: SyncMetadataEntity) {
                metadataStore[metadata.tableName] = metadata
            }
            override suspend fun clear() { metadataStore.clear() }
        }

        private val _syncQueriesDao = object : SyncQueryDao {
            override fun observePendingCount(): Flow<Int> = pendingFlow

            override suspend fun getAccountMappings(): List<IdSyncMapping> = accountsList.map { IdSyncMapping(it.id, it.syncId) }
            override suspend fun getCategoryMappings(): List<IdSyncMapping> = categoriesList.map { IdSyncMapping(it.id, it.syncId) }
            override suspend fun getTransactionMappings(): List<IdSyncMapping> = transactionsList.map { IdSyncMapping(it.id, it.syncId) }
            override suspend fun getLoanMappings(): List<IdSyncMapping> = loansList.map { IdSyncMapping(it.id, it.syncId) }
            override suspend fun getOwedMappings(): List<IdSyncMapping> = owedList.map { IdSyncMapping(it.id, it.syncId) }
            override suspend fun getRecurringTransactionMappings(): List<IdSyncMapping> = recurringTransactionsList.map { IdSyncMapping(it.id, it.syncId) }

            override suspend fun getAccountBySyncId(syncId: String): AccountEntity? = accountsList.firstOrNull { it.syncId == syncId }
            override suspend fun getActiveAccounts(): List<AccountEntity> = accountsList.filter { it.deletedAt == null }.sortedBy { it.id }
            override suspend fun getCategoryBySyncId(syncId: String): CategoryEntity? = categoriesList.firstOrNull { it.syncId == syncId }
            override suspend fun getCategoryByExternalKey(externalKey: String): CategoryEntity? =
                categoriesList.sortedBy { it.id }.firstOrNull { it.deletedAt == null && it.externalKey == externalKey }
                    ?: categoriesList.sortedBy { it.id }.firstOrNull { it.externalKey == externalKey }
            override suspend fun getActiveCategories(): List<CategoryEntity> =
                categoriesList.filter { it.deletedAt == null }.sortedBy { it.id }
            override suspend fun getTransactionBySyncId(syncId: String): TransactionEntity? = transactionsList.firstOrNull { it.syncId == syncId }
            override suspend fun getTransactionByExternalHash(externalHash: String): TransactionEntity? =
                transactionsList.sortedBy { it.id }.firstOrNull { it.deletedAt == null && it.externalHash == externalHash }
                    ?: transactionsList.sortedBy { it.id }.firstOrNull { it.externalHash == externalHash }
            override suspend fun getActiveTransactionsWithExternalHash(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.externalHash != null }.sortedBy { it.id }
            override suspend fun getActiveNonTransferCategorizedTransactions(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.type != TransactionType.TRANSFER && it.categoryId > 0L }.sortedBy { it.id }
            override suspend fun getBudgetBySyncId(syncId: String): BudgetEntity? = budgetsList.firstOrNull { it.syncId == syncId }
            override suspend fun getBudgetByCategoryAndMonth(categoryId: Long, monthKey: String): BudgetEntity? =
                budgetsList.sortedBy { it.id }.firstOrNull { it.deletedAt == null && it.categoryId == categoryId && it.monthKey == monthKey }
                    ?: budgetsList.sortedBy { it.id }.firstOrNull { it.categoryId == categoryId && it.monthKey == monthKey }
            override suspend fun getActiveBudgets(): List<BudgetEntity> =
                budgetsList.filter { it.deletedAt == null }.sortedBy { it.id }
            override suspend fun getLoanBySyncId(syncId: String): LoanEntity? = loansList.firstOrNull { it.syncId == syncId }
            override suspend fun getOwedBySyncId(syncId: String): OwedEntity? = owedList.firstOrNull { it.syncId == syncId }
            override suspend fun getOwedByLinkedTransactionIncludingDeleted(linkedTransactionId: Long): OwedEntity? =
                owedList
                    .filter { it.linkedTransactionId == linkedTransactionId }
                    .sortedWith(compareByDescending<OwedEntity> { it.deletedAt == null }.thenByDescending { it.updatedAt })
                    .firstOrNull()
            override suspend fun getActiveOwedByLinkedTransaction(linkedTransactionId: Long): OwedEntity? =
                owedList
                    .filter { it.linkedTransactionId == linkedTransactionId && it.deletedAt == null }
                    .sortedBy { it.id }
                    .firstOrNull()
            override suspend fun getActiveOwedBySourceTransaction(sourceTransactionId: Long): List<OwedEntity> =
                owedList.filter { it.sourceTransactionId == sourceTransactionId && it.deletedAt == null }
            override suspend fun getSettlementAllocationBySyncId(syncId: String): SettlementAllocationEntity? = allocationsList.firstOrNull { it.syncId == syncId }
            override suspend fun getSettlementAllocationByTxAndOwed(txId: Long, owedId: Long): SettlementAllocationEntity? =
                allocationsList.firstOrNull { it.settlementTransactionId == txId && it.owedId == owedId }
            override suspend fun getPersonBySyncId(syncId: String): PersonEntity? = peopleList.firstOrNull { it.syncId == syncId }
            override suspend fun getPersonByNormalizedNameIncludingDeleted(normalizedName: String): PersonEntity? =
                peopleList.firstOrNull { it.normalizedName == normalizedName }
            override suspend fun getCardPaymentBySyncId(syncId: String): CardPaymentEntity? = cardPaymentsList.firstOrNull { it.syncId == syncId }
            override suspend fun getFixedDepositBySyncId(syncId: String): FixedDepositEntity? = fixedDepositsList.firstOrNull { it.syncId == syncId }
            override suspend fun getRecurringTransactionBySyncId(syncId: String): RecurringTransactionEntity? = recurringTransactionsList.firstOrNull { it.syncId == syncId }
            override suspend fun getRecurringOccurrenceBySyncId(syncId: String): RecurringOccurrenceEntity? = recurringOccurrencesList.firstOrNull { it.syncId == syncId }
            override suspend fun getRecurringOccurrenceByScheduleAndDay(scheduleId: Long, occurrenceEpochDay: Long): RecurringOccurrenceEntity? =
                recurringOccurrencesList.firstOrNull { it.scheduleId == scheduleId && it.occurrenceEpochDay == occurrenceEpochDay }
            override suspend fun getActiveRecurringOccurrences(): List<RecurringOccurrenceEntity> =
                recurringOccurrencesList.filter { it.deletedAt == null }.sortedBy { it.id }
            override suspend fun getMerchantRuleBySyncId(syncId: String): MerchantRuleEntity? = merchantRulesList.firstOrNull { it.syncId == syncId }
            override suspend fun getMerchantRuleIncludingDeleted(normalizedMerchant: String): MerchantRuleEntity? =
                merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant }
            override suspend fun getActiveMerchantRules(): List<MerchantRuleEntity> =
                merchantRulesList.filter { it.deletedAt == null }

            override suspend fun getDirtyAccounts(): List<AccountEntity> = accountsList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyCategories(): List<CategoryEntity> = categoriesList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyTransactions(): List<TransactionEntity> = transactionsList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyBudgets(): List<BudgetEntity> = budgetsList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyLoans(): List<LoanEntity> = loansList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyOwed(): List<OwedEntity> = owedList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtySettlementAllocations(): List<SettlementAllocationEntity> = allocationsList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyPeople(): List<PersonEntity> = peopleList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyCardPayments(): List<CardPaymentEntity> = cardPaymentsList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyFixedDeposits(): List<FixedDepositEntity> = fixedDepositsList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyRecurringTransactions(): List<RecurringTransactionEntity> = recurringTransactionsList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyRecurringOccurrences(): List<RecurringOccurrenceEntity> = recurringOccurrencesList.filter { it.syncStatus != SyncStatus.SYNCED }
            override suspend fun getDirtyMerchantRules(): List<MerchantRuleEntity> = merchantRulesList.filter { it.syncStatus != SyncStatus.SYNCED }
        }

        @Suppress("UNCHECKED_CAST")
        private inline fun <reified DAO : Any> emptyDao(): DAO =
            Proxy.newProxyInstance(DAO::class.java.classLoader, arrayOf(DAO::class.java)) { _, method, _ ->
                when (method.name) {
                    "observeAll" -> flowOf(emptyList<Any>())
                    "getAll" -> emptyList<Any>()
                    "insert" -> 0L
                    else -> null
                }
            } as DAO

        override fun accounts(): AccountDao = _accountsDao
        override fun categories(): CategoryDao = _categoriesDao
        override fun transactions(): TransactionDao = _transactionsDao
        override fun budgets(): BudgetDao = _budgetsDao
        override fun loans(): LoanDao = _loansDao
        override fun owed(): OwedDao = _owedDao
        override fun settlementAllocations(): SettlementAllocationDao = _allocationsDao
        override fun cardPayments(): CardPaymentDao = _cardPaymentsDao
        override fun fixedDeposits(): FixedDepositDao = _fixedDepositsDao
        override fun recurringTransactions(): RecurringTransactionDao = _recurringTxDao
        override fun recurringOccurrences(): RecurringOccurrenceDao = _recurringOccDao
        override fun importHistory(): ImportHistoryDao = emptyDao()
        override fun people(): PersonDao = _peopleDao
        override fun pendingTransactions(): PendingTransactionDao = emptyDao()
        override fun merchantRules(): MerchantRuleDao = _merchantRulesDao
        override fun mutedSenderRules(): MutedSenderRuleDao = emptyDao()
        override fun listenerEventLogs(): ListenerEventLogDao = emptyDao()
        override fun syncMetadata(): SyncMetadataDao = _syncMetadataDao
        override fun syncQueries(): SyncQueryDao = _syncQueriesDao

        override fun inTransaction(): Boolean = true
        override val isOpen: Boolean = true
        @Deprecated("Deprecated in RoomDatabase")
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts", "categories", "transactions", "sync_metadata")
        @Deprecated("Deprecated in RoomDatabase")
        override fun clearAllTables() {}
    }
}
