package com.spendtrack.app.sync

import android.content.Context
import android.content.SharedPreferences

/**
 * Opt-in Cloud Sync preference store.
 * Defaults strictly to `false` so zero network calls or workers run unless explicitly enabled.
 */
object SyncPreferences {
    internal const val PREFS_NAME = "spendtrack_sync_prefs"
    private const val KEY_CLOUD_SYNC_ENABLED = "cloud_sync_enabled"
    private const val KEY_LAST_SYNCED_USER_ID = "last_synced_user_id"

    fun isCloudSyncEnabled(context: Context): Boolean =
        isCloudSyncEnabled(prefs(context))

    fun setCloudSyncEnabled(context: Context, enabled: Boolean) =
        setCloudSyncEnabled(prefs(context), enabled)

    fun getLastSyncedUserId(context: Context): String? =
        getLastSyncedUserId(prefs(context))

    fun setLastSyncedUserId(context: Context, userId: String?) =
        setLastSyncedUserId(prefs(context), userId)

    internal fun isCloudSyncEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_CLOUD_SYNC_ENABLED, false)

    internal fun setCloudSyncEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CLOUD_SYNC_ENABLED, enabled).apply()
    }

    internal fun getLastSyncedUserId(prefs: SharedPreferences): String? =
        prefs.getString(KEY_LAST_SYNCED_USER_ID, null)?.takeIf { it.isNotBlank() }

    internal fun setLastSyncedUserId(prefs: SharedPreferences, userId: String?) {
        prefs.edit().apply {
            if (userId.isNullOrBlank()) remove(KEY_LAST_SYNCED_USER_ID)
            else putString(KEY_LAST_SYNCED_USER_ID, userId)
        }.apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
