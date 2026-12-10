package com.spendtrack.app.notifications.island

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.spendtrack.app.MainActivity
import com.spendtrack.app.R
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.notifications.AllowlistedApps
import com.spendtrack.app.notifications.DraftActionReceiver
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.NotificationAutoDraftPreferences
import com.spendtrack.app.domain.formatIndianTrimmedMoney
import com.spendtrack.app.ui.security.BiometricPreferences
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * Formats ultra-short text chips (`<= 7` chars) for Android 16 `setShortCriticalText` and
 * HyperOS `smallIsland` / compact pills without repeating the rupee symbol alongside `ic_notif_rupee`.
 */
internal object IslandCompactFormatter {
    const val MAX_CHIP_LENGTH = 7

    fun formatCompactRupeeValue(amountPaise: Long): String {
        val isNegative = amountPaise < 0L
        val absPaise = kotlin.math.abs(amountPaise)
        val wholeRupees = absPaise / 100L
        val remPaise = (absPaise % 100L).toInt()
        val prefix = if (isNegative && absPaise > 0L) "-" else ""

        val magnitude = when {
            wholeRupees < 1_000L -> {
                if (remPaise == 0) {
                    wholeRupees.toString()
                } else {
                    val decimal = "$wholeRupees.${remPaise.toString().padStart(2, '0')}"
                    if (prefix.length + decimal.length <= MAX_CHIP_LENGTH) decimal else wholeRupees.toString()
                }
            }
            wholeRupees < 10_000L -> formatCommaGroupedBelow10k(wholeRupees)
            wholeRupees < 100_000L -> {
                val tenthsK = (wholeRupees + 50L) / 100L
                if (tenthsK >= 1_000L) formatTenthsUnit(10L, "L") else formatTenthsUnit(tenthsK, "k")
            }
            wholeRupees < 10_000_000L -> {
                val tenthsL = (wholeRupees + 5_000L) / 10_000L
                if (tenthsL >= 1_000L) formatTenthsUnit(10L, "Cr") else formatTenthsUnit(tenthsL, "L")
            }
            else -> {
                val tenthsCr = (wholeRupees + 500_000L) / 1_000_000L
                if (tenthsCr >= 1_000L) "${tenthsCr / 10L}Cr" else formatTenthsUnit(tenthsCr, "Cr")
            }
        }
        val combined = prefix + magnitude
        return if (combined.length <= MAX_CHIP_LENGTH) combined else magnitude.take(MAX_CHIP_LENGTH)
    }

    fun formatMultiDraftChip(count: Int, totalPaise: Long): String {
        val safeCount = count.coerceAtLeast(1)
        val compactTotal = formatCompactRupeeValue(totalPaise)
        val combined = "$safeCount·$compactTotal"
        if (combined.length <= MAX_CHIP_LENGTH) return combined
        return formatCountNewChip(safeCount)
    }

    fun formatCountNewChip(count: Int): String {
        val safeCount = count.coerceAtLeast(1)
        val candidate = "$safeCount new"
        return if (candidate.length <= MAX_CHIP_LENGTH) candidate else "${safeCount}n".take(MAX_CHIP_LENGTH)
    }

    fun formatCardDueChip(cardName: String, daysUntil: Long, isLocked: Boolean): String {
        val safeDays = daysUntil.coerceAtLeast(0L)
        if (isLocked || safeDays == 0L) return formatGenericDueChip("Due", safeDays)
        val daySuffix = "${safeDays}d"
        val shortToken = cardName.trim()
            .split(' ', '-', '_')
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        if (shortToken.length in 2..4 && shortToken.all { it.isLetterOrDigit() }) {
            val candidate = "$shortToken $daySuffix"
            if (candidate.length <= MAX_CHIP_LENGTH) return candidate
        }
        return formatGenericDueChip("Due", safeDays)
    }

    fun formatLoanDueChip(daysUntil: Long, isLocked: Boolean): String =
        formatGenericDueChip(if (isLocked) "Due" else "EMI", daysUntil.coerceAtLeast(0L))

    fun formatFdDueChip(daysUntil: Long, isLocked: Boolean): String =
        formatGenericDueChip(if (isLocked) "Due" else "FD", daysUntil.coerceAtLeast(0L))

    private val sipKeywordRegex = Regex("""\bsip\b""", RegexOption.IGNORE_CASE)

    fun isSipSchedule(description: String, categoryName: String? = null): Boolean {
        val combined = listOfNotNull(description, categoryName).joinToString(" ")
        if (combined.isBlank()) return false
        val lower = combined.lowercase()
        return sipKeywordRegex.containsMatchIn(combined) ||
            lower.contains("mutual fund") ||
            lower.contains("elss")
    }

    fun formatRecurringDueChip(
        description: String,
        categoryName: String? = null,
        daysUntil: Long,
        isLocked: Boolean,
    ): String {
        val safeDays = daysUntil.coerceAtLeast(0L)
        if (isLocked) return formatGenericDueChip("Due", safeDays)
        val isSip = isSipSchedule(description, categoryName)
        if (safeDays == 0L) {
            return if (isSip) "SIP now" else "Due now"
        }
        return formatGenericDueChip(if (isSip) "SIP" else "Auto", safeDays)
    }

    fun formatImportChip(current: Int, total: Int): String {
        val safeTotal = total.coerceAtLeast(1)
        val safeCurrent = current.coerceIn(0, safeTotal)
        val candidate = "$safeCurrent/$safeTotal"
        return if (candidate.length <= MAX_CHIP_LENGTH) candidate else "$safeCurrent/$safeTotal".take(MAX_CHIP_LENGTH)
    }

    private fun formatGenericDueChip(prefix: String, safeDays: Long): String {
        if (safeDays == 0L) return "$prefix now".take(MAX_CHIP_LENGTH)
        val candidate = "$prefix ${safeDays}d"
        return if (candidate.length <= MAX_CHIP_LENGTH) candidate else "${safeDays}d".take(MAX_CHIP_LENGTH)
    }

    private fun formatCommaGroupedBelow10k(wholeRupees: Long): String {
        val thousands = wholeRupees / 1_000L
        val remainder = (wholeRupees % 1_000L).toString().padStart(3, '0')
        return "$thousands,$remainder"
    }

    private fun formatTenthsUnit(tenths: Long, unit: String): String {
        val whole = tenths / 10L
        val frac = tenths % 10L
        return if (frac == 0L) "$whole$unit" else "$whole.$frac$unit"
    }
}

sealed class DraftQueuePresentation {
    data object Empty : DraftQueuePresentation()

