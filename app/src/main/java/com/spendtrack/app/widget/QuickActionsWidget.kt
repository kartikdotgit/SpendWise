package com.spendtrack.app.widget

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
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
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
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
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.unit.ColorProvider
import com.spendtrack.app.R

class QuickActionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickActionsWidget()
}

internal class QuickActionsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(
        DpSize(110.dp, 110.dp),
        DpSize(136.dp, 126.dp),
        DpSize(176.dp, 126.dp),
        DpSize(156.dp, 146.dp),
        DpSize(176.dp, 176.dp),
    ))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { QuickActionsContent() }
    }
}

@Composable
internal fun QuickActionsContent() {
    val context = LocalContext.current
    val palette = widgetPalette(context)
    val size = LocalSize.current
    val compact = size.width < 136.dp
    val full = size.width >= 156.dp && size.height >= 146.dp
    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .widgetShape(R.drawable.bg_widget_shell, palette.shell).padding(10.dp),
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            ActionTile(Shortcut.Expense, palette.expense, full, compact, GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(10.dp))
            ActionTile(Shortcut.Income, palette.income, full, compact, GlanceModifier.defaultWeight())
        }
        Spacer(GlanceModifier.height(10.dp))
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            ActionTile(Shortcut.Transfer, palette.transfer, full, compact, GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(10.dp))
            ActionTile(Shortcut.Owed, palette.owed, full, compact, GlanceModifier.defaultWeight())
        }
    }
}

private enum class Shortcut(
    @StringRes val label: Int,
    @StringRes val description: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val shape: Int,
    val action: String,
) {
    Expense(R.string.widget_expense, R.string.widget_add_expense, R.drawable.ic_widget_plus,
        R.drawable.bg_tile_squircle, "add_expense"),
    Income(R.string.widget_income, R.string.widget_add_income, R.drawable.ic_widget_income,
        R.drawable.bg_tile_pill, "add_income"),
    Transfer(R.string.widget_transfer, R.string.widget_add_transfer, R.drawable.ic_widget_transfer,
        R.drawable.bg_tile_leaf_a, "add_transfer"),
    Owed(R.string.widget_owed, R.string.widget_add_owed, R.drawable.ic_widget_owed,
        R.drawable.bg_tile_leaf_b, WIDGET_ACTION_ADD_OWED),
}

@Composable
private fun ActionTile(
    shortcut: Shortcut,
    tone: WidgetTone,
    full: Boolean,
    compact: Boolean,
    modifier: GlanceModifier,
) {
    val context = LocalContext.current
    val description = context.getString(shortcut.description)
    val fontScale = context.resources.configuration.fontScale
    val labelSize = when {
        full -> fitWidgetLabelSp(14f, 58f, 4.2f, fontScale).sp
        !compact -> fitWidgetLabelSp(12f, 48f, 4.2f, fontScale).sp
        else -> fitWidgetLabelSp(10f, 36.5f, 4.1f, fontScale).sp
    }
    Box(
        modifier = modifier.fillMaxHeight()
            .semantics { contentDescription = description }
            .clickable(actionStartActivity(widgetLaunchIntent(context, shortcut.action))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(shortcut.shape),
            contentDescription = null,
            modifier = GlanceModifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
            colorFilter = ColorFilter.tint(ColorProvider(tone.container)),
        )
        Column(
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(shortcut.icon),
                contentDescription = null,
                modifier = GlanceModifier.size(if (full) 26.dp else 16.dp),
                colorFilter = ColorFilter.tint(ColorProvider(tone.content)),
            )
            Spacer(GlanceModifier.height(if (full) 6.dp else 3.dp))
            WidgetText(context.getString(shortcut.label), tone.content, labelSize, FontWeight.Medium)
        }
    }
}
