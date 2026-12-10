package com.spendtrack.app.sync

import androidx.work.ListenableWorker
import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.engine.SyncOutcome
import com.spendtrack.app.sync.engine.SyncRuntimeStatus
import com.spendtrack.app.sync.remote.*
import com.spendtrack.app.sync.worker.SyncWorker
import com.spendtrack.app.testutil.*
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.InvalidKeyException
import java.util.Base64
import javax.crypto.AEADBadTagException

class CloudAuthAndTransportTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var prefs: InMemorySharedPreferences

    @Before
    fun setUp() {
        SyncCoordinatorProvider.reset()
        SyncRuntimeStatus.reset()
        db = FakeSpendTrackDatabase()
        prefs = InMemorySharedPreferences()
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
        SyncRuntimeStatus.reset()
    }

    @Test
    fun cloudAuthManager_handlesSignInSignUpOtpSignOutAndCrossAccountConflict() = runTest {
        var savedName: String? = null
        var seededName: String? = null
        var activeGatewayUser: CloudUserIdentity? = null
        var signOutCount = 0
        val coordinator = RecordingSyncCoordinator(enabled = true)
        SyncCoordinatorProvider.set(coordinator)

        val gateway = FakeCloudAuthGateway(
            configured = true,
            onCurrentUser = { activeGatewayUser },
            onSignIn = { email, _ ->
                CloudUserIdentity("uid-1", email, "Aarav").also { activeGatewayUser = it }
            },
            onSignUp = { _, _, _ -> null }, // email confirmation required
            onVerifyEmailOtp = { email, _ ->
                CloudUserIdentity("uid-2", email, "Second User").also { activeGatewayUser = it }
            },
            onUpdateDisplayName = { name -> savedName = name },
            onSignOut = {
                signOutCount++
                activeGatewayUser = null
            },
        )
        val manager = CloudAuthManager(
            prefs = prefs,
            database = db,
            gateway = gateway,
            onSaveLocalDisplayName = { savedName = it },
            onSeedLocalDisplayName = { seededName = it },
        )

        assertEquals(CloudAuthState.Disabled, manager.authState.value)

        // Sign up returning null user -> EmailConfirmationRequired & saves displayName
        val signUpRes = manager.signUp("user@example.com", "pw123", displayName = "  Aarav  ")
        assertTrue(signUpRes is CloudAuthResult.EmailConfirmationRequired)
        assertEquals("Aarav", savedName)

        // Sign in -> SignedIn, enables sync, requests immediate + periodic sync
        val signInRes = manager.signIn("user@example.com", "pw123")
        assertTrue(signInRes is CloudAuthResult.Authenticated)
        assertTrue(manager.authState.value is CloudAuthState.SignedIn)
        assertTrue(SyncPreferences.isCloudSyncEnabled(prefs))
        assertEquals("Aarav", seededName)
        assertEquals(1, coordinator.immediateRequests)
        assertEquals(1, coordinator.periodicChecks)

        // Invalid OTP rejected before calling gateway
        val badOtp = manager.verifyEmailOtp("user@example.com", "12")
        assertTrue(badOtp is CloudAuthResult.Error)

        // Valid 6-digit OTP for DIFFERENT uid-2 triggers cross-account conflict vs stored lastSyncedUserId uid-1
        val conflictRes = manager.verifyEmailOtp("other@example.com", "123456")
        assertTrue(conflictRes is CloudAuthResult.CrossAccountBlocked)
        assertTrue(manager.authState.value is CloudAuthState.CrossAccountConflict)
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        assertTrue(signOutCount >= 1)

        // Seed local offline data + sync cursor, sign in again as uid-1, updateDisplayName offline note, then signOut
        db.accounts().insert(TestFixtures.account(name = "HDFC"))
        db.syncMetadata().upsert(SyncMetadataEntity(SyncTables.ACCOUNTS, lastServerUpdatedAt = 500L))
        manager.dismissConflictWarning()
        manager.signIn("user@example.com", "pw123")

        val failUpdateManager = CloudAuthManager(
            prefs = prefs,
            database = db,
            gateway = FakeCloudAuthGateway(
                onSignIn = { email, _ -> CloudUserIdentity("uid-1", email, "Aarav") },
                onUpdateDisplayName = { error("offline") },
            ),
            onSaveLocalDisplayName = { savedName = it },
        )
        failUpdateManager.signIn("user@example.com", "pw123")
        val updNote = failUpdateManager.updateDisplayName("New Name") as CloudActionResult.Success
        assertEquals("New Name", savedName)
        assertNotNull(updNote.note)

        manager.signOut()
        assertEquals(CloudAuthState.Disabled, manager.authState.value)
        assertTrue(db.syncMetadata().getAll().isEmpty())
        assertEquals(1, db.accounts().observeAll().first().size) // offline ledger untouched
    }

    @Test
    fun keystoreSessionManager_roundTripsViaCipherCallbacksAndClearsPermanentCorruption() = runTest {
        val manager = KeystoreSessionManager(
            prefsProvider = { prefs },
            cipherEncrypt = { plain -> Base64.getEncoder().encodeToString(plain) },
            cipherDecrypt = { encoded ->
                if (encoded == "corrupt_bad_tag") throw AEADBadTagException("Tag mismatch")
                Base64.getDecoder().decode(encoded)
            },
        )
        assertNull(manager.loadSessionOrNull())

        val session = UserSession(
            accessToken = "jwt-access-secret",
            refreshToken = "refresh-secret",
            expiresIn = 3600L,
            tokenType = "bearer",
            user = null,
        )
        manager.saveSession(session)

        // Raw prefs must NEVER hold plaintext accessToken
        val stored = prefs.getString(KeystoreSessionManager.KEY_ENCRYPTED_SESSION, null)!!
        assertFalse(stored.contains("jwt-access-secret"))

        val loaded = manager.loadSessionOrNull()!!
        assertEquals("jwt-access-secret", loaded.accessToken)
        assertEquals("refresh-secret", loaded.refreshToken)

        // Permanent Keystore corruption (AEADBadTagException or InvalidKeyException / invalidated key) clears session
        prefs.edit().putString(KeystoreSessionManager.KEY_ENCRYPTED_SESSION, "corrupt_bad_tag").commit()
        assertNull(manager.loadSessionOrNull())
        assertNull(prefs.getString(KeystoreSessionManager.KEY_ENCRYPTED_SESSION, null))

        assertTrue(KeystoreSessionManager.isPermanentSessionCorruption(InvalidKeyException("key invalidated")))
        val invalidatedManager = KeystoreSessionManager(
            prefsProvider = { prefs },
            cipherEncrypt = { plain -> Base64.getEncoder().encodeToString(plain) },
            cipherDecrypt = { encoded ->
                if (encoded == "invalidated_key_blob") throw InvalidKeyException("Key permanently invalidated")
                Base64.getDecoder().decode(encoded)
            },
        )
        prefs.edit().putString(KeystoreSessionManager.KEY_ENCRYPTED_SESSION, "invalidated_key_blob").commit()
        assertNull(invalidatedManager.loadSessionOrNull())
        assertNull(prefs.getString(KeystoreSessionManager.KEY_ENCRYPTED_SESSION, null))

        manager.saveSession(session)
        manager.deleteSession()
        assertNull(manager.loadSessionOrNull())
    }

    @Test
    fun syncErrorSanitizer_stripsUrlsHeadersAndSecretsAndTruncatesAt220Chars() {
        val dirtyMsg = "HTTP request to https://xyz.supabase.co/rest/v1/transactions?apikey=supersecret failed with message: " +
            "Bearer eyJhbGciOi.secret duplicate key value violates unique constraint (23505)\n" +
            "URL: https://xyz.supabase.co\nHeaders: [Authorization=[Bearer headerJwt], apikey=[supersecret]]"
        val clean = SyncErrorSanitizer.sanitize(dirtyMsg)

        assertFalse(clean.contains("https://"))
        assertFalse(clean.contains("supersecret"))
        assertFalse(clean.contains("Bearer"))
        assertFalse(clean.contains("eyJhbGciOi"))
        assertFalse(clean.contains("headerJwt"))
        assertTrue(clean.startsWith("transactions:"))
        assertTrue(clean.length <= 220)

        // Inline Authorization: Bearer <token> and bracketed header variants must never leak the token
        val inlineAuthMsg = "Request rejected Authorization: Bearer inlineJwtSecret and Authorization=Bearer eqJwtSecret " +
            "Headers=[Authorization=[Bearer bracketJwt], apikey=[inlineApiKey]] due to timeout"
        val sanitizedInline = SyncErrorSanitizer.sanitize(inlineAuthMsg)
        assertFalse(sanitizedInline.contains("inlineJwtSecret"))
        assertFalse(sanitizedInline.contains("eqJwtSecret"))
        assertFalse(sanitizedInline.contains("bracketJwt"))
        assertFalse(sanitizedInline.contains("inlineApiKey"))
        assertFalse(sanitizedInline.contains("Bearer"))
        assertTrue(sanitizedInline.contains("timeout"))

        val longMsg = "a".repeat(300)
        assertEquals(220, SyncErrorSanitizer.sanitize(longMsg).length)
    }

    @Test
    fun syncWorker_executeSyncWork_handlesDisabledWidgetRefreshRetryAndPermanentFailure() = runTest {
        var widgetsUpdated = 0
        var syncCalled = 0

        assertEquals(
            ListenableWorker.Result.success(),
            SyncWorker.executeSyncWork(
                isEnabled = { false },
                runSync = { syncCalled++; SyncOutcome.Skipped },
                onWidgetUpdate = { widgetsUpdated++ },
            ),
        )
        assertEquals(0, syncCalled)

        assertEquals(
            ListenableWorker.Result.success(),
            SyncWorker.executeSyncWork(
                isEnabled = { true },
                runSync = { SyncOutcome.Success(widgetTablesMutated = true) },
                onWidgetUpdate = { widgetsUpdated++ },
            ),
        )
        assertEquals(1, widgetsUpdated)

        assertEquals(
            ListenableWorker.Result.retry(),
            SyncWorker.executeSyncWork(
                isEnabled = { true },
                runSync = { SyncOutcome.RetryableFailure("network") },
                onWidgetUpdate = { widgetsUpdated++ },
            ),
        )
        assertEquals(
            ListenableWorker.Result.failure(),
            SyncWorker.executeSyncWork(
                isEnabled = { true },
                runSync = { SyncOutcome.PermanentFailure("auth") },
                onWidgetUpdate = { widgetsUpdated++ },
            ),
        )
    }
}
