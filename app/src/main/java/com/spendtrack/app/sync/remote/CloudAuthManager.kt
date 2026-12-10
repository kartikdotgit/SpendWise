package com.spendtrack.app.sync.remote

import android.content.Context
import android.content.SharedPreferences
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.sync.engine.SyncRuntimeStatus
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.OtpVerifyResult
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.user.UserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class CloudUserIdentity(
    val userId: String,
    val email: String?,
    val displayName: String? = null,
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
    data class EmailConfirmationRequired(val email: String) : CloudAuthResult
    data class CrossAccountBlocked(
        val previousUserId: String,
        val attemptedUserId: String,
        val attemptedEmail: String?,
    ) : CloudAuthResult
    data class Error(val message: String) : CloudAuthResult
}

sealed interface CloudActionResult {
    data class Success(val note: String? = null) : CloudActionResult
    data class Error(val message: String) : CloudActionResult
}

internal interface CloudAuthGateway {
    fun isConfigured(): Boolean
    suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity?
    suspend fun signIn(email: String, password: String): CloudUserIdentity
    suspend fun signUp(email: String, password: String, displayName: String? = null): CloudUserIdentity?
    suspend fun verifyEmailOtp(email: String, token: String): CloudUserIdentity
    suspend fun resendSignupOtp(email: String)
    suspend fun resetPasswordForEmail(email: String)
    suspend fun updateDisplayName(displayName: String)
    suspend fun signOut()
}

