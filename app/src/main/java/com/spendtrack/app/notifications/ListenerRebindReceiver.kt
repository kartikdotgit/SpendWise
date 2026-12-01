package com.spendtrack.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-requests NotificationListenerService binding after app updates or device reboot
 * when Notification Access has already been granted by the user.
 */
class ListenerRebindReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val action = intent.action ?: return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED || action == Intent.ACTION_BOOT_COMPLETED) {
            SpendWiseNotificationListenerService.requestRebindIfGranted(context)
        }
    }
}
