package com.spendtrack.app.notifications

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.notifications.island.BackfillProgressThrottler
import com.spendtrack.app.notifications.island.IslandNotificationIds
import com.spendtrack.app.notifications.island.IslandNotificationPreferences
import com.spendtrack.app.notifications.island.LiveUpdateNotificationHelper
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ExtractedNotificationPayload(
    val title: String = "",
    val text: String = "",
    val bigText: String = "",
    val subText: String = "",
    val summaryText: String = "",
    val textLines: List<String> = emptyList(),
    val hasExplicitBigText: Boolean = bigText.isNotBlank(),
) {
    internal val hasBundledLines: Boolean
        get() = textLines.count(String::isNotBlank) > 1
}

object ListenerOutcomeReasons {
    const val SAVED_DRAFT = "Saved Draft"
    const val MERGED_DRAFT = "Merged Draft"
    const val SKIPPED_NOT_ALLOWLISTED = "Skipped: Package not allowlisted"
    const val SKIPPED_MASTER_TOGGLE_OFF = "Skipped: Master toggle off"
    const val SKIPPED_APP_DISABLED = "Skipped: App disabled in allowlist"
    const val SKIPPED_GROUP_SUMMARY = "Skipped: Group summary"
    const val SKIPPED_ONGOING = "Skipped: Ongoing notification"
    const val SKIPPED_DUPLICATE = "Skipped: Duplicate"
    const val SKIPPED_MUTED_RULE = "Skipped: Muted by user rule"
    const val SKIPPED_EMPTY_REDACTED = "Skipped: Empty or OS-redacted payload"

    fun systemCategory(category: String): String = "Skipped: System category ($category)"
    fun noiseFilter(detail: String): String = "Skipped: Noise filter ($detail)"
}

data class ActiveNotificationSnapshot(
    val packageName: String,
    val postedAt: Long,
    val isOngoing: Boolean,
    val isGroupSummary: Boolean,
    val category: String?,
    val payload: ExtractedNotificationPayload?,
    val notificationKey: String? = null,
)

sealed class ListenerProcessOutcome {
    data class Skipped(val outcomeReason: String) : ListenerProcessOutcome()
    data class Handled(
        val captureResult: CaptureResult,
        val outcomeReason: String
    ) : ListenerProcessOutcome()
}

/**
 * Pure, unit-testable coordinator for notification filtering, group-summary
 * skipping, atomic serialized ingestion/notification, and Recent Listener Events logging.
 */
object NotificationListenerCoordinator {

    private val nonTransactionalCategories = setOf(
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_SYSTEM,
        Notification.CATEGORY_ALARM,
        Notification.CATEGORY_CALL
    )

    const val BACKFILL_BURST_THRESHOLD = 3

    fun isNonTransactionalCategory(category: String?): Boolean =
        !category.isNullOrBlank() && category in nonTransactionalCategories

    suspend fun process(
        repository: NotificationDraftRepository,
        packageName: String,
        postedAt: Long,
        isMasterEnabled: Boolean,
        isPackageEnabled: Boolean,
        isOngoing: Boolean,
        isGroupSummary: Boolean,
        payload: ExtractedNotificationPayload?,
        customAllowlistedPackages: Set<String> = emptySet(),
        category: String? = null,
        isEmailNotificationsEnabled: Boolean = true,
        notificationKey: String? = null,
        onCaptured: suspend (CaptureResult) -> Unit = {},
    ): ListenerProcessOutcome = repository.withIngestionLock {
        processUnlocked(
            repository = repository,
            packageName = packageName,
            postedAt = postedAt,
            isMasterEnabled = isMasterEnabled,
            isPackageEnabled = isPackageEnabled,
            isOngoing = isOngoing,
            isGroupSummary = isGroupSummary,
            payload = payload,
            customAllowlistedPackages = customAllowlistedPackages,
            category = category,
            isEmailNotificationsEnabled = isEmailNotificationsEnabled,
            notificationKey = notificationKey,
            onCaptured = onCaptured,
        )
    }

