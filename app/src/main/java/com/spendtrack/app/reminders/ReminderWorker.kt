package com.spendtrack.app.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spendtrack.app.data.backup.DailyBackupManager
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Duration
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val today = LocalDate.now()
        val database = DatabaseProvider.get(applicationContext)
        val repository = FinanceRepository(database)
        return runDailyTasks(
            onMatureDeposits = { repository.matureDueDeposits(today.toEpochDay()) },
            onRecurringTransactions = { repository.processDueRecurringTransactions(today.toEpochDay()) },
            onSavingsInterest = { repository.processDueSavingsInterest(today) },
            onDailyBackup = { DailyBackupManager.performDailyBackup(applicationContext, database, today).getOrThrow() },
            onUpdateWidgets = { SpendTrackWidgetUpdater.updateAll(applicationContext) },
            onSendReminders = { sendDueReminders(database, today) },
        )
    }

    private suspend fun sendDueReminders(
        database: com.spendtrack.app.data.local.SpendTrackDatabase,
        today: LocalDate,
    ) {
        if (!ReminderPreferences.isNotificationsEnabled(applicationContext)) {
            return
        }
        runCatching { ReminderPreferences.pruneOldNotifications(applicationContext) }
            .onFailure { logError("Failed to prune reminder preferences", it) }

        val cardLeadTimes = ReminderPreferences.cardLeadTimes(applicationContext)
        val loanLeadTimes = ReminderPreferences.loanLeadTimes(applicationContext)
        runCatching {
            database.accounts().observeAll().first().filter { it.isCreditCard && it.dueDay != null }.forEach { card ->
                // Skip already paid credit card bills
                if (card.balancePaise <= 0L) return@forEach
                val rawDueDay = card.dueDay ?: return@forEach
                val due = computeNextDueDate(rawDueDay, today)
                val daysUntil = ChronoUnit.DAYS.between(today, due)
                val notifKey = "card_${card.id}_${due}_${daysUntil}"
                notifyIfNeeded("Card payment due", "${card.name} payment is due $due", daysUntil, cardLeadTimes, "card-${card.id}".hashCode(), notifKey)
            }
        }.onFailure { logError("Failed while sending card due reminders", it) }

        runCatching {
            database.loans().observeAll().first().forEach { loan ->
                // Skip already paid loans
                if (loan.currentOutstandingPaise <= 0L) return@forEach

                val due = LocalDate.ofEpochDay(loan.nextDueEpochDay)
                val daysUntil = ChronoUnit.DAYS.between(today, due)
                val notifKey = "loan_${loan.id}_${due}_${daysUntil}"
                notifyIfNeeded("Loan payment due", "${loan.name} payment is due $due", daysUntil, loanLeadTimes, "loan-${loan.id}".hashCode(), notifKey)
            }
        }.onFailure { logError("Failed while sending loan due reminders", it) }
    }

    private fun notifyIfNeeded(title: String, text: String, daysUntil: Long, leadTimes: ReminderLeadTimes, id: Int, notifKey: String) {
        if (daysUntil !in setOf(leadTimes.firstDays.toLong(), leadTimes.secondDays.toLong())) return
        if (ReminderPreferences.hasBeenNotified(applicationContext, notifKey)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = applicationContext.getSystemService<NotificationManager>() ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "SpendWise reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
        runCatching {
            manager.notify(id, builder.build())
            ReminderPreferences.markNotified(applicationContext, notifKey)
        }
    }

    companion object {
        private const val TAG = "ReminderWorker"
        private const val CHANNEL_ID = "spendtrack_reminders"

        private fun logError(message: String, error: Throwable) {
            runCatching { Log.e(TAG, "$message (${error::class.java.simpleName})") }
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
                "matureDueDeposits" to runCatching { onMatureDeposits() },
                "processDueRecurringTransactions" to runCatching { onRecurringTransactions() },
                "processDueSavingsInterest" to runCatching { onSavingsInterest() },
                "performDailyBackup" to runCatching { onDailyBackup() },
            )
            criticalResults.forEach { (stepName, outcome) ->
                outcome.onFailure { logError("Daily step $stepName failed", it) }
            }
            runCatching { onUpdateWidgets() }
                .onFailure { logError("Daily widget refresh failed", it) }
            runCatching { onSendReminders() }
                .onFailure { logError("Daily reminders dispatch failed", it) }

            return if (criticalResults.any { it.second.isFailure }) Result.retry() else Result.success()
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
            val now = LocalDateTime.now()
            // Schedule for 00:05 (5 minutes after midnight) to ensure date has rolled over
            val nextMidnight = now.toLocalDate().plusDays(1).atTime(0, 5)
            val initialDelayMillis = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(0L)

            val workRequest = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(initialDelayMillis, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "spendtrack-reminders",
                ExistingPeriodicWorkPolicy.KEEP,
                workRequest
            )
        }
    }
}
