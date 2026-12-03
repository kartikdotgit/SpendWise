package com.spendtrack.app.notifications

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.spendtrack.app.data.local.DatabaseProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ExtractedNotificationPayload(
    val title: String = "",
    val text: String = "",
    val bigText: String = "",
    val subText: String = "",
    val summaryText: String = "",
    val textLines: List<String> = emptyList(),
)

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
    val payload: ExtractedNotificationPayload?
)

sealed class ListenerProcessOutcome {
    data class Skipped(val outcomeReason: String) : ListenerProcessOutcome()
    data class Handled(
        val captureResult: CaptureResult,
        val outcomeReason: String
    ) : ListenerProcessOutcome()
}

/**
 * Pure, unit-testable coordinator for notification filtering, safe group-summary
 * handling, parser/draft persistence, and Recent Listener Events logging.
 */
object NotificationListenerCoordinator {

    private val aggregateSummaryRegex = Regex(
        """\b\d+\s+(?:new\s+|unread\s+)?(?:messages?|notifications?|alerts?|updates?|transactions?|chats?)\b|\+\s*\d+\s+more\b""",
        RegexOption.IGNORE_CASE
    )

    internal fun shouldSkipGroupSummary(payload: ExtractedNotificationPayload): Boolean {
        if (payload.textLines.size > 1) return true
        val body = payload.bigText.trim().ifBlank { payload.text.trim() }
        val combined = listOf(payload.title.trim(), body, payload.subText.trim(), payload.summaryText.trim())
            .filter { it.isNotBlank() }
            .joinToString("\n")
        if (combined.isBlank()) return true
        if (aggregateSummaryRegex.containsMatchIn(OfflineTransactionParser.normalizeText(combined))) {
            return true
        }
        return !OfflineTransactionParser.hasSingleTransactionSignal(
            CapturedNotificationInput(
                sourcePackage = "",
                postedAt = 0L,
                title = payload.title,
                text = payload.text,
                bigText = payload.bigText.ifBlank { payload.text },
                subText = payload.subText
            )
        )
    }

