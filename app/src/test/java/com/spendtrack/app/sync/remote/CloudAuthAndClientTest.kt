package com.spendtrack.app.sync.remote

import android.content.Context
import android.content.SharedPreferences
import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class CloudAuthAndClientTest {

    @After
    fun tearDown() {
        SupabaseClientProvider.clear()
    }

    @Test
    fun supabaseClientProvider_returnsNullWhenUnconfiguredOrDisabled() {
        val prefs = fakePrefs(mutableMapOf())
        val dummyContext = unsafeAllocateContext()

        assertFalse(SupabaseClientProvider.isConfigured("", "anon"))
        assertFalse(SupabaseClientProvider.isConfigured("https://demo.supabase.co", ""))
        assertTrue(SupabaseClientProvider.isConfigured("https://demo.supabase.co", "anon"))

        assertNull(
            SupabaseClientProvider.getOrNull(
                context = dummyContext,
                supabaseUrl = "",
                supabaseAnonKey = "",
                isSyncEnabledOverride = true,
            )
        )
        // Disabled by default -> must remain uninitialized even with keys supplied
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertNull(
            SupabaseClientProvider.getOrNull(
                context = dummyContext,
                supabaseUrl = "https://demo.supabase.co",
                supabaseAnonKey = "anon",
                isSyncEnabledOverride = SyncPreferences.isCloudSyncEnabled(prefs),
            )
        )
        assertFalse(SupabaseClientProvider.isInitializedForTest())
    }

    @Test
    fun syncPreferences_defaultsToDisabledAndTracksLastSyncedUserId() {
        val prefs = fakePrefs(mutableMapOf())

        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertNull(SyncPreferences.getLastSyncedUserId(prefs))

        SyncPreferences.setCloudSyncEnabled(prefs, true)
        SyncPreferences.setLastSyncedUserId(prefs, "user-123")

        assertTrue(SyncPreferences.isCloudSyncEnabled(prefs))
        assertEquals("user-123", SyncPreferences.getLastSyncedUserId(prefs))

        SyncPreferences.setCloudSyncEnabled(prefs, false)
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertEquals("user-123", SyncPreferences.getLastSyncedUserId(prefs))
    }

    @Test
    fun cloudAuthManager_crossAccountGuardBlocksDifferentUserAndPreservesLocalData() = runBlocking {
        val prefs = fakePrefs(mutableMapOf())
        val syncMetaStore = mutableListOf(SyncMetadataEntity(tableName = SyncTables.ACCOUNTS, lastServerUpdatedAt = 500L))
        val txStore = mutableListOf(
            TransactionEntity(
                id = 1L,
                dateEpochDay = 20_000L,
                description = "Offline Lunch",
                amountPaise = 25_000L,
                categoryId = 1L,
                accountId = 1L,
            )
        )
        val fakeDb = fakeDb(syncMetaStore, txStore)

        var activeUser: CloudUserIdentity? = null
        var signOutCalls = 0
        val gateway = object : CloudAuthGateway {
            override fun isConfigured(): Boolean = true
            override suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity? = activeUser
            override suspend fun signIn(email: String, password: String): CloudUserIdentity {
                val id = if (email.startsWith("user1")) "uid-1" else "uid-2"
                return CloudUserIdentity(userId = id, email = email).also { activeUser = it }
            }
            override suspend fun signUp(email: String, password: String): CloudUserIdentity = signIn(email, password)
            override suspend fun signOut() {
                signOutCalls += 1
                activeUser = null
            }
        }

        val manager = CloudAuthManager(prefs, fakeDb, gateway)
        assertEquals(CloudAuthState.Disabled, manager.authState.value)

        // First sign-in succeeds and records lastSyncedUserId
        val res1 = manager.signIn("user1@example.com", "secret123")
        assertTrue(res1 is CloudAuthResult.Authenticated)
        assertTrue(SyncPreferences.isCloudSyncEnabled(prefs))
        assertEquals("uid-1", SyncPreferences.getLastSyncedUserId(prefs))
        assertTrue(manager.authState.value is CloudAuthState.SignedIn)

        // Sign out clears session & sync_metadata, turns sync OFF, and keeps offline transactions + lastSyncedUserId
        manager.signOut()
        assertEquals(CloudAuthState.Disabled, manager.authState.value)
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertTrue(syncMetaStore.isEmpty())
        assertEquals(1, txStore.size)
        assertEquals("uid-1", SyncPreferences.getLastSyncedUserId(prefs))

        // Different user attempting sign-in hits CrossAccountConflict and is blocked cleanly
        val res2 = manager.signIn("user2@example.com", "secret123")
        assertTrue(res2 is CloudAuthResult.CrossAccountBlocked)
        val state = manager.authState.value
        assertTrue(state is CloudAuthState.CrossAccountConflict)
        state as CloudAuthState.CrossAccountConflict
        assertEquals("uid-1", state.previousUserId)
        assertEquals("uid-2", state.attemptedUserId)
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertEquals(2, signOutCalls)
        assertNull(activeUser)
        assertEquals("uid-1", SyncPreferences.getLastSyncedUserId(prefs))
    }

    private fun unsafeAllocateContext(): Context {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        val alloc = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return alloc.invoke(unsafe, android.content.ContextWrapper::class.java) as Context
    }

    private fun fakePrefs(map: MutableMap<String, Any?>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putBoolean" -> { map[args[0] as String] = args[1] as Boolean; proxy }
                "putString" -> { map[args[0] as String] = args[1] as String?; proxy }
                "remove" -> { map.remove(args[0] as String); proxy }
                "clear" -> { map.clear(); proxy }
                "apply", "commit" -> if (method.name == "commit") true else Unit
                else -> proxy
            }
        } as SharedPreferences.Editor

        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getBoolean" -> (map[args[0] as String] as? Boolean) ?: (args[1] as Boolean)
                "getString" -> (map[args[0] as String] as? String) ?: (args[1] as String?)
                "edit" -> editor
                else -> null
            }
        } as SharedPreferences
    }

    private fun fakeDb(
        syncMetaStore: MutableList<SyncMetadataEntity>,
        txStore: MutableList<TransactionEntity>,
    ): SpendTrackDatabase {
        val syncMetaDao = object : SyncMetadataDao {
            override suspend fun getByTable(tableName: String): SyncMetadataEntity? =
                syncMetaStore.firstOrNull { it.tableName == tableName }
            override suspend fun getAll(): List<SyncMetadataEntity> = syncMetaStore.toList()
            override fun observeAll(): Flow<List<SyncMetadataEntity>> = flowOf(syncMetaStore.toList())
            override suspend fun upsert(metadata: SyncMetadataEntity) {
                syncMetaStore.removeAll { it.tableName == metadata.tableName }
                syncMetaStore += metadata
            }
            override suspend fun clear() {
                syncMetaStore.clear()
            }
        }

        return object : SpendTrackDatabase() {
            override fun syncMetadata(): SyncMetadataDao = syncMetaDao
            override fun transactions(): TransactionDao = throw UnsupportedOperationException()
            override fun accounts(): AccountDao = throw UnsupportedOperationException()
            override fun categories(): CategoryDao = throw UnsupportedOperationException()
            override fun budgets(): BudgetDao = throw UnsupportedOperationException()
            override fun loans(): LoanDao = throw UnsupportedOperationException()
            override fun owed(): OwedDao = throw UnsupportedOperationException()
            override fun settlementAllocations(): SettlementAllocationDao = throw UnsupportedOperationException()
            override fun cardPayments(): CardPaymentDao = throw UnsupportedOperationException()
            override fun fixedDeposits(): FixedDepositDao = throw UnsupportedOperationException()
            override fun recurringTransactions(): RecurringTransactionDao = throw UnsupportedOperationException()
            override fun recurringOccurrences(): RecurringOccurrenceDao = throw UnsupportedOperationException()
            override fun importHistory(): ImportHistoryDao = throw UnsupportedOperationException()
            override fun people(): PersonDao = throw UnsupportedOperationException()
            override fun pendingTransactions(): PendingTransactionDao = throw UnsupportedOperationException()
            override fun merchantRules(): MerchantRuleDao = throw UnsupportedOperationException()
            override fun mutedSenderRules(): MutedSenderRuleDao = throw UnsupportedOperationException()
            override fun listenerEventLogs(): ListenerEventLogDao = throw UnsupportedOperationException()
            override fun syncQueries(): SyncQueryDao = throw UnsupportedOperationException()
            override fun inTransaction(): Boolean = true
            override val isOpen: Boolean = true
            @Suppress("OVERRIDE_DEPRECATION")
            override fun createOpenHelper(config: androidx.room.DatabaseConfiguration): androidx.sqlite.db.SupportSQLiteOpenHelper =
                throw UnsupportedOperationException()
            override fun createInvalidationTracker(): androidx.room.InvalidationTracker =
                androidx.room.InvalidationTracker(this, emptyMap(), emptyMap(), "sync_metadata")
            override fun clearAllTables() {}
        }
    }
}
