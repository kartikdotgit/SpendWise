package com.spendtrack.app.notifications.island

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.core.os.BundleCompat
import com.spendtrack.app.R
import io.github.d4viddf.hyperisland_kit.HyperAction
import io.github.d4viddf.hyperisland_kit.HyperIslandNotification
import io.github.d4viddf.hyperisland_kit.HyperPicture
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoLeft
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoRight
import io.github.d4viddf.hyperisland_kit.models.PicInfo
import io.github.d4viddf.hyperisland_kit.models.TextInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class IslandButtonSpec(
    val key: String,
    val label: String,
    val pendingIntent: PendingIntent,
    val isBroadcastAction: Boolean,
    val isPrimary: Boolean = false,
)

internal data class HyperOsIslandSpec(
    val businessKey: String,
    val ticker: String,
    val baseTitle: String,
    val baseContent: String,
    val baseSubTitle: String? = null,
    val pillTitle: String,
    val pillSubtitle: String? = null,
    @DrawableRes val smallIconRes: Int = R.drawable.ic_notif_rupee,
    val highlightColorHex: String? = null,
    val enableFloat: Boolean = false,
    val reopen: Boolean = false,
    val isOngoing: Boolean = false,
    val timeoutMs: Long? = null,
    val progressPercent: Int? = null,
    val buttons: List<IslandButtonSpec> = emptyList(),
)

internal object HyperOsFocusPayload {
    const val PICTURE_PREFIX = "miui.focus.pic_"
    const val ACTION_PREFIX = "miui.focus.action_"
    private val resourceFields = setOf(
        "pic", "picDark", "picFunction", "aodPic", "tickerPic", "tickerPicDark",
        "action", "actions", "actionIcon", "actionIconDark",
    )

    fun timeoutMinutes(timeoutMs: Long?): Long? = timeoutMs?.takeIf { it > 0 }?.let {
        (it - 1) / 60_000 + 1
    }

    fun withReopenValue(toolkitJson: String, reopen: Boolean): JsonObject {
        val payload = Json.parseToJsonElement(toolkitJson) as? JsonObject
            ?: error("Expected a Focus JSON object")
        val param = payload["param_v2"] as? JsonObject ?: error("Missing param_v2")
        val correctedParam = JsonObject(param + ("reopen" to JsonPrimitive(if (reopen) "reopen" else "close")))
        return JsonObject(payload + ("param_v2" to correctedParam))
    }

    fun missingResources(payload: JsonObject, pictures: Set<String>, actions: Set<String>): Set<String> = buildSet {
        fun visit(element: JsonElement, field: String? = null) {
            when (element) {
                is JsonObject -> element.forEach { (key, value) -> visit(value, key) }
                is JsonArray -> element.forEach { visit(it, field) }
                is JsonPrimitive -> if (element.isString && field in resourceFields) {
                    val key = element.content
                    if (key.startsWith(PICTURE_PREFIX) && key !in pictures ||
                        key.startsWith(ACTION_PREFIX) && key !in actions
                    ) add(key)
                }
            }
        }
        visit(payload)
    }
}

/**
 * Thin internal adapter isolating `io.github.d4viddf:hyperisland_kit` behind structured templates only.
 * Never emits `miui.focus.rv` / custom RemoteViews, and never attaches MIUI extras on non-Xiaomi devices.
 */
internal object HyperOsIslandAdapter {

    private const val PIC_KEY_MAIN = "spendwise_main"
    private const val MAX_FOCUS_PARAM_BYTES = 3072
    private const val PICTURES_EXTRA = "miui.focus.pics"
    private const val ACTIONS_EXTRA = "miui.focus.actions"
    private const val PARAM_EXTRA = "miui.focus.param"
    private const val TAG = "SpendWiseFocus"

