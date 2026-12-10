package com.spendtrack.app.testutil

import android.content.SharedPreferences
import com.spendtrack.app.sync.SyncCoordinator
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.sync.engine.SyncEnvironment
import com.spendtrack.app.sync.remote.*
import com.spendtrack.app.sync.worker.SyncWorkScheduler
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Pure-JVM [SharedPreferences] implementation with atomic [Editor.commit]/[Editor.apply]
 * and listener notifications, requiring zero reflection or Unsafe.
 */
class InMemorySharedPreferences : SharedPreferences {
    private val data = linkedMapOf<String, Any?>()
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)

    override fun getString(key: String?, defValue: String?): String? =
        (data[key] as? String) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (data[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String?, defValue: Int): Int =
        (data[key] as? Int) ?: defValue

    override fun getLong(key: String?, defValue: Long): Long =
        (data[key] as? Long) ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float =
        (data[key] as? Float) ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (data[key] as? Boolean) ?: defValue

    override fun contains(key: String?): Boolean = key != null && data.containsKey(key)

    override fun edit(): SharedPreferences.Editor = InMemoryEditor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners += listener
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners -= listener
    }

    fun rawMap(): Map<String, Any?> = LinkedHashMap(data)

    private inner class InMemoryEditor : SharedPreferences.Editor {
        private val pending = linkedMapOf<String, Any?>()
        private val removals = linkedSetOf<String>()
        private var clearRequested = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = values?.toSet()
            }
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                pending.remove(key)
                removals += key
            }
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clearRequested = true
            pending.clear()
            removals.clear()
        }

        override fun commit(): Boolean {
            val changedKeys = linkedSetOf<String>()
            if (clearRequested) {
                changedKeys.addAll(data.keys)
                data.clear()
            }
            for (k in removals) {
                if (data.containsKey(k)) {
                    data.remove(k)
                    changedKeys += k
                }
            }
            for ((k, v) in pending) {
                if (v == null) {
                    if (data.containsKey(k)) {
                        data.remove(k)
                        changedKeys += k
                    }
                } else if (data[k] != v) {
                    data[k] = v
                    changedKeys += k
                }
            }
            changedKeys.forEach { key ->
                listeners.forEach { it.onSharedPreferenceChanged(this@InMemorySharedPreferences, key) }
            }
            return true
        }

        override fun apply() {
            commit()
        }
    }
}

class RecordingSyncCoordinator(
    private val enabled: Boolean = true,
) : SyncCoordinator {
    val mutatedTables = mutableListOf<String>()
    var immediateRequests = 0
    var periodicChecks = 0
    var cancelCalls = 0

    override fun isEnabled(): Boolean = enabled
    override fun onLocalMutation(table: String) { mutatedTables += table }
    override fun requestImmediateSync() { immediateRequests++ }
    override fun ensurePeriodicScheduled() { periodicChecks++ }
    override fun cancelAll() { cancelCalls++ }
}

