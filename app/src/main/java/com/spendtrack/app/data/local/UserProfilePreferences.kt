package com.spendtrack.app.data.local

import android.content.Context
import android.content.SharedPreferences
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class UserProfile(
    val displayName: String = "",
    val updatedAtEpochMs: Long = 0L,
) {
    val resolvedDisplayName: String
        get() = displayName.trim().ifEmpty { "Local Profile" }

    val initials: String
        get() = UserProfilePreferences.initialsFor(displayName = displayName, email = null)
}

/**
 * Local-only profile store backed by `SharedPreferences`.
 * Never modifies Room schema and never wiped on Cloud Sync sign-out.
 */
object UserProfilePreferences {
    internal const val PREFS_NAME = "spendtrack_user_profile"
    private const val KEY_DISPLAY_NAME = "display_name"
    private const val KEY_UPDATED_AT = "updated_at_epoch_ms"
    private const val KEY_AMOUNTS_HIDDEN = "amounts_hidden"

    private val lock = Any()
    private val privacyGeneration = AtomicLong(0L)
    @Volatile
    private var cachedFlow: MutableStateFlow<UserProfile>? = null
    @Volatile
    private var cachedAmountsHiddenFlow: MutableStateFlow<Boolean>? = null

    fun currentPrivacyGeneration(): Long = privacyGeneration.get()

    fun bumpPrivacyGeneration(): Long = privacyGeneration.incrementAndGet()

    fun observeAmountsHidden(context: Context): StateFlow<Boolean> {
        val existing = cachedAmountsHiddenFlow
        if (existing != null) return existing.asStateFlow()
        return synchronized(lock) {
            cachedAmountsHiddenFlow ?: MutableStateFlow(isAmountsHidden(prefs(context))).also {
                cachedAmountsHiddenFlow = it
            }
        }.asStateFlow()
    }

    fun isAmountsHidden(context: Context): Boolean = synchronized(lock) {
        cachedAmountsHiddenFlow?.value ?: isAmountsHidden(prefs(context))
    }

    fun setAmountsHidden(context: Context, hidden: Boolean) {
        synchronized(lock) {
            privacyGeneration.incrementAndGet()
            setAmountsHidden(prefs(context), hidden)
            cachedAmountsHiddenFlow?.value = hidden
        }
        SpendTrackWidgetUpdater.requestRefreshAsync(context)
    }

    internal fun isAmountsHidden(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_AMOUNTS_HIDDEN, false)

    internal fun setAmountsHidden(prefs: SharedPreferences, hidden: Boolean) {
        prefs.edit().putBoolean(KEY_AMOUNTS_HIDDEN, hidden).apply()
    }

    fun observe(context: Context): StateFlow<UserProfile> {
        val existing = cachedFlow
        if (existing != null) return existing.asStateFlow()
        return synchronized(lock) {
            cachedFlow ?: MutableStateFlow(read(prefs(context))).also { cachedFlow = it }
        }.asStateFlow()
    }

    fun get(context: Context): UserProfile =
        cachedFlow?.value ?: read(prefs(context))

    fun setDisplayName(
        context: Context,
        displayName: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): UserProfile {
        val updated = setDisplayName(prefs(context), displayName, nowEpochMs)
        cachedFlow?.value = updated
        return updated
    }

    /**
     * Hydrates local display name from remote account metadata only when the local
     * display name is currently blank so explicit local edits are never overwritten.
     */
    fun seedDisplayNameIfBlank(
        context: Context,
        displayName: String?,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): UserProfile {
        val current = get(context)
        val candidate = displayName?.trim().orEmpty()
        if (current.displayName.isNotBlank() || candidate.isBlank()) {
            return current
        }
        return setDisplayName(context, candidate, nowEpochMs)
    }

    internal fun read(prefs: SharedPreferences): UserProfile = UserProfile(
        displayName = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty().trim(),
        updatedAtEpochMs = prefs.getLong(KEY_UPDATED_AT, 0L),
    )

    internal fun setDisplayName(
        prefs: SharedPreferences,
        displayName: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): UserProfile {
        val clean = displayName.trim().replace(Regex("\\s+"), " ").take(60)
        prefs.edit()
            .putString(KEY_DISPLAY_NAME, clean)
            .putLong(KEY_UPDATED_AT, nowEpochMs)
            .apply()
        return UserProfile(displayName = clean, updatedAtEpochMs = nowEpochMs)
    }

    fun initialsFor(displayName: String?, email: String?): String {
        val cleanName = displayName?.trim().orEmpty()
        if (cleanName.isNotEmpty()) {
            val parts = cleanName.split(Regex("\\s+")).filter { it.isNotBlank() }
            return when {
                parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.ROOT)
                else -> cleanName.take(2).uppercase(Locale.ROOT)
            }
        }
        val localEmailPart = email?.trim()?.substringBefore('@')?.trim().orEmpty()
        if (localEmailPart.isNotEmpty()) {
            return localEmailPart.take(1).uppercase(Locale.ROOT)
        }
        return "SW"
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
