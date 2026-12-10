package com.spendtrack.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator
import com.spendtrack.app.ui.security.BiometricPreferences
import kotlinx.coroutines.flow.first

class SpendTrackCardGaugeWidget : GlanceAppWidget() {

    companion object {
        val SELECTED_CARD_ID_KEY = longPreferencesKey("selected_card_id")
    }

    override val stateDefinition = PreferencesGlanceStateDefinition

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            SpendTrackAllCardsGaugeWidget.COMPACT,
            SpendTrackAllCardsGaugeWidget.STANDARD,
            SpendTrackAllCardsGaugeWidget.EXPANDED,
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(-1)
        val initiallyLocked = BiometricPreferences.isEnabled(context)
        val initialAccounts = WidgetDataProvider.observeGaugeAccounts(context, initiallyLocked).first()
        val fallbackPrefCardId = CardWidgetPreferences.getSelectedCardId(context, appWidgetId)

        provideContent {
            val prefs = currentState<Preferences>()
            val refresh = currentState(WIDGET_REFRESH_KEY)
            val isLocked = BiometricPreferences.isEnabled(context)
            val loadedAccounts by remember(refresh, isLocked) {
                WidgetDataProvider.observeGaugeAccounts(context, isLocked)
            }.collectAsState(initial = initialAccounts)
            val accounts = if (isLocked) emptyList() else loadedAccounts.orEmpty()

            val selectedCardId = prefs[SELECTED_CARD_ID_KEY]?.takeIf { it > 0L }
                ?: CardWidgetPreferences.getSelectedCardId(context, appWidgetId)
                ?: fallbackPrefCardId

            val creditCards = accounts.filter { it.isCreditCard }
            val selectedCard = selectedCardId?.let { targetId ->
                creditCards.firstOrNull { it.id == targetId }
            }
            val summary = if (selectedCard != null) {
                CreditCardUsageCalculator.calculateForCard(selectedCard)
            } else {
                CreditCardUsageCalculator.calculate(0L, 0L, creditCards.size)
            }

            val cardSelected = selectedCard != null
            val clickIntent = if (isLocked || loadedAccounts == null || cardSelected || appWidgetId <= 0) {
                buildWidgetLaunchIntent(context, action = "accounts")
            } else {
                Intent(context, CardWidgetConfigActivity::class.java).apply {
                    action = "${BuildConfig.APPLICATION_ID}.widget.CONFIGURE_CARD_$appWidgetId"
                    data = Uri.parse("spendtrack://card_widget/configure/$appWidgetId")
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            }

            val (widgetTitle, badge) = resolveCardWidgetHeader(
                cardName = selectedCard?.name,
                maskedNumber = selectedCard?.maskedNumber,
                isLocked = isLocked,
            )

            GlanceTheme {
                CreditCardMeterGaugeWidgetContent(
                    title = widgetTitle,
                    badgeText = if (!isLocked && loadedAccounts == null) "Unavailable" else badge,
                    summary = summary,
                    cardSelected = cardSelected,
                    isLocked = isLocked,
                    isUnavailable = loadedAccounts == null,
                    emptyMessage = when {
                        loadedAccounts == null -> "SpendWise data unavailable"
                        cardSelected -> "Set credit limit in Accounts"
                        else -> "Tap to choose a credit card"
                    },
                    clickIntent = clickIntent,
                )
            }
        }
    }
}

internal fun resolveCardWidgetHeader(
    cardName: String?,
    maskedNumber: String?,
    isLocked: Boolean,
): Pair<String, String> {
    if (isLocked) return "Credit Card" to "Locked"
    val badge = when {
        cardName == null -> "Select card"
        !maskedNumber.isNullOrBlank() -> "••$maskedNumber"
        else -> "Card"
    }
    return (cardName ?: "Credit Card Limit") to badge
}
