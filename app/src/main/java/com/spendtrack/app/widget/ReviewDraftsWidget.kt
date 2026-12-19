package com.spendtrack.app.widget

import android.content.Context
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.unit.ColorProvider
import com.spendtrack.app.R
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatIndianTrimmedMoney
import com.spendtrack.app.domain.formatMaskedWidgetLabel
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.ui.security.BiometricPreferences
import java.util.Locale

class ReviewDraftsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ReviewDraftsWidget()
}

internal class ReviewDraftsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(
        DpSize(220.dp, 112.dp),
        DpSize(248.dp, 136.dp),
        DpSize(272.dp, 164.dp),
    ))
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = loadReviewDrafts(context)
        provideContent {
            val refresh = currentState(WIDGET_REFRESH_KEY)
            val locked = BiometricPreferences.isEnabled(context)
            val amountsHidden = UserProfilePreferences.isAmountsHidden(context)
            val privacyGen = UserProfilePreferences.currentPrivacyGeneration()
            val state by produceState(initial, refresh, locked, amountsHidden, privacyGen) {
                value = loadReviewDrafts(context)
            }
            val effectiveLocked = locked || BiometricPreferences.isEnabled(context)
            val effectiveHidden = amountsHidden || UserProfilePreferences.isAmountsHidden(context)
            val effectiveState = when {
                effectiveLocked -> ReviewDraftsUiState.Locked
                effectiveHidden && state is ReviewDraftsUiState.Pending ->
                    (state as ReviewDraftsUiState.Pending).copy(amountsHidden = true)
                else -> state
            }
            ReviewDraftsContent(effectiveState)
        }
    }
}

@Composable
internal fun ReviewDraftsContent(state: ReviewDraftsUiState) {
    val context = LocalContext.current
    val palette = widgetPalette(context)
    val size = LocalSize.current
    val full = size.height >= 164.dp
    val compact = size.height < 136.dp
    val fontScale = context.resources.configuration.fontScale
    val verticalPadding = if (full) 14.dp else if (compact && fontScale > 1.15f) 4.dp else if (compact) 6.dp else 10.dp
    val headerGap = if (full) 8.dp else if (compact && fontScale > 1.15f) 2.dp else 4.dp
    val badgeSize = if (full) 88.dp else if (compact) 60.dp else 72.dp
    val cardGap = if (compact) 8.dp else 10.dp
    val cardHorizontalPad = if (full) 14.dp else 10.dp
    val cardInnerWidthDp = (size.width.value - 28f - badgeSize.value - cardGap.value - cardHorizontalPad.value * 2f - 4f)
        .coerceAtLeast(60f)

    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .widgetShape(R.drawable.bg_widget_shell, palette.shell)
            .padding(horizontal = 14.dp, vertical = verticalPadding),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            WidgetText(context.getString(R.string.widget_review_drafts_name), palette.onSurface, 16.sp,
                FontWeight.Bold, GlanceModifier.defaultWeight())
            Box(
                modifier = GlanceModifier.size(36.dp).widgetShape(R.drawable.bg_tile_pill, palette.draftAction.container)
                    .clickable(actionStartActivity(widgetLaunchIntent(context, DraftNotificationHelper.ACTION_OPEN_DRAFTS))),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    ImageProvider(R.drawable.ic_widget_north_east),
                    contentDescription = context.getString(R.string.widget_open_drafts),
                    modifier = GlanceModifier.size(18.dp),
                    colorFilter = ColorFilter.tint(ColorProvider(palette.draftAction.content)),
                )
            }
        }
        Spacer(GlanceModifier.height(headerGap))
        Row(
            modifier = GlanceModifier.defaultWeight().fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            DraftBadge(state, palette.badge, full, badgeSize)
            Spacer(GlanceModifier.width(cardGap))
            DraftCard(state, palette, compact, full, cardInnerWidthDp, GlanceModifier.defaultWeight().fillMaxHeight())
        }
    }
}

@Composable
private fun DraftBadge(state: ReviewDraftsUiState, tone: WidgetTone, full: Boolean, size: Dp) {
    val context = LocalContext.current
    Box(modifier = GlanceModifier.size(size), contentAlignment = Alignment.Center) {
        // Reserve this first layer for the drawable. Native Glance text sits in the foreground.
        Image(
            provider = ImageProvider(R.drawable.bg_cookie_badge),
            contentDescription = null,
            modifier = GlanceModifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(ColorProvider(tone.container)),
        )
        if (state is ReviewDraftsUiState.Pending) {
            val fontScale = context.resources.configuration.fontScale
            val shortCount = if (state.count > 999) "999+" else state.count.toString()
            val baseCountSp = when {
                shortCount.length == 4 -> 18f
                full -> 28f
                else -> 22f
            }
            val countSize = when {
                full -> baseCountSp.sp
                size <= 60.dp -> fitWidgetLabelSp(baseCountSp, 44f, if (shortCount.length == 4) 2.6f else 2.2f, fontScale).sp
                else -> fitWidgetLabelSp(baseCountSp, 56f, if (shortCount.length == 4) 2.6f else 2.2f, fontScale).sp
            }
            val toReviewSize = when {
                full -> 11.sp
                size <= 60.dp -> fitWidgetLabelSp(11f, 46f, 4.7f, fontScale).sp
                else -> fitWidgetLabelSp(11f, 56f, 4.7f, fontScale).sp
            }
            Column(
                horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                WidgetText(shortCount, tone.content, countSize, FontWeight.Bold)
                WidgetText(
                    context.getString(R.string.widget_to_review),
                    tone.content.copy(alpha = 0.9f),
                    toReviewSize,
                    FontWeight.Medium,
                )
            }
        } else {
            val icon = when (state) {
                ReviewDraftsUiState.Empty -> R.drawable.ic_widget_check
                ReviewDraftsUiState.Locked -> R.drawable.ic_widget_lock
                else -> R.drawable.ic_widget_info
            }
            Image(
                provider = ImageProvider(icon),
                contentDescription = null,
                modifier = GlanceModifier.size(24.dp),
                colorFilter = ColorFilter.tint(ColorProvider(tone.content)),
            )
        }
    }
}