    data class Active(
        val notificationId: Int,
        val draftCount: Int,
        val targetDraftId: Long,
        val isMultiDraftQueue: Boolean,
        val title: String,
        val contentText: String,
        val bigText: String,
        val subText: String,
        val shortCriticalText: String,
        val pillTitle: String,
        val pillSubtitle: String,
        val showQuickActions: Boolean,
        val isLocked: Boolean,
    ) : DraftQueuePresentation()
}

/**
 * Pure-Kotlin state machine for the unified single-ID draft queue notification (`700_001`).
 */
object DraftQueuePresentationBuilder {

    fun build(
        pendingDrafts: List<PendingTransactionEntity>,
        accountNamesById: Map<Long, String> = emptyMap(),
        categoryNamesById: Map<Long, String> = emptyMap(),
        isLocked: Boolean = false,
    ): DraftQueuePresentation {
        if (pendingDrafts.isEmpty()) return DraftQueuePresentation.Empty

        val count = pendingDrafts.size
        val latest = pendingDrafts.first()

        if (isLocked) {
            val countLabel = if (count == 1) "1 draft" else "$count drafts"
            val lockedChip = IslandCompactFormatter.formatCountNewChip(count)
            val lockedMsg = "Unlock SpendWise to inspect and review"
            return DraftQueuePresentation.Active(
                notificationId = IslandNotificationIds.ID_DRAFT_QUEUE_LIVE,
                draftCount = count,
                targetDraftId = latest.id,
                isMultiDraftQueue = count >= 2,
                title = "SpendWise · $countLabel",
                contentText = lockedMsg,
                bigText = lockedMsg,
                subText = "App lock active",
                shortCriticalText = lockedChip,
                pillTitle = lockedChip,
                pillSubtitle = "Unlock to review",
                showQuickActions = false,
                isLocked = true,
            )
        }

        if (count == 1) {
            val formattedAmount = formatIndianTrimmedMoney(latest.amountPaise)
            val compactAmount = IslandCompactFormatter.formatCompactRupeeValue(latest.amountPaise)
            val merchant = latest.merchantName.ifBlank { "Transaction" }
            val title = "$formattedAmount · $merchant"
            val accountLabel = if (latest.type == TransactionType.TRANSFER) {
                val src = latest.matchedAccountId?.let { accountNamesById[it] } ?: "Select source"
                val dst = latest.destinationAccountId?.let { accountNamesById[it] } ?: "Select destination"
                "$src → $dst"
            } else {
                latest.matchedAccountId?.let { accountNamesById[it] }
            }
            val categoryLabel = if (latest.type == TransactionType.TRANSFER) {
                null
            } else {
                latest.suggestedCategoryId?.let { categoryNamesById[it] }
            }
            val sourceLabel = AllowlistedApps.mergedSourceDisplayName(
                latest.sourcePackage,
                latest.secondarySourcePackage,
            )
            val contentParts = buildList {
                if (!accountLabel.isNullOrBlank()) add(accountLabel)
                if (!categoryLabel.isNullOrBlank()) add(categoryLabel)
                if (sourceLabel.isNotBlank()) add(sourceLabel)
            }
            val contentText = contentParts.joinToString(" · ").ifBlank { "Transaction draft awaiting review" }
            val bigText = buildString {
                append(contentText)
                if (!latest.utrOrRef.isNullOrBlank()) {
                    append("\nRef: ").append(latest.utrOrRef)
                }
            }
            return DraftQueuePresentation.Active(
                notificationId = IslandNotificationIds.ID_DRAFT_QUEUE_LIVE,
                draftCount = 1,
                targetDraftId = latest.id,
                isMultiDraftQueue = false,
                title = title,
                contentText = contentText,
                bigText = bigText,
                subText = sourceLabel.ifBlank { "Auto-Draft" },
                shortCriticalText = compactAmount,
                pillTitle = compactAmount,
                pillSubtitle = merchant,
                showQuickActions = true,
                isLocked = false,
            )
        }

        val totalPaise = pendingDrafts.sumOf { it.amountPaise }
        val formattedTotal = formatIndianTrimmedMoney(totalPaise)
        val compactTotal = IslandCompactFormatter.formatCompactRupeeValue(totalPaise)
        val latestAmount = formatIndianTrimmedMoney(latest.amountPaise)
        val latestMerchant = latest.merchantName.ifBlank { "Transaction" }
        val countLabel = "$count drafts"
        val title = "$countLabel · $formattedTotal"
        val contentText = "Latest: $latestAmount · $latestMerchant"
        val bigText = "$contentText\nTap Review All to approve, edit, or dismiss pending drafts."

        return DraftQueuePresentation.Active(
            notificationId = IslandNotificationIds.ID_DRAFT_QUEUE_LIVE,
            draftCount = count,
            targetDraftId = latest.id,
            isMultiDraftQueue = true,
            title = title,
            contentText = contentText,
            bigText = bigText,
            subText = "Drafts Queue",
            shortCriticalText = IslandCompactFormatter.formatMultiDraftChip(count, totalPaise),
            pillTitle = IslandCompactFormatter.formatCountNewChip(count),
            pillSubtitle = compactTotal,
            showQuickActions = true,
            isLocked = false,
        )
    }
}

data class IslandActionItem(
    val key: String,
    val title: String,
    val pendingIntent: PendingIntent,
    val isBroadcastAction: Boolean,
    val isPrimary: Boolean = false,
    val isRedundantWithBodyTap: Boolean = false,
)

enum class IslandTestKind {
    INSTANT_PILL,
    ONGOING_PROGRESS,
}

data class IslandTestRunnerState(
    val activeKind: IslandTestKind? = null,
    val countdownSeconds: Int = 0,
    val progressStep: Int = 0,
    val progressTotal: Int = 3,
)

/**
 * Coordinates Android 16+ Promoted Ongoing Live Updates (Path A) and Xiaomi HyperOS Focus / Hyper Island
 * structured templates (Path B) behind a single deterministic notification ID per logical state.
 */
object LiveUpdateNotificationHelper {

    private const val ATTEMPT_ID_EXTRA = "com.spendtrack.app.extra.ISLAND_ATTEMPT_ID"
    private val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val diagnosticsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeTestJob: Job? = null
    private val _testRunnerState = MutableStateFlow(IslandTestRunnerState())
    val testRunnerState: StateFlow<IslandTestRunnerState> = _testRunnerState.asStateFlow()

