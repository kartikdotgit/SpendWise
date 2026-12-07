package com.spendtrack.app.sync.engine

import android.util.Log
import androidx.room.withTransaction
import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.*
import com.spendtrack.app.sync.remote.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

sealed interface SyncOutcome {
    data object Skipped : SyncOutcome
    data class Success(
        val widgetTablesMutated: Boolean,
        val deferredCount: Int = 0,
        val deferredSummary: String? = null,
    ) : SyncOutcome
    data class RetryableFailure(val message: String) : SyncOutcome
    data class PermanentFailure(val message: String) : SyncOutcome
}

data class SyncRuntimeSnapshot(
    val isSyncing: Boolean = false,
    val lastError: String? = null,
    val deferredCount: Int = 0,
    val deferredSummary: String? = null,
)

object SyncRuntimeStatus {
    private val _state = MutableStateFlow(SyncRuntimeSnapshot())
    val state: StateFlow<SyncRuntimeSnapshot> = _state.asStateFlow()

    internal fun setSyncing(syncing: Boolean) {
        _state.value = _state.value.copy(isSyncing = syncing)
    }

    internal fun setError(error: String?) {
        _state.value = _state.value.copy(lastError = error)
    }

    internal fun setDeferred(count: Int, summary: String?) {
        _state.value = _state.value.copy(deferredCount = count, deferredSummary = summary)
    }

    internal fun reset() {
        _state.value = SyncRuntimeSnapshot()
    }
}

interface SyncEnvironment {
    fun isCloudSyncEnabled(): Boolean
    fun isSupabaseConfigured(): Boolean
    fun getLastSyncedUserId(): String?
    suspend fun getActiveUserId(): String?
}

/**
 * Local-first Pull -> Reconcile -> Push sync engine.
 * Single-flight protected via [syncMutex] so overlapping triggers coalesce cleanly.
 */
