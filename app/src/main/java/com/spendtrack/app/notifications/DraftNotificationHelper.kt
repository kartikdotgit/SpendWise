package com.spendtrack.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.spendtrack.app.MainActivity
import com.spendtrack.app.R
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.reminders.ReminderWorker
import com.spendtrack.app.notifications.island.DraftQueuePresentation
import com.spendtrack.app.notifications.island.DraftQueuePresentationBuilder
import com.spendtrack.app.notifications.island.IslandNotificationIds
import com.spendtrack.app.notifications.island.IslandNotificationPreferences
import com.spendtrack.app.notifications.island.LiveUpdateNotificationHelper
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.ui.security.BiometricPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.flow.first
import com.spendtrack.app.widget.SpendTrackWidgetUpdater

internal data class DraftNotificationPresentation(
    val title: String,
    val contentText: String,
    val bigText: String,
    val subText: String,
    val showQuickActions: Boolean,
)

/**
 * Posts and updates Transaction Drafts notifications with Save, Edit, and Dismiss actions.
 *
 * When Island / Live Updates is enabled, all active drafts route through the unified single ID
 * [IslandNotificationIds.ID_DRAFT_QUEUE_LIVE] (`700_001`) so there are never duplicate cards.
 * When disabled, preserves the per-draft `600_000 + stableId` notifications.
 */
object DraftNotificationHelper {
    const val CHANNEL_ID = "spendtrack_transaction_drafts"
    const val CHANNEL_NAME = "Transaction Drafts"
    private const val NOTIFICATION_ID_OFFSET = IslandNotificationIds.LEGACY_DRAFT_OFFSET

