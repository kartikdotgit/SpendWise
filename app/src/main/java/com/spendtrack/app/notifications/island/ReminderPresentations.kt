package com.spendtrack.app.notifications.island

import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.RecurrenceFrequency
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.domain.formatIndianTrimmedMoney
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class FdReminderPresentation(
    val fdId: Long,
    val notificationId: Int,
    val notifKey: String,
    val title: String,
    val text: String,
    val shortCriticalText: String,
    val pillTitle: String,
    val pillSubtitle: String,
    val isMaturedCredit: Boolean,
    val autoTimeoutMs: Long?,
    val autoCancel: Boolean,
    val hyperOsOngoing: Boolean,
    val isLocked: Boolean,
)

data class RecurringReminderPresentation(
    val recurringId: Long,
    val notificationId: Int,
    val notifKey: String,
    val title: String,
    val text: String,
    val shortCriticalText: String,
    val pillTitle: String,
    val pillSubtitle: String,
    val showPauseAction: Boolean,
    val isLocked: Boolean,
)

data class BackfillBurstPresentation(
    val notificationId: Int,
    val currentStep: Int,
    val totalSteps: Int,
    val percent: Int,
    val title: String,
    val contentText: String,
    val shortCriticalText: String,
    val pillTitle: String,
    val pillSubtitle: String,
    val isLocked: Boolean,
)

/**
 * Pure-Kotlin presentation builders for FD, Recurring/SIP, and Active-Shade Backfill Live Updates.
 */
object ReminderPresentationBuilder {

    const val FD_MATURITY_TIMEOUT_MS: Long = 24L * 60L * 60L * 1000L

    fun buildFdPreMaturity(
        fd: FixedDepositEntity,
        today: LocalDate,
        urgentReminderDays: Int,
        isLocked: Boolean,
    ): FdReminderPresentation? {
        if (fd.status != FixedDepositStatus.ACTIVE) return null
        if (urgentReminderDays < 1) return null
        val maturityDate = LocalDate.ofEpochDay(fd.maturityDateEpochDay)
        val daysUntil = ChronoUnit.DAYS.between(today, maturityDate)
        if (daysUntil !in 1L..urgentReminderDays.toLong()) return null

        val notifId = IslandNotificationIds.fdReminderId(fd.id)
        val notifKey = "fd_${fd.id}_${maturityDate}_$daysUntil"
        val shortBadge = IslandCompactFormatter.formatFdDueChip(daysUntil = daysUntil, isLocked = isLocked)
        val dueLabel = if (daysUntil == 1L) "tomorrow" else "in ${daysUntil}d"

        return if (isLocked) {
            FdReminderPresentation(
                fdId = fd.id,
                notificationId = notifId,
                notifKey = notifKey,
                title = "Fixed Deposit maturing",
                text = "Unlock SpendWise to inspect FD maturity details",
                shortCriticalText = shortBadge,
                pillTitle = shortBadge,
                pillSubtitle = "FD maturity",
                isMaturedCredit = false,
                autoTimeoutMs = null,
                autoCancel = false,
                hyperOsOngoing = true,
                isLocked = true,
            )
        } else {
            FdReminderPresentation(
                fdId = fd.id,
                notificationId = notifId,
                notifKey = notifKey,
                title = "${fd.name} FD matures $dueLabel",
                text = "${formatIndianTrimmedMoney(fd.maturityAmountPaise)} matures on $maturityDate",
                shortCriticalText = shortBadge,
                pillTitle = formatIndianTrimmedMoney(fd.maturityAmountPaise),
                pillSubtitle = "${fd.name} · $shortBadge",
                isMaturedCredit = false,
                autoTimeoutMs = null,
                autoCancel = false,
                hyperOsOngoing = true,
                isLocked = false,
            )
        }
    }

    fun buildFdMaturedCredit(
        fd: FixedDepositEntity,
        isLocked: Boolean,
    ): FdReminderPresentation {
        val maturityDate = LocalDate.ofEpochDay(fd.maturityDateEpochDay)
        val notifId = IslandNotificationIds.fdReminderId(fd.id)
        val notifKey = "fd_matured_${fd.id}_${maturityDate}_0"
        val shortBadge = IslandCompactFormatter.formatFdDueChip(daysUntil = 0L, isLocked = isLocked)

        return if (isLocked) {
            FdReminderPresentation(
                fdId = fd.id,
                notificationId = notifId,
                notifKey = notifKey,
                title = "FD matured & credited",
                text = "Unlock SpendWise to inspect credited FD details",
                shortCriticalText = shortBadge,
                pillTitle = shortBadge,
                pillSubtitle = "FD credited",
                isMaturedCredit = true,
                autoTimeoutMs = FD_MATURITY_TIMEOUT_MS,
                autoCancel = true,
                hyperOsOngoing = false,
                isLocked = true,
            )
        } else {
            FdReminderPresentation(
                fdId = fd.id,
                notificationId = notifId,
                notifKey = notifKey,
                title = "FD matured & credited",
                text = "${fd.name} · ${formatIndianTrimmedMoney(fd.maturityAmountPaise)} credited",
                shortCriticalText = shortBadge,
                pillTitle = formatIndianTrimmedMoney(fd.maturityAmountPaise),
                pillSubtitle = "${fd.name} · Credited",
                isMaturedCredit = true,
                autoTimeoutMs = FD_MATURITY_TIMEOUT_MS,
                autoCancel = true,
                hyperOsOngoing = false,
                isLocked = false,
            )
        }
    }

