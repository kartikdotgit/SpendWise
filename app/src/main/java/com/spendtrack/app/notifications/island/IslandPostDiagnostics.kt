package com.spendtrack.app.notifications.island

import androidx.annotation.ChecksSdkIntAtLeast
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val REQUEST_PROMOTED_ONGOING_EXTRA = "android.requestPromotedOngoing"
private const val ANDROID_16_1 = 3_600_001

@ChecksSdkIntAtLeast(api = ANDROID_16_1, lambda = 5)
internal fun writePromotionRequest(
    sdkInt: Int,
    sdkIntFull: Int,
    path: ResolvedIslandPath,
    ongoing: Boolean,
    putBoolean: (String, Boolean) -> Unit,
    requestUsingFramework: () -> Unit,
): Boolean {
    if (sdkInt < 36 || path != ResolvedIslandPath.ANDROID_LIVE_UPDATES || !ongoing) return false
    putBoolean(REQUEST_PROMOTED_ONGOING_EXTRA, true)
    if (sdkIntFull >= ANDROID_16_1) requestUsingFramework()
    return true
}

@Serializable
data class IslandNotificationInspection(
    val hasPromotableCharacteristics: Boolean?,
    val ongoing: Boolean,
    val promotionRequested: Boolean,
    val autoCancel: Boolean,
    val hasTitle: Boolean,
    val style: String,
    val hasSupportedStyle: Boolean,
    val colorized: Boolean,
    val groupSummary: Boolean,
    val customViews: Boolean,
    val shortCriticalTextLength: Int?,
    val actionCount: Int,
) {
    internal fun promotionFailure(): String? {
        if (hasPromotableCharacteristics == true) return null
        return when {
            !ongoing -> "Ongoing flag missing"
            !promotionRequested -> "Promotion request missing"
            !hasTitle -> "Title missing"
            !hasSupportedStyle -> "Unsupported notification style"
            colorized -> "Notification is colorized"
            groupSummary -> "Notification is a group summary"
            customViews -> "Notification has custom views"
            hasPromotableCharacteristics == null -> "Android eligibility check unavailable"
            else -> "Android rejected the notification characteristics"
        }
    }
}

@Serializable
data class IslandChannelInspection(
    val id: String,
    val importance: Int?,
    val groupBlocked: Boolean,
    val appNotificationsEnabled: Boolean,
) {
    internal fun promotionFailure(): String? = when {
        !appNotificationsEnabled -> "App notifications are disabled"
        importance == null -> "Notification channel missing"
        groupBlocked -> "Notification channel group is blocked"
        importance == 0 -> "Notification channel is blocked"
        importance <= 1 -> "Notification channel has minimum importance"
        else -> null
    }
}

@Serializable
data class HyperOsAttachmentResult(
    val attached: Boolean = false,
    val paramJsonBytes: Int = 0,
    val pictureCount: Int = 0,
    val actionCount: Int = 0,
    val failure: String? = null,
)

@Serializable
data class IslandPostDiagnostics(
    val attemptId: String,
    val notificationId: Int,
    val label: String,
    val timestampMs: Long,
    val engineMode: IslandEngineMode,
    val attemptedPath: ResolvedIslandPath,
    val postedPath: ResolvedIslandPath? = null,
    val sdkInt: Int,
    @SerialName("sdk_full")
    val sdkIntFull: Int?,
    val canPostPromotedNotifications: Boolean,
    val hyperOsVersion: String?,
    val hyperOsFocusProtocol: Int?,
    val hasHyperOsFocusPermission: Boolean,
    val channel: IslandChannelInspection? = null,
    val attemptedNotification: IslandNotificationInspection? = null,
    val fallbackNotification: IslandNotificationInspection? = null,
    val androidFailure: String? = null,
    val routingReason: String? = null,
    val focusPayload: HyperOsAttachmentResult? = null,
    val postFailure: String? = null,
    @SerialName("post_FLAG_PROMOTED_ONGOING")
    val promotedOngoing: Boolean? = null,
    val postCheckComplete: Boolean = true,
) {
    val reason: String?
        get() = postFailure ?: focusPayload?.failure ?: androidFailure ?: routingReason ?: channel?.promotionFailure() ?: when {
            postedPath == ResolvedIslandPath.ANDROID_LIVE_UPDATES && promotedOngoing == false ->
                "Android posted without promotion"
            postedPath == ResolvedIslandPath.HYPEROS_FOCUS && !hasHyperOsFocusPermission ->
                "HyperOS Focus permission was unavailable"
            else -> null
        }

    val statusLabel: String
        get() = when (postedPath) {
            null -> "Not posted"
            ResolvedIslandPath.ANDROID_LIVE_UPDATES -> when {
                promotedOngoing == true -> "Android promotion observed"
                promotedOngoing == false -> "Posted as a standard notification"
                !postCheckComplete && System.currentTimeMillis() - timestampMs < 2_000 -> "Checking Android promotion…"
                else -> "Android promotion could not be observed"
            }
            ResolvedIslandPath.HYPEROS_FOCUS -> "Submitted with Focus payload"
            ResolvedIslandPath.STANDARD_FALLBACK -> "Posted as a standard notification"
        }

    fun debugSummary(): String = debugJson.encodeToString(this)

    companion object {
        private val debugJson = Json {
            prettyPrint = true
            encodeDefaults = true
        }
    }
}
