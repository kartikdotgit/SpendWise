package com.spendtrack.app.widget

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import kotlinx.coroutines.CancellationException

internal val WIDGET_REFRESH_KEY = longPreferencesKey("widget_refresh")

object SpendTrackWidgetUpdater {
    suspend fun updateAll(context: Context) = updateReviewDrafts(context)

    internal suspend fun updateReviewDrafts(context: Context) = refresh(context, ReviewDraftsWidget())

    private suspend fun refresh(context: Context, widget: GlanceAppWidget) {
        try {
            val manager = GlanceAppWidgetManager(context)
            for (id in manager.getGlanceIds(widget.javaClass)) {
                updateAppWidgetState(context, id) { it[WIDGET_REFRESH_KEY] = SystemClock.elapsedRealtimeNanos() }
                widget.update(context, id)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("SpendWiseWidget", "Could not refresh ${widget.javaClass.simpleName} (${failure.javaClass.simpleName})")
        }
    }
}