    @Synchronized
    fun cancelActiveTest(context: Context) {
        activeTestJob?.cancel()
        activeTestJob = null
        cancel(context, IslandNotificationIds.ID_TEST_INSTANT_PILL)
        cancel(context, IslandNotificationIds.ID_TEST_ONGOING_PROGRESS)
        _testRunnerState.value = IslandTestRunnerState()
    }

    fun startTestInstantDraftPill(context: Context, delaySeconds: Int = 3) =
        startTest(context, IslandTestKind.INSTANT_PILL, delaySeconds)

    fun startTestOngoingProgress(context: Context, delaySeconds: Int = 3) =
        startTest(context, IslandTestKind.ONGOING_PROGRESS, delaySeconds)

    @Synchronized
    private fun startTest(context: Context, kind: IslandTestKind, delaySeconds: Int) {
        val appContext = context.applicationContext
        cancelActiveTest(appContext)
        val safeDelay = delaySeconds.coerceIn(0, 10)
        val launched = testScope.launch(start = CoroutineStart.LAZY) {
            val testJob = coroutineContext.job
            try {
                for (sec in safeDelay downTo 1) {
                    updateTestRunner(testJob, IslandTestRunnerState(activeKind = kind, countdownSeconds = sec))
                    delay(1_000L)
                }
                updateTestRunner(testJob, IslandTestRunnerState(activeKind = kind))
                when (kind) {
                    IslandTestKind.INSTANT_PILL -> postTestInstantDraftPill(appContext, testJob)
                    IslandTestKind.ONGOING_PROGRESS -> runTestOngoingProgress(appContext, testJob) { step, total ->
                        updateTestRunner(testJob, IslandTestRunnerState(activeKind = kind, progressStep = step, progressTotal = total))
                    }
                }
            } finally {
                synchronized(this@LiveUpdateNotificationHelper) {
                    if (activeTestJob === testJob) {
                        if (kind == IslandTestKind.ONGOING_PROGRESS) {
                            cancel(appContext, IslandNotificationIds.ID_TEST_ONGOING_PROGRESS)
                        }
                        activeTestJob = null
                        _testRunnerState.value = IslandTestRunnerState()
                    }
                }
            }
        }
        activeTestJob = launched
        launched.start()
    }

    @Synchronized
    private fun updateTestRunner(testJob: Job, state: IslandTestRunnerState) {
        if (activeTestJob === testJob) _testRunnerState.value = state
    }

    fun hasPostNotificationPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun cancel(context: Context, notificationId: Int) {
        if (notificationId <= 0) return
        val manager = context.getSystemService<NotificationManager>() ?: return
        manager.cancel(notificationId)
    }

    fun postUnifiedDraftQueue(
        context: Context,
        presentation: DraftQueuePresentation.Active,
        allowReFloat: Boolean,
    ): IslandPostDiagnostics? {
        if (!hasPostNotificationPermission(context)) return null
        val manager = context.getSystemService<NotificationManager>() ?: return null
        IslandNotificationChannels.ensureChannels(context)

        val status = IslandCapabilities.detect(context)

        val openInboxIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("spendtrack://draft/${presentation.targetDraftId}/inbox")
            putExtra(DraftNotificationHelper.EXTRA_ACTION, DraftNotificationHelper.ACTION_OPEN_DRAFTS)
            putExtra(DraftNotificationHelper.EXTRA_DRAFT_ID, presentation.targetDraftId)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            presentation.notificationId * 10,
            openInboxIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val actions = if (!presentation.showQuickActions) {
            emptyList()
        } else if (!presentation.isMultiDraftQueue) {
            buildSingleDraftActions(context, presentation.targetDraftId, presentation.notificationId, contentPendingIntent)
        } else {
            buildMultiDraftActions(context, presentation.targetDraftId, presentation.notificationId, contentPendingIntent)
        }

        val channelId = if (allowReFloat && !presentation.isMultiDraftQueue) {
            IslandNotificationChannels.CHANNEL_DRAFT_PILLS
        } else {
            IslandNotificationChannels.CHANNEL_LIVE_UPDATES
        }

        val timeoutMs = if (!presentation.isMultiDraftQueue && allowReFloat) {
            IslandNotificationPreferences.getInstantPillTimeoutMs(context)
        } else {
            null
        }

        val hyperSpec = HyperOsIslandSpec(
            businessKey = "spendwise_drafts",
            ticker = presentation.title,
            baseTitle = presentation.title,
            baseContent = presentation.contentText,
            baseSubTitle = presentation.subText,
            pillTitle = presentation.pillTitle,
            pillSubtitle = presentation.pillSubtitle,
            smallIconRes = R.drawable.ic_notif_rupee,
            highlightColorHex = "#1E6F50",
            enableFloat = allowReFloat,
            reopen = allowReFloat,
            isOngoing = true,
            timeoutMs = timeoutMs,
            buttons = actions.map {
                IslandButtonSpec(
                    key = it.key,
                    label = it.title,
                    pendingIntent = it.pendingIntent,
                    isBroadcastAction = it.isBroadcastAction,
                    isPrimary = it.isPrimary,
                )
            },
        )

        return dispatchSingleNotification(
            context = context,
            manager = manager,
            notificationId = presentation.notificationId,
            channelId = channelId,
            smallIconRes = R.drawable.ic_notif_rupee,
            title = presentation.title,
            contentText = presentation.contentText,
            bigText = presentation.bigText,
            subText = presentation.subText,
            shortCriticalText = presentation.shortCriticalText,
            contentIntent = contentPendingIntent,
            isOngoing = true,
            autoCancel = false,
            onlyAlertOnce = !allowReFloat,
            silent = true,
            category = null,
            progressCurrent = null,
            progressMax = null,
            actions = actions,
            hyperSpec = hyperSpec,
            status = status,
            diagnosticLabel = if (presentation.isMultiDraftQueue) "Draft Queue (${presentation.draftCount})" else "Draft Pill",
        )
    }