@Composable
private fun DraftCard(
    state: ReviewDraftsUiState,
    palette: WidgetPalette,
    compact: Boolean,
    full: Boolean,
    cardInnerWidthDp: Float,
    modifier: GlanceModifier,
) {
    val context = LocalContext.current
    val fontScale = context.resources.configuration.fontScale
    val action = if (state is ReviewDraftsUiState.Pending) DraftNotificationHelper.ACTION_EDIT_DRAFT
        else DraftNotificationHelper.ACTION_OPEN_DRAFTS
    val intent = widgetLaunchIntent(context, action, (state as? ReviewDraftsUiState.Pending)?.draftId)
    val verticalPadding = when {
        !full -> 0.dp
        fontScale > 1.15f -> 8.dp
        else -> 12.dp
    }

    Column(
        modifier = modifier.widgetShape(R.drawable.bg_draft_card, palette.draftCard)
            .clickable(actionStartActivity(intent))
            .padding(horizontal = if (full) 14.dp else 10.dp, vertical = verticalPadding),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        if (state is ReviewDraftsUiState.Pending) {
            val latestLabel = context.getString(R.string.widget_draft_latest)
            val rawLabel = state.label.ifBlank { context.getString(R.string.widget_draft_unknown) }
            val displayLabel = formatDraftDisplayLabel(rawLabel, state.amountsHidden)
            val displayAmount = formatDraftDisplayAmount(state.amountPaise, state.amountsHidden)
            val amountA11y = if (state.amountsHidden) "Amount hidden" else null
            val latestBaseSp = if (compact && fontScale > 1.15f) 9.5f else 11f
            val labelBaseSp = when {
                compact && fontScale > 1.15f -> 10.5f
                compact -> 13f
                else -> 15f
            }
            val amountBaseSp = when {
                compact && fontScale > 1.15f -> 11.5f
                compact -> 13f
                else -> 18f
            }
            val latestSp = fitWidgetLabelSp(latestBaseSp, cardInnerWidthDp, estimateWidgetTextWidthEm(latestLabel), fontScale).sp
            val labelSp = fitWidgetLabelSp(labelBaseSp, cardInnerWidthDp, estimateWidgetTextWidthEm(displayLabel, bold = true), fontScale).sp
            val amountSp = fitWidgetLabelSp(amountBaseSp, cardInnerWidthDp, estimateWidgetTextWidthEm(displayAmount, bold = true), fontScale)
            WidgetText(latestLabel, palette.onSurfaceVariant, latestSp)
            WidgetText(displayLabel, palette.onSurface, labelSp, FontWeight.Bold)
            TabularNumber(displayAmount, palette.draftAmount, amountSp, contentDescription = amountA11y)
        } else {
            val (title, detail) = when (state) {
                ReviewDraftsUiState.Empty -> R.string.widget_drafts_empty to R.string.widget_drafts_empty_detail
                ReviewDraftsUiState.Locked -> R.string.widget_locked to R.string.widget_open_to_unlock
                else -> R.string.widget_unavailable to R.string.widget_try_again
            }
            WidgetText(context.getString(title), palette.onSurface, if (compact) 13.sp else 15.sp, FontWeight.Bold)
            WidgetText(context.getString(detail), palette.onSurfaceVariant, 11.sp)
        }
    }
}

@Composable
private fun TabularNumber(
    value: String,
    color: Color,
    sizeSp: Float,
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val views = RemoteViews(context.packageName, R.layout.widget_tabular_number).apply {
        setTextViewText(R.id.widget_number, value)
        setTextColor(R.id.widget_number, color.toArgb())
        setTextViewTextSize(R.id.widget_number, TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setContentDescription(R.id.widget_number, contentDescription)
    }
    AndroidRemoteViews(views)
}

internal fun formatDraftDisplayLabel(label: String, amountsHidden: Boolean): String =
    formatMaskedWidgetLabel(
        label = label,
        amountsHidden = amountsHidden,
        fallback = "Transaction draft",
    )

internal fun formatDraftDisplayAmount(paise: Long, amountsHidden: Boolean): String =
    if (amountsHidden) HIDDEN_AMOUNT_MASK else formatDraftAmount(paise)

internal fun formatDraftAmount(paise: Long): String =
    if (paise < 10_000_000L) formatIndianTrimmedMoney(paise)
    else if (paise < 1_000_000_000L) String.format(Locale.ROOT, "₹%.1fL", paise / 10_000_000.0)
    else String.format(Locale.ROOT, "₹%.1fCr", paise / 1_000_000_000.0)
