package com.spendtrack.app.notifications.island

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import androidx.annotation.DrawableRes
import com.spendtrack.app.R
import io.github.d4viddf.hyperisland_kit.HyperAction
import io.github.d4viddf.hyperisland_kit.HyperIslandNotification
import io.github.d4viddf.hyperisland_kit.HyperPicture
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoLeft
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoRight
import io.github.d4viddf.hyperisland_kit.models.PicInfo
import io.github.d4viddf.hyperisland_kit.models.TextInfo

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

internal data class HyperOsAttachmentResult(
    val attached: Boolean,
    val paramJsonBytes: Int = 0,
)

/**
 * Thin internal adapter isolating `io.github.d4viddf:hyperisland_kit` behind structured templates only.
 * Never emits `miui.focus.rv` / custom RemoteViews, and never attaches MIUI extras on non-Xiaomi devices.
 */
internal object HyperOsIslandAdapter {

    private const val PIC_KEY_MAIN = "spendwise_main"
    private const val MAX_FOCUS_PARAM_BYTES = 3072

    fun attachIfEligible(
        context: Context,
        extrasTarget: Bundle,
        spec: HyperOsIslandSpec,
        status: IslandCapabilityStatus,
        resolvedPath: ResolvedIslandPath,
    ): HyperOsAttachmentResult {
        if (resolvedPath != ResolvedIslandPath.HYPEROS_FOCUS) {
            return HyperOsAttachmentResult(attached = false)
        }
        if (!status.isHyperOs && !status.isXiaomiBrand) {
            return HyperOsAttachmentResult(attached = false)
        }
        return runCatching {
            var compact = false
            var builder = buildStructuredNotification(context, spec, compactForByteLimit = compact)
            var jsonParam = builder.buildJsonParam()
            if (jsonParam.toByteArray(Charsets.UTF_8).size > MAX_FOCUS_PARAM_BYTES) {
                compact = true
                builder = buildStructuredNotification(context, spec, compactForByteLimit = compact)
                jsonParam = builder.buildJsonParam()
            }
            if (jsonParam.isBlank() || jsonParam.toByteArray(Charsets.UTF_8).size > MAX_FOCUS_PARAM_BYTES) {
                return@runCatching HyperOsAttachmentResult(attached = false)
            }

            extrasTarget.putString("miui.focus.param", jsonParam)

            val kitBundle = builder.buildResourceBundle()
            if (!kitBundle.isEmpty) {
                extrasTarget.putAll(kitBundle)
            } else {
                // Fallback resource bundle if user explicitly forced HyperOS Focus when HyperIslandNotification.isSupported returned false
                extrasTarget.putAll(buildFallbackResourceBundle(context, spec, compact))
            }

            HyperOsAttachmentResult(
                attached = true,
                paramJsonBytes = jsonParam.toByteArray(Charsets.UTF_8).size,
            )
        }.getOrDefault(HyperOsAttachmentResult(attached = false))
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

        if (spec.timeoutMs != null && spec.timeoutMs > 0L) {
            builder.setTimeout(spec.timeoutMs)
        }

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
                "miui.focus.pic_$PIC_KEY_MAIN",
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
                putParcelable("miui.focus.action_${button.key}", action)
            }
        }
        return Bundle().apply {
            putBundle("miui.focus.pics", picsBundle)
            putBundle("miui.focus.actions", actionsBundle)
        }
    }
}
