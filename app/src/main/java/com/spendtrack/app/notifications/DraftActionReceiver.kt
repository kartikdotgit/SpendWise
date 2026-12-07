package com.spendtrack.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.notifications.island.IslandNotificationIds
import com.spendtrack.app.notifications.island.IslandNotificationPreferences
import com.spendtrack.app.ui.DefaultAccountPreferences
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed class DraftActionOutcome {
    data class Saved(val transactionId: Long) : DraftActionOutcome()
    data object Dismissed : DraftActionOutcome()
    data object AlreadyHandledOrIgnored : DraftActionOutcome()
    data class NeedsEdit(val reason: String) : DraftActionOutcome()
}

/**
 * Pure, testable idempotent executor for Save / Dismiss notification actions.
 */
object DraftActionExecutor {
    suspend fun execute(
        action: String?,
        draftId: Long,
        repository: NotificationDraftRepository,
        fallbackDefaultAccountId: Long? = null
    ): DraftActionOutcome {
        if (draftId <= 0L) return DraftActionOutcome.AlreadyHandledOrIgnored
        return when (action) {
            DraftActionReceiver.ACTION_SAVE_DRAFT -> {
                when (val result = repository.approveDraft(draftId, fallbackDefaultAccountId)) {
                    is ApproveResult.Approved -> DraftActionOutcome.Saved(result.transactionId)
                    ApproveResult.AlreadyHandled -> DraftActionOutcome.AlreadyHandledOrIgnored
                    is ApproveResult.NeedsAttention -> DraftActionOutcome.NeedsEdit(result.reason)
                }
            }
            DraftActionReceiver.ACTION_DISMISS_DRAFT -> {
                val dismissed = repository.dismissDraft(draftId)
                if (dismissed) DraftActionOutcome.Dismissed
                else DraftActionOutcome.AlreadyHandledOrIgnored
            }
            else -> DraftActionOutcome.AlreadyHandledOrIgnored
        }
    }
}

/**
 * Handles background Save and Dismiss actions from Transaction Drafts shade notifications.
 */
class DraftActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val draftId = intent.getLongExtra(EXTRA_DRAFT_ID, -1L)
        val notificationId = intent.getIntExtra(
            EXTRA_NOTIFICATION_ID,
            if (draftId > 0L) DraftNotificationHelper.notificationIdForDraft(draftId) else -1
        )
        if (draftId <= 0L) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            var shouldSyncOrCancel = false
            try {
                val db = DatabaseProvider.get(appContext)
                val repo = NotificationDraftRepository(appContext, db)
                val fallbackDefaultAccountId = DefaultAccountPreferences.getDefaultAccountId(appContext)
                val outcome = DraftActionExecutor.execute(action, draftId, repo, fallbackDefaultAccountId)
                when (outcome) {
                    is DraftActionOutcome.Saved -> {
                        shouldSyncOrCancel = true
                        runCatching {
                            db.accounts().observeAll().first()
                                .filter { it.isCreditCard && it.balancePaise <= 0L }
                                .forEach { com.spendtrack.app.reminders.ReminderWorker.cancelCardReminder(appContext, it.id) }
                        }
                        runCatching { SpendTrackWidgetUpdater.updateAll(appContext) }
                    }
                    DraftActionOutcome.Dismissed,
                    DraftActionOutcome.AlreadyHandledOrIgnored -> {
                        shouldSyncOrCancel = true
                    }
                    is DraftActionOutcome.NeedsEdit -> {
                        // Leave notification intact so user can tap it to pick missing account/destination
                        shouldSyncOrCancel = false
                    }
                }
            } catch (_: Exception) {
                shouldSyncOrCancel = false
            } finally {
                if (shouldSyncOrCancel) {
                    if (notificationId > 0 && notificationId != IslandNotificationIds.ID_DRAFT_QUEUE_LIVE) {
                        DraftNotificationHelper.cancelNotificationById(appContext, notificationId)
                    }
                    if (IslandNotificationPreferences.isEnabled(appContext)) {
                        runCatching { DraftNotificationHelper.syncAfterDraftMutation(appContext, draftId) }
                    } else {
                        DraftNotificationHelper.cancelNotificationById(appContext, notificationId)
                        DraftNotificationHelper.cancelDraftNotification(appContext, draftId)
                    }
                }
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SAVE_DRAFT = "${BuildConfig.APPLICATION_ID}.notifications.ACTION_SAVE_DRAFT"
        const val ACTION_DISMISS_DRAFT = "${BuildConfig.APPLICATION_ID}.notifications.ACTION_DISMISS_DRAFT"
        const val EXTRA_DRAFT_ID = "extra_draft_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}
