package com.spendtrack.app.notifications.island

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.content.getSystemService
import io.github.d4viddf.hyperisland_kit.HyperIslandNotification
import kotlinx.serialization.Serializable

@Serializable
enum class IslandEngineMode(val label: String, val description: String) {
    AUTO(
        label = "Auto (Recommended)",
        description = "Uses Android 16+ Live Updates when permitted, or HyperOS Focus on Xiaomi/HyperOS.",
    ),
    FORCE_HYPEROS_FOCUS(
        label = "Force HyperOS Focus",
        description = "Always attaches miui.focus.param templates on Xiaomi/HyperOS alongside standard notifications.",
    ),
    LIVE_UPDATES_ONLY(
        label = "Android Live Updates Only",
        description = "Uses standard Android 16+ Promoted Ongoing APIs without Xiaomi miui.focus extras.",
    ),
}

@Serializable
enum class ResolvedIslandPath(val label: String) {
    ANDROID_LIVE_UPDATES("Android 16+ Live Updates"),
    HYPEROS_FOCUS("HyperOS Hyper Island (Focus)"),
    STANDARD_FALLBACK("Standard Notification"),
}

data class IslandCapabilityStatus(
    val sdkInt: Int,
    val supportsAndroidLiveUpdates: Boolean,
    val canPostPromotedNotifications: Boolean,
    val isXiaomiBrand: Boolean,
    val hyperOsVersionName: String?,
    val hyperOsVersionCode: Int?,
    val hyperOsIncremental: String?,
    val isHyperOs: Boolean,
    val isHyperOsBridgeLikely: Boolean,
    val hasHyperOsFocusPermission: Boolean,
    val isHyperOsIslandFeatureEnabled: Boolean,
    val hyperIslandKitSupported: Boolean,
    val sdkIntFull: Int? = null,
    val hyperOsFocusProtocol: Int? = null,
)

/**
 * Pure-Kotlin routing policy so device capability decisions can be unit-tested on the JVM.
 */
object IslandRoutingPolicy {

    private val versionRegex = Regex("""(?:OS)?(\d+)\.(\d+)\.(\d+)""")

    /**
     * Returns true when HyperOS is expected to bridge standard Android 16 Live Updates natively
     * into Hyper Island (HyperOS 3.0.300+ / 3.1+ / 4.x on Android 16+).
     */
    fun isHyperOsNativeLiveUpdateBridge(
        sdkInt: Int,
        hyperOsVersionCode: Int?,
        hyperOsIncremental: String?,
    ): Boolean {
        if (sdkInt < 36) return false
        val parsed = hyperOsIncremental?.let { versionRegex.find(it) }
        if (parsed != null) {
            val major = parsed.groupValues[1].toIntOrNull() ?: 0
            val minor = parsed.groupValues[2].toIntOrNull() ?: 0
            val patch = parsed.groupValues[3].toIntOrNull() ?: 0
            return major > 3 || (major == 3 && (minor >= 1 || patch >= 300))
        }
        return (hyperOsVersionCode ?: 0) >= 4
    }

    fun resolvePath(
        isEnabled: Boolean,
        mode: IslandEngineMode,
        status: IslandCapabilityStatus,
    ): ResolvedIslandPath {
        if (!isEnabled) return ResolvedIslandPath.STANDARD_FALLBACK
        return when (mode) {
            IslandEngineMode.LIVE_UPDATES_ONLY -> {
                if (status.supportsAndroidLiveUpdates && status.canPostPromotedNotifications) {
                    ResolvedIslandPath.ANDROID_LIVE_UPDATES
                } else {
                    ResolvedIslandPath.STANDARD_FALLBACK
                }
            }
            IslandEngineMode.FORCE_HYPEROS_FOCUS -> {
                if (status.isHyperOs || status.isXiaomiBrand) {
                    ResolvedIslandPath.HYPEROS_FOCUS
                } else {
                    ResolvedIslandPath.STANDARD_FALLBACK
                }
            }
            IslandEngineMode.AUTO -> {
                val hasHyperOsFocus = status.isHyperOs &&
                    (status.hyperIslandKitSupported || status.hasHyperOsFocusPermission || status.isHyperOsIslandFeatureEnabled)
                when {
                    status.supportsAndroidLiveUpdates &&
                        status.canPostPromotedNotifications &&
                        (!status.isHyperOs || status.isHyperOsBridgeLikely) ->
                        ResolvedIslandPath.ANDROID_LIVE_UPDATES
                    hasHyperOsFocus ->
                        ResolvedIslandPath.HYPEROS_FOCUS
                    status.supportsAndroidLiveUpdates && status.canPostPromotedNotifications ->
                        ResolvedIslandPath.ANDROID_LIVE_UPDATES
                    status.isHyperOs ->
                        ResolvedIslandPath.HYPEROS_FOCUS
                    else ->
                        ResolvedIslandPath.STANDARD_FALLBACK
                }
            }
        }
    }

