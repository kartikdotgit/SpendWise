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
        val gateway = FakeGateway(
            onSignIn = { email, _ ->
                val id = if (email.startsWith("user1")) "uid-1" else "uid-2"
                CloudUserIdentity(userId = id, email = email).also { activeUser = it }
            },
            onCurrentUser = { activeUser },
            onSignOut = {
                signOutCalls += 1
                activeUser = null
            },
        )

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

    @Test
    fun cloudAuthManager_signUpEmailConfirmationAndOtpVerificationFlow() = runBlocking {
        val prefs = fakePrefs(mutableMapOf())
        val fakeDb = fakeDb(mutableListOf(), mutableListOf())
        var savedLocalName = ""
        var seededLocalName: String? = null
        var capturedSignUpDisplayName: String? = null
        var activeUser: CloudUserIdentity? = null

        val gateway = FakeGateway(
            onCurrentUser = { activeUser },
            onSignUp = { _, _, displayName ->
                capturedSignUpDisplayName = displayName
                null // Supabase requires email confirmation
            },
            onVerifyEmailOtp = { email, token ->
                require(token == "123456") { "Invalid OTP code" }
                CloudUserIdentity(
                    userId = "uid-otp-1",
                    email = email,
                    displayName = capturedSignUpDisplayName,
                ).also { activeUser = it }
            },
        )

        val manager = CloudAuthManager(
            prefs = prefs,
            database = fakeDb,
            gateway = gateway,
            onSaveLocalDisplayName = { savedLocalName = it },
            onSeedLocalDisplayName = { seededLocalName = it },
        )

        // Sign up saves display name locally, passes metadata, and returns EmailConfirmationRequired
        val signUpRes = manager.signUp("  kartik@example.com ", "StrongPass1!", " Kartik Deshpande ")
        assertTrue(signUpRes is CloudAuthResult.EmailConfirmationRequired)
        assertEquals("kartik@example.com", (signUpRes as CloudAuthResult.EmailConfirmationRequired).email)
        assertEquals("Kartik Deshpande", capturedSignUpDisplayName)
        assertEquals("Kartik Deshpande", savedLocalName)
        // Sync stays disabled until OTP is confirmed
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))

        // Invalid token length is rejected before calling gateway
        val shortRes = manager.verifyEmailOtp("kartik@example.com", "12")
        assertTrue(shortRes is CloudAuthResult.Error)

        // Valid 6-digit OTP authenticates, enables sync, and sets SignedIn
        val verifyRes = manager.verifyEmailOtp("kartik@example.com", "123456")
        assertTrue(verifyRes is CloudAuthResult.Authenticated)
        assertTrue(SyncPreferences.isCloudSyncEnabled(prefs))
        assertEquals("uid-otp-1", SyncPreferences.getLastSyncedUserId(prefs))
        assertEquals("Kartik Deshpande", seededLocalName)
        assertTrue(manager.authState.value is CloudAuthState.SignedIn)
    }

    @Test
    fun cloudAuthManager_otpEnforcesCrossAccountConflictAndResendResetWork() = runBlocking {
        val prefs = fakePrefs(mutableMapOf())
        SyncPreferences.setLastSyncedUserId(prefs, "uid-existing")
        val fakeDb = fakeDb(mutableListOf(), mutableListOf())
        val resentEmails = mutableListOf<String>()
        val resetEmails = mutableListOf<String>()
        var signOutCalls = 0

        val gateway = FakeGateway(
            onVerifyEmailOtp = { email, _ -> CloudUserIdentity(userId = "uid-other", email = email) },
            onResendOtp = { email -> resentEmails += email },
            onResetPassword = { email -> resetEmails += email },
            onSignOut = { signOutCalls += 1 },
        )

        val manager = CloudAuthManager(prefs, fakeDb, gateway)

        val resendRes = manager.resendSignupOtp("  user@example.com ")
        assertTrue(resendRes is CloudActionResult.Success)
        assertEquals(listOf("user@example.com"), resentEmails)

        val resetRes = manager.resetPasswordForEmail("  user@example.com ")
        assertTrue(resetRes is CloudActionResult.Success)
        assertEquals(listOf("user@example.com"), resetEmails)

        val otpConflict = manager.verifyEmailOtp("user@example.com", "654321")
        assertTrue(otpConflict is CloudAuthResult.CrossAccountBlocked)
        assertTrue(manager.authState.value is CloudAuthState.CrossAccountConflict)
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertEquals(1, signOutCalls)
    }

    @Test
    fun cloudAuthManager_updateDisplayNameSavesLocallyFirstAndHandlesUnconfiguredSafely() = runBlocking {
        val prefs = fakePrefs(mutableMapOf())
        val fakeDb = fakeDb(mutableListOf(), mutableListOf())
        var savedLocalName = ""
        var remoteUpdatedName: String? = null

        val unconfiguredManager = CloudAuthManager(
            prefs = prefs,
            database = fakeDb,
            gateway = FakeGateway(configured = false),
            onSaveLocalDisplayName = { savedLocalName = it },
        )
        assertEquals(CloudAuthState.Unconfigured, unconfiguredManager.authState.value)
        assertTrue(unconfiguredManager.signIn("a@b.com", "123456") is CloudAuthResult.Error)
        assertTrue(unconfiguredManager.verifyEmailOtp("a@b.com", "123456") is CloudAuthResult.Error)
        assertTrue(unconfiguredManager.resendSignupOtp("a@b.com") is CloudActionResult.Error)
        assertTrue(unconfiguredManager.resetPasswordForEmail("a@b.com") is CloudActionResult.Error)
        // Local display name update still succeeds when unconfigured / offline
        assertTrue(unconfiguredManager.updateDisplayName("  Offline User  ") is CloudActionResult.Success)
        assertEquals("Offline User", savedLocalName)

        // When signed in and remote throws, local save still succeeds with a friendly note
        val failingRemoteGateway = FakeGateway(
            onSignIn = { email, _ -> CloudUserIdentity("uid-1", email) },
            onUpdateDisplayName = { error("Network unavailable") },
        )
        val signedInManager = CloudAuthManager(
            prefs = prefs,
            database = fakeDb,
            gateway = failingRemoteGateway,
            onSaveLocalDisplayName = { savedLocalName = it },
        )
        signedInManager.signIn("a@b.com", "secret123")
        val res = signedInManager.updateDisplayName("Kartik")
        assertTrue(res is CloudActionResult.Success)
        assertEquals("Kartik", savedLocalName)
        assertNotNull((res as CloudActionResult.Success).note)

        // When signed in and remote succeeds, remote metadata updates cleanly without note
        val okRemoteGateway = FakeGateway(
            onSignIn = { email, _ -> CloudUserIdentity("uid-1", email) },
            onUpdateDisplayName = { name -> remoteUpdatedName = name },
        )
        val okManager = CloudAuthManager(
            prefs = prefs,
            database = fakeDb,
            gateway = okRemoteGateway,
            onSaveLocalDisplayName = { savedLocalName = it },
        )
        okManager.signIn("a@b.com", "secret123")
        val okRes = okManager.updateDisplayName("Kartik D")
        assertTrue(okRes is CloudActionResult.Success)
        assertEquals("Kartik D", savedLocalName)
        assertEquals("Kartik D", remoteUpdatedName)
        assertNull((okRes as CloudActionResult.Success).note)
    }

    private class FakeGateway(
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

    private fun unsafeAllocateContext(): Context {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        val alloc = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return alloc.invoke(unsafe, android.content.ContextWrapper::class.java) as Context
    }

    companion object {
        internal fun fakePrefs(map: MutableMap<String, Any?>): SharedPreferences {
            val editor = Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java),
            ) { proxy, method, args ->
                when (method.name) {
                    "putBoolean" -> { map[args[0] as String] = args[1] as Boolean; proxy }
                    "putString" -> { map[args[0] as String] = args[1] as String?; proxy }
                    "putLong" -> { map[args[0] as String] = args[1] as Long; proxy }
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
                    "getLong" -> (map[args[0] as String] as? Long) ?: (args[1] as Long)
                    "edit" -> editor
                    else -> null
                }
            } as SharedPreferences
        }

        internal fun fakeDb(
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
}
