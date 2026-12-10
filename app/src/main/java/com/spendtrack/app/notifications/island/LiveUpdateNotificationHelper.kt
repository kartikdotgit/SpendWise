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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

data class IslandPostDiagnostics(
    val notificationId: Int,
    val resolvedPath: ResolvedIslandPath,
    val hasPromotableCharacteristics: Boolean?,
    val canPostPromotedNotifications: Boolean,
    val hyperOsParamAttached: Boolean,
    val hyperOsParamBytes: Int,
)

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
    val lastDiagnostics: IslandPostDiagnostics? = null,
)

/**
 * Coordinates Android 16+ Promoted Ongoing Live Updates (Path A) and Xiaomi HyperOS Focus / Hyper Island
 * structured templates (Path B) behind a single deterministic notification ID per logical state.
 */
object LiveUpdateNotificationHelper {

    private val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeTestJob: Job? = null
    private val _testRunnerState = MutableStateFlow(IslandTestRunnerState())
    val testRunnerState: StateFlow<IslandTestRunnerState> = _testRunnerState.asStateFlow()

    fun cancelActiveTest(context: Context) {
        activeTestJob?.cancel()
        activeTestJob = null
        cancel(context, IslandNotificationIds.ID_TEST_ONGOING_PROGRESS)
        _testRunnerState.value = _testRunnerState.value.copy(
            activeKind = null,
            countdownSeconds = 0,
            progressStep = 0,
        )
    }

