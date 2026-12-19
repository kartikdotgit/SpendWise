package com.spendtrack.app.testutil

import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.sync.engine.SyncEngine
import com.spendtrack.app.sync.engine.SyncOutcome
import com.spendtrack.app.sync.remote.*

/**
 * Independent TEST-05 faultable two-replica sync harness.
 *
 * Maintains server rows, visibility gates, ordered protocol events, and replica identity/money
 * snapshots completely independently of [SyncEngine] outcome values.
 */
internal data class ReplicaEvent(
    val seq: Int,
    val replica: String,
    val kind: String,
    val table: String,
    val detail: String,
)

internal data class ReplicaSnapshot(
    val replica: String,
    val activeUserId: String?,
    val lastSyncedUserId: String?,
    val activeSyncIds: Map<String, Set<String>>,
    val tombstonedSyncIds: Map<String, Set<String>>,
    val dirtySyncIds: Map<String, Set<String>>,
    val cursors: Map<String, Long?>,
    val accountBalancesPaise: Map<String, Long>,
    val signedDuePaise: Long,
    val owedRemainingBySyncId: Map<String, Long>,
    val allocationAppliedBySyncId: Map<String, Long>,
    val peopleBySyncId: Map<String, String>,
) {
    fun missingActiveIdentities(expectedByTable: Map<String, Set<String>>): Map<String, Set<String>> =
        expectedByTable.mapNotNull { (table, expected) ->
            val missing = expected - activeSyncIds[table].orEmpty()
            if (missing.isEmpty()) null else table to missing
        }.toMap()
}

