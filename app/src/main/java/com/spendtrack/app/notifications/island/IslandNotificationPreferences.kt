package com.spendtrack.app.notifications.island

import android.content.Context

data class LastPromotedDiagnostic(
    val hasPromotableCharacteristics: Boolean?,
    val label: String,
    val timestampMs: Long,
    val pathLabel: String,
)

/**
 * Local-only preferences for Hyper Island & Android 16+ Live Updates.
 */
object IslandNotificationPreferences {
    private const val FILE_NAME = "spendtrack_island_notifications"
    private const val KEY_ENABLED = "island_live_updates_enabled"
    private const val KEY_ENGINE_MODE = "island_engine_mode"
    private const val KEY_INSTANT_TIMEOUT_MS = "island_instant_timeout_ms"
    private const val KEY_URGENT_REMINDER_DAYS = "island_urgent_reminder_days"
    private const val KEY_IMPORT_PROGRESS_ENABLED = "island_import_progress_enabled"

    private const val KEY_DIAG_HAS_VALUE = "diag_has_promotable_set"
    private const val KEY_DIAG_PROMOTABLE = "diag_has_promotable_value"
    private const val KEY_DIAG_LABEL = "diag_last_label"
    private const val KEY_DIAG_TIMESTAMP = "diag_last_timestamp"
    private const val KEY_DIAG_PATH = "diag_last_path"

    const val DEFAULT_INSTANT_TIMEOUT_MS = 15_000L
    const val DEFAULT_URGENT_REMINDER_DAYS = 1

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun getEngineMode(context: Context): IslandEngineMode {
        val raw = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENGINE_MODE, IslandEngineMode.AUTO.name)
        return runCatching { IslandEngineMode.valueOf(raw.orEmpty()) }
            .getOrDefault(IslandEngineMode.AUTO)
    }

    fun setEngineMode(context: Context, mode: IslandEngineMode) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENGINE_MODE, mode.name)
            .apply()
    }

    fun getInstantPillTimeoutMs(context: Context): Long =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_INSTANT_TIMEOUT_MS, DEFAULT_INSTANT_TIMEOUT_MS)
            .coerceIn(5_000L, 60_000L)

    fun setInstantPillTimeoutMs(context: Context, timeoutMs: Long) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_INSTANT_TIMEOUT_MS, timeoutMs.coerceIn(5_000L, 60_000L))
            .apply()
    }

    /**
     * Number of days before due date when bill/loan reminders escalate to a Live Update / Island pill.
     * -1 disables urgent pill promotion (keeps standard reminders).
     */
    fun getUrgentReminderDays(context: Context): Int =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_URGENT_REMINDER_DAYS, DEFAULT_URGENT_REMINDER_DAYS)
            .coerceIn(-1, 5)

    fun setUrgentReminderDays(context: Context, days: Int) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_URGENT_REMINDER_DAYS, days.coerceIn(-1, 5))
            .apply()
    }

    fun isImportProgressEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IMPORT_PROGRESS_ENABLED, true)

    fun setImportProgressEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_IMPORT_PROGRESS_ENABLED, enabled)
            .apply()
    }

    fun recordLastDiagnostic(
        context: Context,
        hasPromotableCharacteristics: Boolean?,
        label: String,
        path: ResolvedIslandPath,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DIAG_HAS_VALUE, hasPromotableCharacteristics != null)
            .putBoolean(KEY_DIAG_PROMOTABLE, hasPromotableCharacteristics == true)
            .putString(KEY_DIAG_LABEL, label)
            .putLong(KEY_DIAG_TIMESTAMP, timestampMs)
            .putString(KEY_DIAG_PATH, path.label)
            .apply()
    }

    fun getLastDiagnostic(context: Context): LastPromotedDiagnostic? {
        val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        val ts = prefs.getLong(KEY_DIAG_TIMESTAMP, 0L)
        if (ts <= 0L) return null
        val hasValue = prefs.getBoolean(KEY_DIAG_HAS_VALUE, false)
        val promotable = if (hasValue) prefs.getBoolean(KEY_DIAG_PROMOTABLE, false) else null
        return LastPromotedDiagnostic(
            hasPromotableCharacteristics = promotable,
            label = prefs.getString(KEY_DIAG_LABEL, "").orEmpty(),
            timestampMs = ts,
            pathLabel = prefs.getString(KEY_DIAG_PATH, "").orEmpty(),
        )
    }
}
