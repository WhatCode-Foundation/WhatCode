package com.whatcode.actions

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Notification triggers. Off until the person allows notification access in the system settings. */
class ActionNotifications : NotificationListenerService() {

    override fun onNotificationPosted(posted: StatusBarNotification) {
        // Its own notifications would let an action start itself.
        if (posted.packageName == packageName || posted.isOngoing) return
        val extras = posted.notification.extras
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(posted.packageName, 0)).toString() }
            .getOrDefault(posted.packageName)
        ActionSignals.send(
            this, "notification",
            mapOf(
                "app" to app,
                "title" to extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                "text" to extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            ),
        )
    }
}