    private suspend fun processUnlocked(
        repository: NotificationDraftRepository,
        packageName: String,
        postedAt: Long,
        isMasterEnabled: Boolean,
        isPackageEnabled: Boolean,
        isOngoing: Boolean,
        isGroupSummary: Boolean,
        payload: ExtractedNotificationPayload?,
        customAllowlistedPackages: Set<String> = emptySet(),
        category: String? = null,
        isEmailNotificationsEnabled: Boolean = true,
        notificationKey: String? = null,
        onCaptured: suspend (CaptureResult) -> Unit = {},
        skipCapturedSnapshots: Boolean = false,
    ): ListenerProcessOutcome {
        if (!isMasterEnabled) {
            repository.recordListenerEventUnlocked(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_MASTER_TOGGLE_OFF,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_MASTER_TOGGLE_OFF)
        }
        val effectivePkgEnabled = isPackageEnabled &&
            (!AllowlistedApps.isEmailApp(packageName) || isEmailNotificationsEnabled)
        if (!effectivePkgEnabled) {
            repository.recordListenerEventUnlocked(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_APP_DISABLED,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_APP_DISABLED)
        }
        if (isOngoing) {
            repository.recordListenerEventUnlocked(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_ONGOING,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_ONGOING)
        }
        if (isNonTransactionalCategory(category)) {
            val reason = ListenerOutcomeReasons.systemCategory(category.orEmpty())
            repository.recordListenerEventUnlocked(
                packageName = packageName,
                outcomeReason = reason,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(reason)
        }
        if (isGroupSummary && payload?.hasBundledLines != true) {
            repository.recordListenerEventUnlocked(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY)
        }
        if (payload == null || (payload.title.isBlank() && payload.bigText.isBlank() && payload.text.isBlank() && payload.subText.isBlank() && payload.textLines.none(String::isNotBlank))) {
            repository.recordListenerEventUnlocked(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_EMPTY_REDACTED,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_EMPTY_REDACTED)
        }

        val bundled = payload.textLines.filter(String::isNotBlank)
        val inputs = if (bundled.size <= 1) {
            listOf(
                CapturedNotificationInput(
                    sourcePackage = packageName,
                    postedAt = postedAt,
                    title = payload.title,
                    text = payload.text,
                    bigText = payload.bigText.ifBlank { bundled.firstOrNull() ?: payload.text },
                    subText = payload.subText,
                    hasExplicitBigText = payload.hasExplicitBigText,
                    notificationKey = notificationKey,
                )
            )
        } else {
            bundled.map { line ->
                CapturedNotificationInput(
                    sourcePackage = packageName,
                    postedAt = postedAt,
                    title = "",
                    text = line,
                    bigText = line,
                    subText = payload.subText,
                    notificationKey = notificationKey?.let {
                        "$it${DraftFusionEngine.BUNDLED_NOTIFICATION_KEY_MARKER}${NotificationDraftRepository.sha256(line)}"
                    },
                )
            }
        }

        var outcome: ListenerProcessOutcome.Handled? = null
        for (input in inputs) {
            if (skipCapturedSnapshots && repository.hasCapturedNotificationSnapshotUnlocked(
                    sourcePackage = packageName,
                    postedAt = postedAt,
                    rawText = input.preferredBody,
                )
            ) continue

            val handled = ingestLine(repository, input, customAllowlistedPackages, onCaptured)
            if (outcome == null || handled.captureResult !is CaptureResult.Ignored) outcome = handled
        }
        return outcome ?: ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_DUPLICATE)
    }