    fun postImportProgress(
        context: Context,
        currentStep: Int,
        totalSteps: Int,
        stageTitle: String,
        stageDetail: String,
    ): IslandPostDiagnostics? {
        if (!IslandNotificationPreferences.isEnabled(context) ||
            !IslandNotificationPreferences.isImportProgressEnabled(context) ||
            !hasPostNotificationPermission(context)
        ) {
            return null
        }
        val manager = context.getSystemService<NotificationManager>() ?: return null
        IslandNotificationChannels.ensureChannels(context)

        val status = IslandCapabilities.detect(context)

        val safeTotal = totalSteps.coerceAtLeast(1)
        val safeCurrent = currentStep.coerceIn(0, safeTotal)
        val percent = ((safeCurrent * 100f) / safeTotal).toInt().coerceIn(0, 100)
        val shortText = IslandCompactFormatter.formatImportChip(safeCurrent, safeTotal)
        val expandedPillText = "$safeCurrent/$safeTotal PDFs"

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            IslandNotificationIds.ID_PDF_IMPORT_PROGRESS * 10,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val hyperSpec = HyperOsIslandSpec(
            businessKey = "spendwise_import",
            ticker = stageTitle,
            baseTitle = stageTitle,
            baseContent = stageDetail,
            baseSubTitle = "$percent%",
            pillTitle = expandedPillText,
            pillSubtitle = "$percent%",
            smallIconRes = R.drawable.ic_notif_import,
            highlightColorHex = "#1E6F50",
            enableFloat = safeCurrent <= 1,
            reopen = false,
            isOngoing = true,
            progressPercent = percent,
        )

        return dispatchSingleNotification(
            context = context,
            manager = manager,
            notificationId = IslandNotificationIds.ID_PDF_IMPORT_PROGRESS,
            channelId = IslandNotificationChannels.CHANNEL_LIVE_UPDATES,
            smallIconRes = R.drawable.ic_notif_import,
            title = stageTitle,
            contentText = stageDetail,
            bigText = stageDetail,
            subText = "Statement Importer",
            shortCriticalText = shortText,
            contentIntent = contentIntent,
            isOngoing = true,
            autoCancel = false,
            onlyAlertOnce = true,
            silent = true,
            category = Notification.CATEGORY_PROGRESS,
            progressCurrent = safeCurrent,
            progressMax = safeTotal,
            actions = emptyList(),
            hyperSpec = hyperSpec,
            status = status,
            diagnosticLabel = "PDF Import ($shortText)",
        )
    }

    fun postBackfillProgress(
        context: Context,
        currentStep: Int,
        totalSteps: Int,
    ): IslandPostDiagnostics? {
        if (!IslandNotificationPreferences.isEnabled(context) ||
            !NotificationAutoDraftPreferences.shouldPostQuickActionNotification(context) ||
            !hasPostNotificationPermission(context)
        ) {
            return null
        }
        val manager = context.getSystemService<NotificationManager>() ?: return null
        IslandNotificationChannels.ensureChannels(context)

        val status = IslandCapabilities.detect(context)
        val isLocked = BiometricPreferences.isEnabled(context)
        val presentation = ReminderPresentationBuilder.buildBackfillBurst(
            currentStep = currentStep,
            totalSteps = totalSteps,
            isLocked = isLocked,
        )

        val openDraftsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("spendtrack://drafts/backfill")
            putExtra(DraftNotificationHelper.EXTRA_ACTION, DraftNotificationHelper.ACTION_OPEN_DRAFTS)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            IslandNotificationIds.ID_BACKFILL_PROGRESS * 10,
            openDraftsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val hyperSpec = HyperOsIslandSpec(
            businessKey = "spendwise_backfill",
            ticker = presentation.title,
            baseTitle = presentation.title,
            baseContent = presentation.contentText,
            baseSubTitle = "${presentation.percent}%",
            pillTitle = presentation.pillTitle,
            pillSubtitle = presentation.pillSubtitle,
            smallIconRes = R.drawable.ic_notif_import,
            highlightColorHex = "#1E6F50",
            enableFloat = presentation.currentStep <= 1,
            reopen = false,
            isOngoing = true,
            progressPercent = presentation.percent,
        )

        return dispatchSingleNotification(
            context = context,
            manager = manager,
            notificationId = presentation.notificationId,
            channelId = IslandNotificationChannels.CHANNEL_LIVE_UPDATES,
            smallIconRes = R.drawable.ic_notif_import,
            title = presentation.title,
            contentText = presentation.contentText,
            bigText = presentation.contentText,
            subText = "Auto-Draft Sync",
            shortCriticalText = presentation.shortCriticalText,
            contentIntent = contentIntent,
            isOngoing = true,
            autoCancel = false,
            onlyAlertOnce = true,
            silent = true,
            category = Notification.CATEGORY_PROGRESS,
            progressCurrent = presentation.currentStep,
            progressMax = presentation.totalSteps,
            actions = emptyList(),
            hyperSpec = hyperSpec,
            status = status,
            diagnosticLabel = "Backfill Sync (${presentation.shortCriticalText})",
        )
    }

    fun postDueReminder(
        context: Context,
        notificationId: Int,
        channelId: String,
        title: String,
        text: String,
        shortCriticalText: String,
        pillTitle: String,
        pillSubtitle: String,
        isUrgentPromoted: Boolean,
        contentIntent: PendingIntent,
        payNowAction: PendingIntent?,
        dismissAction: PendingIntent?,
        businessKey: String,
        primaryActionLabel: String = "Pay Now",
        secondaryAction: IslandActionItem? = null,
        subText: String = "Reminders",
        autoCancelOverride: Boolean? = null,
        timeoutAfterMs: Long? = null,
        hyperOsOngoingOverride: Boolean? = null,
        highlightColorHex: String = "#B45309",
        diagnosticLabel: String = "Due Reminder",
        allowReFloat: Boolean = true,
    ): IslandPostDiagnostics? {
        if (!hasPostNotificationPermission(context)) return null
        val manager = context.getSystemService<NotificationManager>() ?: return null
        IslandNotificationChannels.ensureChannels(context)

        val status = IslandCapabilities.detect(context)
        val selection = IslandNotificationPreferences.getEngineSelection(context)
        val islandEnabled = selection.enabled && isUrgentPromoted

        val actions = buildList {
            if (payNowAction != null) {
                add(
                    IslandActionItem(
                        key = "primary_action",
                        title = primaryActionLabel,
                        pendingIntent = payNowAction,
                        isBroadcastAction = false,
                        isPrimary = true,
                    ),
                )
            }
            if (secondaryAction != null) {
                add(secondaryAction)
            }
            if (dismissAction != null) {
                add(
                    IslandActionItem(
                        key = "dismiss_reminder",
                        title = "Dismiss",
                        pendingIntent = dismissAction,
                        isBroadcastAction = true,
                        isPrimary = false,
                    ),
                )
            }
        }

        val targetChannel = if (islandEnabled) {
            IslandNotificationChannels.CHANNEL_LIVE_UPDATES
        } else {
            channelId
        }
        val hyperOsOngoing = hyperOsOngoingOverride ?: islandEnabled
        val effectiveAutoCancel = autoCancelOverride ?: !islandEnabled

        val hyperSpec = HyperOsIslandSpec(
            businessKey = businessKey,
            ticker = title,
            baseTitle = title,
            baseContent = text,
            baseSubTitle = shortCriticalText,
            pillTitle = pillTitle,
            pillSubtitle = pillSubtitle,
            smallIconRes = R.drawable.ic_notif_card,
            highlightColorHex = highlightColorHex,
            enableFloat = islandEnabled && allowReFloat,
            reopen = false,
            isOngoing = hyperOsOngoing,
            timeoutMs = timeoutAfterMs,
            buttons = actions.map {
                IslandButtonSpec(
                    key = it.key,
                    label = it.title,
                    pendingIntent = it.pendingIntent,
                    isBroadcastAction = it.isBroadcastAction,
                    isPrimary = it.isPrimary,
                )
            },
        )

        return dispatchSingleNotification(
            context = context,
            manager = manager,
            notificationId = notificationId,
            channelId = targetChannel,
            smallIconRes = R.drawable.ic_notif_card,
            title = title,
            contentText = text,
            bigText = text,
            subText = subText,
            shortCriticalText = if (islandEnabled) shortCriticalText else null,
            contentIntent = contentIntent,
            isOngoing = islandEnabled,
            autoCancel = effectiveAutoCancel,
            onlyAlertOnce = true,
            silent = !allowReFloat,
            category = Notification.CATEGORY_REMINDER,
            progressCurrent = null,
            progressMax = null,
            actions = actions,
            hyperSpec = hyperSpec,
            status = status,
            selection = selection,
            isIslandEligible = isUrgentPromoted,
            diagnosticLabel = diagnosticLabel,
            timeoutAfterMs = timeoutAfterMs,
        )
    }