class TestSyncEnvironment(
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

class RecordingSyncWorkScheduler : SyncWorkScheduler {
    var debouncedCount = 0
    var immediateCount = 0
    var cancelDebouncedCount = 0
    var periodicCount = 0
    var cancelAllCount = 0

    override fun enqueueDebouncedSync() { debouncedCount++ }
    override fun enqueueImmediateSync() { immediateCount++ }
    override fun cancelDebouncedSync() { cancelDebouncedCount++ }
    override fun ensurePeriodicSync() { periodicCount++ }
    override fun cancelAll() { cancelAllCount++ }
}

class FakeCloudAuthGateway(
    private val configured: Boolean = true,
    private val onCurrentUser: suspend () -> CloudUserIdentity? = { null },
    private val onSignIn: suspend (String, String) -> CloudUserIdentity = { email, _ ->
        CloudUserIdentity("uid-default", email)
    },
    private val onSignUp: suspend (String, String, String?) -> CloudUserIdentity? = { email, _, name ->
        CloudUserIdentity("uid-default", email, name)
    },
    private val onVerifyEmailOtp: suspend (String, String) -> CloudUserIdentity = { email, _ ->
        CloudUserIdentity("uid-default", email)
    },
    private val onResendOtp: suspend (String) -> Unit = {},
    private val onResetPassword: suspend (String) -> Unit = {},
    private val onUpdateDisplayName: suspend (String) -> Unit = {},
    private val onSignOut: suspend () -> Unit = {},
) : CloudAuthGateway {
    override fun isConfigured(): Boolean = configured
    override suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity? = onCurrentUser()
    override suspend fun signIn(email: String, password: String): CloudUserIdentity = onSignIn(email, password)
    override suspend fun signUp(email: String, password: String, displayName: String?): CloudUserIdentity? =
        onSignUp(email, password, displayName)
    override suspend fun verifyEmailOtp(email: String, token: String): CloudUserIdentity =
        onVerifyEmailOtp(email, token)
    override suspend fun resendSignupOtp(email: String) = onResendOtp(email)
    override suspend fun resetPasswordForEmail(email: String) = onResetPassword(email)
    override suspend fun updateDisplayName(displayName: String) = onUpdateDisplayName(displayName)
    override suspend fun signOut() = onSignOut()
}

class FakeSyncRemoteTransport(
    private val onBeforeUpsertAck: (suspend (String, List<SyncRemoteDto>) -> Unit)? = null,
    private val failFirstPushWith23505ForTable: String? = null,
    private val enforcePartialUniqueIndexes: Boolean = false,
) : SyncRemoteTransport {
    val remoteTables = linkedMapOf<String, LinkedHashMap<String, SyncRemoteDto>>()
    val upsertCalls = mutableListOf<Pair<String, List<SyncRemoteDto>>>()
    val pullCalls = mutableListOf<Triple<String, Long, String?>>()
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
        pullCalls += Triple(table, afterServerUpdatedAt, afterSyncId)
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
                if (activeKeys.any { it.value.size > 1 }) {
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
            } else if (table == SyncTables.OWED) {
                val activeLinkedTxs = simulated.values
                    .map { it as OwedRemoteDto }
                    .filter { it.deletedAt == null && it.linkedTransactionSyncId != null }
                    .groupBy { it.linkedTransactionSyncId!! }
                if (activeLinkedTxs.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException(
                        "duplicate key value violates unique constraint \"uidx_owed_user_linked_tx\" (Code: 23505)"
                    )
                }
            } else if (table == SyncTables.SETTLEMENT_ALLOCATIONS) {
                val activeAllocPairs = simulated.values
                    .map { it as SettlementAllocationRemoteDto }
                    .filter { it.deletedAt == null }
                    .groupBy { it.settlementTransactionSyncId to it.owedSyncId }
                if (activeAllocPairs.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException(
                        "duplicate key value violates unique constraint \"uidx_settlement_allocations_user_tx_owed\" (Code: 23505)"
                    )
                }
            } else if (table == SyncTables.PEOPLE) {
                val activeNormalizedNames = simulated.values
                    .map { it as PersonRemoteDto }
                    .filter { it.deletedAt == null }
                    .groupBy { it.normalizedName }
                if (activeNormalizedNames.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException(
                        "duplicate key value violates unique constraint \"uidx_people_user_normalized_name\" (Code: 23505)"
                    )
                }
            } else if (table == SyncTables.RECURRING_OCCURRENCES) {
                val activeScheduleDays = simulated.values
                    .map { it as RecurringOccurrenceRemoteDto }
                    .filter { it.deletedAt == null }
                    .groupBy { it.scheduleSyncId to it.occurrenceEpochDay }
                if (activeScheduleDays.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException(
                        "duplicate key value violates unique constraint \"uidx_recurring_occurrences_user_schedule_day\" (Code: 23505)"
                    )
                }
            } else if (table == SyncTables.MERCHANT_RULES) {
                val activeMerchants = simulated.values
                    .map { it as MerchantRuleRemoteDto }
                    .filter { it.deletedAt == null }
                    .groupBy { it.normalizedMerchant }
                if (activeMerchants.any { it.value.size > 1 }) {
                    throw SyncUniqueConflictException(
                        "duplicate key value violates unique constraint \"uidx_merchant_rules_user_normalized\" (Code: 23505)"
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