private fun UserInfo.extractFullName(): String? =
    userMetadata?.get("full_name")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private class SupabaseAuthGateway(
    private val context: Context,
) : CloudAuthGateway {
    override fun isConfigured(): Boolean = SupabaseClientProvider.isConfigured()

    override suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity? {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = allowWhileDisabled) ?: return null
        try {
            client.auth.awaitInitialization()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
        val user = client.auth.currentUserOrNull() ?: return null
        return CloudUserIdentity(
            userId = user.id,
            email = user.email,
            displayName = user.extractFullName(),
        )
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
        return CloudUserIdentity(
            userId = user.id,
            email = user.email,
            displayName = user.extractFullName(),
        )
    }

    override suspend fun signUp(email: String, password: String, displayName: String?): CloudUserIdentity? {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)
            ?: error("Supabase is not configured in local.properties")
        val cleanName = displayName?.trim()?.takeIf { it.isNotEmpty() }
        client.auth.signUpWith(Email) {
            this.email = email
            this.password = password
            if (cleanName != null) {
                data = buildJsonObject {
                    put("full_name", cleanName)
                }
            }
        }
        val user = client.auth.currentUserOrNull() ?: return null
        return CloudUserIdentity(
            userId = user.id,
            email = user.email,
            displayName = user.extractFullName() ?: cleanName,
        )
    }

    override suspend fun verifyEmailOtp(email: String, token: String): CloudUserIdentity {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)
            ?: error("Supabase is not configured in local.properties")
        val result = client.auth.verifyEmailOtp(
            type = OtpType.Email.SIGNUP,
            email = email,
            token = token,
        )
        val user = when (result) {
            is OtpVerifyResult.Authenticated -> result.session.user ?: client.auth.currentUserOrNull()
            OtpVerifyResult.VerifiedNoSession -> client.auth.currentUserOrNull()
        } ?: error("Email verified, but no active session was returned. Please log in.")
        return CloudUserIdentity(
            userId = user.id,
            email = user.email,
            displayName = user.extractFullName(),
        )
    }

    override suspend fun resendSignupOtp(email: String) {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)
            ?: error("Supabase is not configured in local.properties")
        client.auth.resendEmail(
            type = OtpType.Email.SIGNUP,
            email = email,
        )
    }

    override suspend fun resetPasswordForEmail(email: String) {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)
            ?: error("Supabase is not configured in local.properties")
        client.auth.resetPasswordForEmail(email = email)
    }

    override suspend fun updateDisplayName(displayName: String) {
        val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = false)
            ?: return
        try {
            client.auth.awaitInitialization()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
        client.auth.updateUser {
            data {
                put("full_name", displayName)
            }
        }
    }

    override suspend fun signOut() {
        try {
            val client = SupabaseClientProvider.getOrNull(context, allowWhileDisabled = true)
            if (client != null) {
                try {
                    client.auth.awaitInitialization()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
                client.auth.signOut()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        } finally {
            withContext(NonCancellable) {
                SupabaseClientProvider.clear()
                try {
                    KeystoreSessionManager(context).deleteSession()
                } catch (_: Exception) {
                }
            }
        }
    }
}

/**
 * Manages optional Supabase Email/Password + OTP authentication and cross-account safety guards.
 *
 * Sign-out clears auth tokens and `sync_metadata` cursors while preserving all local offline data.
 */
class CloudAuthManager internal constructor(
    private val prefs: SharedPreferences,
    private val database: SpendTrackDatabase,
    private val gateway: CloudAuthGateway,
    private val onSaveLocalDisplayName: (String) -> Unit = {},
    private val onSeedLocalDisplayName: (String?) -> Unit = {},
) {
    constructor(context: Context, database: SpendTrackDatabase) : this(
        prefs = context.applicationContext.getSharedPreferences(SyncPreferences.PREFS_NAME, Context.MODE_PRIVATE),
        database = database,
        gateway = SupabaseAuthGateway(context.applicationContext),
        onSaveLocalDisplayName = { name ->
            UserProfilePreferences.setDisplayName(context.applicationContext, name)
        },
        onSeedLocalDisplayName = { name ->
            UserProfilePreferences.seedDisplayNameIfBlank(context.applicationContext, name)
        },
    )

    private val stateMutex = Mutex()
    private val _authState = MutableStateFlow<CloudAuthState>(resolveInitialState())
    val authState: StateFlow<CloudAuthState> = _authState.asStateFlow()

    fun isConfigured(): Boolean = gateway.isConfigured()

    private inline fun <T> safeCall(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private fun resolveInitialState(): CloudAuthState = when {
        !gateway.isConfigured() -> CloudAuthState.Unconfigured
        !SyncPreferences.isCloudSyncEnabled(prefs) -> CloudAuthState.Disabled
        else -> CloudAuthState.SignedOut
    }

    suspend fun refreshState() = stateMutex.withLock {
        refreshStateLocked()
    }

    private suspend fun refreshStateLocked() {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return
        }
        if (!SyncPreferences.isCloudSyncEnabled(prefs)) {
            _authState.value = CloudAuthState.Disabled
            return
        }
        val user = safeCall { gateway.currentUser(allowWhileDisabled = false) }.getOrNull()
        if (!SyncPreferences.isCloudSyncEnabled(prefs)) {
            _authState.value = CloudAuthState.Disabled
            return
        }
        if (user == null) {
            _authState.value = CloudAuthState.SignedOut
            return
        }
        val previousUserId = SyncPreferences.getLastSyncedUserId(prefs)
        if (previousUserId != null && previousUserId != user.userId) {
            safeCall { gateway.signOut() }
            SyncPreferences.setCloudSyncEnabled(prefs, false)
            _authState.value = CloudAuthState.CrossAccountConflict(
                previousUserId = previousUserId,
                attemptedUserId = user.userId,
                attemptedEmail = user.email,
            )
            return
        }
        onSeedLocalDisplayName(user.displayName)
        _authState.value = CloudAuthState.SignedIn(user.userId, user.email)
    }

    suspend fun setCloudSyncEnabled(enabled: Boolean) = stateMutex.withLock {
        if (!gateway.isConfigured()) {
            SyncPreferences.setCloudSyncEnabled(prefs, false)
            SyncCoordinatorProvider.get().cancelAll()
            SyncRuntimeStatus.reset()
            _authState.value = CloudAuthState.Unconfigured
            return@withLock
        }
        if (!enabled) {
            SyncPreferences.setCloudSyncEnabled(prefs, false)
            SyncCoordinatorProvider.get().cancelAll()
            SyncRuntimeStatus.reset()
            SupabaseClientProvider.clear()
            _authState.value = CloudAuthState.Disabled
        } else {
            val activeUser = safeCall { gateway.currentUser(allowWhileDisabled = true) }.getOrNull()
            if (activeUser == null) {
                SyncPreferences.setCloudSyncEnabled(prefs, false)
                _authState.value = CloudAuthState.Disabled
            } else {
                SyncPreferences.setCloudSyncEnabled(prefs, true)
                refreshStateLocked()
                if (_authState.value is CloudAuthState.SignedIn) {
                    SyncCoordinatorProvider.get().ensurePeriodicScheduled()
                    SyncCoordinatorProvider.get().requestImmediateSync()
                }
            }
        }
    }

    suspend fun signIn(email: String, password: String): CloudAuthResult = stateMutex.withLock {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return@withLock CloudAuthResult.Error("Supabase keys are missing in local.properties")
        }
        safeCall {
            val user = gateway.signIn(email.trim(), password)
            handleAuthenticatedUser(user)
        }.getOrElse { err ->
            CloudAuthResult.Error(SyncErrorSanitizer.sanitize(err.localizedMessage ?: "Sign-in failed", throwable = err))
        }
    }

    suspend fun signUp(
        email: String,
        password: String,
        displayName: String? = null,
    ): CloudAuthResult = stateMutex.withLock {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return@withLock CloudAuthResult.Error("Supabase keys are missing in local.properties")
        }
        val cleanEmail = email.trim()
        val cleanName = displayName?.trim()?.takeIf { it.isNotEmpty() }
        safeCall {
            val user = gateway.signUp(cleanEmail, password, cleanName)
            if (user == null) {
                if (cleanName != null) onSaveLocalDisplayName(cleanName)
                CloudAuthResult.EmailConfirmationRequired(cleanEmail)
            } else {
                handleAuthenticatedUser(user, pendingDisplayName = cleanName)
            }
        }.getOrElse { err ->
            CloudAuthResult.Error(SyncErrorSanitizer.sanitize(err.localizedMessage ?: "Account creation failed", throwable = err))
        }
    }

    suspend fun verifyEmailOtp(email: String, token: String): CloudAuthResult = stateMutex.withLock {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return@withLock CloudAuthResult.Error("Supabase keys are missing in local.properties")
        }
        val cleanEmail = email.trim()
        val cleanToken = token.filter(Char::isDigit).take(6)
        if (cleanToken.length != 6) {
            return@withLock CloudAuthResult.Error("Enter the 6-digit verification code from your email.")
        }
        safeCall {
            val user = gateway.verifyEmailOtp(cleanEmail, cleanToken)
            handleAuthenticatedUser(user)
        }.getOrElse { err ->
            CloudAuthResult.Error(
                SyncErrorSanitizer.sanitize(err.localizedMessage ?: "Verification failed. Check the code and try again.", throwable = err),
            )
        }
    }

    suspend fun resendSignupOtp(email: String): CloudActionResult = stateMutex.withLock {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return@withLock CloudActionResult.Error("Supabase keys are missing in local.properties")
        }
        safeCall {
            gateway.resendSignupOtp(email.trim())
            CloudActionResult.Success("A fresh 6-digit code was sent.")
        }.getOrElse { err ->
            CloudActionResult.Error(
                SyncErrorSanitizer.sanitize(err.localizedMessage ?: "Unable to resend verification code.", throwable = err),
            )
        }
    }

    suspend fun resetPasswordForEmail(email: String): CloudActionResult = stateMutex.withLock {
        if (!gateway.isConfigured()) {
            _authState.value = CloudAuthState.Unconfigured
            return@withLock CloudActionResult.Error("Supabase keys are missing in local.properties")
        }
        safeCall {
            gateway.resetPasswordForEmail(email.trim())
            CloudActionResult.Success("Password reset instructions sent if an account exists for that email.")
        }.getOrElse { err ->
            CloudActionResult.Error(
                SyncErrorSanitizer.sanitize(err.localizedMessage ?: "Unable to send password reset email.", throwable = err),
            )
        }
    }

    /**
     * Saves display name locally first and performs a best-effort Supabase Auth `full_name`
     * metadata update whenever the user is currently [CloudAuthState.SignedIn].
     */
    suspend fun updateDisplayName(name: String): CloudActionResult = stateMutex.withLock {
        val cleanName = name.trim().replace(Regex("\\s+"), " ").take(60)
        onSaveLocalDisplayName(cleanName)
        if (_authState.value is CloudAuthState.SignedIn && gateway.isConfigured()) {
            val remoteError = safeCall { gateway.updateDisplayName(cleanName) }.exceptionOrNull()
            if (remoteError != null) {
                return@withLock CloudActionResult.Success(
                    note = "Saved locally; cloud profile will update when connection is available.",
                )
            }
        }
        CloudActionResult.Success()
    }

    private suspend fun handleAuthenticatedUser(
        user: CloudUserIdentity,
        pendingDisplayName: String? = null,
    ): CloudAuthResult {
        val previousUserId = SyncPreferences.getLastSyncedUserId(prefs)
        if (previousUserId != null && previousUserId != user.userId) {
            safeCall { gateway.signOut() }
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

        if (pendingDisplayName != null) {
            onSaveLocalDisplayName(pendingDisplayName)
        }
        onSeedLocalDisplayName(user.displayName)
        SyncPreferences.setLastSyncedUserId(prefs, user.userId)
        SyncPreferences.setCloudSyncEnabled(prefs, true)
        if (database.syncMetadata().getAll().isEmpty()) {
            SyncPreferences.setInitialPullCompleted(prefs, false)
        }
        _authState.value = CloudAuthState.SignedIn(user.userId, user.email)
        SyncCoordinatorProvider.get().ensurePeriodicScheduled()
        SyncCoordinatorProvider.get().requestImmediateSync()
        return CloudAuthResult.Authenticated(user)
    }

    /**
     * Signs out cleanly: clears the Supabase auth session, resets sync cursors in `sync_metadata`,
     * and disables Cloud Sync without touching local offline ledger data.
     */
    suspend fun signOut() = stateMutex.withLock {
        safeCall { gateway.signOut() }
        database.syncMetadata().clear()
        SyncPreferences.setInitialPullCompleted(prefs, false)
        SyncPreferences.setCloudSyncEnabled(prefs, false)
        SyncCoordinatorProvider.get().cancelAll()
        SyncRuntimeStatus.reset()
        _authState.value = if (gateway.isConfigured()) CloudAuthState.Disabled else CloudAuthState.Unconfigured
    }

    suspend fun dismissConflictWarning() = stateMutex.withLock {
        _authState.value = if (gateway.isConfigured()) CloudAuthState.Disabled else CloudAuthState.Unconfigured
    }
}

object CloudAuthManagerProvider {
    @Volatile
    private var instance: CloudAuthManager? = null

    fun get(context: Context): CloudAuthManager {
        val appContext = context.applicationContext
        return instance ?: synchronized(this) {
            instance ?: CloudAuthManager(appContext, DatabaseProvider.get(appContext)).also {
                instance = it
            }
        }
    }
}
