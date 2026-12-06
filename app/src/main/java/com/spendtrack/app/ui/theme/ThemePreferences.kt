package com.spendtrack.app.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.defaultNavBarDestinationRoutes
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.sanitizeNavBarDestinationRoutes

enum class AppThemeMode(val label: String, val description: String) {
    LIGHT("Light", "Use a light appearance"),
    DARK("Dark", "Use a dark appearance"),
    SYSTEM("System", "Match your device settings")
}

enum class AppNavBarStyle(val label: String, val description: String) {
    FLOATING_PILL("Floating pill", "Compact floating pill with side action button"),
    MATERIAL("Material bar", "Docked Material 3 navigation bar with labels")
}

object ThemePreferences {
    private const val FILE_NAME = "spendtrack_appearance"
    private const val KEY_MODE = "theme_mode"
    private const val KEY_TRUE_BLACK = "true_black"
    private const val KEY_SYNCED_NIGHT_MODE = "synced_night_mode"
    private const val KEY_NAV_BAR_STYLE = "nav_bar_style"
    private const val KEY_NAV_BAR_ITEMS = "nav_bar_items"

    internal fun parseMode(raw: String?): AppThemeMode = runCatching {
        AppThemeMode.valueOf(raw ?: AppThemeMode.SYSTEM.name)
    }.getOrDefault(AppThemeMode.SYSTEM)

    internal fun parseNavBarStyle(raw: String?): AppNavBarStyle = runCatching {
        AppNavBarStyle.valueOf(raw ?: AppNavBarStyle.FLOATING_PILL.name)
    }.getOrDefault(AppNavBarStyle.FLOATING_PILL)

    internal fun parseNavBarDestinationIds(serialized: String?): List<String> {
        if (serialized.isNullOrBlank()) return defaultNavBarDestinationRoutes
        return sanitizeNavBarDestinationRoutes(serialized.split(","))
    }

    internal fun serializeNavBarDestinationIds(ids: List<String>): String =
        sanitizeNavBarDestinationRoutes(ids).joinToString(",")

    fun mode(context: Context): AppThemeMode = parseMode(
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).getString(KEY_MODE, null)
    )

    fun setMode(context: Context, mode: AppThemeMode) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.name).apply()
    }

    fun isTrueBlackEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).getBoolean(KEY_TRUE_BLACK, false)

    fun setTrueBlackEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_TRUE_BLACK, enabled).apply()
    }

    fun navBarStyle(context: Context): AppNavBarStyle = parseNavBarStyle(
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).getString(KEY_NAV_BAR_STYLE, null)
    )

    fun setNavBarStyle(context: Context, style: AppNavBarStyle) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit().putString(KEY_NAV_BAR_STYLE, style.name).apply()
    }

    fun navBarDestinationIds(context: Context): List<String> = parseNavBarDestinationIds(
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).getString(KEY_NAV_BAR_ITEMS, null)
    )

    fun navBarDestinations(context: Context): List<TopLevelDestination> =
        resolveNavBarDestinations(navBarDestinationIds(context))

    fun setNavBarDestinationIds(context: Context, ids: List<String>) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_NAV_BAR_ITEMS, serializeNavBarDestinationIds(ids))
            .apply()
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
