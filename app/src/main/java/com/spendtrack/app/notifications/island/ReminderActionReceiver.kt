package com.spendtrack.app.notifications.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.reminders.ReminderPreferences
import com.spendtrack.app.ui.security.BiometricPreferences
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Pure, testable executor for recurring Pause actions triggered from notifications.
 */
object ReminderActionExecutor {
    suspend fun pauseRecurring(
        database: SpendTrackDatabase,
        recurringId: Long,
    ): Boolean {
        if (recurringId <= 0L) return false
        val existing = database.recurringTransactions().getById(recurringId) ?: return false
        if (existing.isEnabled) {
            FinanceRepository(database).toggleRecurringTransaction(recurringId, false)
        }
        return true
    }
}

/**
 * Handles Dismiss / Unpin and Pause Recurring actions on reminder notifications and test island pills.
 */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val appContext = context.applicationContext
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val reminderKey = intent.getStringExtra(EXTRA_REMINDER_DISMISS_KEY)
        if (notificationId >= IslandNotificationIds.CARD_REMINDER_OFFSET && BiometricPreferences.isEnabled(appContext)) return

        when (intent.action) {
            ACTION_DISMISS_REMINDER -> {
                if (!reminderKey.isNullOrBlank()) {
                    ReminderPreferences.markNotified(appContext, reminderKey)
                }
                if (notificationId > 0) {
                    LiveUpdateNotificationHelper.cancel(appContext, notificationId)
                }
            }
            ACTION_PAUSE_RECURRING -> {
                val recurringId = intent.getLongExtra(EXTRA_RECURRING_ID, -1L)
                if (!reminderKey.isNullOrBlank()) {
                    ReminderPreferences.markNotified(appContext, reminderKey)
                }
                if (notificationId > 0) {
                    LiveUpdateNotificationHelper.cancel(appContext, notificationId)
                }
                if (recurringId > 0L) {
                    val resolvedReminderId = IslandNotificationIds.recurringReminderId(recurringId)
                    LiveUpdateNotificationHelper.cancel(appContext, resolvedReminderId)
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            runCatching {
                                if (BiometricPreferences.isEnabled(appContext)) return@runCatching
                                val db = DatabaseProvider.get(appContext)
                                ReminderActionExecutor.pauseRecurring(db, recurringId)
                                SpendTrackWidgetUpdater.updateAll(appContext)
                            }
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_DISMISS_REMINDER = "${BuildConfig.APPLICATION_ID}.reminders.ACTION_DISMISS_REMINDER"
        const val ACTION_PAUSE_RECURRING = "${BuildConfig.APPLICATION_ID}.reminders.ACTION_PAUSE_RECURRING"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_REMINDER_DISMISS_KEY = "extra_reminder_dismiss_key"
        const val EXTRA_RECURRING_ID = "extra_recurring_id"
    }
}
