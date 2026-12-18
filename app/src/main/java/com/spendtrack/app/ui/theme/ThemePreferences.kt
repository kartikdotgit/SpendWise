package com.spendtrack.app.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.fixedNavBarDestinationRoutes
import com.spendtrack.app.ui.normalizeNavBarDestinationRoutes
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.topLevelDestinations

enum class AppThemeMode(val label: String, val description: String) {
    LIGHT("Light", "Use a light appearance"),
    DARK("Dark", "Use a dark appearance"),
    SYSTEM("System", "Match your device settings")
}

object ThemePreferences {
    internal const val FILE_NAME = "spendtrack_appearance"
    private const val KEY_MODE = "theme_mode"
    private const val KEY_TRUE_BLACK = "true_black"
    private const val KEY_SYNCED_NIGHT_MODE = "synced_night_mode"
    internal const val KEY_NAV_BAR_STYLE = "nav_bar_style"
    internal const val KEY_NAV_BAR_ITEMS = "nav_bar_items"

    internal fun parseMode(raw: String?): AppThemeMode = runCatching {
        AppThemeMode.valueOf(raw ?: AppThemeMode.SYSTEM.name)
    }.getOrDefault(AppThemeMode.SYSTEM)

    /**
     * Non-destructively normalises any legacy navigation bar style preference to the permanent
     * floating pill navigation bar without modifying unrelated preferences.
     */
    internal fun normalizeNavBarStyleToFloatingPill(@Suppress("UNUSED_PARAMETER") raw: String?): Boolean = true

    /**
     * Non-destructively normalises any legacy custom tab configuration to the fixed
     * Home, Spending, and Ledger arrangement.
     */
    internal fun parseNavBarDestinationIds(serialized: String?): List<String> {
        if (serialized.isNullOrBlank()) return fixedNavBarDestinationRoutes
        return normalizeNavBarDestinationRoutes(serialized.split(","))
    }

    fun mode(context: Context): AppThemeMode =
        mode(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    internal fun mode(prefs: SharedPreferences): AppThemeMode =
        parseMode(prefs.getString(KEY_MODE, null))

    fun setMode(context: Context, mode: AppThemeMode) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.name).apply()
    }

    fun isTrueBlackEnabled(context: Context): Boolean =
        isTrueBlackEnabled(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    internal fun isTrueBlackEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_TRUE_BLACK, false)

    fun setTrueBlackEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_TRUE_BLACK, enabled).apply()
    }

    fun isFloatingPillNavigationActive(context: Context): Boolean =
        isFloatingPillNavigationActive(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    internal fun isFloatingPillNavigationActive(prefs: SharedPreferences): Boolean =
        normalizeNavBarStyleToFloatingPill(prefs.getString(KEY_NAV_BAR_STYLE, null))

    fun navBarDestinationIds(context: Context): List<String> =
        navBarDestinationIds(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    internal fun navBarDestinationIds(prefs: SharedPreferences): List<String> =
        parseNavBarDestinationIds(prefs.getString(KEY_NAV_BAR_ITEMS, null))

    fun navBarDestinations(context: Context): List<TopLevelDestination> =
        resolveNavBarDestinations(navBarDestinationIds(context))

    internal fun navBarDestinations(prefs: SharedPreferences): List<TopLevelDestination> =
        if (navBarDestinationIds(prefs) == fixedNavBarDestinationRoutes) {
            topLevelDestinations
        } else {
            resolveNavBarDestinations(navBarDestinationIds(prefs))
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