class SyncEngine(
    private val database: SpendTrackDatabase,
    private val transport: SyncRemoteTransport,
    private val environment: SyncEnvironment,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val syncMutex = Mutex()

    suspend fun syncNow(): SyncOutcome = syncMutex.withLock {
        if (!environment.isCloudSyncEnabled() || !environment.isSupabaseConfigured()) {
            return@withLock SyncOutcome.Skipped
        }
        val activeUserId = environment.getActiveUserId() ?: return@withLock SyncOutcome.Skipped
        val lastSyncedUserId = environment.getLastSyncedUserId()
        if (lastSyncedUserId != null && lastSyncedUserId != activeUserId) {
            val msg = "Cross-account conflict detected; sign in with original account."
            SyncRuntimeStatus.setError(msg)
            return@withLock SyncOutcome.PermanentFailure(msg)
        }

        SyncRuntimeStatus.setSyncing(true)
        var didRefreshAuth = false
        var currentTable: String? = null
        try {
            val mapper = SyncIdMapper(database.syncQueries())
            mapper.preloadReferencedTables()

            var widgetMutated = false
            for (table in SyncOrder.TABLES) {
                currentTable = table
                val pulledWidget = executeWithAuthRetry(
                    didRefreshAuthProvider = { didRefreshAuth },
                    markRefreshed = { didRefreshAuth = true },
                ) {
                    pullTable(table, mapper)
                }
                if (pulledWidget) widgetMutated = true
            }

            val deferredByTable = LinkedHashMap<String, List<MappedPushRow.Deferred<*>>>()
            for (table in SyncOrder.TABLES) {
                currentTable = table
                val tableDeferred = executeWithAuthRetry(
                    didRefreshAuthProvider = { didRefreshAuth },
                    markRefreshed = { didRefreshAuth = true },
                ) {
                    pushTableWithConflictRetry(table, activeUserId, mapper)
                }
                if (tableDeferred.isNotEmpty()) {
                    deferredByTable[table] = tableDeferred
                }
            }

            val allDeferred = deferredByTable.values.flatten()
            val deferredSummary = buildDeferredSummary(allDeferred)
            SyncRuntimeStatus.setDeferred(allDeferred.size, deferredSummary)
            recordGlobalSyncSuccess()
            SyncRuntimeStatus.setError(null)
            SyncOutcome.Success(
                widgetTablesMutated = widgetMutated,
                deferredCount = allDeferred.size,
                deferredSummary = deferredSummary,
            )
        } catch (authErr: SyncAuthException) {
            val msg = SyncErrorSanitizer.sanitize(authErr.message ?: "Authentication required to sync", throwable = authErr, table = currentTable)
            runCatching { Log.e(TAG, "Sync failed on ${currentTable ?: "unknown"} (${authErr::class.java.simpleName}): $msg") }
            recordGlobalSyncError(msg)
            SyncOutcome.PermanentFailure(msg)
        } catch (transientErr: SyncTransientException) {
            val msg = SyncErrorSanitizer.sanitize(transientErr.message ?: "Network error during sync", throwable = transientErr, table = currentTable)
            runCatching { Log.e(TAG, "Sync failed on ${currentTable ?: "unknown"} (${transientErr::class.java.simpleName}): $msg") }
            recordGlobalSyncError(msg)
            SyncOutcome.RetryableFailure(msg)
        } catch (conflictErr: SyncUniqueConflictException) {
            val msg = SyncErrorSanitizer.sanitize(conflictErr.message ?: "Sync conflict retry exhausted", throwable = conflictErr, table = currentTable)
            runCatching { Log.e(TAG, "Sync failed on ${currentTable ?: "unknown"} (${conflictErr::class.java.simpleName}): $msg") }
            recordGlobalSyncError(msg)
            SyncOutcome.RetryableFailure(msg)
        } catch (unexpected: Exception) {
            val msg = SyncErrorSanitizer.sanitize(unexpected.localizedMessage ?: unexpected.message ?: "Unexpected sync error", throwable = unexpected, table = currentTable)
            runCatching { Log.e(TAG, "Sync failed on ${currentTable ?: "unknown"} (${unexpected::class.java.simpleName}): $msg") }
            recordGlobalSyncError(msg)
            SyncOutcome.RetryableFailure(msg)
        } finally {
            SyncRuntimeStatus.setSyncing(false)
        }
    }

    private suspend fun <T> executeWithAuthRetry(
        didRefreshAuthProvider: () -> Boolean,
        markRefreshed: () -> Unit,
        block: suspend () -> T,
    ): T {
        return try {
            block()
        } catch (firstAuth: SyncAuthException) {
            if (didRefreshAuthProvider()) throw firstAuth
            markRefreshed()
            val refreshed = runCatching { transport.refreshSession() }.getOrDefault(false)
            if (!refreshed) throw firstAuth
            block()
        }
    }

    private suspend fun pullTable(
        table: String,
        mapper: SyncIdMapper,
    ): Boolean {
        val existingMeta = database.syncMetadata().getByTable(table)
        var cursorServerUpdatedAt = existingMeta?.lastServerUpdatedAt ?: 0L
        var cursorSyncId: String? = null
        var widgetMutated = false

        while (true) {
            val page = transport.pullPage(
                table = table,
                afterServerUpdatedAt = cursorServerUpdatedAt,
                afterSyncId = cursorSyncId,
                limit = PULL_PAGE_SIZE,
            )
            if (page.isEmpty()) {
                if (existingMeta == null || existingMeta.lastError != null || existingMeta.lastSyncedAtEpochMs == null) {
                    database.syncMetadata().upsert(
                        SyncMetadataEntity(
                            tableName = table,
                            lastServerUpdatedAt = cursorServerUpdatedAt,
                            lastSyncedAtEpochMs = clock(),
                            lastError = null,
                        )
                    )
                }
                break
            }

            val hasMore = page.size >= PULL_PAGE_SIZE
            val pageLast = page.last()
            val pageLastTs = pageLast.serverUpdatedAt ?: cursorServerUpdatedAt
            val nextPersistedCursor = if (hasMore) {
                (pageLastTs - 1L).coerceAtLeast(cursorServerUpdatedAt)
            } else {
                pageLastTs
            }

            val pageMutated = database.withTransaction {
                val changed = applyPulledPage(table, page, mapper)
                database.syncMetadata().upsert(
                    SyncMetadataEntity(
                        tableName = table,
                        lastServerUpdatedAt = nextPersistedCursor,
                        lastSyncedAtEpochMs = clock(),
                        lastError = null,
                    )
                )
                changed
            }

            if (pageMutated && table in WIDGET_TABLES) {
                widgetMutated = true
            }

            if (!hasMore) break
            cursorServerUpdatedAt = pageLastTs
            cursorSyncId = pageLast.syncId
        }
        return widgetMutated
    }

    private suspend fun applyPulledPage(
        table: String,
        page: List<SyncRemoteDto>,
        mapper: SyncIdMapper,
    ): Boolean {
        var mutated = false
        val syncQueries = database.syncQueries()

        when (table) {
            SyncTables.CATEGORIES -> {
                for (raw in page) {
                    val dto = raw as CategoryRemoteDto
                    val local = syncQueries.getCategoryBySyncId(dto.syncId)
                        ?: dto.externalKey.nullIfBlank()?.let { syncQueries.getCategoryByExternalKey(it) }
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.categories().insert(SyncEntityMapper.categoryFromRemote(dto)) },
                            updateFromRemote = { existing ->
                                database.categories().update(SyncEntityMapper.categoryFromRemote(dto, existingId = existing.id))
                            },
                            adoptSyncMetadata = { existing ->
                                database.categories().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.ACCOUNTS -> {
                // Two-pass resolution inside @Transaction for self-referential parentAccountId
                val dtos = page.map { it as AccountRemoteDto }
                for (dto in dtos) {
                    val local = syncQueries.getAccountBySyncId(dto.syncId)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.accounts().insert(SyncEntityMapper.accountFromRemote(dto, mapper)) },
                            updateFromRemote = { existing ->
                                database.accounts().update(SyncEntityMapper.accountFromRemote(dto, mapper, existingId = existing.id))
                            },
                            adoptSyncMetadata = { existing ->
                                database.accounts().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                    )
                                )
                            },
                        )
                    ) mutated = true
                }
                // Pass 2: link children whose parentAccountSyncId appeared in this same page
                for (dto in dtos) {
                    val parentSyncId = dto.parentAccountSyncId ?: continue
                    val resolvedParentId = mapper.resolveLocalId(SyncTables.ACCOUNTS, parentSyncId) ?: continue
                    val current = syncQueries.getAccountBySyncId(dto.syncId) ?: continue
                    if (current.syncStatus == SyncStatus.SYNCED && current.parentAccountId != resolvedParentId) {
                        database.accounts().update(current.copy(parentAccountId = resolvedParentId))
                        mutated = true
                    }
                }
            }

            SyncTables.PEOPLE -> {
                for (raw in page) {
                    val dto = raw as PersonRemoteDto
                    val local = syncQueries.getPersonBySyncId(dto.syncId)
                        ?: syncQueries.getPersonByNormalizedNameIncludingDeleted(dto.normalizedName)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.people().insert(SyncEntityMapper.personFromRemote(dto)) },
                            updateFromRemote = { existing ->
                                database.people().update(SyncEntityMapper.personFromRemote(dto, existingId = existing.id))
                            },
                            adoptSyncMetadata = { existing ->
                                database.people().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.LOANS -> {
                for (raw in page) {
                    val dto = raw as LoanRemoteDto
                    val local = syncQueries.getLoanBySyncId(dto.syncId)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.loans().insert(SyncEntityMapper.loanFromRemote(dto)) },
                            updateFromRemote = { existing ->
                                database.loans().update(SyncEntityMapper.loanFromRemote(dto, existingId = existing.id))
                            },
                            adoptSyncMetadata = { existing ->
                                database.loans().update(existing.copy(syncId = dto.syncId, serverUpdatedAt = dto.serverUpdatedAt))
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.FIXED_DEPOSITS -> {
                for (raw in page) {
                    val dto = raw as FixedDepositRemoteDto
                    val local = syncQueries.getFixedDepositBySyncId(dto.syncId)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.fixedDepositFromRemote(dto, mapper)?.let {
                                    database.fixedDeposits().insert(it)
                                } ?: 0L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.fixedDepositFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.fixedDeposits().update(it)
                                }
                            },
                            adoptSyncMetadata = { existing ->
                                database.fixedDeposits().update(existing.copy(syncId = dto.syncId, serverUpdatedAt = dto.serverUpdatedAt))
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.RECURRING_TRANSACTIONS -> {
                for (raw in page) {
                    val dto = raw as RecurringTransactionRemoteDto
                    val local = syncQueries.getRecurringTransactionBySyncId(dto.syncId)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.recurringTransactionFromRemote(dto, mapper)?.let {
                                    database.recurringTransactions().insert(it)
                                } ?: 0L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.recurringTransactionFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.recurringTransactions().update(it)
                                }
                            },
                            adoptSyncMetadata = { existing ->
                                database.recurringTransactions().update(existing.copy(syncId = dto.syncId, serverUpdatedAt = dto.serverUpdatedAt))
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.TRANSACTIONS -> {
                // Two-pass resolution inside @Transaction for self-referential originalExpenseId
                val dtos = page.map { it as TransactionRemoteDto }
                for (dto in dtos) {
                    val local = syncQueries.getTransactionBySyncId(dto.syncId)
                        ?: dto.externalHash.nullIfBlank()?.let { syncQueries.getTransactionByExternalHash(it) }
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.transactions().insert(SyncEntityMapper.transactionFromRemote(dto, mapper)) },
                            updateFromRemote = { existing ->
                                database.transactions().update(SyncEntityMapper.transactionFromRemote(dto, mapper, existingId = existing.id))
                            },
                            adoptSyncMetadata = { existing ->
                                database.transactions().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        )
                    ) mutated = true
                }
                for (dto in dtos) {
                    if (dto.isLoanRepayment) continue
                    val origSyncId = dto.originalExpenseSyncId ?: continue
                    val resolvedOrigId = mapper.resolveLocalId(SyncTables.TRANSACTIONS, origSyncId) ?: continue
                    val current = syncQueries.getTransactionBySyncId(dto.syncId) ?: continue
                    if (current.syncStatus == SyncStatus.SYNCED && current.originalExpenseId != resolvedOrigId) {
                        database.transactions().update(current.copy(originalExpenseId = resolvedOrigId))
                        mutated = true
                    }
                }
            }

            SyncTables.OWED -> {
                for (raw in page) {
                    val dto = raw as OwedRemoteDto
                    val linkedLocalTxId = dto.linkedTransactionSyncId?.let { mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) }
                    val local = syncQueries.getOwedBySyncId(dto.syncId)
                        ?: linkedLocalTxId?.let { syncQueries.getOwedByLinkedTransactionIncludingDeleted(it) }
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.owed().insert(SyncEntityMapper.owedFromRemote(dto, mapper)) },
                            updateFromRemote = { existing ->
                                database.owed().update(SyncEntityMapper.owedFromRemote(dto, mapper, existingId = existing.id))
                            },
                            adoptSyncMetadata = { existing ->
                                database.owed().update(existing.copy(syncId = dto.syncId, serverUpdatedAt = dto.serverUpdatedAt))
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.SETTLEMENT_ALLOCATIONS -> {
                for (raw in page) {
                    val dto = raw as SettlementAllocationRemoteDto
                    val txId = mapper.resolveLocalId(SyncTables.TRANSACTIONS, dto.settlementTransactionSyncId)
                    val owedId = mapper.resolveLocalId(SyncTables.OWED, dto.owedSyncId)
                    val local = syncQueries.getSettlementAllocationBySyncId(dto.syncId)
                        ?: if (txId != null && owedId != null) syncQueries.getSettlementAllocationByTxAndOwed(txId, owedId) else null
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.settlementAllocationFromRemote(dto, mapper)?.let {
                                    database.settlementAllocations().insert(it)
                                } ?: 0L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.settlementAllocationFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.settlementAllocations().update(it)
                                }
                            },
                            adoptSyncMetadata = { existing ->
                                database.settlementAllocations().update(existing.copy(syncId = dto.syncId, serverUpdatedAt = dto.serverUpdatedAt))
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.CARD_PAYMENTS -> {
                for (raw in page) {
                    val dto = raw as CardPaymentRemoteDto
                    val local = syncQueries.getCardPaymentBySyncId(dto.syncId)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.cardPaymentFromRemote(dto, mapper)?.let {
                                    database.cardPayments().insert(it)
                                } ?: 0L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.cardPaymentFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.cardPayments().update(it)
                                }
                            },
                            adoptSyncMetadata = { existing ->
                                database.cardPayments().update(existing.copy(syncId = dto.syncId, serverUpdatedAt = dto.serverUpdatedAt))
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.BUDGETS -> {
                for (raw in page) {
                    val dto = raw as BudgetRemoteDto
                    val local = syncQueries.getBudgetBySyncId(dto.syncId)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.budgetFromRemote(dto, mapper)?.let {
                                    database.budgets().insert(it)
                                } ?: 0L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.budgetFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.budgets().update(it)
                                }
                            },
                            adoptSyncMetadata = { existing ->
                                database.budgets().update(existing.copy(syncId = dto.syncId, serverUpdatedAt = dto.serverUpdatedAt))
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.RECURRING_OCCURRENCES -> {
                for (raw in page) {
                    val dto = raw as RecurringOccurrenceRemoteDto
                    val scheduleId = mapper.resolveLocalId(SyncTables.RECURRING_TRANSACTIONS, dto.scheduleSyncId)
                    val local = syncQueries.getRecurringOccurrenceBySyncId(dto.syncId)
                        ?: scheduleId?.let { syncQueries.getRecurringOccurrenceByScheduleAndDay(it, dto.occurrenceEpochDay) }
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.recurringOccurrenceFromRemote(dto, mapper)?.let {
                                    database.recurringOccurrences().insert(it)
                                } ?: 0L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.recurringOccurrenceFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.recurringOccurrences().update(it)
                                }
                            },
                            adoptSyncMetadata = { existing ->
                                database.recurringOccurrences().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        )
                    ) mutated = true
                }
            }

            SyncTables.MERCHANT_RULES -> {
                for (raw in page) {
                    val dto = raw as MerchantRuleRemoteDto
                    val local = syncQueries.getMerchantRuleBySyncId(dto.syncId)
                        ?: syncQueries.getMerchantRuleIncludingDeleted(dto.normalizedMerchant)
                    if (reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { 0L },
                            mapper = mapper,
                            insertOp = {
                                database.merchantRules().upsert(SyncEntityMapper.merchantRuleFromRemote(dto, mapper))
                                0L
                            },
                            updateFromRemote = { _ ->
                                database.merchantRules().upsert(SyncEntityMapper.merchantRuleFromRemote(dto, mapper))
                            },
                            adoptSyncMetadata = { existing ->
                                database.merchantRules().upsert(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        )
                    ) mutated = true
                }
            }
        }
        return mutated
    }

    private suspend inline fun <L : SyncableEntity> reconcileGeneric(
        table: String,
        local: L?,
        remote: SyncRemoteDto,
        localIdOf: (L) -> Long,
        mapper: SyncIdMapper,
        crossinline insertOp: suspend () -> Long,
        crossinline updateFromRemote: suspend (L) -> Unit,
        crossinline adoptSyncMetadata: suspend (L) -> Unit,
    ): Boolean {
        if (local == null) {
            if (remote.deletedAt != null) return false
            val newId = insertOp()
            if (newId > 0L) {
                mapper.register(table, newId, remote.syncId)
            }
            return true
        }

        val localId = localIdOf(local)
        if (local.syncStatus == SyncStatus.SYNCED &&
            local.syncId == remote.syncId &&
            local.serverUpdatedAt != null &&
            local.serverUpdatedAt == remote.serverUpdatedAt &&
            local.updatedAt == remote.updatedAt &&
            local.deletedAt == remote.deletedAt
        ) {
            if (localId > 0L) mapper.register(table, localId, remote.syncId)
            return false
        }

        val remoteWins = local.syncStatus == SyncStatus.SYNCED || remote.updatedAt >= local.updatedAt
        if (remoteWins) {
            updateFromRemote(local)
            if (localId > 0L) mapper.register(table, localId, remote.syncId)
            return true
        }

        // Local pending change is strictly newer: adopt remote syncId & serverUpdatedAt, keep dirty status for Push
        adoptSyncMetadata(local)
        if (localId > 0L) mapper.register(table, localId, remote.syncId)
        return false
    }

    private suspend fun pushTableWithConflictRetry(
        table: String,
        userId: String,
        mapper: SyncIdMapper,
    ): List<MappedPushRow.Deferred<*>> {
        return try {
            pushTable(table, userId, mapper)
        } catch (conflict: SyncUniqueConflictException) {
            // Race or stale cursor on natural key (23505): reset cursor for this table so pull adopts
            // all remote natural keys cleanly, then retry push once.
            val existingMeta = database.syncMetadata().getByTable(table)
            database.syncMetadata().upsert(
                SyncMetadataEntity(
                    tableName = table,
                    lastServerUpdatedAt = 0L,
                    lastSyncedAtEpochMs = existingMeta?.lastSyncedAtEpochMs,
                    lastError = existingMeta?.lastError,
                )
            )
            pullTable(table, mapper)
            pushTable(table, userId, mapper)
        }
    }

    private data class PushSnapshot(
        val syncId: String,
        val updatedAt: Long,
    )

    private suspend fun sanitizeAndDeduplicateBeforePush(
        table: String,
        mapper: SyncIdMapper,
    ) {
        when (table) {
            SyncTables.CATEGORIES -> database.withTransaction {
                val syncQueries = database.syncQueries()
                val dirtyBlank = syncQueries.getDirtyCategories()
                    .filter { it.externalKey != null && it.externalKey.isBlank() }
                for (row in dirtyBlank) {
                    database.categories().update(row.copy(externalKey = null))
                }
                val active = syncQueries.getActiveCategories()
                for (row in active) {
                    val trimmed = row.externalKey.nullIfBlank()
                    if (row.externalKey != trimmed) {
                        database.categories().update(
                            row.copy(
                                externalKey = trimmed,
                                updatedAt = clock(),
                                syncStatus = row.syncStatus.nextOnLocalUpdate(),
                            )
                        )
                    }
                }
                val byKey = syncQueries.getActiveCategories()
                    .mapNotNull { row -> row.externalKey.nullIfBlank()?.let { it to row } }
                    .groupBy({ it.first }, { it.second })
                for ((_, group) in byKey) {
                    if (group.size <= 1) continue
                    val winner = group.sortedWith(
                        compareByDescending<CategoryEntity> { it.isSystemCategory }
                            .thenByDescending { it.isSystemFallback }
                            .thenByDescending { it.syncStatus == SyncStatus.SYNCED }
                            .thenByDescending { it.serverUpdatedAt != null }
                            .thenBy { it.id }
                    ).first()
                    for (dup in group) {
                        if (dup.id != winner.id) {
                            database.categories().update(
                                dup.copy(
                                    externalKey = null,
                                    updatedAt = clock(),
                                    syncStatus = dup.syncStatus.nextOnLocalUpdate(),
                                )
                            )
                        }
                    }
                }
            }

            SyncTables.TRANSACTIONS -> database.withTransaction {
                val syncQueries = database.syncQueries()
                val dirtyBlank = syncQueries.getDirtyTransactions()
                    .filter { it.externalHash != null && it.externalHash.isBlank() }
                for (row in dirtyBlank) {
                    database.transactions().update(row.copy(externalHash = null))
                }
                val activeWithHash = syncQueries.getActiveTransactionsWithExternalHash()
                for (row in activeWithHash) {
                    val trimmed = row.externalHash.nullIfBlank()
                    if (row.externalHash != trimmed) {
                        database.transactions().update(
                            row.copy(
                                externalHash = trimmed,
                                updatedAt = clock(),
                                syncStatus = row.syncStatus.nextOnLocalUpdate(),
                            )
                        )
                    }
                }
                val byHash = syncQueries.getActiveTransactionsWithExternalHash()
                    .mapNotNull { row -> row.externalHash.nullIfBlank()?.let { it to row } }
                    .groupBy({ it.first }, { it.second })
                for ((_, group) in byHash) {
                    if (group.size <= 1) continue
                    val winner = group.sortedWith(
                        compareByDescending<TransactionEntity> { it.syncStatus == SyncStatus.SYNCED }
                            .thenByDescending { it.serverUpdatedAt != null }
                            .thenBy { it.id }
                    ).first()
                    for (dup in group) {
                        if (dup.id != winner.id) {
                            database.transactions().update(
                                dup.copy(
                                    externalHash = null,
                                    updatedAt = clock(),
                                    syncStatus = dup.syncStatus.nextOnLocalUpdate(),
                                )
                            )
                        }
                    }
                }
            }

            SyncTables.RECURRING_OCCURRENCES -> database.withTransaction {
                val active = database.syncQueries().getActiveRecurringOccurrences()
                val byScheduleDay = active
                    .mapNotNull { occ ->
                        val scheduleSyncId = mapper.resolveSyncId(SyncTables.RECURRING_TRANSACTIONS, occ.scheduleId)
                            ?: return@mapNotNull null
                        (scheduleSyncId to occ.occurrenceEpochDay) to occ
                    }
                    .groupBy({ it.first }, { it.second })
                for ((_, group) in byScheduleDay) {
                    if (group.size <= 1) continue
                    val winner = group.sortedWith(
                        compareByDescending<RecurringOccurrenceEntity> { it.syncStatus == SyncStatus.SYNCED }
                            .thenByDescending { it.serverUpdatedAt != null }
                            .thenBy { it.id }
                    ).first()
                    for (dup in group) {
                        if (dup.id != winner.id) {
                            if (dup.serverUpdatedAt == null) {
                                database.recurringOccurrences().delete(dup)
                            } else {
                                val ts = clock()
                                database.recurringOccurrences().update(
                                    dup.copy(
                                        deletedAt = ts,
                                        updatedAt = ts,
                                        syncStatus = SyncStatus.PENDING_DELETE,
                                    )
                                )
                            }
                        }
                    }
                }
            }

            SyncTables.MERCHANT_RULES -> database.withTransaction {
                val active = database.syncQueries().getActiveMerchantRules()
                val byMerchant = active.groupBy { it.normalizedMerchant.trim().lowercase(Locale.ROOT) }
                for ((_, group) in byMerchant) {
                    if (group.size <= 1) continue
                    val winner = group.sortedWith(
                        compareByDescending<MerchantRuleEntity> { it.syncStatus == SyncStatus.SYNCED }
                            .thenByDescending { it.serverUpdatedAt != null }
                            .thenByDescending { it.matchCount }
                            .thenBy { it.normalizedMerchant }
                    ).first()
                    for (dup in group) {
                        if (dup.normalizedMerchant != winner.normalizedMerchant) {
                            if (dup.serverUpdatedAt == null) {
                                database.merchantRules().delete(dup)
                            } else {
                                val ts = clock()
                                database.merchantRules().upsert(
                                    dup.copy(
                                        deletedAt = ts,
                                        updatedAt = ts,
                                        syncStatus = SyncStatus.PENDING_DELETE,
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun pushTable(
        table: String,
        userId: String,
        mapper: SyncIdMapper,
    ): List<MappedPushRow.Deferred<*>> {
        sanitizeAndDeduplicateBeforePush(table, mapper)
        val syncQueries = database.syncQueries()
        val deferred = mutableListOf<MappedPushRow.Deferred<*>>()
        val readyRows: List<Pair<PushSnapshot, SyncRemoteDto>> = when (table) {
            SyncTables.CATEGORIES -> syncQueries.getDirtyCategories().map {
                PushSnapshot(it.syncId, it.updatedAt) to SyncEntityMapper.categoryToDto(it, userId)
            }
            SyncTables.ACCOUNTS -> syncQueries.getDirtyAccounts()
                .sortedBy { if (it.parentAccountId == null) 0 else 1 }
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.accountToDto(it, userId, mapper), deferred) }
            SyncTables.PEOPLE -> syncQueries.getDirtyPeople().map {
                PushSnapshot(it.syncId, it.updatedAt) to SyncEntityMapper.personToDto(it, userId)
            }
            SyncTables.LOANS -> syncQueries.getDirtyLoans().map {
                PushSnapshot(it.syncId, it.updatedAt) to SyncEntityMapper.loanToDto(it, userId)
            }
            SyncTables.FIXED_DEPOSITS -> syncQueries.getDirtyFixedDeposits()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.fixedDepositToDto(it, userId, mapper), deferred) }
            SyncTables.RECURRING_TRANSACTIONS -> syncQueries.getDirtyRecurringTransactions()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.recurringTransactionToDto(it, userId, mapper), deferred) }
            SyncTables.TRANSACTIONS -> syncQueries.getDirtyTransactions()
                .sortedBy { if (it.originalExpenseId == null) 0 else 1 }
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.transactionToDto(it, userId, mapper), deferred) }
            SyncTables.OWED -> syncQueries.getDirtyOwed()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.owedToDto(it, userId, mapper), deferred) }
            SyncTables.SETTLEMENT_ALLOCATIONS -> syncQueries.getDirtySettlementAllocations()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.settlementAllocationToDto(it, userId, mapper), deferred) }
            SyncTables.CARD_PAYMENTS -> syncQueries.getDirtyCardPayments()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.cardPaymentToDto(it, userId, mapper), deferred) }
            SyncTables.BUDGETS -> syncQueries.getDirtyBudgets()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.budgetToDto(it, userId, mapper), deferred) }
            SyncTables.RECURRING_OCCURRENCES -> syncQueries.getDirtyRecurringOccurrences()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.recurringOccurrenceToDto(it, userId, mapper), deferred) }
            SyncTables.MERCHANT_RULES -> syncQueries.getDirtyMerchantRules()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.merchantRuleToDto(it, userId, mapper), deferred) }
            else -> emptyList()
        }

        if (readyRows.isEmpty()) return deferred

        for (chunk in readyRows.chunked(PUSH_BATCH_SIZE)) {
            val snapshotsBySyncId = chunk.associate { (snap, _) -> snap.syncId to snap }
            val dtos = chunk.map { (_, dto) -> dto }
            val acks = transport.upsertBatch(table, dtos)
            val ackBySyncId = acks.associateBy { it.syncId }

            database.withTransaction {
                markChunkSyncedIfUnchanged(table, snapshotsBySyncId, ackBySyncId)
            }
        }
        return deferred
    }

    private fun <E : SyncableEntity> mapOrCollectDeferred(
        table: String,
        mapped: MappedPushRow<E>,
        deferredOut: MutableList<MappedPushRow.Deferred<*>>,
    ): Pair<PushSnapshot, SyncRemoteDto>? = when (mapped) {
        is MappedPushRow.Ready -> PushSnapshot(mapped.entity.syncId, mapped.entity.updatedAt) to mapped.dto
        is MappedPushRow.Deferred -> {
            runCatching {
                Log.w(
                    TAG,
                    "Deferred push row on $table: table=${mapped.table}, localId=${mapped.localId}, " +
                        "missingColumn=${mapped.missingColumn}, targetTable=${mapped.missingTargetTable}",
                )
            }
            deferredOut += mapped
            null
        }
    }

    private fun buildDeferredSummary(deferredRows: List<MappedPushRow.Deferred<*>>): String? {
        if (deferredRows.isEmpty()) return null
        val first = deferredRows.first()
        val count = deferredRows.size
        val noun = if (count == 1) "1 row" else "$count rows"
        return "$noun skipped (missing parent in ${first.missingTargetTable})"
    }

    private suspend fun markChunkSyncedIfUnchanged(
        table: String,
        snapshots: Map<String, PushSnapshot>,
        acks: Map<String, UpsertAck>,
    ) {
        val syncQueries = database.syncQueries()
        for ((syncId, snap) in snapshots) {
            val serverUpdatedAt = acks[syncId]?.serverUpdatedAt ?: continue
            when (table) {
                SyncTables.CATEGORIES -> {
                    val cur = syncQueries.getCategoryBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.categories().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.ACCOUNTS -> {
                    val cur = syncQueries.getAccountBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.accounts().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.PEOPLE -> {
                    val cur = syncQueries.getPersonBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.people().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.LOANS -> {
                    val cur = syncQueries.getLoanBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.loans().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.FIXED_DEPOSITS -> {
                    val cur = syncQueries.getFixedDepositBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.fixedDeposits().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.RECURRING_TRANSACTIONS -> {
                    val cur = syncQueries.getRecurringTransactionBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.recurringTransactions().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.TRANSACTIONS -> {
                    val cur = syncQueries.getTransactionBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.transactions().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.OWED -> {
                    val cur = syncQueries.getOwedBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.owed().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.SETTLEMENT_ALLOCATIONS -> {
                    val cur = syncQueries.getSettlementAllocationBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.settlementAllocations().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.CARD_PAYMENTS -> {
                    val cur = syncQueries.getCardPaymentBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.cardPayments().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.BUDGETS -> {
                    val cur = syncQueries.getBudgetBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.budgets().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.RECURRING_OCCURRENCES -> {
                    val cur = syncQueries.getRecurringOccurrenceBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.recurringOccurrences().update(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
                SyncTables.MERCHANT_RULES -> {
                    val cur = syncQueries.getMerchantRuleBySyncId(syncId) ?: continue
                    if (cur.updatedAt == snap.updatedAt) {
                        database.merchantRules().upsert(cur.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = serverUpdatedAt))
                    }
                }
            }
        }
    }

    private suspend fun recordGlobalSyncSuccess() {
        val existing = database.syncMetadata().getByTable(SyncTables.ACCOUNTS)
        database.syncMetadata().upsert(
            SyncMetadataEntity(
                tableName = SyncTables.ACCOUNTS,
                lastServerUpdatedAt = existing?.lastServerUpdatedAt ?: 0L,
                lastSyncedAtEpochMs = clock(),
                lastError = null,
            )
        )
    }

    private suspend fun recordGlobalSyncError(message: String) {
        val safeMessage = SyncErrorSanitizer.sanitize(message)
        SyncRuntimeStatus.setError(safeMessage)
        runCatching {
            val existing = database.syncMetadata().getByTable(SyncTables.ACCOUNTS)
            database.syncMetadata().upsert(
                SyncMetadataEntity(
                    tableName = SyncTables.ACCOUNTS,
                    lastServerUpdatedAt = existing?.lastServerUpdatedAt ?: 0L,
                    lastSyncedAtEpochMs = existing?.lastSyncedAtEpochMs,
                    lastError = safeMessage,
                )
            )
        }
    }

    companion object {
        private const val TAG = "SpendWiseSync"
        const val PULL_PAGE_SIZE = 500
        const val PUSH_BATCH_SIZE = 150
        private val WIDGET_TABLES = setOf(
            SyncTables.ACCOUNTS,
            SyncTables.TRANSACTIONS,
            SyncTables.CARD_PAYMENTS,
        )
    }
}
