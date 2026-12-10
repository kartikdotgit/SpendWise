package com.spendtrack.app.notifications.island

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.Json

internal data class IslandEngineSelection(
    val enabled: Boolean,
    val mode: IslandEngineMode,
    val revision: Long,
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

    private const val KEY_ENGINE_REVISION = "engine_revision"
    private const val KEY_DIAGNOSTICS = "post_diagnostics"
    private const val MAX_DIAGNOSTICS = 12
    private val diagnosticJson = Json { ignoreUnknownKeys = true }

    const val DEFAULT_INSTANT_TIMEOUT_MS = 15_000L
    const val DEFAULT_URGENT_REMINDER_DAYS = 1

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        val prefs = preferences(context)
        if (prefs.getBoolean(KEY_ENABLED, true) == enabled) return
        prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putLong(KEY_ENGINE_REVISION, prefs.getLong(KEY_ENGINE_REVISION, 0) + 1)
            .remove(KEY_DIAGNOSTICS)
            .apply()
    }

    fun getEngineMode(context: Context): IslandEngineMode = getEngineSelection(context).mode

    @Synchronized
    fun setEngineMode(context: Context, mode: IslandEngineMode) {
        val prefs = preferences(context)
        if (getEngineMode(context) == mode) return
        prefs.edit()
            .putString(KEY_ENGINE_MODE, mode.name)
            .putLong(KEY_ENGINE_REVISION, prefs.getLong(KEY_ENGINE_REVISION, 0) + 1)
            .remove(KEY_DIAGNOSTICS)
            .apply()
    }

    @Synchronized
    internal fun getEngineSelection(context: Context): IslandEngineSelection {
        val prefs = preferences(context)
        val raw = prefs.getString(KEY_ENGINE_MODE, IslandEngineMode.AUTO.name)
        return IslandEngineSelection(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            mode = runCatching { IslandEngineMode.valueOf(raw.orEmpty()) }.getOrDefault(IslandEngineMode.AUTO),
            revision = prefs.getLong(KEY_ENGINE_REVISION, 0),
        )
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

    @Synchronized
    internal fun recordDiagnostic(
        context: Context,
        selection: IslandEngineSelection,
        diagnostic: IslandPostDiagnostics,
    ) {
        val prefs = preferences(context)
        if (prefs.getLong(KEY_ENGINE_REVISION, 0) != selection.revision) return
        val recent = (listOf(diagnostic) + readDiagnostics(prefs)).take(MAX_DIAGNOSTICS)
        prefs.edit().putString(KEY_DIAGNOSTICS, diagnosticJson.encodeToString(recent)).apply()
    }

    @Synchronized
    internal fun completePostCheck(context: Context, attemptId: String, promotedOngoing: Boolean?) {
        val prefs = preferences(context)
        val recent = readDiagnostics(prefs)
        if (recent.none { it.attemptId == attemptId }) return
        val updated = recent.map { diagnostic ->
            if (diagnostic.attemptId == attemptId) {
                diagnostic.copy(promotedOngoing = promotedOngoing, postCheckComplete = true)
            } else {
                diagnostic
            }
        }
        prefs.edit().putString(KEY_DIAGNOSTICS, diagnosticJson.encodeToString(updated)).apply()
    }

    fun observeLastDiagnostic(context: Context): Flow<IslandPostDiagnostics?> = callbackFlow {
        val prefs = preferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_DIAGNOSTICS) trySend(readDiagnostics(prefs).firstOrNull())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(readDiagnostics(prefs).firstOrNull())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    private fun readDiagnostics(prefs: SharedPreferences): List<IslandPostDiagnostics> {
        val saved = prefs.getString(KEY_DIAGNOSTICS, null) ?: return emptyList()
        return runCatching { diagnosticJson.decodeFromString<List<IslandPostDiagnostics>>(saved) }
            .getOrDefault(emptyList())
    }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
}
