package com.spendtrack.app.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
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
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator
import com.spendtrack.app.ui.dashboard.CreditCardUsageSummary
import com.spendtrack.app.ui.security.BiometricPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class SpendTrackAllCardsGaugeWidget : GlanceAppWidget() {

    companion object {
        val COMPACT = DpSize(170.dp, 110.dp)
        val STANDARD = DpSize(240.dp, 150.dp)
        val EXPANDED = DpSize(300.dp, 200.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT, STANDARD, EXPANDED)
    )

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initiallyLocked = BiometricPreferences.isEnabled(context)
        val initialAccounts = WidgetDataProvider.observeGaugeAccounts(context, initiallyLocked).first()

        provideContent {
            val refresh = currentState(WIDGET_REFRESH_KEY)
            val isLocked = BiometricPreferences.isEnabled(context)
            val loadedAccounts by remember(refresh, isLocked) {
                WidgetDataProvider.observeGaugeAccounts(context, isLocked)
            }.collectAsState(initial = initialAccounts)
            val accounts = if (isLocked) emptyList() else loadedAccounts.orEmpty()
            val creditCards = accounts.filter { it.isCreditCard }
            val summary = CreditCardUsageCalculator.calculateCombined(accounts)

            GlanceTheme {
                CreditCardMeterGaugeWidgetContent(
                    title = "All Credit Cards",
                    badgeText = when {
                        isLocked -> "Locked"
                        loadedAccounts == null -> "Unavailable"
                        creditCards.size == 1 -> "1 card"
                        else -> "${creditCards.size} cards"
                    },
                    summary = summary,
                    cardSelected = creditCards.isNotEmpty(),
                    isLocked = isLocked,
                    isUnavailable = loadedAccounts == null,
                    emptyMessage = when {
                        loadedAccounts == null -> "SpendWise data unavailable"
                        creditCards.isEmpty() -> "Add a credit card in SpendWise"
                        else -> "Set credit limits in Accounts"
                    },
                    clickIntent = buildWidgetLaunchIntent(context, action = "accounts"),
                )
            }
        }
    }
}

@Composable
internal fun CreditCardMeterGaugeWidgetContent(
    title: String,
    badgeText: String,
    summary: CreditCardUsageSummary,
    cardSelected: Boolean = true,
    isLocked: Boolean,
    isUnavailable: Boolean = false,
    emptyMessage: String,
    clickIntent: Intent,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isCompact = size.height < 130.dp || size.width < 200.dp
    val gaugeBitmap = if (!isLocked && isUnavailable) null else {
        // Reset the old image immediately when the input or lock state changes.
        key(summary, cardSelected, isLocked) {
            val bitmap by produceState<Bitmap?>(null, context) {
                value = withContext(Dispatchers.Default) {
                    CardGaugeBitmapRenderer.render(context, summary, cardSelected, isLocked)
                }
            }
            bitmap
        }
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(28.dp)
            .clickable(actionStartActivity(clickIntent))
            .padding(if (isCompact) 10.dp else 14.dp),
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Text(
                text = title,
                style = TextStyle(
                    fontSize = if (isCompact) 12.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = GlanceTheme.colors.onSurface,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            if (badgeText.isNotBlank()) {
                Spacer(GlanceModifier.width(6.dp))
                Box(
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.secondaryContainer)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeText,
                        style = TextStyle(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = GlanceTheme.colors.onSecondaryContainer,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(GlanceModifier.height(if (isCompact) 4.dp else 6.dp))

        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight(),
            contentAlignment = Alignment.Center,
        ) {
            if (gaugeBitmap != null) {
                Image(
                    provider = ImageProvider(gaugeBitmap),
                    contentDescription = "$title usage meter gauge",
                    contentScale = ContentScale.Fit,
                    modifier = GlanceModifier.fillMaxSize(),
                )
            }
        }

        Spacer(GlanceModifier.height(if (isCompact) 4.dp else 6.dp))

        if (isLocked || summary.hasConfiguredLimit) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = if (isLocked) "Used" else "Used · of ${WidgetDataProvider.formatCompactMoney(summary.limitPaise)}",
                        style = TextStyle(
                            fontSize = 10.sp,
                            color = GlanceTheme.colors.onSurfaceVariant,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = WidgetDataProvider.formatCompactMoney(summary.usedPaise, isLocked),
                        style = TextStyle(
                            fontSize = if (isCompact) 12.sp else 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = GlanceTheme.colors.onSurface,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                Column(horizontalAlignment = Alignment.Horizontal.End) {
                    Text(
                        text = "${CreditCardUsageCalculator.RECOMMENDED_STOP_PERCENT}% stop",
                        style = TextStyle(
                            fontSize = 10.sp,
                            color = GlanceTheme.colors.onSurfaceVariant,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = WidgetDataProvider.formatCompactMoney(summary.recommendedLimitPaise, isLocked),
                        style = TextStyle(
                            fontSize = if (isCompact) 12.sp else 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (!isLocked && summary.isOverRecommended) {
                                GlanceTheme.colors.error
                            } else {
                                GlanceTheme.colors.primary
                            },
                        ),
                        maxLines = 1,
                    )
                }
            }
        } else {
            Text(
                text = emptyMessage,
                style = TextStyle(
                    fontSize = 11.sp,
                    color = GlanceTheme.colors.onSurfaceVariant,
                ),
                maxLines = 1,
            )
        }
    }
}
