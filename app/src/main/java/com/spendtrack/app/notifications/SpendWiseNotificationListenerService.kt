package com.spendtrack.app.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.spendtrack.app.data.local.DatabaseProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 100% offline Android NotificationListenerService.
 * Enforces the strict package allowlist BEFORE inspecting any notification extras
 * so personal chats and social apps are never read.
 */
class SpendWiseNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        // Discard non-allowlisted packages IMMEDIATELY before accessing notification extras
        if (!AllowlistedApps.isAllowlisted(pkg)) return
        if (!NotificationAutoDraftPreferences.isAutoDraftEnabled(applicationContext)) return
        if (!NotificationAutoDraftPreferences.isPackageEnabled(applicationContext, pkg)) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val postedAt = sbn.postTime

        val input = CapturedNotificationInput(
            sourcePackage = pkg,
            postedAt = postedAt,
            title = title,
            text = text,
            bigText = bigText,
            subText = subText
        )

        serviceScope.launch {
            runCatching {
                val appContext = applicationContext
                val db = DatabaseProvider.get(appContext)
                val repo = NotificationDraftRepository(appContext, db)
                when (val result = repo.ingestNotification(input, checkPackageAllowlist = true, isPackageEnabledInSettings = true)) {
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
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