    fun attach(
        context: Context,
        extrasTarget: Bundle,
        spec: HyperOsIslandSpec,
        status: IslandCapabilityStatus,
    ): HyperOsAttachmentResult {
        if (!status.isHyperOs && !status.isXiaomiBrand) {
            return HyperOsAttachmentResult(failure = "HyperOS Focus is unavailable on this device")
        }
        val result = runCatching { buildAttachment(context, spec, extrasTarget, compact = false) }
            .getOrElse { HyperOsAttachmentResult(failure = "Focus payload build failed (${it.javaClass.simpleName})") }
        val details = "notification_focus_protocol=${status.hyperOsFocusProtocol} " +
            "canShowFocus=${status.hasHyperOsFocusPermission} attached=${result.attached} " +
            "bytes=${result.paramJsonBytes} pictures=${result.pictureCount} actions=${result.actionCount}"
        if (result.failure == null) Log.d(TAG, details) else Log.w(TAG, "$details ${result.failure}")
        return result
    }

    private fun buildAttachment(
        context: Context,
        spec: HyperOsIslandSpec,
        extrasTarget: Bundle,
        compact: Boolean,
    ): HyperOsAttachmentResult {
        val builder = buildStructuredNotification(context, spec, compactForByteLimit = compact)
        val rawJson = builder.buildJsonParam()
        if (rawJson.isBlank()) return HyperOsAttachmentResult(failure = "Focus payload is empty")
        val payload = runCatching { HyperOsFocusPayload.withReopenValue(rawJson, spec.reopen) }
            .getOrElse { return HyperOsAttachmentResult(failure = "Focus payload is missing valid param_v2 JSON") }
        val jsonParam = payload.toString()
        val size = jsonParam.toByteArray(Charsets.UTF_8).size
        if (size > MAX_FOCUS_PARAM_BYTES) {
            return if (compact) {
                HyperOsAttachmentResult(paramJsonBytes = size, failure = "Focus payload exceeds the app size limit")
            } else {
                buildAttachment(context, spec, extrasTarget, compact = true)
            }
        }

        val resources = builder.buildResourceBundle().takeUnless { it.isEmpty }
            ?: buildFallbackResourceBundle(context, spec, compact)
        val pictureBundle = resources.getBundle(PICTURES_EXTRA)
        val actionBundle = resources.getBundle(ACTIONS_EXTRA)
        val pictures = pictureBundle?.keySet()?.filterTo(mutableSetOf()) {
            BundleCompat.getParcelable(pictureBundle, it, Icon::class.java) != null
        }.orEmpty()
        val actions = actionBundle?.keySet()?.filterTo(mutableSetOf()) {
            BundleCompat.getParcelable(actionBundle, it, Notification.Action::class.java) != null
        }.orEmpty()
        val missing = HyperOsFocusPayload.missingResources(payload, pictures, actions) +
            (setOf("${HyperOsFocusPayload.PICTURE_PREFIX}$PIC_KEY_MAIN") - pictures)
        val result = HyperOsAttachmentResult(paramJsonBytes = size, pictureCount = pictures.size, actionCount = actions.size)
        if (missing.isNotEmpty()) return result.copy(failure = "Focus payload has ${missing.size} unresolved resource reference(s)")

        val attachment = Bundle(resources).apply { putString(PARAM_EXTRA, jsonParam) }
        extrasTarget.putAll(attachment)
        return result.copy(attached = true)
    }