    private suspend fun ingestLine(
        repository: NotificationDraftRepository,
        input: CapturedNotificationInput,
        customAllowlistedPackages: Set<String>,
        onCaptured: suspend (CaptureResult) -> Unit,
    ): ListenerProcessOutcome.Handled {
        val result = repository.ingestNotificationUnlocked(
            input = input,
            checkPackageAllowlist = true,
            isPackageEnabledInSettings = true,
            customAllowlistedPackages = customAllowlistedPackages
        )
        val outcomeReason = when (result) {
            is CaptureResult.Created -> ListenerOutcomeReasons.SAVED_DRAFT
            is CaptureResult.Merged -> ListenerOutcomeReasons.MERGED_DRAFT
            is CaptureResult.DeduplicatedNoChange -> ListenerOutcomeReasons.SKIPPED_DUPLICATE
            is CaptureResult.Ignored -> when (result.reason) {
                RejectionReason.NON_ALLOWLISTED_PACKAGE -> ListenerOutcomeReasons.SKIPPED_NOT_ALLOWLISTED
                RejectionReason.APP_DISABLED_IN_SETTINGS -> ListenerOutcomeReasons.SKIPPED_APP_DISABLED
                RejectionReason.MUTED_BY_USER_RULE -> ListenerOutcomeReasons.SKIPPED_MUTED_RULE
                RejectionReason.ALREADY_FINALIZED -> ListenerOutcomeReasons.SKIPPED_DUPLICATE
                RejectionReason.OTP_OR_AUTH,
                RejectionReason.PROMOTIONAL_OFFER,
                RejectionReason.PAYMENT_REQUEST_OR_MANDATE,
                RejectionReason.FAILED_OR_REVERSED,
                RejectionReason.NOT_A_TRANSACTION -> ListenerOutcomeReasons.noiseFilter(result.reason.label)
            }
        }
        repository.recordListenerEventUnlocked(
            packageName = input.sourcePackage,
            outcomeReason = outcomeReason,
            timestamp = input.postedAt
        )
        onCaptured(result)
        return ListenerProcessOutcome.Handled(
            captureResult = result,
            outcomeReason = outcomeReason
        )
    }

    suspend fun dispatchDraftNotification(
        result: CaptureResult,
        postNotification: suspend (
            draft: com.spendtrack.app.data.local.PendingTransactionEntity,
            notificationId: Int,
            isMergedUpdate: Boolean
        ) -> Unit
    ) {
        when (result) {
            is CaptureResult.Created -> {
                postNotification(
                    result.draft,
                    DraftNotificationHelper.notificationIdForDraft(result.draft.id),
                    false
                )
            }
            is CaptureResult.Merged -> {
                if (result.shouldUpdateNotification) {
                    postNotification(
                        result.draft,
                        DraftNotificationHelper.notificationIdForDraft(result.draft.id),
                        true
                    )
                }
            }
            is CaptureResult.DeduplicatedNoChange,
            is CaptureResult.Ignored -> Unit
        }
    }

    suspend fun backfillRecentActiveNotifications(
        repository: NotificationDraftRepository,
        snapshots: List<ActiveNotificationSnapshot>,
        nowMs: Long,
        isMasterEnabled: Boolean,
        isAllowlisted: (String) -> Boolean,
        isPackageEnabled: (String) -> Boolean,
        customAllowlistedPackages: Set<String> = emptySet(),
        maxAgeMs: Long = SpendWiseNotificationListenerService.ACTIVE_BACKFILL_WINDOW_MS,
        onCaptured: suspend (CaptureResult) -> Unit = {},
        onBurstProgress: suspend (currentStep: Int, totalSteps: Int) -> Unit = { _, _ -> },
        onBurstFinished: suspend (capturedResults: List<CaptureResult>, totalEligible: Int) -> Unit = { results, _ ->
            results.forEach { onCaptured(it) }
        },
    ): Int {
        if (!isMasterEnabled || snapshots.isEmpty()) return 0
        var processedCount = 0
        val eligible = snapshots
            .asSequence()
            .filter { snapshot ->
                !snapshot.isOngoing &&
                    (!snapshot.isGroupSummary || snapshot.payload?.hasBundledLines == true) &&
                    !isNonTransactionalCategory(snapshot.category) &&
                    isAllowlisted(snapshot.packageName) &&
                    snapshot.postedAt > 0L &&
                    (nowMs - snapshot.postedAt) in 0L..maxAgeMs
            }
            .sortedBy { it.postedAt }
            .toList()

        val isBurst = eligible.size >= BACKFILL_BURST_THRESHOLD
        val burstCaptured = mutableListOf<CaptureResult>()
        var burstCompleted = false
        try {
            eligible.forEachIndexed { index, snapshot ->
                if (isBurst) {
                    onBurstProgress(index + 1, eligible.size)
                }
                val didProcess = repository.withIngestionLock {
                    val outcome = processUnlocked(
                        repository = repository,
                        packageName = snapshot.packageName,
                        postedAt = snapshot.postedAt,
                        isMasterEnabled = true,
                        isPackageEnabled = isPackageEnabled(snapshot.packageName),
                        isOngoing = false,
                        isGroupSummary = snapshot.isGroupSummary,
                        payload = snapshot.payload,
                        customAllowlistedPackages = customAllowlistedPackages,
                        category = snapshot.category,
                        notificationKey = snapshot.notificationKey,
                        skipCapturedSnapshots = true,
                        onCaptured = { result ->
                            if (isBurst) {
                                burstCaptured.add(result)
                            } else {
                                onCaptured(result)
                            }
                        },
                    )
                    outcome != ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_DUPLICATE)
                }
                if (didProcess) {
                    processedCount++
                }
            }
            burstCompleted = true
        } finally {
            if (isBurst && burstCompleted) {
                onBurstFinished(burstCaptured, eligible.size)
            }
        }
        return processedCount
    }
}

