package com.spendtrack.app.notifications

import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * Local-only preferences and OS capability checks for Notification Auto-Draft.
 */
object NotificationAutoDraftPreferences {
    private const val FILE_NAME = "spendtrack_notification_auto_draft"
    private const val KEY_AUTO_DRAFT_ENABLED = "auto_draft_enabled"
    private const val KEY_QUICK_ACTIONS_ENABLED = "quick_actions_enabled"
    private const val KEY_PKG_PREFIX = "pkg_enabled_"

    fun isAutoDraftEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_DRAFT_ENABLED, true)

    fun setAutoDraftEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_DRAFT_ENABLED, enabled)
            .apply()
    }

    fun isQuickActionNotificationsEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_QUICK_ACTIONS_ENABLED, true)

    fun setQuickActionNotificationsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_QUICK_ACTIONS_ENABLED, enabled)
            .apply()
    }

    fun shouldPostQuickActionNotification(context: Context): Boolean =
        isAutoDraftEnabled(context) && isQuickActionNotificationsEnabled(context)

    fun isPackageEnabled(context: Context, packageName: String): Boolean {
        if (!AllowlistedApps.isAllowlisted(packageName)) return false
        return context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean("$KEY_PKG_PREFIX$packageName", true)
    }

    fun setPackageEnabled(context: Context, packageName: String, enabled: Boolean) {
        if (!AllowlistedApps.isAllowlisted(packageName)) return
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$KEY_PKG_PREFIX$packageName", enabled)
            .apply()
    }

    fun isNotificationAccessGranted(context: Context): Boolean {
        val enabledPackages = runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context)
        }.getOrDefault(emptySet())
        if (enabledPackages.contains(context.packageName)) return true

        val flatComponent = ComponentName(context, SpendWiseNotificationListenerService::class.java).flattenToString()
        val rawListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        return rawListeners.split(':').any { it.equals(flatComponent, ignoreCase = true) || it.startsWith("${context.packageName}/") }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        BatteryOptimizationChecker.isIgnoringBatteryOptimizations(context.packageName) { pkg ->
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(pkg) == true
        }
}

object BatteryOptimizationChecker {
    fun isIgnoringBatteryOptimizations(
        packageName: String,
        systemCheck: (String) -> Boolean
    ): Boolean = runCatching { systemCheck(packageName) }.getOrDefault(false)
}
