package com.spendtrack.app.notifications.island

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.getSystemService

/**
 * Deterministic notification IDs and channel definitions for Island / Live Updates.
 *
 * ID bands are intentionally disjoint across subsystems:
 * - Legacy per-draft fallback: 600_000 + stableDraftId
 * - Unified draft queue live card: 700_001
 * - Batch PDF import progress: 700_002
 * - Active-shade backfill burst progress: 700_003
 * - Settings test notifications: 700_901, 700_902
 * - Card due reminders: 800_000 + masked cardId
 * - Loan due reminders: 900_000 + bounded loanId
 * - Fixed deposit reminders: 950_000 + bounded fdId
 * - Recurring / SIP reminders: 960_000 + bounded recurringId
 */
object IslandNotificationIds {
    const val LEGACY_DRAFT_OFFSET = 600_000
    const val ID_DRAFT_QUEUE_LIVE = 700_001
    const val ID_PDF_IMPORT_PROGRESS = 700_002
    const val ID_BACKFILL_PROGRESS = 700_003
    const val ID_TEST_INSTANT_PILL = 700_901
    const val ID_TEST_ONGOING_PROGRESS = 700_902
    const val CARD_REMINDER_OFFSET = 800_000
    const val LOAN_REMINDER_OFFSET = 900_000
    const val FD_REMINDER_OFFSET = 950_000
    const val RECURRING_REMINDER_OFFSET = 960_000

    fun cardReminderId(cardId: Long): Int {
        val stable = (cardId.toInt() and 0x0000_FFFF).let { if (it == 0) 1 else it }
        return CARD_REMINDER_OFFSET + stable
    }

    fun loanReminderId(loanId: Long): Int {
        val stable = if (loanId <= 0L) 1 else (((loanId - 1L) % 49_999L) + 1L).toInt()
        return LOAN_REMINDER_OFFSET + stable
    }

    fun fdReminderId(fdId: Long): Int {
        val stable = if (fdId <= 0L) 1 else (((fdId - 1L) % 9_999L) + 1L).toInt()
        return FD_REMINDER_OFFSET + stable
    }

    fun recurringReminderId(recurringId: Long): Int {
        val stable = if (recurringId <= 0L) 1 else (((recurringId - 1L) % 39_999L) + 1L).toInt()
        return RECURRING_REMINDER_OFFSET + stable
    }
}

object IslandNotificationChannels {
    const val CHANNEL_LIVE_UPDATES = "spendtrack_live_updates"
    const val CHANNEL_LIVE_UPDATES_NAME = "Live Updates & Progress"

    const val CHANNEL_DRAFT_PILLS = "spendtrack_draft_pills"
    const val CHANNEL_DRAFT_PILLS_NAME = "Transaction Draft Alerts"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        if (manager.getNotificationChannel(CHANNEL_LIVE_UPDATES) == null) {
            val liveChannel = NotificationChannel(
                CHANNEL_LIVE_UPDATES,
                CHANNEL_LIVE_UPDATES_NAME,
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Silent ongoing Live Updates for reviewable drafts, PDF statement imports, and urgent due reminders."
                setShowBadge(true)
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(liveChannel)
        }
        if (manager.getNotificationChannel(CHANNEL_DRAFT_PILLS) == null) {
            val draftPillChannel = NotificationChannel(
                CHANNEL_DRAFT_PILLS,
                CHANNEL_DRAFT_PILLS_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Silent pop-out transaction draft alerts for Hyper Island and Android Live Updates."
                setShowBadge(true)
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(draftPillChannel)
        }
    }
}
