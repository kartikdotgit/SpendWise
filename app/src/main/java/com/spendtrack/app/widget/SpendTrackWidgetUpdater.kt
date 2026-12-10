package com.spendtrack.app.widget

import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll

internal val WIDGET_REFRESH_KEY = longPreferencesKey("widget_refresh")

object SpendTrackWidgetUpdater {
    suspend fun updateAll(context: Context) {
        updateDataWidgets(context)
        runCatching { SpendTrackQuickActionWidget().updateAll(context) }
        runCatching { SpendTrackGeminiActionWidget().updateAll(context) }
    }

    internal suspend fun updateDataWidgets(context: Context) {
        val manager = GlanceAppWidgetManager(context)
        for (widget in listOf(SpendTrackWidget(), SpendTrackAllCardsGaugeWidget(), SpendTrackCardGaugeWidget())) {
            runCatching { refresh(context, manager, widget) }
        }
    }

    private suspend fun refresh(context: Context, manager: GlanceAppWidgetManager, widget: GlanceAppWidget) {
        for (id in manager.getGlanceIds(widget.javaClass)) {
            updateAppWidgetState(context, id) { it[WIDGET_REFRESH_KEY] = SystemClock.elapsedRealtimeNanos() }
            widget.update(context, id)
        }
    }
}
