package com.spendtrack.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class WidgetDateRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (hasDataWidgets(applicationContext)) {
            SpendTrackWidgetUpdater.updateDataWidgets(applicationContext)
            schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE).await()
        }
        return Result.success()
    }

    companion object {
        private fun hasDataWidgets(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            return listOf(
                SpendTrackWidgetReceiver::class.java,
                SpendTrackAllCardsGaugeWidgetReceiver::class.java,
                SpendTrackCardGaugeWidgetReceiver::class.java,
            ).any { manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty() }
        }

        fun schedule(context: Context) {
            if (hasDataWidgets(context)) schedule(context, ExistingWorkPolicy.KEEP)
        }

        private fun schedule(context: Context, policy: ExistingWorkPolicy): Operation {
            val now = ZonedDateTime.now()
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
            val delay = Duration.between(now, nextMidnight).toMillis()
            val work = OneTimeWorkRequestBuilder<WidgetDateRefreshWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build()
            return WorkManager.getInstance(context).enqueueUniqueWork("spendwise-widget-date-refresh", policy, work)
        }
    }
}
