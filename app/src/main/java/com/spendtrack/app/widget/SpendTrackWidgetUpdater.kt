package com.spendtrack.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll

object SpendTrackWidgetUpdater {
    suspend fun updateAll(context: Context) {
        runCatching { SpendTrackWidget().updateAll(context) }
        runCatching { SpendTrackQuickActionWidget().updateAll(context) }
        runCatching { SpendTrackGeminiActionWidget().updateAll(context) }
        runCatching { SpendTrackAllCardsGaugeWidget().updateAll(context) }
        runCatching { SpendTrackCardGaugeWidget().updateAll(context) }
    }
}