    /**
     * Fires a synthetic instant draft pill on dedicated test ID `700_901` (zero DB writes).
     */
    private fun postTestInstantDraftPill(context: Context, testJob: Job): IslandPostDiagnostics? {
        val selection = IslandNotificationPreferences.getEngineSelection(context)
        val status = IslandCapabilities.detect(context)
        val notificationId = IslandNotificationIds.ID_TEST_INSTANT_PILL
        val label = "Test Instant Pill"
        val manager = getTestManager(context, status, selection, notificationId, label) ?: return null

        val openSettingsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            IslandNotificationIds.ID_TEST_INSTANT_PILL * 10,
            openSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_DISMISS_REMINDER
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            data = Uri.parse("spendtrack://test/dismiss/${IslandNotificationIds.ID_TEST_INSTANT_PILL}")
            putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, IslandNotificationIds.ID_TEST_INSTANT_PILL)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            IslandNotificationIds.ID_TEST_INSTANT_PILL * 10 + 1,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val actions = listOf(
            IslandActionItem(
                key = "test_open",
                title = "Open",
                pendingIntent = contentIntent,
                isBroadcastAction = false,
                isPrimary = true,
                isRedundantWithBodyTap = true,
            ),
            IslandActionItem(
                key = "test_dismiss",
                title = "Dismiss",
                pendingIntent = dismissPending,
                isBroadcastAction = true,
                isPrimary = false,
            ),
        )

        val timeoutMs = IslandNotificationPreferences.getInstantPillTimeoutMs(context)
        val hyperSpec = HyperOsIslandSpec(
            businessKey = "spendwise_test_draft",
            ticker = "₹450 · Swiggy (Test)",
            baseTitle = "₹450 · Swiggy (Test)",
            baseContent = "HDFC Millennia · Dining · Messages",
            baseSubTitle = "Test Island Pill",
            pillTitle = "450",
            pillSubtitle = "Swiggy",
            smallIconRes = R.drawable.ic_notif_rupee,
            highlightColorHex = "#1E6F50",
            enableFloat = true,
            reopen = true,
            isOngoing = true,
            timeoutMs = timeoutMs,
            buttons = actions.map {
                IslandButtonSpec(
                    key = it.key,
                    label = it.title,
                    pendingIntent = it.pendingIntent,
                    isBroadcastAction = it.isBroadcastAction,
                    isPrimary = it.isPrimary,
                )
            },
        )

