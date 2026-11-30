package com.spendtrack.app.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build

enum class AppThemeMode(val label: String, val description: String) {
    LIGHT("Light", "Use a light appearance"),
    DARK("Dark", "Use a dark appearance"),
    SYSTEM("System", "Match your device settings")
}

object ThemePreferences {
    private const val FILE_NAME = "spendtrack_appearance"
    private const val KEY_MODE = "theme_mode"
    private const val KEY_TRUE_BLACK = "true_black"
    private const val KEY_SYNCED_NIGHT_MODE = "synced_night_mode"

    fun mode(context: Context): AppThemeMode = runCatching {
        AppThemeMode.valueOf(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).getString(KEY_MODE, null) ?: "SYSTEM")
    }.getOrDefault(AppThemeMode.SYSTEM)

    fun setMode(context: Context, mode: AppThemeMode) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.name).apply()
    }

    fun isTrueBlackEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).getBoolean(KEY_TRUE_BLACK, false)

    fun setTrueBlackEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_TRUE_BLACK, enabled).apply()
    }

    fun isDarkTheme(context: Context, mode: AppThemeMode = mode(context)): Boolean = when (mode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM ->
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun syncApplicationNightModeIfNeeded(context: Context, mode: AppThemeMode = mode(context)) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        val lastSynced = prefs.getString(KEY_SYNCED_NIGHT_MODE, null)
        if (lastSynced == mode.name) return
        val uiModeManager = context.getSystemService(UiModeManager::class.java) ?: return
        val nightMode = when (mode) {
            AppThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            AppThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            AppThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        }
        runCatching {
            uiModeManager.setApplicationNightMode(nightMode)
            prefs.edit().putString(KEY_SYNCED_NIGHT_MODE, mode.name).apply()
        }
    }
}