    private fun buildStructuredNotification(
        context: Context,
        spec: HyperOsIslandSpec,
        compactForByteLimit: Boolean,
    ): HyperIslandNotification {
        val safeTitle = spec.baseTitle.take(if (compactForByteLimit) 36 else 64)
        val safeContent = spec.baseContent.take(if (compactForByteLimit) 48 else 96)
        val safeSubTitle = spec.baseSubTitle?.take(if (compactForByteLimit) 24 else 40)
        val safePillTitle = spec.pillTitle.take(if (compactForByteLimit) 16 else 24)
        val safePillSub = if (compactForByteLimit) null else spec.pillSubtitle?.take(28)

        val builder = HyperIslandNotification.Builder(
            context = context,
            businessName = spec.businessKey,
            ticker = spec.ticker.take(40),
        )
            .setEnableFloat(spec.enableFloat)
            .setShowNotification(true)
            .setReopen(spec.reopen)
            .setIslandFirstFloat(spec.enableFloat)
            .setIslandConfig(
                priority = if (spec.enableFloat) 2 else 1,
                timeout = spec.timeoutMs?.div(1000L)?.toInt()?.takeIf { it > 0 },
                dismissible = !spec.isOngoing,
                highlightColor = spec.highlightColorHex,
            )
            .addPicture(HyperPicture(PIC_KEY_MAIN, context, spec.smallIconRes))

        HyperOsFocusPayload.timeoutMinutes(spec.timeoutMs)?.let(builder::setTimeout)

        val orderedButtons = if (compactForByteLimit) {
            spec.buttons.take(2)
        } else {
            spec.buttons.take(3)
        }.sortedBy { it.isPrimary }
        val actionList = orderedButtons.map { button ->
            val intentType = if (button.isBroadcastAction) 2 else 1
            HyperAction(
                key = button.key,
                title = button.label,
                pendingIntent = button.pendingIntent,
                actionIntentType = intentType,
                bgColor = if (button.isPrimary) "#1E6F50" else "#E6EBE8",
                bgColorDark = if (button.isPrimary) "#2B8A66" else "#262B28",
                titleColor = if (button.isPrimary) "#FFFFFF" else "#1C1F1D",
                titleColorDark = if (button.isPrimary) "#FFFFFF" else "#E3E8E5",
            )
        }

        val progress = spec.progressPercent?.coerceIn(0, 100)
        if (progress != null) {
            actionList.forEach { builder.addAction(it) }
            builder
                .setBaseInfo(
                    title = safeTitle,
                    content = safeContent,
                    subTitle = safeSubTitle,
                    pictureKey = PIC_KEY_MAIN,
                )
                .setProgressBar(
                    progress = progress,
                    color = "#1E6F50",
                    colorEnd = "#4CAF50",
                )
                .setSmallIslandCircularProgress(
                    pictureKey = PIC_KEY_MAIN,
                    progress = progress,
                    color = "#4CAF50",
                    colorUnReach = "#33FFFFFF",
                )
                .setBigIslandInfo(
                    left = ImageTextInfoLeft(
                        type = 1,
                        picInfo = PicInfo(type = 1, pic = PIC_KEY_MAIN),
                        textInfo = TextInfo(title = safePillTitle, content = safePillSub),
                    ),
                )
        } else {
            actionList.forEach { builder.addHiddenAction(it) }
            builder
                .setBaseInfo(
                    title = safeTitle,
                    content = safeContent,
                    subTitle = safeSubTitle,
                    pictureKey = PIC_KEY_MAIN,
                )
                .setSmallIsland(PIC_KEY_MAIN)
                .setBigIslandInfo(
                    left = ImageTextInfoLeft(
                        type = 1,
                        picInfo = PicInfo(type = 1, pic = PIC_KEY_MAIN),
                        textInfo = TextInfo(
                            title = safePillTitle,
                            content = safePillSub,
                            showHighlightColor = true,
                        ),
                    ),
                    right = safeSubTitle?.let { sub ->
                        ImageTextInfoRight(
                            type = 2,
                            textInfo = TextInfo(title = sub),
                        )
                    },
                )
            if (actionList.isNotEmpty()) {
                builder.setTextButtons(*actionList.toTypedArray())
            }
        }

        return builder
    }

    private fun buildFallbackResourceBundle(
        context: Context,
        spec: HyperOsIslandSpec,
        compact: Boolean,
    ): Bundle {
        val picsBundle = Bundle().apply {
            putParcelable(
                "${HyperOsFocusPayload.PICTURE_PREFIX}$PIC_KEY_MAIN",
                Icon.createWithResource(context, spec.smallIconRes),
            )
        }
        val actionsBundle = Bundle().apply {
            val transparentIcon = Icon.createWithResource(context, spec.smallIconRes)
            spec.buttons.take(if (compact) 2 else 3).forEach { button ->
                val action = Notification.Action.Builder(
                    transparentIcon,
                    button.label,
                    button.pendingIntent,
                ).build()
                putParcelable("${HyperOsFocusPayload.ACTION_PREFIX}${button.key}", action)
            }
        }
        return Bundle().apply {
            putBundle(PICTURES_EXTRA, picsBundle)
            putBundle(ACTIONS_EXTRA, actionsBundle)
        }
    }
}
