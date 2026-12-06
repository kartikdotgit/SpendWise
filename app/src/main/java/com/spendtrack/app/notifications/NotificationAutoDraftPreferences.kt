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
    private const val KEY_EMAIL_NOTIFICATIONS_ENABLED = "email_notifications_enabled"
    private const val KEY_EMAIL_PREVIEW_MISSING_DETECTED = "email_preview_missing_detected"
    private const val KEY_EMAIL_PREVIEW_MISSING_AT_MS = "email_preview_missing_at_ms"
    private const val KEY_QUICK_ACTIONS_ENABLED = "quick_actions_enabled"
    private const val KEY_PKG_PREFIX = "pkg_enabled_"
    private const val KEY_CUSTOM_ALLOWLIST = "custom_allowlisted_packages"
    private const val KEY_SELF_TRANSFER_NAMES = "self_transfer_names"

    fun isAutoDraftEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_DRAFT_ENABLED, true)

    fun setAutoDraftEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_DRAFT_ENABLED, enabled)
            .apply()
    }

    fun isEmailNotificationsEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EMAIL_NOTIFICATIONS_ENABLED, true)

    fun setEmailNotificationsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EMAIL_NOTIFICATIONS_ENABLED, enabled)
            .apply()
    }

    fun isEmailPreviewMissingDetected(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EMAIL_PREVIEW_MISSING_DETECTED, false)

    fun getEmailPreviewMissingDetectedAtMs(context: Context): Long? {
        val ts = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_EMAIL_PREVIEW_MISSING_AT_MS, 0L)
        return ts.takeIf { it > 0L }
    }

    fun setEmailPreviewMissingDetected(
        context: Context,
        detected: Boolean,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EMAIL_PREVIEW_MISSING_DETECTED, detected)
            .apply {
                if (detected) putLong(KEY_EMAIL_PREVIEW_MISSING_AT_MS, timestampMs)
                else remove(KEY_EMAIL_PREVIEW_MISSING_AT_MS)
            }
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

    fun getCustomAllowlistedPackages(context: Context): Set<String> =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_CUSTOM_ALLOWLIST, emptySet())
            ?.toSet()
            ?: emptySet()

    fun addCustomAllowlistedPackage(context: Context, packageName: String) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return
        val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        val updated = (prefs.getStringSet(KEY_CUSTOM_ALLOWLIST, emptySet()) ?: emptySet()) + cleanPkg
        prefs.edit()
            .putStringSet(KEY_CUSTOM_ALLOWLIST, updated)
            .putBoolean("$KEY_PKG_PREFIX$cleanPkg", true)
            .apply()
    }

    fun removeCustomAllowlistedPackage(context: Context, packageName: String) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return
        val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        val updated = (prefs.getStringSet(KEY_CUSTOM_ALLOWLIST, emptySet()) ?: emptySet()) - cleanPkg
        prefs.edit()
            .putStringSet(KEY_CUSTOM_ALLOWLIST, updated)
            .remove("$KEY_PKG_PREFIX$cleanPkg")
            .apply()
    }

    fun isPackageEnabled(context: Context, packageName: String): Boolean {
        if (!AllowlistedApps.isAllowlisted(context, packageName)) return false
        return context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean("$KEY_PKG_PREFIX$packageName", true)
    }

    fun setPackageEnabled(context: Context, packageName: String, enabled: Boolean) {
        if (!AllowlistedApps.isAllowlisted(context, packageName)) return
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$KEY_PKG_PREFIX$packageName", enabled)
            .apply()
    }

    fun getSelfTransferNamesRaw(context: Context): String =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELF_TRANSFER_NAMES, "")
            .orEmpty()

    fun setSelfTransferNamesRaw(context: Context, rawNames: String) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELF_TRANSFER_NAMES, rawNames.trim())
            .apply()
    }

    fun getSelfTransferNames(context: Context): Set<String> =
        parseSelfTransferNames(getSelfTransferNamesRaw(context))

    fun parseSelfTransferNames(rawNames: String): Set<String> =
        rawNames.split(',', '\n', ';')
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotBlank() }
            .toCollection(LinkedHashSet())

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
