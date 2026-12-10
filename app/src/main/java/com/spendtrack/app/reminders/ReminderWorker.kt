package com.spendtrack.app.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spendtrack.app.MainActivity
import com.spendtrack.app.R
import com.spendtrack.app.data.backup.DailyBackupManager
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.island.IslandActionItem
import com.spendtrack.app.notifications.island.IslandCompactFormatter
import com.spendtrack.app.notifications.island.IslandNotificationChannels
import com.spendtrack.app.notifications.island.IslandNotificationIds
import com.spendtrack.app.notifications.island.IslandNotificationPreferences
import com.spendtrack.app.notifications.island.LiveUpdateNotificationHelper
import com.spendtrack.app.notifications.island.ReminderActionReceiver
import com.spendtrack.app.notifications.island.ReminderPresentationBuilder
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.sync.engine.SyncExecutionLock
import com.spendtrack.app.sync.remote.CloudAuthManagerProvider
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.remote.SupabaseClientProvider
import com.spendtrack.app.ui.dashboard.CreditCardBillCalculator
import com.spendtrack.app.domain.formatIndianTrimmedMoney
import com.spendtrack.app.ui.security.BiometricPreferences
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (SyncPreferences.isCloudSyncEnabled(applicationContext) &&
            SupabaseClientProvider.isConfigured() &&
            !SyncPreferences.isInitialPullCompleted(applicationContext)
        ) {
            val authManager = CloudAuthManagerProvider.get(applicationContext)
            runWorkerCatching { authManager.refreshState() }
            if (authManager.authState.value is CloudAuthState.SignedIn &&
                !SyncPreferences.isInitialPullCompleted(applicationContext)
            ) {
                return Result.success()
            }
        }
        val today = LocalDate.now()
        val database = DatabaseProvider.get(applicationContext)
        val repository = FinanceRepository(database)
        var newlyMaturedFds: List<FixedDepositEntity> = emptyList()
        return SyncExecutionLock.mutex.withLock {
            runDailyTasks(
                onMatureDeposits = {
                    newlyMaturedFds = repository.matureDueDepositsWithDetails(today.toEpochDay())
                },
                onRecurringTransactions = {
                    val recurringResult = repository.processDueRecurringTransactionsWithDetails(today.toEpochDay())
                    recurringResult.processedScheduleIds.forEach { scheduleId ->
                        cancelRecurringReminder(applicationContext, scheduleId)
                    }
                },
                onSavingsInterest = { repository.processDueSavingsInterest(today) },
                onDailyBackup = { DailyBackupManager.performDailyBackup(applicationContext, database, today).getOrThrow() },
                onUpdateWidgets = { SpendTrackWidgetUpdater.updateAll(applicationContext) },
                onSendReminders = { sendDueReminders(applicationContext, database, today, newlyMaturedFds) },
            )
        }
    }

    companion object {
        private const val TAG = "ReminderWorker"
        private const val CHANNEL_ID = "spendtrack_reminders"

        private suspend fun sendDueReminders(
            context: Context,
            database: SpendTrackDatabase,
            today: LocalDate,
            newlyMaturedFds: List<FixedDepositEntity> = emptyList(),
            activeIds: Set<Int>? = null,
        ) {
            if (!ReminderPreferences.isNotificationsEnabled(context)) {
                cancelAllReminders(context)
                return
            }
            val todayEpochDay = today.toEpochDay()
            val lastEvaluatedDay = ReminderPreferences.lastEvaluatedEpochDay(context, todayEpochDay)
            val todayStartMs = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val postedTodayIds = if (activeIds == null) {
                activeReminders(context).filter { it.postTime >= todayStartMs }.map { it.id }.toSet()
            } else {
                emptySet()
            }
            val refreshing = activeIds != null
            var evaluationSucceeded = true
            runWorkerCatching { ReminderPreferences.pruneOldNotifications(context) }
                .onFailure { logError("Failed to prune reminder preferences", it) }

            val cardLeadTimes = ReminderPreferences.cardLeadTimes(context)
            val loanLeadTimes = ReminderPreferences.loanLeadTimes(context)
            val urgentDays = IslandNotificationPreferences.getUrgentReminderDays(context)
            val isLocked = BiometricPreferences.isEnabled(context)
            val allAccounts = database.accounts().observeAll().first()
            val allCategories = database.categories().observeAll().first()
            val hasCycleCard = allAccounts.any { it.isCreditCard && it.statementCycleDay != null }
            val recentTxns = if (hasCycleCard) {
                val startEpoch = today.minusDays(35).toEpochDay()
                val endEpoch = today.toEpochDay()
                database.transactions().getDateRange(startEpoch, endEpoch)
            } else {
                emptyList()
            }

            runWorkerCatching {
                allAccounts.filter { it.isCreditCard }.forEach { card ->
                    val notifId = IslandNotificationIds.cardReminderId(card.id)
                    if (activeIds != null && notifId !in activeIds) return@forEach
                    if (card.dueDay == null || card.balancePaise <= 0L) {
                        cancelCardReminder(context, card.id)
                        return@forEach
                    }
                    val rawDueDay = card.dueDay
                    val due = computeNextDueDate(rawDueDay, today)
                    val daysUntil = ChronoUnit.DAYS.between(today, due)
                    val isUrgent = urgentDays >= 0 && daysUntil in 0L..urgentDays.toLong()
                    val leadDay = latestReminderLeadDay(cardLeadTimes, due.toEpochDay(), todayEpochDay, lastEvaluatedDay)
                    if (!refreshing && leadDay == null && !isUrgent) {
                        if (notifId !in postedTodayIds) {
                            cancelCardReminder(context, card.id)
                        }
                        return@forEach
                    }

                    val pendingBill = if (card.statementCycleDay != null) {
                        CreditCardBillCalculator.calculatePendingBill(card, recentTxns, today)
                    } else {
                        null
                    }
                    if (card.statementCycleDay != null && pendingBill == null) {
                        cancelCardReminder(context, card.id)
                        return@forEach
                    }
                    val payableAmountPaise = pendingBill?.statementAmountPaise ?: card.balancePaise
                    val notifKey = "card_${card.id}_${due}_${leadDay ?: daysUntil}"
                    if (!refreshing && ReminderPreferences.hasBeenNotified(context, notifKey)) return@forEach

                    val dueLabel = when (daysUntil) {
                        0L -> "today"
                        1L -> "tomorrow"
                        else -> "in ${daysUntil}d"
                    }
                    val shortBadge = IslandCompactFormatter.formatCardDueChip(
                        cardName = card.name,
                        daysUntil = daysUntil,
                        isLocked = isLocked,
                    )

                    val title = if (isLocked) "Card payment due" else "${card.name} bill due $dueLabel"
                    val text = if (isLocked) {
                        "Unlock SpendWise to view card balance and pay"
                    } else {
                        "${formatIndianTrimmedMoney(payableAmountPaise)} due on $due"
                    }
                    val pillTitle = if (isLocked) shortBadge else formatIndianTrimmedMoney(payableAmountPaise)
                    val pillSubtitle = if (isLocked) "Card due" else "${card.name} · $shortBadge"

                    val payIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        data = Uri.parse("spendtrack://card/${card.id}/pay")
                        putExtra(DraftNotificationHelper.EXTRA_ACTION, DraftNotificationHelper.ACTION_PAY_CARD)
                        putExtra(DraftNotificationHelper.EXTRA_CARD_ID, card.id)
                        putExtra(DraftNotificationHelper.EXTRA_CARD_AMOUNT_PAISE, payableAmountPaise)
                    }
                    val payPending = PendingIntent.getActivity(
                        context,
                        notifId * 10 + 1,
                        payIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )

                    dispatchReminderNotification(
                        context = context,
                        notifId = notifId,
                        notifKey = notifKey,
                        title = title,
                        text = text,
                        shortCriticalText = shortBadge,
                        pillTitle = pillTitle,
                        pillSubtitle = pillSubtitle,
                        isUrgentPromoted = isUrgent,
                        refreshing = refreshing,
                        renderedLocked = isLocked,
                        contentIntent = payPending,
                        primaryAction = if (isLocked) null else payPending,
                        businessKey = "spendwise_card_due",
                    )
                }
            }.onFailure {
                evaluationSucceeded = false
                logError("Failed while sending card due reminders", it)
            }

            runWorkerCatching {
                database.loans().observeAll().first().forEach { loan ->
                    val notifId = IslandNotificationIds.loanReminderId(loan.id)
                    if (activeIds != null && notifId !in activeIds) return@forEach
                    if (loan.currentOutstandingPaise <= 0L) {
                        cancelLoanReminder(context, loan.id)
                        return@forEach
                    }
                    val due = LocalDate.ofEpochDay(loan.nextDueEpochDay)
                    val daysUntil = ChronoUnit.DAYS.between(today, due)
                    val isUrgent = urgentDays >= 0 && daysUntil in 0L..urgentDays.toLong()
                    val leadDay = latestReminderLeadDay(loanLeadTimes, due.toEpochDay(), todayEpochDay, lastEvaluatedDay)
                    if (!refreshing && leadDay == null && !isUrgent) {
                        if (notifId !in postedTodayIds) {
                            cancelLoanReminder(context, loan.id)
                        }
                        return@forEach
                    }

                    val notifKey = "loan_${loan.id}_${due}_${leadDay ?: daysUntil}"
                    if (!refreshing && ReminderPreferences.hasBeenNotified(context, notifKey)) return@forEach

                    val dueLabel = when (daysUntil) {
                        0L -> "today"
                        1L -> "tomorrow"
                        else -> "in ${daysUntil}d"
                    }
                    val shortBadge = IslandCompactFormatter.formatLoanDueChip(
                        daysUntil = daysUntil,
                        isLocked = isLocked,
                    )
                    val title = if (isLocked) "Loan EMI due" else "${loan.name} EMI due $dueLabel"
                    val text = if (isLocked) {
                        "Unlock SpendWise to inspect loan EMI details"
                    } else {
                        "${formatIndianTrimmedMoney(loan.emiPaise)} due on $due"
                    }
                    val pillTitle = if (isLocked) shortBadge else formatIndianTrimmedMoney(loan.emiPaise)
                    val pillSubtitle = if (isLocked) "Loan due" else "${loan.name} · $shortBadge"

                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    val openPending = PendingIntent.getActivity(
                        context,
                        notifId * 10,
                        openAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )

                    dispatchReminderNotification(
                        context = context,
                        notifId = notifId,
                        notifKey = notifKey,
                        title = title,
                        text = text,
                        shortCriticalText = shortBadge,
                        pillTitle = pillTitle,
                        pillSubtitle = pillSubtitle,
                        isUrgentPromoted = isUrgent,
                        refreshing = refreshing,
                        renderedLocked = isLocked,
                        contentIntent = openPending,
                        primaryAction = null,
                        businessKey = "spendwise_loan_due",
                    )
                }
            }.onFailure {
                evaluationSucceeded = false
                logError("Failed while sending loan due reminders", it)
            }

            runWorkerCatching {
                val allDeposits = database.fixedDeposits().observeAll().first()
                val matured = if (activeIds == null) newlyMaturedFds else allDeposits.filter {
                    it.status == FixedDepositStatus.MATURED &&
                        IslandNotificationIds.fdReminderId(it.id) in activeIds
                }
                val maturedIds = matured.map { it.id }.toSet()
                allDeposits.forEach { fd ->
                    if (activeIds != null && IslandNotificationIds.fdReminderId(fd.id) !in activeIds) return@forEach
                    if (fd.id in maturedIds || fd.status != FixedDepositStatus.ACTIVE) return@forEach
                    val presentation = ReminderPresentationBuilder.buildFdPreMaturity(
                        fd = fd,
                        today = today,
                        urgentReminderDays = if (refreshing) Int.MAX_VALUE else urgentDays,
                        isLocked = isLocked,
                    ) ?: run {
                        if (refreshing) LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.fdReminderId(fd.id))
                        return@forEach
                    }
                    if (!refreshing && ReminderPreferences.hasBeenNotified(context, presentation.notifKey)) {
                        return@forEach
                    }
                    val viewFdPending = buildViewFdPendingIntent(
                        context = context,
                        fdId = fd.id,
                        notifId = presentation.notificationId,
                        clearOnTap = false,
                    )
                    dispatchReminderNotification(
                        context = context,
                        notifId = presentation.notificationId,
                        notifKey = presentation.notifKey,
                        title = presentation.title,
                        text = presentation.text,
                        shortCriticalText = presentation.shortCriticalText,
                        pillTitle = presentation.pillTitle,
                        pillSubtitle = presentation.pillSubtitle,
                        isUrgentPromoted = true,
                        refreshing = refreshing,
                        renderedLocked = isLocked,
                        contentIntent = viewFdPending,
                        primaryActionLabel = "View FD",
                        primaryAction = viewFdPending,
                        subText = "Fixed Deposits",
                        autoCancelOverride = presentation.autoCancel,
                        timeoutAfterMs = presentation.autoTimeoutMs,
                        hyperOsOngoingOverride = presentation.hyperOsOngoing,
                        highlightColorHex = "#1E6F50",
                        businessKey = "spendwise_fd_due",
                        diagnosticLabel = "FD Maturity Countdown",
                    )
                }
                notifyMaturedDeposits(context, matured, isLocked = isLocked, refreshing = refreshing)
            }.onFailure {
                evaluationSucceeded = false
                logError("Failed while sending fixed deposit reminders", it)
            }

            runWorkerCatching {
                val accountNamesById = if (isLocked) emptyMap() else allAccounts.associate { it.id to it.name }
                val categoryNamesById = if (isLocked) emptyMap() else allCategories.associate { it.id to it.name }
                database.recurringTransactions().observeAll().first().forEach { schedule ->
                    if (activeIds != null && IslandNotificationIds.recurringReminderId(schedule.id) !in activeIds) return@forEach
                    if (!schedule.isEnabled ||
                        (schedule.endDateEpochDay != null && schedule.nextOccurrenceEpochDay > schedule.endDateEpochDay)
                    ) {
                        cancelRecurringReminder(context, schedule.id)
                        return@forEach
                    }
                    val presentation = ReminderPresentationBuilder.buildRecurringReminder(
                        schedule = schedule,
                        accountName = accountNamesById[schedule.accountId],
                        categoryName = categoryNamesById[schedule.categoryId],
                        today = today,
                        urgentReminderDays = if (refreshing) Int.MAX_VALUE else urgentDays,
                        isLocked = isLocked,
                    ) ?: run {
                        if (refreshing) cancelRecurringReminder(context, schedule.id)
                        return@forEach
                    }
                    if (!refreshing && ReminderPreferences.hasBeenNotified(context, presentation.notifKey)) {
                        return@forEach
                    }
                    val viewScheduleIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        data = Uri.parse("spendtrack://recurring/${schedule.id}/view")
                        putExtra(DraftNotificationHelper.EXTRA_ACTION, DraftNotificationHelper.ACTION_OPEN_RECURRING)
                    }
                    val viewSchedulePending = PendingIntent.getActivity(
                        context,
                        presentation.notificationId * 10 + 1,
                        viewScheduleIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    val pauseAction = if (presentation.showPauseAction) {
                        val pauseIntent = Intent(context, ReminderActionReceiver::class.java).apply {
                            action = ReminderActionReceiver.ACTION_PAUSE_RECURRING
                            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                            data = Uri.parse("spendtrack://recurring/${schedule.id}/pause")
                            putExtra(ReminderActionReceiver.EXTRA_RECURRING_ID, schedule.id)
                            putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, presentation.notificationId)
                            putExtra(ReminderActionReceiver.EXTRA_REMINDER_DISMISS_KEY, presentation.notifKey)
                        }
                        val pausePending = PendingIntent.getBroadcast(
                            context,
                            presentation.notificationId * 10 + 3,
                            pauseIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        IslandActionItem(
                            key = "pause_recurring_${schedule.id}",
                            title = "Pause",
                            pendingIntent = pausePending,
                            isBroadcastAction = true,
                            isPrimary = false,
                        )
                    } else {
                        null
                    }
                    dispatchReminderNotification(
                        context = context,
                        notifId = presentation.notificationId,
                        notifKey = presentation.notifKey,
                        title = presentation.title,
                        text = presentation.text,
                        shortCriticalText = presentation.shortCriticalText,
                        pillTitle = presentation.pillTitle,
                        pillSubtitle = presentation.pillSubtitle,
                        isUrgentPromoted = true,
                        refreshing = refreshing,
                        renderedLocked = isLocked,
                        contentIntent = viewSchedulePending,
                        primaryActionLabel = "View Schedule",
                        primaryAction = viewSchedulePending,
                        secondaryAction = pauseAction,
                        subText = "Recurring",
                        businessKey = "spendwise_recurring_due",
                        diagnosticLabel = "Recurring Reminder",
                    )
                }
            }.onFailure {
                evaluationSucceeded = false
                logError("Failed while sending recurring reminders", it)
            }
            if (!refreshing && evaluationSucceeded &&
                ReminderPreferences.isNotificationsEnabled(context) &&
                LiveUpdateNotificationHelper.hasPostNotificationPermission(context)
            ) {
                ReminderPreferences.markEvaluated(context, todayEpochDay)
            }
        }

        private val notificationLock = Any()

        private fun activeReminders(context: Context) =
            context.getSystemService<NotificationManager>()?.activeNotifications.orEmpty().filter {
                it.tag == null && it.id in 800_001..999_999 &&
                    it.notification.channelId in setOf(CHANNEL_ID, IslandNotificationChannels.CHANNEL_LIVE_UPDATES)
            }

        private fun isActiveReminder(context: Context, id: Int): Boolean =
            activeReminders(context).any { it.id == id }

        fun cancelAllReminders(context: Context) = synchronized(notificationLock) {
            val manager = context.getSystemService<NotificationManager>() ?: return@synchronized
            activeReminders(context).forEach { manager.cancel(it.id) }
        }

        suspend fun syncActivePrivacy(context: Context) {
            val activeIds = synchronized(notificationLock) {
                val manager = context.getSystemService<NotificationManager>() ?: return
                val active = activeReminders(context)
                if (!ReminderPreferences.isNotificationsEnabled(context)) {
                    active.forEach { manager.cancel(it.id) }
                    return
                }
                if (BiometricPreferences.isEnabled(context)) {
                    active.forEach { item ->
                        val notification = Notification.Builder(context, item.notification.channelId)
                            .setSmallIcon(R.drawable.ic_notif_card)
                            .setContentTitle("SpendWise reminder")
                            .setContentText("Unlock SpendWise to view details")
                            .setContentIntent(item.notification.contentIntent)
                            .setOnlyAlertOnce(true)
                            .setOngoing(item.isOngoing)
                            .setVisibility(Notification.VISIBILITY_PRIVATE)
                            .build()
                        manager.notify(item.id, notification)
                    }
                }
                active.map { it.id }.toSet()
            }
            if (activeIds.isNotEmpty()) {
                sendDueReminders(context, DatabaseProvider.get(context), LocalDate.now(), activeIds = activeIds)
            }
        }

        internal fun latestReminderLeadDay(
            leadTimes: ReminderLeadTimes,
            dueEpochDay: Long,
            todayEpochDay: Long,
            lastEvaluatedEpochDay: Long,
        ): Long? {
            if (dueEpochDay < todayEpochDay) return null
            val previousDay = minOf(lastEvaluatedEpochDay, todayEpochDay - 1L)
            return listOf(leadTimes.firstDays.toLong(), leadTimes.secondDays.toLong())
                .filter { dueEpochDay - it in (previousDay + 1L)..todayEpochDay }
                .minOrNull()
        }

        private fun logError(message: String, error: Throwable) {
            runCatching { Log.e(TAG, "$message (${error::class.java.simpleName})") }
        }

        private fun buildViewFdPendingIntent(
            context: Context,
            fdId: Long,
            notifId: Int,
            clearOnTap: Boolean,
        ): PendingIntent {
            val viewIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                data = Uri.parse("spendtrack://fd/$fdId/view")
                putExtra(DraftNotificationHelper.EXTRA_ACTION, DraftNotificationHelper.ACTION_OPEN_FIXED_DEPOSITS)
                if (clearOnTap) {
                    putExtra(DraftNotificationHelper.EXTRA_NOTIFICATION_ID, notifId)
                }
            }
            return PendingIntent.getActivity(
                context,
                notifId * 10 + 1,
                viewIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun notifyMaturedDeposits(
            context: Context,
            maturedDeposits: List<FixedDepositEntity>,
            isLocked: Boolean = BiometricPreferences.isEnabled(context),
            refreshing: Boolean = false,
        ) {
            if (maturedDeposits.isEmpty()) return
            if (!ReminderPreferences.isNotificationsEnabled(context)) return
            maturedDeposits.forEach { fd ->
                val presentation = ReminderPresentationBuilder.buildFdMaturedCredit(fd = fd, isLocked = isLocked)
                if (!refreshing && ReminderPreferences.hasBeenNotified(context, presentation.notifKey)) return@forEach
                val viewFdPending = buildViewFdPendingIntent(
                    context = context,
                    fdId = fd.id,
                    notifId = presentation.notificationId,
                    clearOnTap = true,
                )
                dispatchReminderNotification(
                    context = context,
                    notifId = presentation.notificationId,
                    notifKey = presentation.notifKey,
                    title = presentation.title,
                    text = presentation.text,
                    shortCriticalText = presentation.shortCriticalText,
                    pillTitle = presentation.pillTitle,
                    pillSubtitle = presentation.pillSubtitle,
                    isUrgentPromoted = true,
                    refreshing = refreshing,
                    renderedLocked = isLocked,
                    contentIntent = viewFdPending,
                    primaryActionLabel = "View FD",
                    primaryAction = viewFdPending,
                    subText = "Fixed Deposits",
                    autoCancelOverride = presentation.autoCancel,
                    timeoutAfterMs = presentation.autoTimeoutMs,
                    hyperOsOngoingOverride = presentation.hyperOsOngoing,
                    highlightColorHex = "#1E6F50",
                    businessKey = "spendwise_fd_matured",
                    diagnosticLabel = "FD Matured Credit",
                )
            }
        }

        private fun dispatchReminderNotification(
            context: Context,
            notifId: Int,
            notifKey: String,
            title: String,
            text: String,
            shortCriticalText: String,
            pillTitle: String,
            pillSubtitle: String,
            isUrgentPromoted: Boolean,
            contentIntent: PendingIntent,
            primaryAction: PendingIntent?,
            businessKey: String,
            refreshing: Boolean,
            renderedLocked: Boolean,
            primaryActionLabel: String = "Pay Now",
            secondaryAction: IslandActionItem? = null,
            subText: String = "Reminders",
            autoCancelOverride: Boolean? = null,
            timeoutAfterMs: Long? = null,
            hyperOsOngoingOverride: Boolean? = null,
            highlightColorHex: String = "#B45309",
            diagnosticLabel: String = "Due Reminder",
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }

            val manager = context.getSystemService<NotificationManager>() ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "SpendWise reminders", NotificationManager.IMPORTANCE_DEFAULT),
            )

            val dismissIntent = Intent(context, ReminderActionReceiver::class.java).apply {
                action = ReminderActionReceiver.ACTION_DISMISS_REMINDER
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                data = Uri.parse("spendtrack://reminder/$notifId/dismiss")
                putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
                putExtra(ReminderActionReceiver.EXTRA_REMINDER_DISMISS_KEY, notifKey)
            }
            val dismissPending = PendingIntent.getBroadcast(
                context,
                notifId * 10 + 2,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            synchronized(notificationLock) {
                if (!ReminderPreferences.isNotificationsEnabled(context) ||
                    renderedLocked != BiometricPreferences.isEnabled(context) ||
                    (refreshing && !isActiveReminder(context, notifId))
                ) return
                val diag = LiveUpdateNotificationHelper.postDueReminder(
                    context = context,
                    notificationId = notifId,
                    channelId = CHANNEL_ID,
                    title = title,
                    text = text,
                    shortCriticalText = shortCriticalText,
                    pillTitle = pillTitle,
                    pillSubtitle = pillSubtitle,
                    isUrgentPromoted = isUrgentPromoted,
                    contentIntent = contentIntent,
                    payNowAction = primaryAction.takeUnless { renderedLocked },
                    dismissAction = dismissPending.takeUnless { renderedLocked },
                    businessKey = businessKey,
                    primaryActionLabel = primaryActionLabel,
                    secondaryAction = secondaryAction.takeUnless { renderedLocked },
                    subText = subText,
                    autoCancelOverride = autoCancelOverride,
                    timeoutAfterMs = timeoutAfterMs,
                    hyperOsOngoingOverride = hyperOsOngoingOverride,
                    highlightColorHex = highlightColorHex,
                    diagnosticLabel = diagnosticLabel,
                    allowReFloat = !refreshing,
                )
                if (diag != null && !refreshing) {
                    ReminderPreferences.markNotified(context, notifKey)
                }
            }
        }

        fun cancelCardReminder(context: Context, cardId: Long) {
            LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.cardReminderId(cardId))
        }

        fun cancelLoanReminder(context: Context, loanId: Long) {
            LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.loanReminderId(loanId))
        }

        fun cancelFdReminder(context: Context, fdId: Long) {
            LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.fdReminderId(fdId))
        }

        fun cancelRecurringReminder(context: Context, recurringId: Long) {
            LiveUpdateNotificationHelper.cancel(context, IslandNotificationIds.recurringReminderId(recurringId))
        }

        suspend fun cancelCardReminderIfSettled(
            context: Context,
            database: SpendTrackDatabase,
            cardId: Long,
        ) {
            val card = database.accounts().getById(cardId) ?: return
            if (!card.isCreditCard) return
            if (card.balancePaise <= 0L) {
                cancelCardReminder(context, cardId)
                return
            }
            if (card.statementCycleDay != null) {
                val txns = database.transactions().observeAll().first()
                val pending = CreditCardBillCalculator.calculatePendingBill(card, txns)
                if (pending == null) {
                    cancelCardReminder(context, cardId)
                }
            }
        }

        suspend fun cancelLoanReminderIfSettled(
            context: Context,
            database: SpendTrackDatabase,
            loanId: Long,
        ) {
            val loan = database.loans().getById(loanId) ?: return
            if (loan.currentOutstandingPaise <= 0L) {
                cancelLoanReminder(context, loanId)
            }
        }

        internal suspend fun runDailyTasks(
            onMatureDeposits: suspend () -> Unit,
            onRecurringTransactions: suspend () -> Unit,
            onSavingsInterest: suspend () -> Unit,
            onDailyBackup: suspend () -> Unit,
            onUpdateWidgets: suspend () -> Unit,
            onSendReminders: suspend () -> Unit,
        ): Result {
            val criticalResults = listOf(
                "matureDueDeposits" to runWorkerCatching { onMatureDeposits() },
                "processDueRecurringTransactions" to runWorkerCatching { onRecurringTransactions() },
                "processDueSavingsInterest" to runWorkerCatching { onSavingsInterest() },
                "performDailyBackup" to runWorkerCatching { onDailyBackup() },
            )
            criticalResults.forEach { (stepName, outcome) ->
                outcome.onFailure { logError("Daily step $stepName failed", it) }
            }
            runWorkerCatching { onUpdateWidgets() }
                .onFailure { logError("Daily widget refresh failed", it) }
            runWorkerCatching { onSendReminders() }
                .onFailure { logError("Daily reminders dispatch failed", it) }

            return if (criticalResults.any { it.second.isFailure }) Result.retry() else Result.success()
        }

        private inline fun <T> runWorkerCatching(block: () -> T): kotlin.Result<T> =
            try {
                kotlin.Result.success(block())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                kotlin.Result.failure(t)
            }

        internal fun computeNextDueDate(rawDueDay: Int, today: LocalDate): LocalDate {
            val dueDay = rawDueDay.coerceAtLeast(1)
            val thisMonthDue = today.withDayOfMonth(dueDay.coerceAtMost(today.lengthOfMonth()))
            return if (thisMonthDue.isBefore(today)) {
                val nextMonth = today.plusMonths(1)
                nextMonth.withDayOfMonth(dueDay.coerceAtMost(nextMonth.lengthOfMonth()))
            } else {
                thisMonthDue
            }
        }

        fun schedule(context: Context) {
            val now = ZonedDateTime.now()
            // Schedule for 00:05 (5 minutes after midnight) to ensure date has rolled over
            val nextMidnight = now.toLocalDate().plusDays(1).atTime(0, 5).atZone(now.zone)
            val initialDelayMillis = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(0L)

            val workRequest = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(initialDelayMillis, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "spendtrack-reminders",
                ExistingPeriodicWorkPolicy.KEEP,
                workRequest,
            )
        }
    }
}
