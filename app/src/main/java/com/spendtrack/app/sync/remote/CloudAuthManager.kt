package com.spendtrack.app.sync.remote

import android.content.Context
import android.content.SharedPreferences
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.sync.engine.SyncRuntimeStatus
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CloudUserIdentity(
    val userId: String,
    val email: String?,
)

sealed interface CloudAuthState {
    data object Unconfigured : CloudAuthState
    data object Disabled : CloudAuthState
    data object SignedOut : CloudAuthState
    data class SignedIn(val userId: String, val email: String?) : CloudAuthState
    data class CrossAccountConflict(
        val previousUserId: String,
        val attemptedUserId: String,
        val attemptedEmail: String?,
    ) : CloudAuthState
}

sealed interface CloudAuthResult {
    data class Authenticated(val user: CloudUserIdentity) : CloudAuthResult
    data class CrossAccountBlocked(
        val previousUserId: String,
        val attemptedUserId: String,
        val attemptedEmail: String?,
    ) : CloudAuthResult
    data class Error(val message: String) : CloudAuthResult
}

internal interface CloudAuthGateway {
    fun isConfigured(): Boolean
    suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity?
    suspend fun signIn(email: String, password: String): CloudUserIdentity
    suspend fun signUp(email: String, password: String): CloudUserIdentity?
    suspend fun signOut()
}

private class SupabaseAuthGateway(
    private val context: Context,
) : CloudAuthGateway {
    override fun isConfigured(): Boolean = SupabaseClientProvider.isConfigured()

    override suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity? {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = allowWhileDisabled) ?: return null
        runCatching { client.auth.awaitInitialization() }
        val user = client.auth.currentUserOrNull() ?: return null
        return CloudUserIdentity(userId = user.id, email = user.email)
    }

    override suspend fun signIn(email: String, password: String): CloudUserIdentity {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)
            ?: error("Supabase is not configured in local.properties")
        client.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
        val user = client.auth.currentUserOrNull()
            ?: error("Sign-in succeeded but user session is unavailable")
        return CloudUserIdentity(userId = user.id, email = user.email)
    }

    override suspend fun signUp(email: String, password: String): CloudUserIdentity? {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)
            ?: error("Supabase is not configured in local.properties")
        client.auth.signUpWith(Email) {
            this.email = email
            this.password = password
        }
        val user = client.auth.currentUserOrNull() ?: return null
        return CloudUserIdentity(userId = user.id, email = user.email)
    }

    override suspend fun signOut() {
        runCatching {
            SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)?.auth?.signOut()
        }
        runCatching { KeystoreSessionManager(context).deleteSession() }
        SupabaseClientProvider.clear()
    }
}

/**
 * Manages optional Supabase Email/Password authentication and cross-account safety guards.
 *
 * Sign-out clears auth tokens and `sync_metadata` cursors while preserving all local offline data.
 */
