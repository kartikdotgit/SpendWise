package com.spendtrack.app.widget

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val WIDGET_REFRESH_KEY = longPreferencesKey("widget_refresh")

object SpendTrackWidgetUpdater {
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private val refreshGeneration = AtomicLong(0L)

    fun requestRefreshAsync(context: Context) {
        val appContext = context.applicationContext
        val requestedGen = refreshGeneration.incrementAndGet()
        refreshScope.launch {
            refreshSerialized(appContext, ReviewDraftsWidget(), requestedGen)
        }
    }

    suspend fun updateAll(context: Context) = updateReviewDrafts(context)

    internal suspend fun updateReviewDrafts(context: Context) {
        val requestedGen = refreshGeneration.incrementAndGet()
        refreshSerialized(context.applicationContext, ReviewDraftsWidget(), requestedGen)
    }

    private suspend fun refreshSerialized(context: Context, widget: GlanceAppWidget, requestedGen: Long) {
        refreshMutex.withLock {
            val latestGen = refreshGeneration.get()
            if (requestedGen < latestGen) return
            val manager = try {
                GlanceAppWidgetManager(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("SpendWiseWidget", "Could not initialize manager for ${widget.javaClass.simpleName} (${failure.javaClass.simpleName})")
                return
            }
            val ids = try {
                manager.getGlanceIds(widget.javaClass)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("SpendWiseWidget", "Could not list ids for ${widget.javaClass.simpleName} (${failure.javaClass.simpleName})")
                return
            }
            for (id in ids) {
                try {
                    updateAppWidgetState(context, id) { it[WIDGET_REFRESH_KEY] = latestGen }
                    widget.update(context, id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // Continue refreshing remaining widget instances even if one fails.
                    Log.w("SpendWiseWidget", "Could not refresh ${widget.javaClass.simpleName} (${failure.javaClass.simpleName})")
                }
            }
        }
    }
}