    internal fun resolveAfterAndroidCheck(
        mode: IslandEngineMode,
        initialPath: ResolvedIslandPath,
        isHyperOs: Boolean,
        androidFailure: String?,
    ): ResolvedIslandPath = when {
        initialPath != ResolvedIslandPath.ANDROID_LIVE_UPDATES || androidFailure == null -> initialPath
        mode == IslandEngineMode.AUTO && isHyperOs -> ResolvedIslandPath.HYPEROS_FOCUS
        else -> ResolvedIslandPath.STANDARD_FALLBACK
    }
}

object IslandCapabilities {

    fun detect(context: Context): IslandCapabilityStatus {
        val sdkInt = Build.VERSION.SDK_INT
        val canPostPromoted = if (Build.VERSION.SDK_INT >= 36) {
            canPostPromotedSafe(context)
        } else {
            false
        }

        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val isXiaomiBrand = manufacturer in setOf("xiaomi", "redmi", "poco") ||
            brand in setOf("xiaomi", "redmi", "poco")

        val osName = if (isXiaomiBrand) getSystemProperty("ro.mi.os.version.name") else null
        val osCode = if (isXiaomiBrand) getSystemProperty("ro.mi.os.version.code")?.toIntOrNull() else null
        val osIncremental = if (isXiaomiBrand) getSystemProperty("ro.mi.os.version.incremental") else null
        val isHyperOs = isXiaomiBrand && (!osName.isNullOrBlank() || osCode != null)

        val hasFocusPerm = if (isHyperOs) hasFocusNotificationPermission(context) else false
        val featureIsland = if (isHyperOs) getBooleanSystemProperty("persist.sys.feature.island", false) else false
        val kitSupported = if (isXiaomiBrand) {
            runCatching { HyperIslandNotification.isSupported(context) }.getOrDefault(false)
        } else {
            false
        }
        val focusProtocol = if (isXiaomiBrand) {
            runCatching {
                Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
            }.getOrNull()
        } else {
            null
        }

        return IslandCapabilityStatus(
            sdkInt = sdkInt,
            supportsAndroidLiveUpdates = sdkInt >= 36,
            canPostPromotedNotifications = canPostPromoted,
            isXiaomiBrand = isXiaomiBrand,
            hyperOsVersionName = osName,
            hyperOsVersionCode = osCode,
            hyperOsIncremental = osIncremental,
            isHyperOs = isHyperOs,
            isHyperOsBridgeLikely = isHyperOs && IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(
                sdkInt = sdkInt,
                hyperOsVersionCode = osCode,
                hyperOsIncremental = osIncremental,
            ),
            hasHyperOsFocusPermission = hasFocusPerm,
            isHyperOsIslandFeatureEnabled = featureIsland,
            hyperIslandKitSupported = kitSupported,
            sdkIntFull = if (Build.VERSION.SDK_INT >= 36) Build.VERSION.SDK_INT_FULL else null,
            hyperOsFocusProtocol = focusProtocol,
        )
    }

    @RequiresApi(36)
    private fun canPostPromotedSafe(context: Context): Boolean = runCatching {
        val manager = context.getSystemService<NotificationManager>() ?: return false
        manager.canPostPromotedNotifications()
    }.getOrDefault(false)

    private fun hasFocusNotificationPermission(context: Context): Boolean = runCatching {
        val extras = Bundle().apply { putString("package", context.packageName) }
        val result = context.contentResolver.call(
            Uri.parse("content://miui.statusbar.notification.public"),
            "canShowFocus",
            null,
            extras,
        )
        result?.getBoolean("canShowFocus", false) ?: false
    }.getOrDefault(false)

    @SuppressLint("PrivateApi")
    private fun getSystemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java, String::class.java)
        (method.invoke(null, key, "") as? String)?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    @SuppressLint("PrivateApi")
    private fun getBooleanSystemProperty(key: String, defaultValue: Boolean): Boolean = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
        (method.invoke(null, key, defaultValue) as? Boolean) ?: defaultValue
    }.getOrDefault(defaultValue)

    fun openPromotionSettings(context: Context) {
        val pm = context.packageManager
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= 36) {
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    },
                )
            }
            add(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                },
            )
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ),
            )
        }
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val canResolve = runCatching { intent.resolveActivity(pm) != null }.getOrDefault(false)
            if (canResolve && runCatching { context.startActivity(intent) }.isSuccess) {
                return
            }
        }
    }

    fun openChannelSettings(context: Context, channelId: String) {
        IslandNotificationChannels.ensureChannels(context)
        val manager = context.getSystemService<NotificationManager>()
        if (manager?.getNotificationChannel(channelId) == null) {
            openAppNotificationSettings(context)
            return
        }
        val channelSettings = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(channelSettings) }.isSuccess) return
        openAppNotificationSettings(context)
    }

    private fun openAppNotificationSettings(context: Context) {
        val pm = context.packageManager
        val primary = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolvePrimary = runCatching { primary.resolveActivity(pm) != null }.getOrDefault(false)
        if (canResolvePrimary && runCatching { context.startActivity(primary) }.isSuccess) {
            return
        }
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(fallback) }
    }
}