    const val ACTION_OPEN_DRAFTS = "open_drafts"
    const val ACTION_EDIT_DRAFT = "edit_draft"
    const val ACTION_PAY_CARD = "pay_card"
    const val ACTION_OPEN_FIXED_DEPOSITS = "open_fixed_deposits"
    const val ACTION_OPEN_RECURRING = "open_recurring"
    const val EXTRA_ACTION = "extra_action"
    const val EXTRA_DRAFT_ID = "extra_draft_id"
    const val EXTRA_CARD_ID = "extra_card_id"
    const val EXTRA_CARD_AMOUNT_PAISE = "extra_card_amount_paise"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun notificationIdForDraft(draftId: Long): Int {
        val stableId = (draftId.coerceAtLeast(1L) - 1L) % 99_999L + 1L
        return NOTIFICATION_ID_OFFSET + stableId.toInt()
    }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Quiet notifications for captured transaction drafts awaiting review."
                setShowBadge(true)
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
    }

    internal fun buildPresentation(
        draft: PendingTransactionEntity,
        accountName: String?,
        categoryName: String?,
        sourceLabel: String,
        isMergedUpdate: Boolean,
        isLocked: Boolean,
    ): DraftNotificationPresentation {
        if (isLocked) {
            val lockedMsg = "Unlock SpendWise to inspect and review"
            return DraftNotificationPresentation(
                title = "SpendWise · Transaction draft captured",
                contentText = lockedMsg,
                bigText = lockedMsg,
                subText = "App lock active",
                showQuickActions = false,
            )
        }
        val typeLabel = when (draft.type) {
            TransactionType.EXPENSE -> "Expense"
            TransactionType.INCOME -> "Income"
            TransactionType.TRANSFER -> "Transfer"
        }
        val title = "$typeLabel Draft · ${formatIndianMoney(draft.amountPaise)}"
        val detailParts = buildList {
            add(draft.merchantName.ifBlank { "Transaction" })
            if (!accountName.isNullOrBlank()) add(accountName)
            if (!categoryName.isNullOrBlank()) add(categoryName)
        }
        val contentText = detailParts.joinToString(" · ")
        val bigText = buildString {
            append(contentText)
            if (!draft.utrOrRef.isNullOrBlank()) {
                append("\nRef: ").append(draft.utrOrRef)
            }
        }
        val subText = if (isMergedUpdate) "Updated · $sourceLabel" else sourceLabel
        return DraftNotificationPresentation(
            title = title,
            contentText = contentText,
            bigText = bigText,
            subText = subText,
            showQuickActions = true,
        )
    }

    internal suspend fun showOrUpdateDraftNotificationUnlocked(
        context: Context,
        draft: PendingTransactionEntity,
        isMergedUpdate: Boolean = false,
    ) {
        if (!NotificationAutoDraftPreferences.shouldPostQuickActionNotification(context)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        if (IslandNotificationPreferences.isEnabled(context)) {
            syncUnifiedDraftQueueUnlocked(context, DatabaseProvider.get(context), allowReFloat = !isMergedUpdate)
            return
        }

        LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.ID_DRAFT_QUEUE_LIVE)
        postLegacyDraftNotification(context, draft, isMergedUpdate)
    }

    suspend fun syncAfterDraftMutation(
        context: Context,
        mutatedDraftId: Long,
        previousNotificationId: Int? = null,
    ) {
        val db = DatabaseProvider.get(context)
        NotificationDraftRepository.withIngestionLock(db) {
            val active = activeLegacyDraftNotifications(context)
            val ids = setOf(
                notificationIdForDraft(mutatedDraftId),
                oldNotificationIdForDraft(mutatedDraftId),
                previousNotificationId,
            )
            active.filter { it in ids }.forEach { cancelNotificationById(context, it) }
            syncUnifiedDraftQueueUnlocked(context, db, allowReFloat = false)
        }
        SpendTrackWidgetUpdater.updateReviewDrafts(context)
    }

    suspend fun syncPrivacy(context: Context, allowReFloat: Boolean = false) = supervisorScope {
        val reminders = async { ReminderWorker.syncActivePrivacy(context) }
        try {
            val db = DatabaseProvider.get(context)
            NotificationDraftRepository.withIngestionLock(db) {
                val activeLegacyIds = activeLegacyDraftNotifications(context)
                // Clear old actions and OEM resources before querying fresh content.
                activeLegacyIds.forEach { cancelNotificationById(context, it) }
                LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.ID_DRAFT_QUEUE_LIVE)
                if (IslandNotificationPreferences.isEnabled(context)) {
                    syncUnifiedDraftQueueUnlocked(context, db, allowReFloat)
                } else if (activeLegacyIds.isNotEmpty() &&
                    NotificationAutoDraftPreferences.shouldPostQuickActionNotification(context) &&
                    LiveUpdateNotificationHelper.hasPostNotificationPermission(context)
                ) {
                    db.pendingTransactions().observeByStatus(PendingTransactionStatus.PENDING).first()
                        .filter { notificationIdForDraft(it.id) in activeLegacyIds || oldNotificationIdForDraft(it.id) in activeLegacyIds }
                        .forEach { postLegacyDraftNotification(context, it, isMergedUpdate = false) }
                }
            }
        } finally {
            reminders.await()
        }
    }

    suspend fun syncUnifiedDraftQueue(context: Context, allowReFloat: Boolean = false) {
        val db = DatabaseProvider.get(context)
        NotificationDraftRepository.withIngestionLock(db) {
            syncUnifiedDraftQueueUnlocked(context, db, allowReFloat)
        }
    }

    private suspend fun syncUnifiedDraftQueueUnlocked(
        context: Context,
        db: SpendTrackDatabase,
        allowReFloat: Boolean,
    ) {
        if (!IslandNotificationPreferences.isEnabled(context) ||
            !NotificationAutoDraftPreferences.shouldPostQuickActionNotification(context) ||
            !LiveUpdateNotificationHelper.hasPostNotificationPermission(context)
        ) {
            LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.ID_DRAFT_QUEUE_LIVE)
            return
        }

        activeLegacyDraftNotifications(context).forEach { cancelNotificationById(context, it) }
        val pendingDrafts = db.pendingTransactions().observeByStatus(PendingTransactionStatus.PENDING).first()

        if (pendingDrafts.isEmpty()) {
            LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.ID_DRAFT_QUEUE_LIVE)
            return
        }

        val isLocked = BiometricPreferences.isEnabled(context)
        val accountNames = if (isLocked) emptyMap() else {
            runCatching { db.accounts().observeAll().first() }
                .getOrDefault(emptyList())
                .associate { it.id to it.name }
        }
        val categoryNames = if (isLocked) emptyMap() else {
            runCatching { db.categories().observeAll().first() }
                .getOrDefault(emptyList())
                .associate { it.id to it.name }
        }

        when (
            val presentation = DraftQueuePresentationBuilder.build(
                pendingDrafts = pendingDrafts,
                accountNamesById = accountNames,
                categoryNamesById = categoryNames,
                isLocked = BiometricPreferences.isEnabled(context),
            )
        ) {
            DraftQueuePresentation.Empty ->
                LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.ID_DRAFT_QUEUE_LIVE)
            is DraftQueuePresentation.Active ->
                LiveUpdateNotificationHelper.postUnifiedDraftQueue(
                    context = context,
                    presentation = presentation,
                    allowReFloat = allowReFloat,
                )
        }
    }

    private suspend fun postLegacyDraftNotification(
        context: Context,
        draft: PendingTransactionEntity,
        isMergedUpdate: Boolean,
    ) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        ensureChannel(context)

        val isLocked = BiometricPreferences.isEnabled(context)
        val accounts = if (isLocked) emptyList() else {
            runCatching { DatabaseProvider.get(context).accounts().observeAll().first() }.getOrDefault(emptyList())
        }
        val categories = if (isLocked) emptyList() else {
            runCatching { DatabaseProvider.get(context).categories().observeAll().first() }.getOrDefault(emptyList())
        }

        val accountName = draft.matchedAccountId?.let { id -> accounts.firstOrNull { it.id == id }?.name }
        val destinationName = draft.destinationAccountId?.let { id -> accounts.firstOrNull { it.id == id }?.name }
        val formattedAccountLabel = if (draft.type == TransactionType.TRANSFER) {
            "${accountName ?: "Select source"} → ${destinationName ?: "Select destination"}"
        } else {
            accountName
        }
        val categoryName = if (draft.type == TransactionType.TRANSFER) null else {
            draft.suggestedCategoryId?.let { id -> categories.firstOrNull { it.id == id }?.name }
        }

        val appLabel = AllowlistedApps.mergedSourceDisplayName(
            draft.sourcePackage,
            draft.secondarySourcePackage,
        )
        val provenance = AllowlistedApps.sourceProvenanceLabel(
            draft.sourceChannels,
            draft.sourcePackage,
            draft.secondarySourcePackage,
        )
        val sourceLabel = if (draft.sourceCount > 1 && provenance.isNotBlank()) {
            "$appLabel ($provenance)"
        } else {
            appLabel
        }
        val presentation = buildPresentation(
            draft = draft,
            accountName = formattedAccountLabel,
            categoryName = categoryName,
            sourceLabel = sourceLabel,
            isMergedUpdate = isMergedUpdate,
            isLocked = BiometricPreferences.isEnabled(context),
        )
        val notificationId = notificationIdForDraft(draft.id)

        val openDraftsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("spendtrack://draft/${draft.id}/inbox")
            putExtra(EXTRA_ACTION, ACTION_OPEN_DRAFTS)
            putExtra(EXTRA_DRAFT_ID, draft.id)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId * 10,
            openDraftsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_rupee)
            .setContentTitle(presentation.title)
            .setContentText(presentation.contentText)
            .setSubText(presentation.subText)
            .setContentIntent(contentPendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (presentation.bigText.isNotBlank() &&
            (presentation.bigText != presentation.contentText || presentation.bigText.contains('\n'))
        ) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(presentation.bigText))
        }

        if (presentation.showQuickActions) {
            val saveIntent = Intent(context, DraftActionReceiver::class.java).apply {
                action = DraftActionReceiver.ACTION_SAVE_DRAFT
                data = Uri.parse("spendtrack://draft/${draft.id}/save")
                putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, draft.id)
                putExtra(DraftActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            val savePendingIntent = PendingIntent.getBroadcast(
                context,
                notificationId * 10 + 1,
                saveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val editIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                data = Uri.parse("spendtrack://draft/${draft.id}/edit")
                putExtra(EXTRA_ACTION, ACTION_EDIT_DRAFT)
                putExtra(EXTRA_DRAFT_ID, draft.id)
            }
            val editPendingIntent = PendingIntent.getActivity(
                context,
                notificationId * 10 + 2,
                editIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val dismissIntent = Intent(context, DraftActionReceiver::class.java).apply {
                action = DraftActionReceiver.ACTION_DISMISS_DRAFT
                data = Uri.parse("spendtrack://draft/${draft.id}/dismiss")
                putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, draft.id)
                putExtra(DraftActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            val dismissPendingIntent = PendingIntent.getBroadcast(
                context,
                notificationId * 10 + 3,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            builder
                .addAction(0, "Save", savePendingIntent)
                .addAction(0, "Edit", editPendingIntent)
                .addAction(0, "Dismiss", dismissPendingIntent)
        }

        manager.notify(notificationId, builder.build())
    }

    private fun oldNotificationIdForDraft(draftId: Long): Int =
        NOTIFICATION_ID_OFFSET + (draftId.toInt() and 0x03FF_FFFF).coerceAtLeast(1)

    private fun activeLegacyDraftNotifications(context: Context): List<Int> =
        context.getSystemService<NotificationManager>()?.activeNotifications.orEmpty()
            .filter { it.notification.channelId == CHANNEL_ID && it.tag == null }
            .map { it.id }

    private fun cancelNotificationById(context: Context, notificationId: Int) {
        context.getSystemService<NotificationManager>()?.cancel(notificationId)
    }
}
