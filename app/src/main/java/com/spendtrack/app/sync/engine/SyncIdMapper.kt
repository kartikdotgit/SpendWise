package com.spendtrack.app.sync.engine

import com.spendtrack.app.sync.IdSyncMapping
import com.spendtrack.app.sync.SyncQueryDao
import com.spendtrack.app.sync.SyncTables

/**
 * Topological ordering for both Pull and Push across the 13 synced tables.
 * Self-referential tables (`accounts.parentAccountId`, `transactions.originalExpenseId`)
 * are also ordered parents-before-children within the table.
 */
object SyncOrder {
    val TABLES: List<String> = listOf(
        SyncTables.CATEGORIES,
        SyncTables.ACCOUNTS,
        SyncTables.PEOPLE,
        SyncTables.LOANS,
        SyncTables.FIXED_DEPOSITS,
        SyncTables.RECURRING_TRANSACTIONS,
        SyncTables.TRANSACTIONS,
        SyncTables.OWED,
        SyncTables.SETTLEMENT_ALLOCATIONS,
        SyncTables.CARD_PAYMENTS,
        SyncTables.BUDGETS,
        SyncTables.RECURRING_OCCURRENCES,
        SyncTables.MERCHANT_RULES,
    )
}

/**
 * Per-sync-run cached bidirectional mapper (`local Long ID <-> remote UUID sync_id`)
 * avoiding N+1 Room lookups during Pull and Push.
 */
class SyncIdMapper(
    private val syncQueries: SyncQueryDao,
) {
    private val localToSync = HashMap<String, MutableMap<Long, String>>()
    private val syncToLocal = HashMap<String, MutableMap<String, Long>>()

    suspend fun preloadReferencedTables() {
        loadTable(SyncTables.CATEGORIES, syncQueries.getCategoryMappings())
        loadTable(SyncTables.ACCOUNTS, syncQueries.getAccountMappings())
        loadTable(SyncTables.LOANS, syncQueries.getLoanMappings())
        loadTable(SyncTables.RECURRING_TRANSACTIONS, syncQueries.getRecurringTransactionMappings())
        loadTable(SyncTables.TRANSACTIONS, syncQueries.getTransactionMappings())
        loadTable(SyncTables.OWED, syncQueries.getOwedMappings())
    }

    private fun loadTable(table: String, mappings: List<IdSyncMapping>) {
        val l2s = HashMap<Long, String>(mappings.size)
        val s2l = HashMap<String, Long>(mappings.size)
        for (m in mappings) {
            l2s[m.id] = m.syncId
            s2l[m.syncId] = m.id
        }
        localToSync[table] = l2s
        syncToLocal[table] = s2l
    }

    fun register(table: String, localId: Long, syncId: String) {
        if (localId <= 0L || syncId.isBlank()) return
        val l2s = localToSync.getOrPut(table) { HashMap() }
        val s2l = syncToLocal.getOrPut(table) { HashMap() }
        // Remove stale old syncId mapping if a natural-key match adopted a remote syncId
        val previousSyncId = l2s[localId]
        if (previousSyncId != null && previousSyncId != syncId) {
            s2l.remove(previousSyncId)
        }
        l2s[localId] = syncId
        s2l[syncId] = localId
    }

    fun resolveSyncId(table: String, localId: Long?): String? {
        if (localId == null || localId <= 0L) return null
        return localToSync[table]?.get(localId)
    }

    fun resolveLocalId(table: String, syncId: String?): Long? {
        if (syncId.isNullOrBlank()) return null
        return syncToLocal[table]?.get(syncId)
    }
}