    fun startTestInstantDraftPill(context: Context, delaySeconds: Int = 3) {
        val appContext = context.applicationContext
        activeTestJob?.cancel()
        val safeDelay = delaySeconds.coerceIn(0, 10)
        val launched = testScope.launch {
            try {
                for (sec in safeDelay downTo 1) {
                    _testRunnerState.value = _testRunnerState.value.copy(
                        activeKind = IslandTestKind.INSTANT_PILL,
                        countdownSeconds = sec,
                        progressStep = 0,
                    )
                    delay(1_000L)
                }
                _testRunnerState.value = _testRunnerState.value.copy(countdownSeconds = 0)
                val diag = postTestInstantDraftPill(appContext)
                _testRunnerState.value = _testRunnerState.value.copy(
                    activeKind = null,
                    countdownSeconds = 0,
                    lastDiagnostics = diag ?: _testRunnerState.value.lastDiagnostics,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (_testRunnerState.value.activeKind == IslandTestKind.INSTANT_PILL) {
                    _testRunnerState.value = _testRunnerState.value.copy(
                        activeKind = null,
                        countdownSeconds = 0,
                    )
                }
            }
        }
        activeTestJob = launched
    }

    fun startTestOngoingProgress(context: Context, delaySeconds: Int = 3) {
        val appContext = context.applicationContext
        activeTestJob?.cancel()
        cancel(appContext, IslandNotificationIds.ID_TEST_ONGOING_PROGRESS)
        val safeDelay = delaySeconds.coerceIn(0, 10)
        val launched = testScope.launch {
            try {
                for (sec in safeDelay downTo 1) {
                    _testRunnerState.value = _testRunnerState.value.copy(
                        activeKind = IslandTestKind.ONGOING_PROGRESS,
                        countdownSeconds = sec,
                        progressStep = 0,
                    )
                    delay(1_000L)
                }
                runTestOngoingProgress(appContext) { step, total, diag ->
                    _testRunnerState.value = _testRunnerState.value.copy(
                        activeKind = IslandTestKind.ONGOING_PROGRESS,
                        countdownSeconds = 0,
                        progressStep = step,
                        progressTotal = total,
                        lastDiagnostics = diag ?: _testRunnerState.value.lastDiagnostics,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (_testRunnerState.value.activeKind == IslandTestKind.ONGOING_PROGRESS) {
                    _testRunnerState.value = _testRunnerState.value.copy(
                        activeKind = null,
                        countdownSeconds = 0,
                        progressStep = 0,
                    )
                }
            }
        }
        activeTestJob = launched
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
        val engineMode = IslandNotificationPreferences.getEngineMode(context)
        val resolvedPath = IslandRoutingPolicy.resolvePath(
            isEnabled = IslandNotificationPreferences.isEnabled(context),
            mode = engineMode,
            status = status,
        )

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
            requestPromotedOngoing = resolvedPath != ResolvedIslandPath.HYPEROS_FOCUS,
            progressCurrent = null,
            progressMax = null,
            actions = actions,
            hyperSpec = hyperSpec,
            status = status,
            resolvedPath = resolvedPath,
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
        val resolvedPath = IslandRoutingPolicy.resolvePath(
            isEnabled = true,
            mode = IslandNotificationPreferences.getEngineMode(context),
            status = status,
        )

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
            requestPromotedOngoing = resolvedPath != ResolvedIslandPath.HYPEROS_FOCUS,
            progressCurrent = safeCurrent,
            progressMax = safeTotal,
            actions = emptyList(),
            hyperSpec = hyperSpec,
            status = status,
            resolvedPath = resolvedPath,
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
        val resolvedPath = IslandRoutingPolicy.resolvePath(
            isEnabled = true,
            mode = IslandNotificationPreferences.getEngineMode(context),
            status = status,
        )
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
            requestPromotedOngoing = resolvedPath != ResolvedIslandPath.HYPEROS_FOCUS,
            progressCurrent = presentation.currentStep,
            progressMax = presentation.totalSteps,
            actions = emptyList(),
            hyperSpec = hyperSpec,
            status = status,
            resolvedPath = resolvedPath,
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
        val islandEnabled = IslandNotificationPreferences.isEnabled(context) && isUrgentPromoted
        val resolvedPath = IslandRoutingPolicy.resolvePath(
            isEnabled = islandEnabled,
            mode = IslandNotificationPreferences.getEngineMode(context),
            status = status,
        )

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
            requestPromotedOngoing = islandEnabled && resolvedPath != ResolvedIslandPath.HYPEROS_FOCUS,
            progressCurrent = null,
            progressMax = null,
            actions = actions,
            hyperSpec = hyperSpec,
            status = status,
            resolvedPath = resolvedPath,
            diagnosticLabel = diagnosticLabel,
            timeoutAfterMs = timeoutAfterMs,
        )
    }

    /**
     * Fires a synthetic instant draft pill on dedicated test ID `700_901` (zero DB writes).
     */
    fun postTestInstantDraftPill(context: Context): IslandPostDiagnostics? {
        if (!hasPostNotificationPermission(context)) return null
        val manager = context.getSystemService<NotificationManager>() ?: return null
        IslandNotificationChannels.ensureChannels(context)

        val status = IslandCapabilities.detect(context)
        val resolvedPath = IslandRoutingPolicy.resolvePath(
            isEnabled = IslandNotificationPreferences.isEnabled(context),
            mode = IslandNotificationPreferences.getEngineMode(context),
            status = status,
        )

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
            requestPromotedOngoing = resolvedPath != ResolvedIslandPath.HYPEROS_FOCUS,
            progressCurrent = null,
            progressMax = null,
            actions = actions,
            hyperSpec = hyperSpec,
            status = status,
            resolvedPath = resolvedPath,
            diagnosticLabel = "Test Instant Pill",
        )
    }

    /**
     * Fires a 3-step simulated progress Live Update on dedicated test ID `700_902` and cancels on completion.
     */
    suspend fun runTestOngoingProgress(
        context: Context,
        onStepDiagnostics: (step: Int, total: Int, diagnostics: IslandPostDiagnostics?) -> Unit,
    ) {
        if (!hasPostNotificationPermission(context)) {
            onStepDiagnostics(0, 3, null)
            return
        }
        val manager = context.getSystemService<NotificationManager>() ?: run {
            onStepDiagnostics(0, 3, null)
            return
        }
        IslandNotificationChannels.ensureChannels(context)

        val status = IslandCapabilities.detect(context)
        val resolvedPath = IslandRoutingPolicy.resolvePath(
            isEnabled = IslandNotificationPreferences.isEnabled(context),
            mode = IslandNotificationPreferences.getEngineMode(context),
            status = status,
        )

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
        try {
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
                val diag = dispatchSingleNotification(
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
                    requestPromotedOngoing = resolvedPath != ResolvedIslandPath.HYPEROS_FOCUS,
                    progressCurrent = step,
                    progressMax = 3,
                    actions = dismissActions,
                    hyperSpec = hyperSpec,
                    status = status,
                    resolvedPath = resolvedPath,
                    diagnosticLabel = "Test Progress ($step/3)",
                )
                onStepDiagnostics(step, 3, diag)
                delay(1_300L)
            }
        } finally {
            cancel(context, IslandNotificationIds.ID_TEST_ONGOING_PROGRESS)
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
        requestPromotedOngoing: Boolean,
        progressCurrent: Int?,
        progressMax: Int?,
        actions: List<IslandActionItem>,
        hyperSpec: HyperOsIslandSpec,
        status: IslandCapabilityStatus,
        resolvedPath: ResolvedIslandPath,
        diagnosticLabel: String,
        timeoutAfterMs: Long? = null,
    ): IslandPostDiagnostics {
        val extras = Bundle()
        val hyperAttach = HyperOsIslandAdapter.attachIfEligible(
            context = context,
            extrasTarget = extras,
            spec = hyperSpec,
            status = status,
            resolvedPath = resolvedPath,
        )

        val nativeActions = actions.filterNot { it.isRedundantWithBodyTap }

        val notification: Notification
        val hasPromotable: Boolean?

        if (Build.VERSION.SDK_INT >= 36) {
            notification = buildApi36Notification(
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
                requestPromotedOngoing = requestPromotedOngoing,
                progressCurrent = progressCurrent,
                progressMax = progressMax,
                actions = nativeActions,
                extraBundle = extras,
                timeoutAfterMs = timeoutAfterMs,
            )
            hasPromotable = checkPromotableCharacteristicsSafe(notification)
        } else {
            notification = buildLegacyNotification(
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
            hasPromotable = null
        }

        manager.notify(notificationId, notification)
        IslandNotificationPreferences.recordLastDiagnostic(
            context = context,
            hasPromotableCharacteristics = hasPromotable,
            label = diagnosticLabel,
            path = resolvedPath,
        )

        return IslandPostDiagnostics(
            notificationId = notificationId,
            resolvedPath = resolvedPath,
            hasPromotableCharacteristics = hasPromotable,
            canPostPromotedNotifications = status.canPostPromotedNotifications,
            hyperOsParamAttached = hyperAttach.attached,
            hyperOsParamBytes = hyperAttach.paramJsonBytes,
        )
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
        requestPromotedOngoing: Boolean,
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

        if (isOngoing && requestPromotedOngoing) {
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                requestPromotedOngoingApi36_1(builder, extraBundle)
            }
            if (!shortCriticalText.isNullOrBlank()) {
                runCatching { builder.setShortCriticalText(shortCriticalText) }
            }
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
    private fun requestPromotedOngoingApi36_1(
        builder: Notification.Builder,
        extraBundle: Bundle,
    ) {
        extraBundle.putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
        runCatching { builder.setRequestPromotedOngoing(true) }
    }

    @RequiresApi(36)
    private fun checkPromotableCharacteristicsSafe(notification: Notification): Boolean? =
        runCatching { notification.hasPromotableCharacteristics() }.getOrNull()
}
