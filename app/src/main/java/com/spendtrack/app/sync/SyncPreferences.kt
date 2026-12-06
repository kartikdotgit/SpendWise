package com.spendtrack.app.sync

import android.content.Context

/**
 * Opt-in Cloud Sync preference store.
 * Defaults strictly to `false` so zero network calls or workers run unless explicitly enabled.
 */
object SyncPreferences {
    private const val PREFS_NAME = "spendtrack_sync_prefs"
    private const val KEY_CLOUD_SYNC_ENABLED = "cloud_sync_enabled"

    fun isCloudSyncEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CLOUD_SYNC_ENABLED, false)

    fun setCloudSyncEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CLOUD_SYNC_ENABLED, enabled)
            .apply()
    }
}
