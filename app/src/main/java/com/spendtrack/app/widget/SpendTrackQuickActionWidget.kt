package com.spendtrack.app.widget

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.wrapContentWidth
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.spendtrack.app.MainActivity
import com.spendtrack.app.R

class SpendTrackQuickActionWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            GlanceTheme {
                QuickActionWidgetContent()
            }
        }
    }
}

@Composable
fun QuickActionWidgetContent() {
    val context = LocalContext.current

    val homeIntent = buildWidgetLaunchIntent(context, action = null)
    val expenseIntent = buildWidgetLaunchIntent(context, action = "add_expense")
    val incomeIntent = buildWidgetLaunchIntent(context, action = "add_income")
    val transferIntent = buildWidgetLaunchIntent(context, action = "add_transfer")

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(28.dp)
            .padding(6.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        Box(
            modifier = GlanceModifier
                .size(34.dp)
                .cornerRadius(17.dp)
                .background(GlanceTheme.colors.primaryContainer)
                .clickable(actionStartActivity(homeIntent)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_spendtrack),
                contentDescription = "Open SpendWise",
                modifier = GlanceModifier.size(18.dp),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer)
            )
        }

        Spacer(GlanceModifier.width(6.dp))

        QuickActionPill(
            label = "Expense",
            contentDescription = "Add Expense",
            iconRes = R.drawable.ic_widget_expense,
            containerColor = GlanceTheme.colors.primary,
            contentColor = GlanceTheme.colors.onPrimary,
            intent = expenseIntent,
            modifier = GlanceModifier.defaultWeight().fillMaxHeight()
        )

        Spacer(GlanceModifier.width(6.dp))

        QuickActionPill(
            label = "Income",
            contentDescription = "Add Income",
            iconRes = R.drawable.ic_widget_income,
            containerColor = GlanceTheme.colors.secondaryContainer,
            contentColor = GlanceTheme.colors.onSecondaryContainer,
            intent = incomeIntent,
            modifier = GlanceModifier.defaultWeight().fillMaxHeight()
        )

        Spacer(GlanceModifier.width(6.dp))

        QuickActionPill(
            label = "Transfer",
            contentDescription = "Add Transfer",
            iconRes = R.drawable.ic_widget_transfer,
            containerColor = GlanceTheme.colors.tertiaryContainer,
            contentColor = GlanceTheme.colors.onTertiaryContainer,
            intent = transferIntent,
            modifier = GlanceModifier.defaultWeight().fillMaxHeight()
        )
    }
}

@Composable
internal fun QuickActionPill(
    label: String,
    contentDescription: String,
    @DrawableRes iconRes: Int,
    containerColor: ColorProvider,
    contentColor: ColorProvider,
    intent: Intent,
    modifier: GlanceModifier = GlanceModifier,
    cornerRadius: Dp = 22.dp,
    iconSize: Dp = 13.dp,
    textSize: TextUnit = 11.sp
) {
    Box(
        modifier = modifier
            .cornerRadius(cornerRadius)
            .background(containerColor)
            .clickable(actionStartActivity(intent))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = GlanceModifier.wrapContentWidth(),
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Image(
                provider = ImageProvider(iconRes),
                contentDescription = contentDescription,
                colorFilter = ColorFilter.tint(contentColor),
                modifier = GlanceModifier.size(iconSize)
            )
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = label,
                style = TextStyle(
                    fontSize = textSize,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                ),
                maxLines = 1
            )
        }
    }
}
