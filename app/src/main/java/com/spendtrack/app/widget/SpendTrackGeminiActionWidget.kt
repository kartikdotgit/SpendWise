package com.spendtrack.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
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
import androidx.glance.layout.wrapContentHeight
import androidx.glance.layout.wrapContentWidth
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.spendtrack.app.R

class SpendTrackGeminiActionWidget : GlanceAppWidget() {

    companion object {
        val COMPACT = DpSize(210.dp, 100.dp)
        val STANDARD = DpSize(260.dp, 130.dp)
        val EXPANDED = DpSize(280.dp, 170.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT, STANDARD, EXPANDED)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            GlanceTheme {
                GeminiActionWidgetContent()
            }
        }
    }
}

@Composable
fun GeminiActionWidgetContent() {
    val context = LocalContext.current
    val size = LocalSize.current
    val isCompact = size.height < 115.dp

    val expenseIntent = buildWidgetLaunchIntent(context, action = "add_expense")
    val incomeIntent = buildWidgetLaunchIntent(context, action = "add_income")
    val transferIntent = buildWidgetLaunchIntent(context, action = "add_transfer")

    val outerPadding = if (isCompact) 8.dp else 10.dp
    val innerGap = if (isCompact) 8.dp else 10.dp
    val heroPillHeight = when {
        isCompact -> 46.dp
        size.height >= 155.dp -> 56.dp
        else -> 52.dp
    }
    val bottomRowHeight = when {
        isCompact -> 38.dp
        size.height >= 155.dp -> 46.dp
        else -> 42.dp
    }
    val bottomCorner = bottomRowHeight / 2

    // Wrap the card height tightly around its uniform padding so no top/bottom dead space appears inside the background.
    Box(
        modifier = GlanceModifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .wrapContentHeight()
                .appWidgetBackground()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(28.dp)
                .padding(outerPadding),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            // Compact Ask-Gemini-style Hero Pill: Add Expense (centered horizontally & vertically)
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(heroPillHeight)
                    .cornerRadius(36.dp)
                    .background(GlanceTheme.colors.primaryContainer)
                    .clickable(actionStartActivity(expenseIntent))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = GlanceModifier.wrapContentWidth(),
                    horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
                    verticalAlignment = Alignment.Vertical.CenterVertically
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_expense),
                        contentDescription = "Expense",
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
                        modifier = GlanceModifier.size(if (isCompact) 22.dp else 24.dp)
                    )
                    Spacer(GlanceModifier.width(10.dp))
                    Text(
                        text = "Add Expense",
                        style = TextStyle(
                            fontSize = if (isCompact) 14.sp else 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = GlanceTheme.colors.onPrimaryContainer
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(GlanceModifier.height(innerGap))

            // Evenly sized Bottom Action Buttons: Income & Transfer
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(bottomRowHeight),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                QuickActionPill(
                    label = "Income",
                    contentDescription = "Add Income",
                    iconRes = R.drawable.ic_widget_income,
                    containerColor = GlanceTheme.colors.secondaryContainer,
                    contentColor = GlanceTheme.colors.onSecondaryContainer,
                    intent = incomeIntent,
                    cornerRadius = bottomCorner,
                    iconSize = if (isCompact) 18.dp else 20.dp,
                    textSize = if (isCompact) 12.sp else 13.sp,
                    modifier = GlanceModifier.defaultWeight().fillMaxHeight()
                )

                Spacer(GlanceModifier.width(innerGap))

                QuickActionPill(
                    label = "Transfer",
                    contentDescription = "Add Transfer",
                    iconRes = R.drawable.ic_widget_transfer,
                    containerColor = GlanceTheme.colors.tertiaryContainer,
                    contentColor = GlanceTheme.colors.onTertiaryContainer,
                    intent = transferIntent,
                    cornerRadius = bottomCorner,
                    iconSize = if (isCompact) 18.dp else 20.dp,
                    textSize = if (isCompact) 12.sp else 13.sp,
                    modifier = GlanceModifier.defaultWeight().fillMaxHeight()
                )
            }
        }
    }
}