    private val nonTransactionalCategories = setOf(
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_SYSTEM,
        Notification.CATEGORY_ALARM,
        Notification.CATEGORY_CALL
    )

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
    ): ListenerProcessOutcome {
        if (!isMasterEnabled) {
            repository.recordListenerEvent(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_MASTER_TOGGLE_OFF,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_MASTER_TOGGLE_OFF)
        }
        if (!isPackageEnabled) {
            repository.recordListenerEvent(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_APP_DISABLED,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_APP_DISABLED)
        }
        if (isOngoing) {
            repository.recordListenerEvent(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_ONGOING,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_ONGOING)
        }
        if (isNonTransactionalCategory(category)) {
            val reason = ListenerOutcomeReasons.systemCategory(category.orEmpty())
            repository.recordListenerEvent(
                packageName = packageName,
                outcomeReason = reason,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(reason)
        }
        if (payload == null || (payload.title.isBlank() && payload.bigText.isBlank() && payload.text.isBlank() && payload.subText.isBlank())) {
            val reason = if (isGroupSummary) {
                ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY
            } else {
                ListenerOutcomeReasons.SKIPPED_EMPTY_REDACTED
            }
            repository.recordListenerEvent(packageName, reason, postedAt)
            return ListenerProcessOutcome.Skipped(reason)
        }
        if (isGroupSummary && shouldSkipGroupSummary(payload)) {
            repository.recordListenerEvent(
                packageName = packageName,
                outcomeReason = ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY,
                timestamp = postedAt
            )
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY)
        }

        val input = CapturedNotificationInput(
            sourcePackage = packageName,
            postedAt = postedAt,
            title = payload.title,
            text = payload.text,
            bigText = payload.bigText.ifBlank { payload.text },
            subText = payload.subText
        )
        val result = repository.ingestNotification(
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
                RejectionReason.OTP_OR_AUTH,
                RejectionReason.PROMOTIONAL_OFFER,
                RejectionReason.PAYMENT_REQUEST_OR_MANDATE,
                RejectionReason.FAILED_OR_REVERSED,
                RejectionReason.NOT_A_TRANSACTION -> ListenerOutcomeReasons.noiseFilter(result.reason.label)
            }
        }
        repository.recordListenerEvent(
            packageName = packageName,
            outcomeReason = outcomeReason,
            timestamp = postedAt
        )
        return ListenerProcessOutcome.Handled(
            captureResult = result,
            outcomeReason = outcomeReason
        )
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
        onCaptured: suspend (CaptureResult) -> Unit = {}
    ): Int {
        if (!isMasterEnabled || snapshots.isEmpty()) return 0
        var processedCount = 0
        val eligible = snapshots
            .asSequence()
            .filter { snapshot ->
                !snapshot.isOngoing &&
                    !isNonTransactionalCategory(snapshot.category) &&
                    isAllowlisted(snapshot.packageName) &&
                    snapshot.postedAt > 0L &&
                    (nowMs - snapshot.postedAt) in 0L..maxAgeMs
            }
            .sortedBy { it.postedAt }
            .toList()

        for (snapshot in eligible) {
            val payload = snapshot.payload
            val rawBody = payload?.let {
                it.bigText.ifBlank { it.text }.ifBlank { it.subText }
            }.orEmpty()
            if (rawBody.isNotBlank() &&
                repository.hasCapturedNotificationSnapshot(
                    sourcePackage = snapshot.packageName,
                    postedAt = snapshot.postedAt,
                    rawText = rawBody
                )
            ) {
                continue
            }

            val outcome = process(
                repository = repository,
                packageName = snapshot.packageName,
                postedAt = snapshot.postedAt,
                isMasterEnabled = true,
                isPackageEnabled = isPackageEnabled(snapshot.packageName),
                isOngoing = false,
                isGroupSummary = snapshot.isGroupSummary,
                payload = payload,
                customAllowlistedPackages = customAllowlistedPackages,
                category = snapshot.category
            )
            processedCount++
            if (outcome is ListenerProcessOutcome.Handled) {
                onCaptured(outcome.captureResult)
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
    private val ingestMutex = Mutex()

    override fun onListenerConnected() {
        super.onListenerConnected()
        val connectedAt = System.currentTimeMillis()
        _isListenerBound.value = true
        _lastConnectedAtMs.value = connectedAt
        val appContext = applicationContext
        val selfPackage = packageName
        serviceScope.launch {
            ingestMutex.withLock {
                val active = runCatching { activeNotifications }
                    .onFailure { err ->
                        Log.e(TAG, "Failed to read activeNotifications on listener connect (${err::class.java.simpleName})")
                    }
                    .getOrNull()
                    ?: return@withLock
                val isMasterEnabled = NotificationAutoDraftPreferences.isAutoDraftEnabled(appContext)
                if (!isMasterEnabled) return@withLock
                val customAllowlisted = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(appContext)
                val db = runCatching { DatabaseProvider.get(appContext) }
                    .onFailure { err ->
                        Log.e(TAG, "Failed to initialize Room database during active-shade backfill (${err::class.java.simpleName})")
                    }
                    .getOrNull()
                    ?: return@withLock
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
                    val isAllowlisted = AllowlistedApps.isAllowlisted(pkg, customAllowlisted)
                    val isPkgEnabled = isAllowlisted && NotificationAutoDraftPreferences.isPackageEnabled(appContext, pkg)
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
                        payload = payload
                    )
                }
                NotificationListenerCoordinator.backfillRecentActiveNotifications(
                    repository = repo,
                    snapshots = snapshots,
                    nowMs = connectedAt,
                    isMasterEnabled = true,
                    isAllowlisted = { pkg -> AllowlistedApps.isAllowlisted(pkg, customAllowlisted) },
                    isPackageEnabled = { pkg -> NotificationAutoDraftPreferences.isPackageEnabled(appContext, pkg) },
                    customAllowlistedPackages = customAllowlisted,
                    onCaptured = { result -> notifyDraftIfNeeded(appContext, result) }
                )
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

        // Ignore non-allowlisted notifications before touching Room/repository or flushing debug logs
        val customAllowlisted = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(appContext)
        val isAllowlisted = AllowlistedApps.isAllowlisted(pkg, customAllowlisted)
        if (!isAllowlisted) return
        val isMasterEnabled = NotificationAutoDraftPreferences.isAutoDraftEnabled(appContext)
        val isPackageEnabled = if (isMasterEnabled) {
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
            ingestMutex.withLock {
                val db = runCatching { DatabaseProvider.get(appContext) }
                    .onFailure { err ->
                        Log.e(TAG, "Failed to initialize Room database in notification listener (${err::class.java.simpleName})")
                    }
                    .getOrNull()
                    ?: return@withLock
                val repo = NotificationDraftRepository(appContext, db)
                runCatching {
                    val outcome = NotificationListenerCoordinator.process(
                        repository = repo,
                        packageName = pkg,
                        postedAt = postedAt,
                        isMasterEnabled = isMasterEnabled,
                        isPackageEnabled = isPackageEnabled,
                        isOngoing = isOngoing,
                        isGroupSummary = isGroupSummary,
                        payload = payload,
                        customAllowlistedPackages = customAllowlisted,
                        category = category
                    )
                    if (outcome is ListenerProcessOutcome.Handled) {
                        notifyDraftIfNeeded(appContext, outcome.captureResult)
                    }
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
    }

    private suspend fun notifyDraftIfNeeded(appContext: Context, result: CaptureResult) {
        when (result) {
            is CaptureResult.Created -> {
                DraftNotificationHelper.showOrUpdateDraftNotification(
                    context = appContext,
                    draft = result.draft,
                    isMergedUpdate = false
                )
            }
            is CaptureResult.Merged -> {
                if (result.shouldUpdateNotification) {
                    DraftNotificationHelper.showOrUpdateDraftNotification(
                        context = appContext,
                        draft = result.draft,
                        isMergedUpdate = true
                    )
                }
            }
            is CaptureResult.DeduplicatedNoChange,
            is CaptureResult.Ignored -> Unit
        }
    }

    override fun onDestroy() {
        _isListenerBound.value = false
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
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                .ifBlank { extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty() }
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                .orEmpty()
            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
                .ifBlank { text }
                .ifBlank { textLines.joinToString("\n") }
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
            val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()
            return ExtractedNotificationPayload(
                title = title,
                text = text,
                bigText = bigText,
                subText = subText,
                summaryText = summaryText,
                textLines = textLines
            )
        }
    }
}
