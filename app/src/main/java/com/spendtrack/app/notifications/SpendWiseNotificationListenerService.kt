package com.spendtrack.app.notifications

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.spendtrack.app.data.local.DatabaseProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

    fun noiseFilter(detail: String): String = "Skipped: Noise filter ($detail)"
}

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

    suspend fun process(
        repository: NotificationDraftRepository,
        packageName: String,
        postedAt: Long,
        isAllowlisted: Boolean,
        isMasterEnabled: Boolean,
        isPackageEnabled: Boolean,
        isOngoing: Boolean,
        isGroupSummary: Boolean,
        payload: ExtractedNotificationPayload?,
        customAllowlistedPackages: Set<String> = emptySet(),
    ): ListenerProcessOutcome {
        if (!isAllowlisted) {
            if (!isOngoing) {
                repository.recordListenerEvent(
                    packageName = packageName,
                    outcomeReason = ListenerOutcomeReasons.SKIPPED_NOT_ALLOWLISTED,
                    timestamp = postedAt
                )
            }
            return ListenerProcessOutcome.Skipped(ListenerOutcomeReasons.SKIPPED_NOT_ALLOWLISTED)
        }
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
        if (payload == null || (payload.title.isBlank() && payload.bigText.isBlank() && payload.text.isBlank() && payload.subText.isBlank())) {
            val reason = if (isGroupSummary) {
                ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY
            } else {
                ListenerOutcomeReasons.noiseFilter("Empty notification")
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
}

/**
 * 100% offline Android NotificationListenerService.
 * Enforces the strict package allowlist BEFORE inspecting any notification extras
 * so personal chats and social apps are never read.
 */
class SpendWiseNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ingestMutex = Mutex()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val notification = sbn.notification ?: return
        val appContext = applicationContext
        val postedAt = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val flags = notification.flags
        val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0

        // Discard non-allowlisted / disabled notifications BEFORE inspecting notification extras
        val customAllowlisted = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(appContext)
        val isAllowlisted = AllowlistedApps.isAllowlisted(pkg, customAllowlisted)
        val isMasterEnabled = if (isAllowlisted) NotificationAutoDraftPreferences.isAutoDraftEnabled(appContext) else true
        val isPackageEnabled = if (isAllowlisted && isMasterEnabled) {
            NotificationAutoDraftPreferences.isPackageEnabled(appContext, pkg)
        } else {
            true
        }

        val payload = if (isAllowlisted && isMasterEnabled && isPackageEnabled && !isOngoing) {
            extractNotificationPayload(notification.extras)
        } else {
            null
        }

        // Skip logging noisy ongoing background progress bars from non-allowlisted apps
        if (!isAllowlisted && isOngoing) return

        serviceScope.launch {
            ingestMutex.withLock {
                val db = runCatching { DatabaseProvider.get(appContext) }.getOrNull() ?: return@withLock
                val repo = NotificationDraftRepository(appContext, db)
                runCatching {
                    val outcome = NotificationListenerCoordinator.process(
                        repository = repo,
                        packageName = pkg,
                        postedAt = postedAt,
                        isAllowlisted = isAllowlisted,
                        isMasterEnabled = isMasterEnabled,
                        isPackageEnabled = isPackageEnabled,
                        isOngoing = isOngoing,
                        isGroupSummary = isGroupSummary,
                        payload = payload,
                        customAllowlistedPackages = customAllowlisted
                    )
                    if (outcome is ListenerProcessOutcome.Handled) {
                        when (val result = outcome.captureResult) {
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
                }.onFailure { err ->
                    runCatching {
                        repo.recordListenerEvent(
                            packageName = pkg,
                            outcomeReason = "Error: ${err.message?.take(60) ?: err::class.java.simpleName}",
                            timestamp = postedAt
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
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