class CloudAuthManager internal constructor(
    private val prefs: SharedPreferences,
    private val database: SpendTrackDatabase,
    private val gateway: CloudAuthGateway,
) {
    constructor(context: Context, database: SpendTrackDatabase) : this(
        prefs = context.applicationContext.getSharedPreferences(SyncPreferences.PREFS_NAME, Context.MODE_PRIVATE),
        database = database,
        gateway = SupabaseAuthGateway(context.applicationContext),
    )

    private val _authState = MutableStateFlow<CloudAuthState>(resolveInitialState())
    val authState: StateFlow<CloudAuthState> = _authState.asStateFlow()

    private fun resolveInitialState(): CloudAuthState = when {
        !gateway.isConfigured() -> CloudAuthState.Unconfigured
        !SyncPreferences.isCloudSyncEnabled(prefs) -> CloudAuthState.Disabled
        else -> CloudAuthState.SignedOut
    }

    suspend fun refreshState() {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return
        }
        if (!SyncPreferences.isCloudSyncEnabled(prefs)) {
            _authState.value = CloudAuthState.Disabled
            return
        }
        val user = runCatching { gateway.currentUser(allowWhileDisabled = false) }.getOrNull()
        if (user == null) {
            _authState.value = CloudAuthState.SignedOut
            return
        }
        val previousUserId = SyncPreferences.getLastSyncedUserId(prefs)
        if (previousUserId != null && previousUserId != user.userId) {
            runCatching { gateway.signOut() }
            SyncPreferences.setCloudSyncEnabled(prefs, false)
            _authState.value = CloudAuthState.CrossAccountConflict(
                previousUserId = previousUserId,
                attemptedUserId = user.userId,
                attemptedEmail = user.email,
            )
            return
        }
        _authState.value = CloudAuthState.SignedIn(user.userId, user.email)
    }

    suspend fun setCloudSyncEnabled(enabled: Boolean) {
        if (!gateway.isConfigured()) {
            SyncPreferences.setCloudSyncEnabled(prefs, false)
            SyncCoordinatorProvider.get().cancelAll()
            SyncRuntimeStatus.reset()
            _authState.value = CloudAuthState.Unconfigured
            return
        }
        SyncPreferences.setCloudSyncEnabled(prefs, enabled)
        if (!enabled) {
            SyncCoordinatorProvider.get().cancelAll()
            SyncRuntimeStatus.reset()
            SupabaseClientProvider.clear()
            _authState.value = CloudAuthState.Disabled
        } else {
            refreshState()
            if (_authState.value is CloudAuthState.SignedIn) {
                SyncCoordinatorProvider.get().ensurePeriodicScheduled()
                SyncCoordinatorProvider.get().requestImmediateSync()
            }
        }
    }

    suspend fun signIn(email: String, password: String): CloudAuthResult {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return CloudAuthResult.Error("Supabase keys are missing in local.properties")
        }
        return runCatching {
            val user = gateway.signIn(email.trim(), password)
            handleAuthenticatedUser(user)
        }.getOrElse { err ->
            CloudAuthResult.Error(SyncErrorSanitizer.sanitize(err.localizedMessage ?: "Sign-in failed"))
        }
    }

    suspend fun signUp(email: String, password: String): CloudAuthResult {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return CloudAuthResult.Error("Supabase keys are missing in local.properties")
        }
        return runCatching {
            val user = gateway.signUp(email.trim(), password)
            if (user == null) {
                SyncPreferences.setCloudSyncEnabled(prefs, true)
                _authState.value = CloudAuthState.SignedOut
                CloudAuthResult.Error("Account created. Check your email to confirm before signing in.")
            } else {
                handleAuthenticatedUser(user)
            }
        }.getOrElse { err ->
            CloudAuthResult.Error(SyncErrorSanitizer.sanitize(err.localizedMessage ?: "Account creation failed"))
        }
    }

    private suspend fun handleAuthenticatedUser(user: CloudUserIdentity): CloudAuthResult {
        val previousUserId = SyncPreferences.getLastSyncedUserId(prefs)
        if (previousUserId != null && previousUserId != user.userId) {
            runCatching { gateway.signOut() }
            SyncPreferences.setCloudSyncEnabled(prefs, false)
            _authState.value = CloudAuthState.CrossAccountConflict(
                previousUserId = previousUserId,
                attemptedUserId = user.userId,
                attemptedEmail = user.email,
            )
            return CloudAuthResult.CrossAccountBlocked(
                previousUserId = previousUserId,
                attemptedUserId = user.userId,
                attemptedEmail = user.email,
            )
        }

        SyncPreferences.setLastSyncedUserId(prefs, user.userId)
        SyncPreferences.setCloudSyncEnabled(prefs, true)
        _authState.value = CloudAuthState.SignedIn(user.userId, user.email)
        SyncCoordinatorProvider.get().ensurePeriodicScheduled()
        SyncCoordinatorProvider.get().requestImmediateSync()
        return CloudAuthResult.Authenticated(user)
    }

    /**
     * Signs out cleanly: clears the Supabase auth session, resets sync cursors in `sync_metadata`,
     * and disables Cloud Sync without touching local offline ledger data.
     */
    suspend fun signOut() {
        runCatching { gateway.signOut() }
        database.syncMetadata().clear()
        SyncPreferences.setCloudSyncEnabled(prefs, false)
        SyncCoordinatorProvider.get().cancelAll()
        SyncRuntimeStatus.reset()
        _authState.value = if (gateway.isConfigured()) CloudAuthState.Disabled else CloudAuthState.Unconfigured
    }

    fun dismissConflictWarning() {
        _authState.value = if (gateway.isConfigured()) CloudAuthState.Disabled else CloudAuthState.Unconfigured
    }
}