    fun buildRecurringReminder(
        schedule: RecurringTransactionEntity,
        accountName: String?,
        categoryName: String?,
        today: LocalDate,
        urgentReminderDays: Int,
        isLocked: Boolean,
    ): RecurringReminderPresentation? {
        if (!schedule.isEnabled) return null
        if (schedule.frequency == RecurrenceFrequency.DAILY) return null
        if (urgentReminderDays < 0) return null
        if (schedule.endDateEpochDay != null && schedule.nextOccurrenceEpochDay > schedule.endDateEpochDay) {
            return null
        }

        val dueDate = LocalDate.ofEpochDay(schedule.nextOccurrenceEpochDay)
        val daysUntil = ChronoUnit.DAYS.between(today, dueDate)
        if (daysUntil !in 0L..urgentReminderDays.toLong()) return null

        val notifId = IslandNotificationIds.recurringReminderId(schedule.id)
        val notifKey = "recurring_${schedule.id}_${dueDate}_$daysUntil"
        val shortBadge = IslandCompactFormatter.formatRecurringDueChip(
            description = schedule.description,
            categoryName = categoryName,
            daysUntil = daysUntil,
            isLocked = isLocked,
        )
        val dueLabel = when (daysUntil) {
            0L -> "today"
            1L -> "tomorrow"
            else -> "in ${daysUntil}d"
        }

        return if (isLocked) {
            RecurringReminderPresentation(
                recurringId = schedule.id,
                notificationId = notifId,
                notifKey = notifKey,
                title = "Scheduled transaction due",
                text = "Unlock SpendWise to inspect upcoming scheduled transaction",
                shortCriticalText = shortBadge,
                pillTitle = shortBadge,
                pillSubtitle = "Recurring",
                showPauseAction = false,
                isLocked = true,
            )
        } else {
            val cleanDesc = schedule.description.ifBlank { categoryName ?: "Scheduled transaction" }
            val flowWord = when (schedule.type) {
                TransactionType.INCOME -> "Credit"
                TransactionType.TRANSFER -> "Transfer"
                TransactionType.EXPENSE -> "Debit"
            }
            val meta = listOfNotNull(
                "${formatIndianTrimmedMoney(schedule.amountPaise)} $flowWord",
                schedule.frequency.displayName,
                accountName?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            RecurringReminderPresentation(
                recurringId = schedule.id,
                notificationId = notifId,
                notifKey = notifKey,
                title = "$cleanDesc due $dueLabel",
                text = "$meta on $dueDate",
                shortCriticalText = shortBadge,
                pillTitle = formatIndianTrimmedMoney(schedule.amountPaise),
                pillSubtitle = "$cleanDesc · $shortBadge",
                showPauseAction = true,
                isLocked = false,
            )
        }
    }

    fun buildBackfillBurst(
        currentStep: Int,
        totalSteps: Int,
        isLocked: Boolean,
    ): BackfillBurstPresentation {
        val safeTotal = totalSteps.coerceAtLeast(1)
        val safeCurrent = currentStep.coerceIn(1, safeTotal)
        val percent = ((safeCurrent * 100f) / safeTotal).toInt().coerceIn(0, 100)
        val shortChip = IslandCompactFormatter.formatImportChip(safeCurrent, safeTotal)

        return if (isLocked) {
            BackfillBurstPresentation(
                notificationId = IslandNotificationIds.ID_BACKFILL_PROGRESS,
                currentStep = safeCurrent,
                totalSteps = safeTotal,
                percent = percent,
                title = "Checking recent alerts",
                contentText = "Scanning $safeCurrent of $safeTotal notifications",
                shortCriticalText = shortChip,
                pillTitle = shortChip,
                pillSubtitle = "Syncing",
                isLocked = true,
            )
        } else {
            BackfillBurstPresentation(
                notificationId = IslandNotificationIds.ID_BACKFILL_PROGRESS,
                currentStep = safeCurrent,
                totalSteps = safeTotal,
                percent = percent,
                title = "Syncing transaction alerts",
                contentText = "Checking $safeCurrent of $safeTotal recent alerts",
                shortCriticalText = shortChip,
                pillTitle = "$safeCurrent/$safeTotal alerts",
                pillSubtitle = "$percent%",
                isLocked = false,
            )
        }
    }
}

/**
 * Throttles active-shade backfill progress updates so SystemUI is not flooded during rapid DB passes.
 */
internal class BackfillProgressThrottler(
    private val minIntervalMs: Long = 250L,
) {
    private var lastEmittedAtMs: Long = Long.MIN_VALUE

    fun shouldEmit(currentStep: Int, nowMs: Long): Boolean {
        if (currentStep <= 1 || lastEmittedAtMs == Long.MIN_VALUE) {
            lastEmittedAtMs = nowMs
            return true
        }
        return if (nowMs - lastEmittedAtMs >= minIntervalMs) {
            lastEmittedAtMs = nowMs
            true
        } else {
            false
        }
    }
}