internal class FaultableSyncTransport(
    private val serverClockStart: Long = 100L,
    private val enforcePartialUniqueIndexes: Boolean = true,
) {
    val visibleRows = linkedMapOf<String, LinkedHashMap<String, SyncRemoteDto>>()
    private val hiddenRows = mutableListOf<Pair<String, SyncRemoteDto>>()
    val events = mutableListOf<ReplicaEvent>()
    val ackHistory = mutableListOf<Triple<String, String, List<UpsertAck>>>()
    private var serverClock = serverClockStart
    private var eventSeq = 0

    var nextServerTsOverride: ((String, SyncRemoteDto) -> Long?)? = null
    var onPullPage: ((replica: String, table: String, callIndexForTable: Int, afterTs: Long, afterSyncId: String?, limit: Int) -> Unit)? = null
    var onBeforeUpsertWrite: ((replica: String, table: String, rows: List<SyncRemoteDto>) -> Unit)? = null
    var onBeforeUpsertAck: (suspend (replica: String, table: String, rows: List<SyncRemoteDto>) -> Unit)? = null
    var ackFilter: ((replica: String, table: String, row: SyncRemoteDto, index: Int) -> Boolean)? = null
    var failAfterServerWrite: ((replica: String, table: String, rows: List<SyncRemoteDto>) -> Throwable?)? = null

    private fun record(replica: String, kind: String, table: String, detail: String) {
        events += ReplicaEvent(++eventSeq, replica, kind, table, detail)
    }

    fun seedVisible(table: String, vararg dtos: SyncRemoteDto) {
        val map = visibleRows.getOrPut(table) { linkedMapOf() }
        for (dto in dtos) {
            val stamped = copyWithServerTs(dto, dto.serverUpdatedAt ?: (++serverClock))
            map[stamped.syncId] = stamped
            record("server", "SEED_VISIBLE", table, "syncId=${stamped.syncId} sts=${stamped.serverUpdatedAt} del=${stamped.deletedAt}")
        }
    }

    fun stageHiddenCommit(table: String, dto: SyncRemoteDto, committedServerTs: Long) {
        val stamped = copyWithServerTs(dto, committedServerTs)
        hiddenRows += table to stamped
        record("server", "COMMIT_HIDDEN", table, "syncId=${stamped.syncId} sts=$committedServerTs")
    }

    fun revealHiddenCommits(table: String? = null): Int {
        val iterator = hiddenRows.iterator()
        var revealed = 0
        while (iterator.hasNext()) {
            val (t, dto) = iterator.next()
            if (table == null || t == table) {
                visibleRows.getOrPut(t) { linkedMapOf() }[dto.syncId] = dto
                record("server", "COMMIT_VISIBLE", t, "syncId=${dto.syncId} sts=${dto.serverUpdatedAt}")
                iterator.remove()
                revealed++
            }
        }
        return revealed
    }

    fun forReplica(replicaName: String): SyncRemoteTransport = object : SyncRemoteTransport {
        private val pullCounts = mutableMapOf<String, Int>()

        override suspend fun pullPage(
            table: String,
            afterServerUpdatedAt: Long,
            afterSyncId: String?,
            limit: Int,
        ): List<SyncRemoteDto> {
            val idx = (pullCounts[table] ?: 0) + 1
            pullCounts[table] = idx
            record(replicaName, "PULL_REQ", table, "call=$idx after=$afterServerUpdatedAt afterId=$afterSyncId limit=$limit")
            try {
                onPullPage?.invoke(replicaName, table, idx, afterServerUpdatedAt, afterSyncId, limit)
            } catch (t: Throwable) {
                record(replicaName, "PULL_INTERRUPTED", table, "call=$idx err=${t.message}")
                throw t
            }
            val page = visibleRows[table]?.values.orEmpty()
                .filter { row ->
                    val ts = row.serverUpdatedAt ?: 0L
                    if (afterSyncId == null) {
                        ts > afterServerUpdatedAt
                    } else {
                        ts > afterServerUpdatedAt || (ts == afterServerUpdatedAt && row.syncId > afterSyncId)
                    }
                }
                .sortedWith(compareBy<SyncRemoteDto>({ it.serverUpdatedAt ?: 0L }, { it.syncId }))
                .take(limit)
            record(
                replicaName,
                "PULL_RESP",
                table,
                "call=$idx count=${page.size} ids=${page.take(3).map { it.syncId }}..${page.lastOrNull()?.syncId}",
            )
            return page
        }

        override suspend fun upsertBatch(table: String, rows: List<SyncRemoteDto>): List<UpsertAck> {
            record(replicaName, "PUSH_REQ", table, "count=${rows.size} ids=${rows.map { it.syncId }}")
            onBeforeUpsertWrite?.invoke(replicaName, table, rows)

            val map = visibleRows.getOrPut(table) { linkedMapOf() }
            if (enforcePartialUniqueIndexes) {
                checkUniqueConstraints(table, map, rows)
            }
            val allAcks = mutableListOf<UpsertAck>()
            for (row in rows) {
                val ts = nextServerTsOverride?.invoke(table, row) ?: (++serverClock)
                if (ts > serverClock) serverClock = ts
                val stored = copyWithServerTs(row, ts)
                map[stored.syncId] = stored
                allAcks += UpsertAck(syncId = stored.syncId, serverUpdatedAt = ts)
            }

            onBeforeUpsertAck?.invoke(replicaName, table, rows)

            failAfterServerWrite?.invoke(replicaName, table, rows)?.let { err ->
                record(replicaName, "PUSH_LOST_ACK", table, "written=${allAcks.size} err=${err.message}")
                throw err
            }

            val returnedAcks = if (ackFilter == null) {
                allAcks
            } else {
                rows.mapIndexedNotNull { idx, row ->
                    if (ackFilter!!.invoke(replicaName, table, row, idx)) allAcks[idx] else null
                }
            }
            ackHistory += Triple(replicaName, table, returnedAcks)
            val kind = if (returnedAcks.size < allAcks.size) "PARTIAL_ACK" else "ACK"
            record(replicaName, kind, table, "acked=${returnedAcks.size}/${allAcks.size} ids=${returnedAcks.map { "${it.syncId}@${it.serverUpdatedAt}" }}")
            return returnedAcks
        }

        override suspend fun refreshSession(): Boolean = false
    }

    private fun checkUniqueConstraints(
        table: String,
        existing: Map<String, SyncRemoteDto>,
        incoming: List<SyncRemoteDto>,
    ) {
        val simulated = LinkedHashMap(existing)
        incoming.forEach { simulated[it.syncId] = it }
        when (table) {
            SyncTables.PEOPLE -> {
                val dups = simulated.values.map { it as PersonRemoteDto }
                    .filter { it.deletedAt == null }
                    .groupBy { it.normalizedName }
                if (dups.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException("uidx_people_user_normalized_name (23505)")
                }
            }
            SyncTables.TRANSACTIONS -> {
                val dups = simulated.values.map { it as TransactionRemoteDto }
                    .filter { it.deletedAt == null && it.externalHash != null }
                    .groupBy { it.externalHash!! }
                if (dups.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException("uidx_transactions_user_external_hash (23505)")
                }
            }
            SyncTables.CATEGORIES -> {
                val dups = simulated.values.map { it as CategoryRemoteDto }
                    .filter { it.deletedAt == null && it.externalKey != null }
                    .groupBy { it.externalKey!! }
                if (dups.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException("uidx_categories_user_external_key (23505)")
                }
            }
            SyncTables.OWED -> {
                val dups = simulated.values.map { it as OwedRemoteDto }
                    .filter { it.deletedAt == null && it.linkedTransactionSyncId != null }
                    .groupBy { it.linkedTransactionSyncId!! }
                if (dups.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException("uidx_owed_user_linked_tx (23505)")
                }
            }
            SyncTables.SETTLEMENT_ALLOCATIONS -> {
                val dups = simulated.values.map { it as SettlementAllocationRemoteDto }
                    .filter { it.deletedAt == null }
                    .groupBy { it.settlementTransactionSyncId to it.owedSyncId }
                if (dups.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException("uidx_settlement_allocations_user_tx_owed (23505)")
                }
            }
        }
    }

    companion object {
        fun copyWithServerTs(dto: SyncRemoteDto, ts: Long): SyncRemoteDto = when (dto) {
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
}

internal class FaultableReplicaPair(
    val userId: String = "u1",
    private val clockA: () -> Long = { 10_000L },
    private val clockB: () -> Long = { 10_000L },
    enforcePartialUniqueIndexes: Boolean = true,
) {
    val replicaA = FakeSpendTrackDatabase()
    val replicaB = FakeSpendTrackDatabase()
    val envA = TestSyncEnvironment(userId = userId)
    val envB = TestSyncEnvironment(userId = userId)
    val transport = FaultableSyncTransport(enforcePartialUniqueIndexes = enforcePartialUniqueIndexes)

    fun newEngineA(): SyncEngine = SyncEngine(replicaA, transport.forReplica("A"), envA, clock = clockA)
    fun newEngineB(): SyncEngine = SyncEngine(replicaB, transport.forReplica("B"), envB, clock = clockB)

    suspend fun syncA(): SyncOutcome = newEngineA().syncNow()
    suspend fun syncB(): SyncOutcome = newEngineB().syncNow()

    suspend fun snapshotA(): ReplicaSnapshot = capture("A", replicaA, envA)
    suspend fun snapshotB(): ReplicaSnapshot = capture("B", replicaB, envB)

    companion object {
        suspend fun capture(name: String, db: FakeSpendTrackDatabase, env: TestSyncEnvironment): ReplicaSnapshot {
            val active = linkedMapOf<String, Set<String>>()
            val tombstoned = linkedMapOf<String, Set<String>>()
            val dirty = linkedMapOf<String, Set<String>>()

            fun record(table: String, rows: List<com.spendtrack.app.sync.SyncableEntity>) {
                active[table] = rows.filter { it.deletedAt == null }.map { it.syncId }.toSet()
                tombstoned[table] = rows.filter { it.deletedAt != null }.map { it.syncId }.toSet()
                dirty[table] = rows.filter { it.syncStatus != SyncStatus.SYNCED }.map { it.syncId }.toSet()
            }

            record(SyncTables.ACCOUNTS, db.accountsList)
            record(SyncTables.CATEGORIES, db.categoriesList)
            record(SyncTables.TRANSACTIONS, db.transactionsList)
            record(SyncTables.BUDGETS, db.budgetsList)
            record(SyncTables.LOANS, db.loansList)
            record(SyncTables.OWED, db.owedList)
            record(SyncTables.SETTLEMENT_ALLOCATIONS, db.allocationsList)
            record(SyncTables.PEOPLE, db.peopleList)
            record(SyncTables.CARD_PAYMENTS, db.cardPaymentsList)
            record(SyncTables.FIXED_DEPOSITS, db.fixedDepositsList)
            record(SyncTables.RECURRING_TRANSACTIONS, db.recurringTransactionsList)
            record(SyncTables.RECURRING_OCCURRENCES, db.recurringOccurrencesList)
            record(SyncTables.MERCHANT_RULES, db.merchantRulesList)

            val cursors = db.metadataStore.mapValues { it.value.lastServerUpdatedAt }
            val balances = db.accountsList
                .filter { it.deletedAt == null }
                .associate { it.syncId to it.balancePaise }
            val activeOwed = db.owedList.filter { it.deletedAt == null }
            val signedDue = activeOwed.fold(0L) { acc, row ->
                Math.addExact(acc, if (row.direction == OwedDirection.OWED_TO_ME) row.amountPaise else Math.negateExact(row.amountPaise))
            }
            val owedBySync = activeOwed.associate { it.syncId to it.amountPaise }
            val allocBySync = db.allocationsList
                .filter { it.deletedAt == null }
                .associate { it.syncId to it.appliedPaise }
            val peopleBySync = db.peopleList
                .filter { it.deletedAt == null }
                .associate { it.syncId to it.name }

            return ReplicaSnapshot(
                replica = name,
                activeUserId = env.getActiveUserId(),
                lastSyncedUserId = env.getLastSyncedUserId(),
                activeSyncIds = active,
                tombstonedSyncIds = tombstoned,
                dirtySyncIds = dirty,
                cursors = cursors,
                accountBalancesPaise = balances,
                signedDuePaise = signedDue,
                owedRemainingBySyncId = owedBySync,
                allocationAppliedBySyncId = allocBySync,
                peopleBySyncId = peopleBySync,
            )
        }
    }
}
