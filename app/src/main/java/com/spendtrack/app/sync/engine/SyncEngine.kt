package com.spendtrack.app.sync.engine

import android.util.Log
import androidx.room.withTransaction
import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.*
import com.spendtrack.app.sync.remote.*
import kotlinx.coroutines.CancellationException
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

/**
 * Process-wide non-reentrant sync lock shared between [SyncEngine] and background maintenance workers
 * (`FinanceViewModel` startup tasks and `ReminderWorker`) so local auto-generation cannot interleave
 * with multi-page Room sync commits.
 */
object SyncExecutionLock {
    val mutex: Mutex = Mutex()
}

interface SyncEnvironment {
    fun isCloudSyncEnabled(): Boolean
    fun isSupabaseConfigured(): Boolean
    fun getLastSyncedUserId(): String?
    suspend fun getActiveUserId(): String?
    fun isInitialPullCompleted(): Boolean = true
    fun markInitialPullCompleted() {}
}

/**
 * Local-first Pull -> Reconcile -> Push sync engine.
 * Single-flight protected via [syncMutex] so overlapping triggers and background workers coalesce cleanly.
 */
class SyncEngine(
    private val database: SpendTrackDatabase,
    private val transport: SyncRemoteTransport,
    private val environment: SyncEnvironment,
    private val clock: () -> Long = { System.currentTimeMillis() },
    internal val syncMutex: Mutex = SyncExecutionLock.mutex,
) {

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

            val localWinningAccountIds = HashSet<Long>()
            var widgetMutated = false
            for (table in SyncOrder.TABLES) {
                currentTable = table
                val pulledWidget = executeWithAuthRetry(
                    didRefreshAuthProvider = { didRefreshAuth },
                    markRefreshed = { didRefreshAuth = true },
                ) {
                    pullTable(table, mapper, localWinningAccountIds)
                }
                if (pulledWidget) widgetMutated = true
            }
            environment.markInitialPullCompleted()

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
            if (allDeferred.isNotEmpty()) {
                runCatching {
                    Log.w(
                        TAG,
                        "Sync finished with ${allDeferred.size} deferred row(s): " +
                            allDeferred.joinToString(limit = 5) { it.reason },
                    )
                }
            }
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
            val refreshed = try {
                transport.refreshSession()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (!refreshed) throw firstAuth
            block()
        }
    }

    private enum class ReconcileOutcome {
        MUTATED,
        UNCHANGED,
        UNRESOLVED,
    }

    private data class PullPageResult(
        val mutated: Boolean,
        val firstUnresolvedServerUpdatedAt: Long? = null,
    )

    private data class DeferredParentLink(
        val childSyncId: String,
        val parentSyncId: String,
        val serverUpdatedAt: Long?,
    )

    private suspend fun pullTable(
        table: String,
        mapper: SyncIdMapper,
        localWinningAccountIds: MutableSet<Long> = HashSet(),
    ): Boolean {
        val existingMeta = database.syncMetadata().getByTable(table)
        val initialCursor = existingMeta?.lastServerUpdatedAt ?: 0L
        var cursorServerUpdatedAt = initialCursor
        var cursorSyncId: String? = null
        var earliestUnresolvedTs: Long? = null
        var persistedCursor = initialCursor
        var widgetMutated = false
        val deferredAccountParents = mutableListOf<DeferredParentLink>()
        val deferredTransactionParents = mutableListOf<DeferredParentLink>()

        while (true) {
            val page = transport.pullPage(
                table = table,
                afterServerUpdatedAt = cursorServerUpdatedAt,
                afterSyncId = cursorSyncId,
                limit = PULL_PAGE_SIZE,
            )
            if (page.isEmpty()) {
                if (earliestUnresolvedTs == null &&
                    (existingMeta == null || existingMeta.lastError != null || existingMeta.lastSyncedAtEpochMs == null)
                ) {
                    persistedCursor = cursorServerUpdatedAt
                    database.syncMetadata().upsert(
                        SyncMetadataEntity(
                            tableName = table,
                            lastServerUpdatedAt = persistedCursor,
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

            val pageResult = database.withTransaction {
                val result = applyPulledPage(
                    table = table,
                    page = page,
                    mapper = mapper,
                    deferredAccountParents = deferredAccountParents,
                    deferredTransactionParents = deferredTransactionParents,
                    localWinningAccountIds = localWinningAccountIds,
                )
                result.firstUnresolvedServerUpdatedAt?.let { unresolvedTs ->
                    earliestUnresolvedTs = minOf(earliestUnresolvedTs ?: unresolvedTs, unresolvedTs)
                }
                val candidateCursor = if (hasMore) {
                    (pageLastTs - 1L).coerceAtLeast(initialCursor)
                } else {
                    pageLastTs
                }
                val nextPersistedCursor = earliestUnresolvedTs?.let { unresolvedTs ->
                    minOf(candidateCursor, (unresolvedTs - 1L).coerceAtLeast(0L)).coerceAtLeast(initialCursor)
                } ?: candidateCursor
                persistedCursor = nextPersistedCursor
                database.syncMetadata().upsert(
                    SyncMetadataEntity(
                        tableName = table,
                        lastServerUpdatedAt = nextPersistedCursor,
                        lastSyncedAtEpochMs = clock(),
                        lastError = null,
                    )
                )
                result
            }

            if (pageResult.mutated && table in WIDGET_TABLES) {
                widgetMutated = true
            }

            if (!hasMore) break
            cursorServerUpdatedAt = pageLastTs
            cursorSyncId = pageLast.syncId
        }

        // Link self-referential parent FKs when parent and child landed on different pull pages,
        // and hold back the pull cursor if any non-deleted child's parent never arrived.
        if (deferredAccountParents.isNotEmpty() || deferredTransactionParents.isNotEmpty()) {
            var earliestUnresolvedSelfLinkTs: Long? = null
            val linkedAcrossPages = database.withTransaction {
                val syncQueries = database.syncQueries()
                var changed = false
                for (link in deferredAccountParents) {
                    val resolvedParentId = mapper.resolveLocalId(SyncTables.ACCOUNTS, link.parentSyncId)
                    if (resolvedParentId == null) {
                        link.serverUpdatedAt?.let { ts ->
                            earliestUnresolvedSelfLinkTs = minOf(earliestUnresolvedSelfLinkTs ?: ts, ts)
                        }
                        continue
                    }
                    val current = syncQueries.getAccountBySyncId(link.childSyncId) ?: continue
                    val shouldLinkParent = (current.syncStatus == SyncStatus.SYNCED && current.parentAccountId != resolvedParentId) ||
                        current.parentAccountId == null
                    if (shouldLinkParent) {
                        database.accounts().update(current.copy(parentAccountId = resolvedParentId))
                        changed = true
                    }
                }
                for (link in deferredTransactionParents) {
                    val resolvedOrigId = mapper.resolveLocalId(SyncTables.TRANSACTIONS, link.parentSyncId)
                    if (resolvedOrigId == null) {
                        link.serverUpdatedAt?.let { ts ->
                            earliestUnresolvedSelfLinkTs = minOf(earliestUnresolvedSelfLinkTs ?: ts, ts)
                        }
                        continue
                    }
                    val current = syncQueries.getTransactionBySyncId(link.childSyncId) ?: continue
                    val shouldLinkOrig = (current.syncStatus == SyncStatus.SYNCED && current.originalExpenseId != resolvedOrigId) ||
                        current.originalExpenseId == null
                    if (shouldLinkOrig) {
                        database.transactions().update(current.copy(originalExpenseId = resolvedOrigId))
                        changed = true
                    }
                }
                earliestUnresolvedSelfLinkTs?.let { unresolvedTs ->
                    val clamped = minOf(persistedCursor, (unresolvedTs - 1L).coerceAtLeast(0L)).coerceAtLeast(initialCursor)
                    if (clamped < persistedCursor) {
                        persistedCursor = clamped
                        database.syncMetadata().upsert(
                            SyncMetadataEntity(
                                tableName = table,
                                lastServerUpdatedAt = clamped,
                                lastSyncedAtEpochMs = clock(),
                                lastError = null,
                            )
                        )
                    }
                }
                changed
            }
            if (linkedAcrossPages && table in WIDGET_TABLES) {
                widgetMutated = true
            }
        }

        return widgetMutated
    }

    private suspend fun applyPulledPage(
        table: String,
        page: List<SyncRemoteDto>,
        mapper: SyncIdMapper,
        deferredAccountParents: MutableList<DeferredParentLink>,
        deferredTransactionParents: MutableList<DeferredParentLink>,
        localWinningAccountIds: MutableSet<Long> = HashSet(),
    ): PullPageResult {
        var mutated = false
        var firstUnresolvedTs: Long? = null
        val syncQueries = database.syncQueries()

        fun trackOutcome(outcome: ReconcileOutcome, remote: SyncRemoteDto) {
            when (outcome) {
                ReconcileOutcome.MUTATED -> mutated = true
                ReconcileOutcome.UNRESOLVED -> remote.serverUpdatedAt?.let { ts ->
                    firstUnresolvedTs = minOf(firstUnresolvedTs ?: ts, ts)
                }
                ReconcileOutcome.UNCHANGED -> Unit
            }
        }

        when (table) {
            SyncTables.CATEGORIES -> {
                for (raw in page) {
                    val dto = raw as CategoryRemoteDto
                    val rawKey = dto.externalKey.nullIfBlank()
                    val normalizedKey = DefaultCategoryKeys.normalizeExternalKey(rawKey)
                    val local = syncQueries.getCategoryBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null && rawKey != null) {
                            syncQueries.getCategoryByExternalKey(rawKey)
                                ?: normalizedKey?.takeIf { it != rawKey }?.let { syncQueries.getCategoryByExternalKey(it) }
                        } else {
                            null
                        }
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.categories().insert(SyncEntityMapper.categoryFromRemote(dto)) },
                            updateFromRemote = { existing ->
                                database.categories().update(SyncEntityMapper.categoryFromRemote(dto, existingId = existing.id))
                                true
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
                        ),
                        dto,
                    )
                }
            }

            SyncTables.ACCOUNTS -> {
                // Two-pass resolution inside @Transaction for self-referential parentAccountId
                val dtos = page.map { it as AccountRemoteDto }
                val activeAccounts = syncQueries.getActiveAccounts()
                var starterCashMatch = activeAccounts.firstOrNull { acc ->
                    acc.updatedAt == 0L &&
                        acc.syncStatus == SyncStatus.PENDING_CREATE &&
                        !acc.isCreditCard &&
                        normalizeStarterCashName(acc.name) in STARTER_CASH_NAMES
                }
                val hasExplicitCashDtoInPage = dtos.any { candidate ->
                    candidate.deletedAt == null &&
                        !candidate.isCreditCard &&
                        normalizeStarterCashName(candidate.name) in STARTER_CASH_NAMES
                }
                for (dto in dtos) {
                    val starterFallback = if (
                        starterCashMatch != null &&
                        dto.deletedAt == null &&
                        !dto.isCreditCard &&
                        (
                            normalizeStarterCashName(dto.name) in STARTER_CASH_NAMES ||
                                (dto.bank.trim().equals("wallet", ignoreCase = true) && dto.maskedNumber.isBlank()) ||
                                (dto.bank.isBlank() && dto.maskedNumber.isBlank() && !hasExplicitCashDtoInPage)
                            )
                    ) {
                        starterCashMatch
                    } else {
                        null
                    }
                    val local = syncQueries.getAccountBySyncId(dto.syncId) ?: starterFallback
                    if (starterFallback != null && local?.id == starterFallback.id) {
                        starterCashMatch = null
                    }
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.accounts().insert(SyncEntityMapper.accountFromRemote(dto, mapper)) },
                            updateFromRemote = { existing ->
                                database.accounts().update(SyncEntityMapper.accountFromRemote(dto, mapper, existingId = existing.id))
                                true
                            },
                            adoptSyncMetadata = { existing ->
                                localWinningAccountIds += existing.id
                                database.accounts().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
                // Pass 2: link children whose parentAccountSyncId appeared in this same page; defer cross-page links
                for (dto in dtos) {
                    val parentSyncId = dto.parentAccountSyncId ?: continue
                    val resolvedParentId = mapper.resolveLocalId(SyncTables.ACCOUNTS, parentSyncId)
                    if (resolvedParentId == null) {
                        if (dto.deletedAt == null) {
                            deferredAccountParents += DeferredParentLink(dto.syncId, parentSyncId, dto.serverUpdatedAt)
                        }
                        continue
                    }
                    val current = syncQueries.getAccountBySyncId(dto.syncId) ?: continue
                    val shouldLinkParent = (current.syncStatus == SyncStatus.SYNCED && current.parentAccountId != resolvedParentId) ||
                        current.parentAccountId == null
                    if (shouldLinkParent) {
                        database.accounts().update(current.copy(parentAccountId = resolvedParentId))
                        mutated = true
                    }
                }
            }

            SyncTables.PEOPLE -> {
                for (raw in page) {
                    val dto = raw as PersonRemoteDto
                    val local = syncQueries.getPersonBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null) syncQueries.getPersonByNormalizedNameIncludingDeleted(dto.normalizedName) else null
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.people().insert(SyncEntityMapper.personFromRemote(dto)) },
                            updateFromRemote = { existing ->
                                database.people().update(SyncEntityMapper.personFromRemote(dto, existingId = existing.id))
                                true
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
                        ),
                        dto,
                    )
                }
            }

            SyncTables.LOANS -> {
                for (raw in page) {
                    val dto = raw as LoanRemoteDto
                    val local = syncQueries.getLoanBySyncId(dto.syncId)
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = { database.loans().insert(SyncEntityMapper.loanFromRemote(dto)) },
                            updateFromRemote = { existing ->
                                database.loans().update(SyncEntityMapper.loanFromRemote(dto, existingId = existing.id))
                                true
                            },
                            adoptSyncMetadata = { existing ->
                                database.loans().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
            }

            SyncTables.FIXED_DEPOSITS -> {
                for (raw in page) {
                    val dto = raw as FixedDepositRemoteDto
                    val local = syncQueries.getFixedDepositBySyncId(dto.syncId)
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.fixedDepositFromRemote(dto, mapper)?.let {
                                    database.fixedDeposits().insert(it)
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.fixedDepositFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.fixedDeposits().update(it)
                                    true
                                } ?: false
                            },
                            adoptSyncMetadata = { existing ->
                                database.fixedDeposits().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
            }

            SyncTables.RECURRING_TRANSACTIONS -> {
                for (raw in page) {
                    val dto = raw as RecurringTransactionRemoteDto
                    val local = syncQueries.getRecurringTransactionBySyncId(dto.syncId)
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.recurringTransactionFromRemote(dto, mapper)?.let {
                                    database.recurringTransactions().insert(it)
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.recurringTransactionFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.recurringTransactions().update(it)
                                    true
                                } ?: false
                            },
                            adoptSyncMetadata = { existing ->
                                database.recurringTransactions().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
            }

            SyncTables.TRANSACTIONS -> {
                // Two-pass resolution inside @Transaction for self-referential originalExpenseId
                val dtos = page.map { it as TransactionRemoteDto }
                val activeCategories = syncQueries.getActiveCategories().toMutableList()
                val activeAccountsById: MutableMap<Long, AccountEntity> = if (localWinningAccountIds.isNotEmpty()) {
                    syncQueries.getActiveAccounts().associateByTo(HashMap()) { it.id }
                } else {
                    mutableMapOf()
                }
                val winningAccountDeltas = HashMap<Long, Long>()
                for (dto in dtos) {
                    val txType = runCatching { TransactionType.valueOf(dto.type) }.getOrDefault(TransactionType.EXPENSE)
                    var remappedOrphanCatId: Long? = null
                    if (dto.deletedAt == null && txType != TransactionType.TRANSFER && !dto.categorySyncId.isNullOrBlank()) {
                        val resolution = resolveOrReviveCategoryForPull(
                            categorySyncId = dto.categorySyncId,
                            isIncome = txType == TransactionType.INCOME,
                            activeCategories = activeCategories,
                            mapper = mapper,
                            syncQueries = syncQueries,
                        )
                        if (resolution.revivedCategory) mutated = true
                        if (resolution.remappedCategoryId != null) {
                            remappedOrphanCatId = resolution.remappedCategoryId
                        }
                    }
                    val local = syncQueries.getTransactionBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null) dto.externalHash.nullIfBlank()?.let { syncQueries.getTransactionByExternalHash(it) } else null
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.transactionFromRemote(dto, mapper)?.let { parsed ->
                                    val inserted = if (remappedOrphanCatId != null && parsed.categoryId != remappedOrphanCatId) {
                                        parsed.copy(
                                            categoryId = remappedOrphanCatId,
                                            updatedAt = clock(),
                                            syncStatus = SyncStatus.PENDING_UPDATE,
                                        )
                                    } else {
                                        parsed
                                    }
                                    val newId = database.transactions().insert(inserted)
                                    if (localWinningAccountIds.isNotEmpty() && dto.deletedAt == null) {
                                        val effects = txSignedBalanceEffects(
                                            tx = inserted.copy(id = newId),
                                            accountsById = activeAccountsById,
                                            dtoHasNonLoanOriginalExpense = !dto.isLoanRepayment && dto.originalExpenseSyncId != null,
                                        )
                                        for ((accId, delta) in effects) {
                                            if (accId in localWinningAccountIds && delta != 0L) {
                                                winningAccountDeltas[accId] = (winningAccountDeltas[accId] ?: 0L) + delta
                                            }
                                        }
                                    }
                                    newId
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.transactionFromRemote(dto, mapper, existingId = existing.id)?.let { parsed ->
                                    val nextTx = if (remappedOrphanCatId != null && parsed.categoryId != remappedOrphanCatId) {
                                        parsed.copy(
                                            categoryId = remappedOrphanCatId,
                                            updatedAt = clock(),
                                            syncStatus = SyncStatus.PENDING_UPDATE,
                                        )
                                    } else {
                                        parsed
                                    }
                                    if (localWinningAccountIds.isNotEmpty()) {
                                        val hasAffectedAlloc = database.settlementAllocations()
                                            .getByTransactionId(existing.id)
                                            .any { it.affectedAccountBalance }
                                        val allocSet = if (hasAffectedAlloc) setOf(existing.id) else emptySet()
                                        val oldEffects = txSignedBalanceEffects(
                                            tx = existing,
                                            accountsById = activeAccountsById,
                                            settlementTxIds = allocSet,
                                        )
                                        val newEffects = txSignedBalanceEffects(
                                            tx = nextTx,
                                            accountsById = activeAccountsById,
                                            dtoHasNonLoanOriginalExpense = !dto.isLoanRepayment && dto.originalExpenseSyncId != null,
                                            settlementTxIds = allocSet,
                                        )
                                        for (accId in oldEffects.keys + newEffects.keys) {
                                            if (accId in localWinningAccountIds) {
                                                val diff = (newEffects[accId] ?: 0L) - (oldEffects[accId] ?: 0L)
                                                if (diff != 0L) {
                                                    winningAccountDeltas[accId] = (winningAccountDeltas[accId] ?: 0L) + diff
                                                }
                                            }
                                        }
                                    }
                                    database.transactions().update(nextTx)
                                    true
                                } ?: false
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
                        ),
                        dto,
                    )
                }
                for ((accId, netDelta) in winningAccountDeltas) {
                    if (netDelta == 0L) continue
                    val targetAcc = activeAccountsById[accId] ?: continue
                    val updatedAcc = targetAcc.copy(
                        balancePaise = targetAcc.balancePaise + netDelta,
                        updatedAt = clock(),
                        syncStatus = targetAcc.syncStatus.nextOnLocalUpdate(),
                    )
                    database.accounts().update(updatedAcc)
                    activeAccountsById[accId] = updatedAcc
                    mutated = true
                }
                for (dto in dtos) {
                    if (dto.isLoanRepayment) continue
                    val origSyncId = dto.originalExpenseSyncId ?: continue
                    val resolvedOrigId = mapper.resolveLocalId(SyncTables.TRANSACTIONS, origSyncId)
                    if (resolvedOrigId == null) {
                        if (dto.deletedAt == null) {
                            deferredTransactionParents += DeferredParentLink(dto.syncId, origSyncId, dto.serverUpdatedAt)
                        }
                        continue
                    }
                    val current = syncQueries.getTransactionBySyncId(dto.syncId) ?: continue
                    val shouldLinkOrig = (current.syncStatus == SyncStatus.SYNCED && current.originalExpenseId != resolvedOrigId) ||
                        current.originalExpenseId == null
                    if (shouldLinkOrig) {
                        database.transactions().update(current.copy(originalExpenseId = resolvedOrigId))
                        mutated = true
                    }
                }
            }

            SyncTables.OWED -> {
                for (raw in page) {
                    val dto = raw as OwedRemoteDto
                    val linkedLocalTxId = dto.linkedTransactionSyncId?.let { mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) }
                    val sourceLocalTxId = dto.sourceTransactionSyncId?.let { mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) }
                    val local = syncQueries.getOwedBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null && linkedLocalTxId != null) {
                            syncQueries.getActiveOwedByLinkedTransaction(linkedLocalTxId)
                        } else {
                            null
                        }
                        ?: if (dto.deletedAt == null && sourceLocalTxId != null) {
                            val normalizedPerson = normalizePersonKey(dto.personName)
                            syncQueries.getActiveOwedBySourceTransaction(sourceLocalTxId).firstOrNull {
                                normalizePersonKey(it.personName) == normalizedPerson &&
                                    it.direction.name == dto.direction
                            }
                        } else {
                            null
                        }
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.owedFromRemote(dto, mapper)?.let {
                                    database.owed().insert(it)
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.owedFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.owed().update(it)
                                    true
                                } ?: false
                            },
                            adoptSyncMetadata = { existing ->
                                database.owed().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
            }

            SyncTables.SETTLEMENT_ALLOCATIONS -> {
                for (raw in page) {
                    val dto = raw as SettlementAllocationRemoteDto
                    val txId = mapper.resolveLocalId(SyncTables.TRANSACTIONS, dto.settlementTransactionSyncId)
                    val owedId = mapper.resolveLocalId(SyncTables.OWED, dto.owedSyncId)
                    val local = syncQueries.getSettlementAllocationBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null && txId != null && owedId != null) syncQueries.getSettlementAllocationByTxAndOwed(txId, owedId) else null
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.settlementAllocationFromRemote(dto, mapper)?.let {
                                    database.settlementAllocations().insert(it)
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.settlementAllocationFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.settlementAllocations().update(it)
                                    true
                                } ?: false
                            },
                            adoptSyncMetadata = { existing ->
                                database.settlementAllocations().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
            }

            SyncTables.CARD_PAYMENTS -> {
                for (raw in page) {
                    val dto = raw as CardPaymentRemoteDto
                    val local = syncQueries.getCardPaymentBySyncId(dto.syncId)
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.cardPaymentFromRemote(dto, mapper)?.let {
                                    database.cardPayments().insert(it)
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.cardPaymentFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.cardPayments().update(it)
                                    true
                                } ?: false
                            },
                            adoptSyncMetadata = { existing ->
                                database.cardPayments().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
            }

            SyncTables.BUDGETS -> {
                for (raw in page) {
                    val dto = raw as BudgetRemoteDto
                    val categoryId = mapper.resolveLocalId(SyncTables.CATEGORIES, dto.categorySyncId)
                    val local = syncQueries.getBudgetBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null) categoryId?.let { syncQueries.getBudgetByCategoryAndMonth(it, dto.monthKey) } else null
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.budgetFromRemote(dto, mapper)?.let {
                                    database.budgets().insert(it)
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.budgetFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.budgets().update(it)
                                    true
                                } ?: false
                            },
                            adoptSyncMetadata = { existing ->
                                database.budgets().update(
                                    existing.copy(
                                        syncId = dto.syncId,
                                        serverUpdatedAt = dto.serverUpdatedAt,
                                        syncStatus = if (existing.syncStatus == SyncStatus.PENDING_DELETE) SyncStatus.PENDING_DELETE else SyncStatus.PENDING_UPDATE,
                                    )
                                )
                            },
                        ),
                        dto,
                    )
                }
            }

            SyncTables.RECURRING_OCCURRENCES -> {
                for (raw in page) {
                    val dto = raw as RecurringOccurrenceRemoteDto
                    val scheduleId = mapper.resolveLocalId(SyncTables.RECURRING_TRANSACTIONS, dto.scheduleSyncId)
                    val local = syncQueries.getRecurringOccurrenceBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null) scheduleId?.let { syncQueries.getRecurringOccurrenceByScheduleAndDay(it, dto.occurrenceEpochDay) } else null
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { it.id },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.recurringOccurrenceFromRemote(dto, mapper)?.let {
                                    database.recurringOccurrences().insert(it)
                                } ?: -1L
                            },
                            updateFromRemote = { existing ->
                                SyncEntityMapper.recurringOccurrenceFromRemote(dto, mapper, existingId = existing.id)?.let {
                                    database.recurringOccurrences().update(it)
                                    true
                                } ?: false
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
                        ),
                        dto,
                    )
                }
            }

            SyncTables.MERCHANT_RULES -> {
                val activeCategories = syncQueries.getActiveCategories().toMutableList()
                for (raw in page) {
                    val dto = raw as MerchantRuleRemoteDto
                    val ruleType = runCatching { TransactionType.valueOf(dto.defaultType) }.getOrDefault(TransactionType.EXPENSE)
                    var remappedOrphanCatId: Long? = null
                    if (dto.deletedAt == null && !dto.categorySyncId.isNullOrBlank()) {
                        if (ruleType == TransactionType.TRANSFER) {
                            remappedOrphanCatId = 0L
                        } else {
                            val resolution = resolveOrReviveCategoryForPull(
                                categorySyncId = dto.categorySyncId,
                                isIncome = ruleType == TransactionType.INCOME,
                                activeCategories = activeCategories,
                                mapper = mapper,
                                syncQueries = syncQueries,
                            )
                            if (resolution.revivedCategory) mutated = true
                            if (resolution.remappedCategoryId != null) {
                                remappedOrphanCatId = resolution.remappedCategoryId
                            }
                        }
                    }
                    val local = syncQueries.getMerchantRuleBySyncId(dto.syncId)
                        ?: if (dto.deletedAt == null) syncQueries.getMerchantRuleIncludingDeleted(dto.normalizedMerchant) else null
                    trackOutcome(
                        reconcileGeneric(
                            table = table,
                            local = local,
                            remote = dto,
                            localIdOf = { 0L },
                            mapper = mapper,
                            insertOp = {
                                SyncEntityMapper.merchantRuleFromRemote(dto, mapper)?.let { parsed ->
                                    val inserted = if (remappedOrphanCatId != null && parsed.categoryId != remappedOrphanCatId) {
                                        parsed.copy(
                                            categoryId = remappedOrphanCatId,
                                            updatedAt = clock(),
                                            syncStatus = SyncStatus.PENDING_UPDATE,
                                        )
                                    } else {
                                        parsed
                                    }
                                    database.merchantRules().upsert(inserted)
                                    0L
                                } ?: -1L
                            },
                            updateFromRemote = { _ ->
                                SyncEntityMapper.merchantRuleFromRemote(dto, mapper)?.let { parsed ->
                                    val updated = if (remappedOrphanCatId != null && parsed.categoryId != remappedOrphanCatId) {
                                        parsed.copy(
                                            categoryId = remappedOrphanCatId,
                                            updatedAt = clock(),
                                            syncStatus = SyncStatus.PENDING_UPDATE,
                                        )
                                    } else {
                                        parsed
                                    }
                                    database.merchantRules().upsert(updated)
                                    true
                                } ?: false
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
                        ),
                        dto,
                    )
                }
            }
        }
        return PullPageResult(mutated = mutated, firstUnresolvedServerUpdatedAt = firstUnresolvedTs)
    }

    private suspend inline fun <L : SyncableEntity> reconcileGeneric(
        table: String,
        local: L?,
        remote: SyncRemoteDto,
        localIdOf: (L) -> Long,
        mapper: SyncIdMapper,
        crossinline insertOp: suspend () -> Long,
        crossinline updateFromRemote: suspend (L) -> Boolean,
        crossinline adoptSyncMetadata: suspend (L) -> Unit,
    ): ReconcileOutcome {
        if (local == null) {
            if (remote.deletedAt != null) {
                if (table in REFERENCED_PARENT_TABLES) {
                    val newId = insertOp()
                    if (newId > 0L) {
                        mapper.register(table, newId, remote.syncId)
                    }
                }
                return ReconcileOutcome.UNCHANGED
            }
            val newId = insertOp()
            if (newId < 0L) return ReconcileOutcome.UNRESOLVED
            if (newId > 0L) {
                mapper.register(table, newId, remote.syncId)
            }
            return ReconcileOutcome.MUTATED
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
            return ReconcileOutcome.UNCHANGED
        }

        val remoteWins = local.syncStatus == SyncStatus.SYNCED || remote.updatedAt >= local.updatedAt
        if (remoteWins) {
            val applied = updateFromRemote(local)
            if (!applied) return ReconcileOutcome.UNRESOLVED
            if (localId > 0L) mapper.register(table, localId, remote.syncId)
            return ReconcileOutcome.MUTATED
        }

        // Local pending change is strictly newer: adopt remote syncId & serverUpdatedAt, keep dirty status for Push
        adoptSyncMetadata(local)
        if (localId > 0L) mapper.register(table, localId, remote.syncId)
        return ReconcileOutcome.UNCHANGED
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
        val syncStatus: SyncStatus,
        val deletedAt: Long?,
        val localId: Long = 0L,
    )

    private fun PushSnapshot(entity: SyncableEntity, localId: Long = 0L): PushSnapshot =
        PushSnapshot(
            syncId = entity.syncId,
            updatedAt = entity.updatedAt,
            syncStatus = entity.syncStatus,
            deletedAt = entity.deletedAt,
            localId = localId,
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
                val activeCategories = syncQueries.getActiveCategories()
                val activeCatIds = activeCategories.mapTo(HashSet()) { it.id }
                if (activeCategories.isNotEmpty()) {
                    val activeExpenseFallback = resolveFallbackCategory(activeCategories, isIncome = false)
                    val activeIncomeFallback = resolveFallbackCategory(activeCategories, isIncome = true)
                    for (row in syncQueries.getActiveNonTransferCategorizedTransactions()) {
                        if (row.categoryId in activeCatIds) continue
                        val fallback = if (row.type == TransactionType.INCOME) activeIncomeFallback else activeExpenseFallback
                        if (fallback != null) {
                            mapper.register(SyncTables.CATEGORIES, fallback.id, fallback.syncId)
                            database.transactions().update(
                                row.copy(
                                    categoryId = fallback.id,
                                    updatedAt = clock(),
                                    syncStatus = row.syncStatus.nextOnLocalUpdate(),
                                )
                            )
                        }
                    }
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

            SyncTables.BUDGETS -> database.withTransaction {
                val active = database.syncQueries().getActiveBudgets()
                val byCategoryMonth = active
                    .mapNotNull { budget ->
                        val categorySyncId = mapper.resolveSyncId(SyncTables.CATEGORIES, budget.categoryId)
                            ?: return@mapNotNull null
                        (categorySyncId to budget.monthKey) to budget
                    }
                    .groupBy({ it.first }, { it.second })
                for ((_, group) in byCategoryMonth) {
                    if (group.size <= 1) continue
                    val winner = group.sortedWith(
                        compareByDescending<BudgetEntity> { it.syncStatus == SyncStatus.SYNCED }
                            .thenByDescending { it.serverUpdatedAt != null }
                            .thenByDescending { it.updatedAt }
                            .thenBy { it.id }
                    ).first()
                    for (dup in group) {
                        if (dup.id != winner.id) {
                            if (dup.serverUpdatedAt == null) {
                                database.budgets().delete(dup)
                            } else {
                                val ts = clock()
                                database.budgets().update(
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
                val syncQueries = database.syncQueries()
                val activeCategories = syncQueries.getActiveCategories()
                val activeCatIds = activeCategories.mapTo(HashSet()) { it.id }
                val active = syncQueries.getActiveMerchantRules()
                for (rule in active) {
                    if (rule.defaultType == TransactionType.TRANSFER && rule.categoryId > 0L && rule.categoryId !in activeCatIds) {
                        database.merchantRules().upsert(
                            rule.copy(
                                categoryId = 0L,
                                updatedAt = clock(),
                                syncStatus = rule.syncStatus.nextOnLocalUpdate(),
                            )
                        )
                    } else if (rule.defaultType != TransactionType.TRANSFER && rule.categoryId > 0L && rule.categoryId !in activeCatIds && activeCategories.isNotEmpty()) {
                        val fallback = resolveFallbackCategory(activeCategories, isIncome = rule.defaultType == TransactionType.INCOME)
                        if (fallback != null) {
                            mapper.register(SyncTables.CATEGORIES, fallback.id, fallback.syncId)
                            database.merchantRules().upsert(
                                rule.copy(
                                    categoryId = fallback.id,
                                    updatedAt = clock(),
                                    syncStatus = rule.syncStatus.nextOnLocalUpdate(),
                                )
                            )
                        }
                    }
                }
                val byMerchant = syncQueries.getActiveMerchantRules()
                    .groupBy { it.normalizedMerchant.trim().lowercase(Locale.ROOT) }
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
        if (table == SyncTables.TRANSACTIONS) {
            val dirtyTxs = syncQueries.getDirtyTransactions()
            val deferredParentIds = HashSet<Long>()
            val parentReady = dirtyTxs
                .filter { it.originalExpenseId == null }
                .mapNotNull { tx ->
                    val mapped = mapOrCollectDeferred(table, SyncEntityMapper.transactionToDto(tx, userId, mapper), deferred)
                    if (mapped == null) deferredParentIds += tx.id
                    mapped
                }
            pushReadyRows(table, parentReady) { snap ->
                mapper.register(SyncTables.TRANSACTIONS, snap.localId, snap.syncId)
            }

            val childReady = dirtyTxs
                .filter { it.originalExpenseId != null }
                .mapNotNull { tx ->
                    if (!tx.isLoanRepayment && tx.originalExpenseId in deferredParentIds) {
                        val deferredRow = MappedPushRow.Deferred<TransactionEntity>(
                            table = SyncTables.TRANSACTIONS,
                            localId = tx.id.toString(),
                            missingColumn = "originalExpenseId",
                            missingTargetTable = SyncTables.TRANSACTIONS,
                        )
                        deferredParentIds += tx.id
                        mapOrCollectDeferred(table, deferredRow, deferred)
                    } else {
                        val mapped = mapOrCollectDeferred(table, SyncEntityMapper.transactionToDto(tx, userId, mapper), deferred)
                        if (mapped == null) deferredParentIds += tx.id
                        mapped
                    }
                }
            pushReadyRows(table, childReady) { snap ->
                mapper.register(SyncTables.TRANSACTIONS, snap.localId, snap.syncId)
            }
            return deferred
        }

        val readyRows: List<Pair<PushSnapshot, SyncRemoteDto>> = when (table) {
            SyncTables.CATEGORIES -> syncQueries.getDirtyCategories().map {
                PushSnapshot(it, it.id) to SyncEntityMapper.categoryToDto(it, userId)
            }
            SyncTables.ACCOUNTS -> syncQueries.getDirtyAccounts()
                .sortedBy { if (it.parentAccountId == null) 0 else 1 }
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.accountToDto(it, userId, mapper), deferred) }
            SyncTables.PEOPLE -> syncQueries.getDirtyPeople().map {
                PushSnapshot(it, it.id) to SyncEntityMapper.personToDto(it, userId)
            }
            SyncTables.LOANS -> syncQueries.getDirtyLoans().map {
                PushSnapshot(it, it.id) to SyncEntityMapper.loanToDto(it, userId)
            }
            SyncTables.FIXED_DEPOSITS -> syncQueries.getDirtyFixedDeposits()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.fixedDepositToDto(it, userId, mapper), deferred) }
            SyncTables.RECURRING_TRANSACTIONS -> syncQueries.getDirtyRecurringTransactions()
                .mapNotNull { mapOrCollectDeferred(table, SyncEntityMapper.recurringTransactionToDto(it, userId, mapper), deferred) }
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

        pushReadyRows(table, readyRows)
        return deferred
    }

    private suspend fun pushReadyRows(
        table: String,
        readyRows: List<Pair<PushSnapshot, SyncRemoteDto>>,
        onAcked: ((PushSnapshot) -> Unit)? = null,
    ) {
        if (readyRows.isEmpty()) return
        for (chunk in readyRows.chunked(PUSH_BATCH_SIZE)) {
            val snapshotsBySyncId = chunk.associate { (snap, _) -> snap.syncId to snap }
            val dtosBySyncId = chunk.associate { (snap, dto) -> snap.syncId to dto }
            val dtos = chunk.map { (_, dto) -> dto }
            val acks = transport.upsertBatch(table, dtos)
            val ackBySyncId = acks.associateBy { it.syncId }

            val orphanedTombstones = database.withTransaction {
                markChunkSyncedIfUnchanged(table, snapshotsBySyncId, dtosBySyncId, ackBySyncId)
            }
            if (orphanedTombstones.isNotEmpty()) {
                transport.upsertBatch(table, orphanedTombstones)
            }
            if (onAcked != null) {
                for (ack in acks) {
                    snapshotsBySyncId[ack.syncId]?.let(onAcked)
                }
            }
        }
    }

    private fun txSignedBalanceEffects(
        tx: TransactionEntity,
        accountsById: Map<Long, AccountEntity>,
        dtoHasNonLoanOriginalExpense: Boolean = false,
        settlementTxIds: Set<Long> = emptySet(),
    ): Map<Long, Long> {
        if (tx.deletedAt != null || !tx.affectsWalletBalance || tx.isSettlementRoundoff) return emptyMap()
        val affects = !tx.isExcludedFromCalculations ||
            tx.isLoanRepayment ||
            tx.keepInAccountBalance ||
            tx.id in settlementTxIds ||
            (tx.originalExpenseId != null && !tx.isLoanRepayment) ||
            dtoHasNonLoanOriginalExpense
        if (!affects) return emptyMap()

        val result = LinkedHashMap<Long, Long>(2)
        fun add(accountId: Long?, delta: Long) {
            if (accountId == null || accountId <= 0L || delta == 0L) return
            result[accountId] = (result[accountId] ?: 0L) + delta
        }

        when (tx.type) {
            TransactionType.INCOME -> accountsById[tx.accountId]?.let { acc ->
                add(acc.id, if (acc.isCreditCard) -tx.amountPaise else tx.amountPaise)
            }
            TransactionType.EXPENSE -> accountsById[tx.accountId]?.let { acc ->
                add(acc.id, if (acc.isCreditCard) tx.amountPaise else -tx.amountPaise)
            }
            TransactionType.TRANSFER -> {
                accountsById[tx.accountId]?.let { src ->
                    add(src.id, if (src.isCreditCard) tx.amountPaise else -tx.amountPaise)
                }
                tx.destinationAccountId?.let { dstId ->
                    accountsById[dstId]?.let { dst ->
                        add(dst.id, if (dst.isCreditCard) -tx.amountPaise else tx.amountPaise)
                    }
                }
            }
        }
        return result
    }

    private data class PullCategoryResolution(
        val revivedCategory: Boolean = false,
        val remappedCategoryId: Long? = null,
    )

    private suspend fun resolveOrReviveCategoryForPull(
        categorySyncId: String,
        isIncome: Boolean,
        activeCategories: MutableList<CategoryEntity>,
        mapper: SyncIdMapper,
        syncQueries: SyncQueryDao,
    ): PullCategoryResolution {
        val catEntity = syncQueries.getCategoryBySyncId(categorySyncId) ?: return PullCategoryResolution()
        if (catEntity.deletedAt == null) {
            return PullCategoryResolution()
        }
        val canonicalKey = DefaultCategoryKeys.canonicalKeyFor(
            name = catEntity.name,
            isIncomeCategory = catEntity.isIncomeCategory,
            isSystemFallback = catEntity.isSystemFallback,
            isSystemCategory = catEntity.isSystemCategory,
        ) ?: catEntity.externalKey.nullIfBlank()?.takeIf { DefaultCategoryKeys.isCanonicalExternalKey(it) }

        if (canonicalKey != null) {
            val activeHolder = syncQueries.getCategoryByExternalKey(canonicalKey)?.takeIf { it.deletedAt == null }
            if (activeHolder != null) {
                return PullCategoryResolution(remappedCategoryId = activeHolder.id)
            }
            val revived = catEntity.copy(
                deletedAt = null,
                isDisabled = false,
                externalKey = canonicalKey,
                updatedAt = clock(),
                syncStatus = catEntity.syncStatus.nextOnLocalUpdate(),
            )
            database.categories().update(revived)
            mapper.register(SyncTables.CATEGORIES, revived.id, revived.syncId)
            activeCategories.removeAll { it.id == revived.id }
            activeCategories += revived
            return PullCategoryResolution(revivedCategory = true)
        }

        val fallback = resolveFallbackCategory(activeCategories, isIncome = isIncome)
            ?: return PullCategoryResolution()
        return PullCategoryResolution(remappedCategoryId = fallback.id)
    }

    private fun resolveFallbackCategory(
        categories: List<CategoryEntity>,
        isIncome: Boolean,
    ): CategoryEntity? {
        val matching = categories.filter { it.deletedAt == null && it.isIncomeCategory == isIncome && !it.isDisabled }
        return matching.firstOrNull { it.isSystemFallback }
            ?: matching.firstOrNull {
                val n = it.name.trim().lowercase(Locale.ROOT)
                if (isIncome) n == "transfer" || n == "other income" else n == "other"
            }
            ?: matching.firstOrNull()
    }

    private fun <E : SyncableEntity> mapOrCollectDeferred(
        table: String,
        mapped: MappedPushRow<E>,
        deferredOut: MutableList<MappedPushRow.Deferred<*>>,
    ): Pair<PushSnapshot, SyncRemoteDto>? = when (mapped) {
        is MappedPushRow.Ready -> PushSnapshot(mapped.entity, mapped.localId) to mapped.dto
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

    private suspend fun <T : SyncableEntity> reconcilePushedEntity(
        syncId: String,
        snap: PushSnapshot,
        serverUpdatedAt: Long,
        current: T?,
        sentDtos: Map<String, SyncRemoteDto>,
        orphanedTombstonesOut: MutableList<SyncRemoteDto>,
        applyUpdate: suspend (T) -> Unit,
        withSyncState: (T, SyncStatus, Long) -> T,
    ) {
        if (current == null) {
            val pushedDto = sentDtos[syncId]
            if (pushedDto != null && pushedDto.deletedAt == null) {
                val deleteTs = maxOf(clock(), pushedDto.updatedAt + 1L)
                orphanedTombstonesOut += copyAsDeletedTombstone(pushedDto, deleteTs)
            }
            return
        }
        if (current.updatedAt == snap.updatedAt &&
            current.syncStatus == snap.syncStatus &&
            current.deletedAt == snap.deletedAt
        ) {
            applyUpdate(withSyncState(current, SyncStatus.SYNCED, serverUpdatedAt))
        } else {
            val nextStatus = when {
                current.syncStatus == SyncStatus.PENDING_DELETE || current.deletedAt != null ->
                    SyncStatus.PENDING_DELETE
                else ->
                    SyncStatus.PENDING_UPDATE
            }
            applyUpdate(withSyncState(current, nextStatus, serverUpdatedAt))
        }
    }

    private suspend fun markChunkSyncedIfUnchanged(
        table: String,
        snapshots: Map<String, PushSnapshot>,
        sentDtos: Map<String, SyncRemoteDto>,
        acks: Map<String, UpsertAck>,
    ): List<SyncRemoteDto> {
        val syncQueries = database.syncQueries()
        val orphanedTombstones = mutableListOf<SyncRemoteDto>()
        suspend fun <T : SyncableEntity> reconcilePushedRow(
            syncId: String,
            snap: PushSnapshot,
            serverUpdatedAt: Long,
            current: T?,
            applyUpdate: suspend (T) -> Unit,
            withSyncState: (T, SyncStatus, Long) -> T,
        ) = reconcilePushedEntity(
            syncId = syncId,
            snap = snap,
            serverUpdatedAt = serverUpdatedAt,
            current = current,
            sentDtos = sentDtos,
            orphanedTombstonesOut = orphanedTombstones,
            applyUpdate = applyUpdate,
            withSyncState = withSyncState,
        )

        for ((syncId, snap) in snapshots) {
            val serverUpdatedAt = acks[syncId]?.serverUpdatedAt ?: continue
            when (table) {
                SyncTables.CATEGORIES -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getCategoryBySyncId(syncId),
                    applyUpdate = { database.categories().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.ACCOUNTS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getAccountBySyncId(syncId),
                    applyUpdate = { database.accounts().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.PEOPLE -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getPersonBySyncId(syncId),
                    applyUpdate = { database.people().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.LOANS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getLoanBySyncId(syncId),
                    applyUpdate = { database.loans().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.FIXED_DEPOSITS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getFixedDepositBySyncId(syncId),
                    applyUpdate = { database.fixedDeposits().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.RECURRING_TRANSACTIONS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getRecurringTransactionBySyncId(syncId),
                    applyUpdate = { database.recurringTransactions().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.TRANSACTIONS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getTransactionBySyncId(syncId),
                    applyUpdate = { database.transactions().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.OWED -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getOwedBySyncId(syncId),
                    applyUpdate = { database.owed().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.SETTLEMENT_ALLOCATIONS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getSettlementAllocationBySyncId(syncId),
                    applyUpdate = { database.settlementAllocations().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.CARD_PAYMENTS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getCardPaymentBySyncId(syncId),
                    applyUpdate = { database.cardPayments().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.BUDGETS -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getBudgetBySyncId(syncId),
                    applyUpdate = { database.budgets().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.RECURRING_OCCURRENCES -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getRecurringOccurrenceBySyncId(syncId),
                    applyUpdate = { database.recurringOccurrences().update(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
                SyncTables.MERCHANT_RULES -> reconcilePushedRow(
                    syncId = syncId,
                    snap = snap,
                    serverUpdatedAt = serverUpdatedAt,
                    current = syncQueries.getMerchantRuleBySyncId(syncId),
                    applyUpdate = { database.merchantRules().upsert(it) },
                    withSyncState = { cur, st, srvTs -> cur.copy(syncStatus = st, serverUpdatedAt = srvTs) },
                )
            }
        }
        return orphanedTombstones
    }

    private fun copyAsDeletedTombstone(dto: SyncRemoteDto, ts: Long): SyncRemoteDto = when (dto) {
        is AccountRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is CategoryRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is PersonRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is LoanRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is FixedDepositRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is RecurringTransactionRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is TransactionRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is OwedRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is SettlementAllocationRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is CardPaymentRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is BudgetRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is RecurringOccurrenceRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
        is MerchantRuleRemoteDto -> dto.copy(updatedAt = ts, deletedAt = ts)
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
        private val STARTER_CASH_NAMES = setOf("cash", "cash wallet")
        private fun normalizeStarterCashName(name: String): String =
            name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
        private fun normalizePersonKey(name: String): String =
            name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
        private val WIDGET_TABLES = setOf(
            SyncTables.ACCOUNTS,
            SyncTables.TRANSACTIONS,
            SyncTables.CARD_PAYMENTS,
        )
        private val REFERENCED_PARENT_TABLES = setOf(
            SyncTables.CATEGORIES,
            SyncTables.ACCOUNTS,
            SyncTables.LOANS,
            SyncTables.RECURRING_TRANSACTIONS,
            SyncTables.TRANSACTIONS,
            SyncTables.OWED,
        )
    }
}
