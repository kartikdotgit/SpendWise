package com.spendtrack.app.widget

import android.content.Context
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.annotation.LayoutRes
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
import com.spendtrack.app.domain.formatIndianTrimmedMoney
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
            val state by produceState(initial, refresh, locked) {
                value = loadReviewDrafts(context)
            }
            ReviewDraftsContent(if (locked) ReviewDraftsUiState.Locked else state)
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
    val horizontalPadding = if (full) 16.dp else 12.dp
    val verticalPadding = if (full) 16.dp else if (compact) 6.dp else 10.dp
    val gap = if (full) 12.dp else if (compact) 4.dp else 8.dp
    val badgeSize = if (full) 84.dp else if (compact) 60.dp else 68.dp

    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .widgetShape(R.drawable.bg_widget_shell, palette.shell)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            WidgetText(context.getString(R.string.widget_review_drafts_name), palette.onSurface, 16.sp,
                FontWeight.Bold, GlanceModifier.defaultWeight())
            Box(
                modifier = GlanceModifier.size(36.dp).widgetShape(R.drawable.bg_tile_circle, palette.owed.container)
                    .clickable(actionStartActivity(widgetLaunchIntent(context, DraftNotificationHelper.ACTION_OPEN_DRAFTS))),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    ImageProvider(R.drawable.ic_widget_north_east),
                    contentDescription = context.getString(R.string.widget_open_drafts),
                    modifier = GlanceModifier.size(18.dp),
                    colorFilter = ColorFilter.tint(ColorProvider(palette.owed.content)),
                )
            }
        }
        Spacer(GlanceModifier.height(gap))
        Row(modifier = GlanceModifier.fillMaxWidth().height(badgeSize)) {
            DraftBadge(state, palette.badge, full, badgeSize)
            Spacer(GlanceModifier.width(if (compact) 8.dp else 10.dp))
            DraftCard(state, palette, compact, full, GlanceModifier.defaultWeight().fillMaxHeight())
        }
    }
}

@Composable
private fun DraftBadge(state: ReviewDraftsUiState, tone: WidgetTone, full: Boolean, size: Dp) {
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier.size(size).widgetShape(
            if (full) R.drawable.bg_cookie_badge else R.drawable.bg_badge_compact, tone.container,
        ),
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        if (state is ReviewDraftsUiState.Pending) {
            val shortCount = if (state.count > 999) "999+" else state.count.toString()
            val countSize = when {
                shortCount.length == 4 -> 18f
                full -> 30f
                else -> 22f
            }
            TabularNumber(shortCount, tone.content, countSize, layout = R.layout.widget_tabular_count)
            WidgetText(context.getString(R.string.widget_to_review), tone.content.copy(alpha = 0.9f), 11.sp)
        } else {
            val icon = when (state) {
                ReviewDraftsUiState.Empty -> R.drawable.ic_widget_check
                ReviewDraftsUiState.Locked -> R.drawable.ic_widget_lock
                else -> R.drawable.ic_widget_info
            }
            Image(ImageProvider(icon), contentDescription = null, modifier = GlanceModifier.size(24.dp),
                colorFilter = ColorFilter.tint(ColorProvider(tone.content)))
        }
    }
}

@Composable
private fun DraftCard(
    state: ReviewDraftsUiState,
    palette: WidgetPalette,
    compact: Boolean,
    full: Boolean,
    modifier: GlanceModifier,
) {
    val context = LocalContext.current
    val action = if (state is ReviewDraftsUiState.Pending) DraftNotificationHelper.ACTION_EDIT_DRAFT
        else DraftNotificationHelper.ACTION_OPEN_DRAFTS
    val intent = widgetLaunchIntent(context, action, (state as? ReviewDraftsUiState.Pending)?.draftId)
    val verticalPadding = when {
        !full -> 0.dp
        context.resources.configuration.fontScale > 1.15f -> 8.dp
        else -> 12.dp
    }

    Column(
        modifier = modifier.widgetShape(R.drawable.bg_widget_draft_card, palette.draftCard)
            .clickable(actionStartActivity(intent))
            .padding(horizontal = if (full) 14.dp else 10.dp, vertical = verticalPadding),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        if (state is ReviewDraftsUiState.Pending) {
            WidgetText(context.getString(R.string.widget_draft_latest), palette.onSurfaceVariant, 11.sp)
            WidgetText(state.label.ifBlank { context.getString(R.string.widget_draft_unknown) },
                palette.onSurface, if (compact) 13.sp else 16.sp, FontWeight.Bold)
            TabularNumber(formatDraftAmount(state.amountPaise), palette.onSurface, if (compact) 12f else 15f)
        } else {
            val (title, detail) = when (state) {
                ReviewDraftsUiState.Empty -> R.string.widget_drafts_empty to R.string.widget_drafts_empty_detail
                ReviewDraftsUiState.Locked -> R.string.widget_locked to R.string.widget_open_to_unlock
                else -> R.string.widget_unavailable to R.string.widget_try_again
            }
            WidgetText(context.getString(title), palette.onSurface, if (compact) 13.sp else 16.sp, FontWeight.Bold)
            WidgetText(context.getString(detail), palette.onSurfaceVariant, 11.sp)
        }
    }
}

@Composable
private fun TabularNumber(
    value: String,
    color: Color,
    sizeSp: Float,
    @LayoutRes layout: Int = R.layout.widget_tabular_number,
) {
    val context = LocalContext.current
    val views = RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.widget_number, value)
        setTextColor(R.id.widget_number, color.toArgb())
        setTextViewTextSize(R.id.widget_number, TypedValue.COMPLEX_UNIT_SP, sizeSp)
    }
    AndroidRemoteViews(views)
}

internal fun formatDraftAmount(paise: Long): String =
    if (paise < 10_000_000L) formatIndianTrimmedMoney(paise)
    else if (paise < 1_000_000_000L) String.format(Locale.ROOT, "₹%.1fL", paise / 10_000_000.0)
    else String.format(Locale.ROOT, "₹%.1fCr", paise / 1_000_000_000.0)