/**
 * 100% offline Android NotificationListenerService.
 * Enforces the strict package allowlist BEFORE inspecting any notification extras
 * so personal chats and social apps are never read.
 */
class SpendWiseNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        val connectedAt = System.currentTimeMillis()
        _isListenerBound.value = true
        _lastConnectedAtMs.value = connectedAt
        val appContext = applicationContext
        val selfPackage = packageName
        serviceScope.launch {
            val active = runCatching { activeNotifications }
                .onFailure { err ->
                    Log.e(TAG, "Failed to read activeNotifications on listener connect (${err::class.java.simpleName})")
                }
                .getOrNull()
                ?: return@launch
            val isMasterEnabled = NotificationAutoDraftPreferences.isAutoDraftEnabled(appContext)
            if (!isMasterEnabled) return@launch
            val isEmailEnabled = NotificationAutoDraftPreferences.isEmailNotificationsEnabled(appContext)
            val customAllowlisted = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(appContext)
            val db = runCatching { DatabaseProvider.get(appContext) }
                .onFailure { err ->
                    Log.e(TAG, "Failed to initialize Room database during active-shade backfill (${err::class.java.simpleName})")
                }
                .getOrNull()
                ?: return@launch
            val repo = NotificationDraftRepository(appContext, db)
            val snapshots = active.mapNotNull { sbn ->
                val pkg = sbn?.packageName ?: return@mapNotNull null
                if (pkg == selfPackage) return@mapNotNull null
                val notification = sbn.notification ?: return@mapNotNull null
                val flags = notification.flags
                val isOngoing = isOngoingNotification(sbn, flags)
                val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
                val category = notification.category
                val postedAt = sbn.postTime.takeIf { it > 0L } ?: connectedAt
                val notificationKey = sbn.key?.takeIf { it.isNotBlank() }
                val isAllowlisted = AllowlistedApps.isAllowlisted(pkg, customAllowlisted)
                val isEmailPkg = AllowlistedApps.isEmailApp(pkg)
                val isPkgEnabled = isAllowlisted &&
                    (!isEmailPkg || isEmailEnabled) &&
                    NotificationAutoDraftPreferences.isPackageEnabled(appContext, pkg)
                val payload = if (
                    isAllowlisted &&
                    isPkgEnabled &&
                    !isOngoing &&
                    !NotificationListenerCoordinator.isNonTransactionalCategory(category)
                ) {
                    extractNotificationPayload(notification.extras)
                } else {
                    null
                }
                ActiveNotificationSnapshot(
                    packageName = pkg,
                    postedAt = postedAt,
                    isOngoing = isOngoing,
                    isGroupSummary = isGroupSummary,
                    category = category,
                    payload = payload,
                    notificationKey = notificationKey,
                )
            }
            val throttler = BackfillProgressThrottler(minIntervalMs = 250L)
            var hadBurst = false
            var burstCaptured: List<CaptureResult> = emptyList()
            try {
                NotificationListenerCoordinator.backfillRecentActiveNotifications(
                    repository = repo,
                    snapshots = snapshots,
                    nowMs = connectedAt,
                    isMasterEnabled = true,
                    isAllowlisted = { pkg -> AllowlistedApps.isAllowlisted(pkg, customAllowlisted) },
                    isPackageEnabled = { pkg ->
                        (!AllowlistedApps.isEmailApp(pkg) || isEmailEnabled) &&
                            NotificationAutoDraftPreferences.isPackageEnabled(appContext, pkg)
                    },
                    customAllowlistedPackages = customAllowlisted,
                    onCaptured = { result -> notifyDraftIfNeeded(appContext, result) },
                    onBurstProgress = { currentStep, totalSteps ->
                        hadBurst = true
                        if (IslandNotificationPreferences.isEnabled(appContext) &&
                            throttler.shouldEmit(currentStep, SystemClock.elapsedRealtime())
                        ) {
                            LiveUpdateNotificationHelper.postBackfillProgress(
                                context = appContext,
                                currentStep = currentStep,
                                totalSteps = totalSteps,
                            )
                        }
                    },
                    onBurstFinished = { captured, _ ->
                        burstCaptured = captured
                    },
                )
            } finally {
                if (hadBurst) {
                    LiveUpdateNotificationHelper.cancel(appContext, IslandNotificationIds.ID_BACKFILL_PROGRESS)
                }
            }
            if (hadBurst) {
                if (burstCaptured.any { it is CaptureResult.Created || it is CaptureResult.Merged }) {
                    SpendTrackWidgetUpdater.updateReviewDrafts(appContext)
                }
                if (IslandNotificationPreferences.isEnabled(appContext)) {
                    val hasNewDraft = burstCaptured.any { it is CaptureResult.Created }
                    DraftNotificationHelper.syncUnifiedDraftQueue(
                        context = appContext,
                        allowReFloat = hasNewDraft,
                    )
                } else {
                    repo.withIngestionLock {
                        for (result in burstCaptured) {
                            NotificationListenerCoordinator.dispatchDraftNotification(result) { draft, _, isMergedUpdate ->
                                val current = db.pendingTransactions().getById(draft.id)
                                if (current?.status == PendingTransactionStatus.PENDING) {
                                    DraftNotificationHelper.showOrUpdateDraftNotificationUnlocked(appContext, current, isMergedUpdate)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        _isListenerBound.value = false
        super.onListenerDisconnected()
        runCatching {
            requestRebind(ComponentName(this, SpendWiseNotificationListenerService::class.java))
        }.onFailure { err ->
            Log.e(TAG, "Failed to request notification listener rebind on disconnect (${err::class.java.simpleName})")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val notification = sbn.notification ?: return
        val appContext = applicationContext
        val postedAt = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val flags = notification.flags
        val isOngoing = isOngoingNotification(sbn, flags)
        val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val category = notification.category
        val notificationKey = sbn.key?.takeIf { it.isNotBlank() }

        // Ignore non-allowlisted notifications before touching Room/repository or flushing debug logs
        val customAllowlisted = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(appContext)
        val isAllowlisted = AllowlistedApps.isAllowlisted(pkg, customAllowlisted)
        if (!isAllowlisted) return
        val isMasterEnabled = NotificationAutoDraftPreferences.isAutoDraftEnabled(appContext)
        val isEmailEnabled = NotificationAutoDraftPreferences.isEmailNotificationsEnabled(appContext)
        val isEmailPkg = AllowlistedApps.isEmailApp(pkg)
        val isPackageEnabled = if (isMasterEnabled) {
            (!isEmailPkg || isEmailEnabled) &&
                NotificationAutoDraftPreferences.isPackageEnabled(appContext, pkg)
        } else {
            true
        }
        val isSystemCategory = NotificationListenerCoordinator.isNonTransactionalCategory(category)

        val payload = if (isMasterEnabled && isPackageEnabled && !isOngoing && !isSystemCategory) {
            extractNotificationPayload(notification.extras)
        } else {
            null
        }

        serviceScope.launch {
            val db = runCatching { DatabaseProvider.get(appContext) }
                .onFailure { err ->
                    Log.e(TAG, "Failed to initialize Room database in notification listener (${err::class.java.simpleName})")
                }
                .getOrNull()
                ?: return@launch
            val repo = NotificationDraftRepository(appContext, db)
            runCatching {
                NotificationListenerCoordinator.process(
                    repository = repo,
                    packageName = pkg,
                    postedAt = postedAt,
                    isMasterEnabled = isMasterEnabled,
                    isPackageEnabled = isPackageEnabled,
                    isOngoing = isOngoing,
                    isGroupSummary = isGroupSummary,
                    payload = payload,
                    customAllowlistedPackages = customAllowlisted,
                    category = category,
                    isEmailNotificationsEnabled = isEmailEnabled,
                    notificationKey = notificationKey,
                    onCaptured = { result -> notifyDraftIfNeeded(appContext, result) }
                )
            }.onFailure { err ->
                runCatching {
                    repo.recordListenerEvent(
                        packageName = pkg,
                        outcomeReason = "Error: ${err::class.java.simpleName}",
                        timestamp = postedAt
                    )
                }
            }
        }
    }

    private suspend fun notifyDraftIfNeeded(appContext: Context, result: CaptureResult) {
        if (result is CaptureResult.Created || result is CaptureResult.Merged) {
            serviceScope.launch { SpendTrackWidgetUpdater.updateReviewDrafts(appContext) }
        }
        NotificationListenerCoordinator.dispatchDraftNotification(result) { draft, _, isMergedUpdate ->
            DraftNotificationHelper.showOrUpdateDraftNotificationUnlocked(
                context = appContext,
                draft = draft,
                isMergedUpdate = isMergedUpdate
            )
        }
    }

    override fun onDestroy() {
        _isListenerBound.value = false
        runCatching { LiveUpdateNotificationHelper.cancel(applicationContext, IslandNotificationIds.ID_BACKFILL_PROGRESS) }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SpendWiseNotifListener"
        const val ACTIVE_BACKFILL_WINDOW_MS: Long = 15 * 60 * 1000L

        private val _isListenerBound = MutableStateFlow(false)
        val isListenerBound: StateFlow<Boolean> = _isListenerBound.asStateFlow()

        private val _lastConnectedAtMs = MutableStateFlow<Long?>(null)
        val lastConnectedAtMs: StateFlow<Long?> = _lastConnectedAtMs.asStateFlow()

        fun requestRebindIfGranted(context: Context): Boolean {
            val appContext = context.applicationContext
            if (!NotificationAutoDraftPreferences.isNotificationAccessGranted(appContext)) {
                return false
            }
            if (_isListenerBound.value) {
                return false
            }
            return runCatching {
                requestRebind(ComponentName(appContext, SpendWiseNotificationListenerService::class.java))
                true
            }.onFailure { err ->
                Log.e(TAG, "Failed to request notification listener rebind (${err::class.java.simpleName})")
            }.getOrDefault(false)
        }

        internal fun setListenerBoundForTest(bound: Boolean, connectedAtMs: Long? = null) {
            _isListenerBound.value = bound
            _lastConnectedAtMs.value = connectedAtMs
        }

        internal fun isOngoingNotification(
            sbn: StatusBarNotification,
            flags: Int = sbn.notification?.flags ?: 0
        ): Boolean =
            sbn.isOngoing ||
                (flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
                (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        internal fun extractNotificationPayload(extras: Bundle?): ExtractedNotificationPayload? {
            if (extras == null) return null
            return runCatching {
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                    .ifBlank { extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty() }
                val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                    .orEmpty()
                val rawBigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
                val bigText = rawBigText
                    .ifBlank { textLines.joinToString("\n") }
                    .ifBlank { text }
                val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
                val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()
                ExtractedNotificationPayload(
                    title = title,
                    text = text,
                    bigText = bigText,
                    subText = subText,
                    summaryText = summaryText,
                    textLines = textLines,
                    hasExplicitBigText = rawBigText.isNotBlank() || textLines.isNotEmpty(),
                )
            }.getOrNull()
        }
    }
}
