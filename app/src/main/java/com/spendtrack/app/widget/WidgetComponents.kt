package com.spendtrack.app.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.background
import androidx.glance.layout.ContentScale
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.MainActivity
import com.spendtrack.app.R
import com.spendtrack.app.notifications.DraftNotificationHelper

internal const val WIDGET_ACTION_ADD_OWED = "add_owed"

internal fun widgetLaunchIntent(context: Context, action: String, draftId: Long? = null): Intent =
    Intent(context, MainActivity::class.java).apply {
        // Extras do not distinguish PendingIntents. Include the draft ID in the identity.
        this.action = "${BuildConfig.APPLICATION_ID}.widget.$action" + draftId?.let { ".$it" }.orEmpty()
        putExtra(DraftNotificationHelper.EXTRA_ACTION, action)
        draftId?.let { putExtra(DraftNotificationHelper.EXTRA_DRAFT_ID, it) }
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }

internal data class WidgetTone(val container: Color, val content: Color)

internal data class WidgetPalette(
    val shell: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val draftCard: Color,
    val badge: WidgetTone,
    val expense: WidgetTone,
    val income: WidgetTone,
    val transfer: WidgetTone,
    val owed: WidgetTone,
)

internal fun widgetPalette(context: Context): WidgetPalette {
    val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val colors = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return WidgetPalette(
            shell = colors.surfaceContainerHigh,
            onSurface = colors.onSurface,
            onSurfaceVariant = colors.onSurfaceVariant,
            draftCard = if (dark) colors.surfaceContainerHighest else colors.surfaceContainerLowest,
            badge = WidgetTone(colors.secondary, colors.onSecondary),
            expense = WidgetTone(colors.primaryContainer, colors.onPrimaryContainer),
            income = WidgetTone(colors.tertiaryContainer, colors.onTertiaryContainer),
            transfer = WidgetTone(colors.surfaceVariant, colors.onSurfaceVariant),
            owed = WidgetTone(colors.secondaryContainer, colors.onSecondaryContainer),
        )
    }

    fun color(@ColorRes id: Int) = Color(context.getColor(id))
    return WidgetPalette(
        shell = color(R.color.widget_shell),
        onSurface = color(R.color.widget_on_surface),
        onSurfaceVariant = color(R.color.widget_on_surface_variant),
        draftCard = color(R.color.widget_draft_card),
        badge = WidgetTone(color(R.color.widget_badge), color(R.color.widget_on_badge)),
        expense = WidgetTone(color(R.color.widget_expense), color(R.color.widget_on_expense)),
        income = WidgetTone(color(R.color.widget_income), color(R.color.widget_on_income)),
        transfer = WidgetTone(color(R.color.widget_transfer), color(R.color.widget_on_transfer)),
        owed = WidgetTone(color(R.color.widget_owed), color(R.color.widget_on_owed)),
    )
}

internal fun GlanceModifier.widgetShape(
    @DrawableRes shape: Int,
    color: Color,
    scale: ContentScale = ContentScale.FillBounds,
): GlanceModifier = background(ImageProvider(shape), scale, ColorFilter.tint(ColorProvider(color)))

@Composable
internal fun WidgetText(
    text: String,
    color: Color,
    size: TextUnit,
    weight: FontWeight = FontWeight.Medium,
    modifier: GlanceModifier = GlanceModifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = TextStyle(color = ColorProvider(color), fontSize = size, fontWeight = weight),
        maxLines = 1,
    )
}