        return dispatchSingleNotification(
            context = context,
            manager = manager,
            notificationId = IslandNotificationIds.ID_TEST_INSTANT_PILL,
            channelId = IslandNotificationChannels.CHANNEL_DRAFT_PILLS,
            smallIconRes = R.drawable.ic_notif_rupee,
            title = "₹450 · Swiggy (Test)",
            contentText = "HDFC Millennia · Dining · Messages",
            bigText = "HDFC Millennia · Dining · Messages",
            subText = "Test Island Pill",
            shortCriticalText = "450",
            contentIntent = contentIntent,
            isOngoing = true,
            autoCancel = true,
            onlyAlertOnce = false,
            silent = true,
            category = null,
            progressCurrent = null,
            progressMax = null,
            actions = actions,
            hyperSpec = hyperSpec,
            status = status,
            selection = selection,
            diagnosticLabel = label,
            testJob = testJob,
        )
    }

    /**
     * Fires a 3-step simulated progress Live Update on dedicated test ID `700_902` and cancels on completion.
     */
    private suspend fun runTestOngoingProgress(
        context: Context,
        testJob: Job,
        onStep: (step: Int, total: Int) -> Unit,
    ) {
        val selection = IslandNotificationPreferences.getEngineSelection(context)
        val status = IslandCapabilities.detect(context)
        val notificationId = IslandNotificationIds.ID_TEST_ONGOING_PROGRESS
        val manager = getTestManager(context, status, selection, notificationId, "Test Progress") ?: return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            IslandNotificationIds.ID_TEST_ONGOING_PROGRESS * 10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_DISMISS_REMINDER
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            data = Uri.parse("spendtrack://test/dismiss/${IslandNotificationIds.ID_TEST_ONGOING_PROGRESS}")
            putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, IslandNotificationIds.ID_TEST_ONGOING_PROGRESS)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            IslandNotificationIds.ID_TEST_ONGOING_PROGRESS * 10 + 1,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissActions = listOf(
            IslandActionItem(
                key = "test_progress_cancel",
                title = "Cancel",
                pendingIntent = dismissPending,
                isBroadcastAction = true,
                isPrimary = false,
            ),
        )

        val stepLabels = listOf(
            1 to "Parsing HDFC Statement (1/3)",
            2 to "Matching Transfers (2/3)",
            3 to "Completed Test Import (3/3)",
        )
        for ((step, label) in stepLabels) {
            val percent = ((step * 100f) / 3f).toInt()
            val hyperSpec = HyperOsIslandSpec(
                businessKey = "spendwise_test_progress",
                ticker = label,
                baseTitle = "Batch Statement Test",
                baseContent = label,
                baseSubTitle = "$percent%",
                pillTitle = "$step/3 PDFs",
                pillSubtitle = "$percent%",
                smallIconRes = R.drawable.ic_notif_import,
                highlightColorHex = "#1E6F50",
                enableFloat = step == 1,
                reopen = false,
                isOngoing = true,
                progressPercent = percent,
                buttons = dismissActions.map {
                    IslandButtonSpec(
                        key = it.key,
                        label = it.title,
                        pendingIntent = it.pendingIntent,
                        isBroadcastAction = it.isBroadcastAction,
                        isPrimary = it.isPrimary,
                    )
                },
            )
            dispatchSingleNotification(
                context = context,
                manager = manager,
                notificationId = IslandNotificationIds.ID_TEST_ONGOING_PROGRESS,
                channelId = IslandNotificationChannels.CHANNEL_LIVE_UPDATES,
                smallIconRes = R.drawable.ic_notif_import,
                title = "Batch Statement Test",
                contentText = label,
                bigText = "$label\nSynthetic 3-step Live Update test — zero DB changes.",
                subText = "Test Progress",
                shortCriticalText = IslandCompactFormatter.formatImportChip(step, 3),
                contentIntent = contentIntent,
                isOngoing = true,
                autoCancel = false,
                onlyAlertOnce = step > 1,
                silent = true,
                category = Notification.CATEGORY_PROGRESS,
                progressCurrent = step,
                progressMax = 3,
                actions = dismissActions,
                hyperSpec = hyperSpec,
                status = status,
                selection = selection,
                diagnosticLabel = "Test Progress ($step/3)",
                testJob = testJob,
            ) ?: return
            onStep(step, 3)
            delay(1_300L)
        }
    }

    private fun buildSingleDraftActions(
        context: Context,
        draftId: Long,
        notificationId: Int,
        openAppIntent: PendingIntent,
    ): List<IslandActionItem> {
        val saveIntent = Intent(context, DraftActionReceiver::class.java).apply {
            action = DraftActionReceiver.ACTION_SAVE_DRAFT
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            data = Uri.parse("spendtrack://draft/$draftId/save")
            putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, draftId)
            putExtra(DraftActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val savePending = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 1,
            saveIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val editIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("spendtrack://draft/$draftId/edit")
            putExtra(DraftNotificationHelper.EXTRA_ACTION, DraftNotificationHelper.ACTION_EDIT_DRAFT)
            putExtra(DraftNotificationHelper.EXTRA_DRAFT_ID, draftId)
        }
        val editPending = PendingIntent.getActivity(
            context,
            notificationId * 10 + 2,
            editIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, DraftActionReceiver::class.java).apply {
            action = DraftActionReceiver.ACTION_DISMISS_DRAFT
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            data = Uri.parse("spendtrack://draft/$draftId/dismiss")
            putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, draftId)
            putExtra(DraftActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 3,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return listOf(
            IslandActionItem("save_$draftId", "Save", savePending, isBroadcastAction = true, isPrimary = true),
            IslandActionItem("edit_$draftId", "Edit", editPending, isBroadcastAction = false, isPrimary = false),
            IslandActionItem("dismiss_$draftId", "Dismiss", dismissPending, isBroadcastAction = true, isPrimary = false),
        )
    }

    private fun buildMultiDraftActions(
        context: Context,
        latestDraftId: Long,
        notificationId: Int,
        reviewAllIntent: PendingIntent,
    ): List<IslandActionItem> {
        val saveLatestIntent = Intent(context, DraftActionReceiver::class.java).apply {
            action = DraftActionReceiver.ACTION_SAVE_DRAFT
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            data = Uri.parse("spendtrack://draft/$latestDraftId/save_latest")
            putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, latestDraftId)
            putExtra(DraftActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val saveLatestPending = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 1,
            saveLatestIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissLatestIntent = Intent(context, DraftActionReceiver::class.java).apply {
            action = DraftActionReceiver.ACTION_DISMISS_DRAFT
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            data = Uri.parse("spendtrack://draft/$latestDraftId/dismiss_latest")
            putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, latestDraftId)
            putExtra(DraftActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val dismissLatestPending = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 3,
            dismissLatestIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return listOf(
            IslandActionItem("review_all", "Review All", reviewAllIntent, isBroadcastAction = false, isPrimary = true),
            IslandActionItem("save_latest_$latestDraftId", "Save Latest", saveLatestPending, isBroadcastAction = true, isPrimary = false),
            IslandActionItem("dismiss_latest_$latestDraftId", "Dismiss Latest", dismissLatestPending, isBroadcastAction = true, isPrimary = false),
        )
    }

    private fun dispatchSingleNotification(
        context: Context,
        manager: NotificationManager,
        notificationId: Int,
        channelId: String,
        @DrawableRes smallIconRes: Int,
        title: String,
        contentText: String,
        bigText: String,
        subText: String?,
        shortCriticalText: String?,
        contentIntent: PendingIntent,
        isOngoing: Boolean,
        autoCancel: Boolean,
        onlyAlertOnce: Boolean,
        silent: Boolean,
        category: String?,
        progressCurrent: Int?,
        progressMax: Int?,
        actions: List<IslandActionItem>,
        hyperSpec: HyperOsIslandSpec,
        status: IslandCapabilityStatus,
        diagnosticLabel: String,
        timeoutAfterMs: Long? = null,
        selection: IslandEngineSelection = IslandNotificationPreferences.getEngineSelection(context),
        isIslandEligible: Boolean = true,
        testJob: Job? = null,
    ): IslandPostDiagnostics? {
        val initialPath = IslandRoutingPolicy.resolvePath(selection.enabled && isIslandEligible, selection.mode, status)
        val diagnostic = newDiagnostic(notificationId, diagnosticLabel, selection, status, initialPath)
        val nativeActions = actions.filterNot { it.isRedundantWithBodyTap }
        val appContext = context.applicationContext

        fun buildNotification(path: ResolvedIslandPath, extras: Bundle): Notification = if (Build.VERSION.SDK_INT >= 36) {
            buildApi36Notification(
                context = context,
                channelId = channelId,
                smallIconRes = smallIconRes,
                title = title,
                contentText = contentText,
                bigText = bigText,
                subText = subText,
                shortCriticalText = shortCriticalText,
                contentIntent = contentIntent,
                isOngoing = isOngoing,
                autoCancel = autoCancel,
                onlyAlertOnce = onlyAlertOnce,
                silent = silent,
                category = category,
                path = path,
                progressCurrent = progressCurrent,
                progressMax = progressMax,
                actions = nativeActions,
                extraBundle = extras,
                timeoutAfterMs = timeoutAfterMs,
            )
        } else {
            buildLegacyNotification(
                context = context,
                channelId = channelId,
                smallIconRes = smallIconRes,
                title = title,
                contentText = contentText,
                bigText = bigText,
                subText = subText,
                contentIntent = contentIntent,
                isOngoing = isOngoing,
                autoCancel = autoCancel,
                onlyAlertOnce = onlyAlertOnce,
                silent = silent,
                category = category,
                progressCurrent = progressCurrent,
                progressMax = progressMax,
                actions = nativeActions,
                extraBundle = extras,
                timeoutAfterMs = timeoutAfterMs,
            )
        }

        var focusPayload: HyperOsAttachmentResult? = null
        fun buildCandidate(path: ResolvedIslandPath): Notification {
            val extras = Bundle()
            if (path == ResolvedIslandPath.HYPEROS_FOCUS) {
                focusPayload = HyperOsIslandAdapter.attach(context, extras, hyperSpec, status)
            }
            return buildNotification(path, extras)
        }

        val candidate = buildCandidate(initialPath)
        val candidateInspection = inspectNotification(candidate)
        val channel = inspectChannel(manager, candidate.channelId)
        val androidFailure = if (initialPath == ResolvedIslandPath.ANDROID_LIVE_UPDATES) {
            channel.promotionFailure() ?: candidateInspection.promotionFailure()
        } else {
            null
        }
        val finalPath = IslandRoutingPolicy.resolveAfterAndroidCheck(selection.mode, initialPath, status.isHyperOs, androidFailure)
        val notification = if (finalPath == initialPath) candidate else buildCandidate(finalPath)
        val postedPath = if (finalPath == ResolvedIslandPath.HYPEROS_FOCUS && focusPayload?.attached != true) {
            ResolvedIslandPath.STANDARD_FALLBACK
        } else {
            finalPath
        }
        val prepared = diagnostic.copy(
            channel = channel,
            attemptedNotification = candidateInspection,
            fallbackNotification = notification.takeIf { it !== candidate }?.let(::inspectNotification),
            androidFailure = androidFailure,
            focusPayload = focusPayload,
            routingReason = if (initialPath == ResolvedIslandPath.STANDARD_FALLBACK && selection.enabled && isIslandEligible) {
                when (selection.mode) {
                    IslandEngineMode.FORCE_HYPEROS_FOCUS -> "HyperOS Focus is unavailable on this device"
                    else -> if (status.supportsAndroidLiveUpdates) "Android promotion permission is off"
                    else "Android Live Updates are unavailable on this device"
                }
            } else {
                null
            },
        )
        val attempted = if (Build.VERSION.SDK_INT >= 36) {
            notification.extras.putString(ATTEMPT_ID_EXTRA, diagnostic.attemptId)
            prepared.copy(postCheckComplete = false)
        } else {
            prepared
        }
        fun submit(): IslandPostDiagnostics? {
            try {
                manager.notify(notificationId, notification)
            } catch (failure: RuntimeException) {
                IslandNotificationPreferences.recordDiagnostic(
                    appContext, selection,
                    attempted.copy(postFailure = "Posting failed (${failure.javaClass.simpleName})", postCheckComplete = true),
                )
                return null
            }
            val posted = attempted.copy(postedPath = postedPath)
            IslandNotificationPreferences.recordDiagnostic(appContext, selection, posted)
            if (Build.VERSION.SDK_INT >= 36) checkPostedPromotion(appContext, manager, posted)
            return posted
        }

        if (testJob == null) return submit()
        return synchronized(this) {
            if (activeTestJob !== testJob || IslandNotificationPreferences.getEngineSelection(context) != selection) {
                return null
            }
            submit()
        }
    }

    private fun newDiagnostic(
        notificationId: Int,
        label: String,
        selection: IslandEngineSelection,
        status: IslandCapabilityStatus,
        initialPath: ResolvedIslandPath,
    ) = IslandPostDiagnostics(
        attemptId = UUID.randomUUID().toString(),
        notificationId = notificationId,
        label = label,
        timestampMs = System.currentTimeMillis(),
        engineMode = selection.mode,
        attemptedPath = initialPath,
        sdkInt = status.sdkInt,
        sdkIntFull = status.sdkIntFull,
        canPostPromotedNotifications = status.canPostPromotedNotifications,
        hyperOsVersion = status.hyperOsIncremental ?: status.hyperOsVersionName,
        hyperOsFocusProtocol = status.hyperOsFocusProtocol,
        hasHyperOsFocusPermission = status.hasHyperOsFocusPermission,
    )

    private fun getTestManager(
        context: Context,
        status: IslandCapabilityStatus,
        selection: IslandEngineSelection,
        notificationId: Int,
        label: String,
    ): NotificationManager? {
        val manager = context.getSystemService<NotificationManager>()
        val failure = when {
            !hasPostNotificationPermission(context) -> "Notification permission is off"
            manager == null -> "Notification service unavailable"
            else -> null
        }
        if (failure != null) {
            val path = IslandRoutingPolicy.resolvePath(selection.enabled, selection.mode, status)
            val diagnostic = newDiagnostic(notificationId, label, selection, status, path)
            IslandNotificationPreferences.recordDiagnostic(context, selection, diagnostic.copy(postFailure = failure))
            return null
        }
        IslandNotificationChannels.ensureChannels(context)
        return manager
    }

    @Suppress("DEPRECATION")
    private fun inspectNotification(notification: Notification): IslandNotificationInspection {
        val extras = notification.extras
        val template = extras.getString(Notification.EXTRA_TEMPLATE)
        val hasCustomViews = notification.contentView != null || notification.bigContentView != null ||
            notification.headsUpContentView != null || extras.getBoolean("android.contains.customView")
        return IslandNotificationInspection(
            hasPromotableCharacteristics = if (Build.VERSION.SDK_INT >= 36) {
                runCatching { notification.hasPromotableCharacteristics() }.getOrNull()
            } else {
                null
            },
            ongoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
            promotionRequested = extras.getBoolean(REQUEST_PROMOTED_ONGOING_EXTRA),
            autoCancel = notification.flags and Notification.FLAG_AUTO_CANCEL != 0,
            hasTitle = !extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrEmpty(),
            style = template?.substringAfterLast('$') ?: "Standard",
            hasSupportedStyle = template.isNullOrEmpty() || template in setOf(
                "android.app.Notification\$BigTextStyle", "android.app.Notification\$CallStyle",
                "android.app.Notification\$ProgressStyle", "android.app.Notification\$MetricStyle",
            ),
            colorized = extras.getBoolean(Notification.EXTRA_COLORIZED),
            groupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            customViews = hasCustomViews,
            shortCriticalTextLength = if (Build.VERSION.SDK_INT >= 36) {
                runCatching { notification.shortCriticalText?.length }.getOrNull()
            } else {
                null
            },
            actionCount = notification.actions?.size ?: 0,
        )
    }

    private fun inspectChannel(manager: NotificationManager, channelId: String): IslandChannelInspection {
        val channel = manager.getNotificationChannel(channelId)
        val groupBlocked = if (Build.VERSION.SDK_INT >= 28) {
            channel?.group?.let { manager.getNotificationChannelGroup(it)?.isBlocked } == true
        } else {
            false
        }
        return IslandChannelInspection(channelId, channel?.importance, groupBlocked, manager.areNotificationsEnabled())
    }

    @RequiresApi(36)
    private fun checkPostedPromotion(context: Context, manager: NotificationManager, diagnostic: IslandPostDiagnostics) {
        diagnosticsScope.launch {
            repeat(5) {
                val active = runCatching {
                    manager.activeNotifications.firstOrNull {
                        it.id == diagnostic.notificationId && it.tag == null &&
                            it.notification.extras.getString(ATTEMPT_ID_EXTRA) == diagnostic.attemptId
                    }
                }.getOrNull()
                if (active != null) {
                    val promoted = active.notification.flags and Notification.FLAG_PROMOTED_ONGOING != 0
                    IslandNotificationPreferences.completePostCheck(context, diagnostic.attemptId, promoted)
                    return@launch
                }
                delay(100)
            }
            IslandNotificationPreferences.completePostCheck(context, diagnostic.attemptId, promotedOngoing = null)
        }
    }

    @RequiresApi(36)
    private fun buildApi36Notification(
        context: Context,
        channelId: String,
        @DrawableRes smallIconRes: Int,
        title: String,
        contentText: String,
        bigText: String,
        subText: String?,
        shortCriticalText: String?,
        contentIntent: PendingIntent,
        isOngoing: Boolean,
        autoCancel: Boolean,
        onlyAlertOnce: Boolean,
        silent: Boolean,
        category: String?,
        path: ResolvedIslandPath,
        progressCurrent: Int?,
        progressMax: Int?,
        actions: List<IslandActionItem>,
        extraBundle: Bundle,
        timeoutAfterMs: Long? = null,
    ): Notification {
        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(smallIconRes)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(contentIntent)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(isOngoing)
            .setAutoCancel(autoCancel)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setGroupSummary(false)
            .setColorized(false)

        if (timeoutAfterMs != null && timeoutAfterMs > 0L) {
            builder.setTimeoutAfter(timeoutAfterMs)
        }

        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }
        if (!category.isNullOrBlank()) {
            builder.setCategory(category)
        }
        if (silent) {
            builder.setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        }

        if (progressCurrent != null && progressMax != null && progressMax > 0) {
            val scaledPercent = ((progressCurrent * 100f) / progressMax).toInt().coerceIn(0, 100)
            val appliedProgressStyle = runCatching {
                val style = Notification.ProgressStyle()
                    .setProgress(scaledPercent)
                    .setStyledByProgress(true)
                    .addProgressSegment(
                        Notification.ProgressStyle.Segment(100)
                            .setColor(0xFF1E6F50.toInt()),
                    )
                builder.setStyle(style)
                true
            }.getOrDefault(false)
            if (!appliedProgressStyle) {
                builder.setProgress(progressMax, progressCurrent, false)
                if (bigText.isNotBlank() && (bigText != contentText || bigText.contains('\n'))) {
                    builder.setStyle(Notification.BigTextStyle().bigText(bigText))
                }
            }
        } else if (bigText.isNotBlank() && (bigText != contentText || bigText.contains('\n'))) {
            builder.setStyle(Notification.BigTextStyle().bigText(bigText))
        }

        val requested = writePromotionRequest(
            Build.VERSION.SDK_INT, Build.VERSION.SDK_INT_FULL, path, isOngoing, extraBundle::putBoolean,
        ) { requestPromotedOngoingApi36_1(builder) }
        if (requested && !shortCriticalText.isNullOrBlank()) {
            runCatching { builder.setShortCriticalText(shortCriticalText) }
        }

        if (!extraBundle.isEmpty) {
            builder.addExtras(extraBundle)
        }

        val actionIcon = Icon.createWithResource(context, smallIconRes)
        actions.forEach { item ->
            val action = Notification.Action.Builder(actionIcon, item.title, item.pendingIntent).build()
            builder.addAction(action)
        }

        return builder.build()
    }

    private fun buildLegacyNotification(
        context: Context,
        channelId: String,
        @DrawableRes smallIconRes: Int,
        title: String,
        contentText: String,
        bigText: String,
        subText: String?,
        contentIntent: PendingIntent,
        isOngoing: Boolean,
        autoCancel: Boolean,
        onlyAlertOnce: Boolean,
        silent: Boolean,
        category: String?,
        progressCurrent: Int?,
        progressMax: Int?,
        actions: List<IslandActionItem>,
        extraBundle: Bundle,
        timeoutAfterMs: Long? = null,
    ): Notification {
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(smallIconRes)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(isOngoing)
            .setAutoCancel(autoCancel)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setSilent(silent)
            .setGroupSummary(false)
            .setColorized(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (bigText.isNotBlank() && (bigText != contentText || bigText.contains('\n'))) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
        }

        if (timeoutAfterMs != null && timeoutAfterMs > 0L) {
            builder.setTimeoutAfter(timeoutAfterMs)
        }

        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }
        if (!category.isNullOrBlank()) {
            builder.setCategory(category)
        }
        if (progressCurrent != null && progressMax != null && progressMax > 0) {
            builder.setProgress(progressMax, progressCurrent, false)
        }
        if (!extraBundle.isEmpty) {
            builder.addExtras(extraBundle)
        }
        actions.forEach { item ->
            builder.addAction(0, item.title, item.pendingIntent)
        }
        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private fun requestPromotedOngoingApi36_1(builder: Notification.Builder) {
        runCatching { builder.setRequestPromotedOngoing(true) }
    }
}
