package com.whatcode.actions

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Tells which app was opened. Off until the person turns it on in the accessibility settings. */
class ActionAccess : AccessibilityService() {

    private var current = ""

    override fun onServiceConnected() {
        running = this
    }

    override fun onDestroy() {
        running = null
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val opened = event.packageName?.toString() ?: return
        // Keyboards and system bars change windows too; only apps with a launcher count.
        if (opened == current || opened == packageName || packageManager.getLaunchIntentForPackage(opened) == null) return
        current = opened
        val name = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(opened, 0)).toString() }.getOrDefault(opened)
        ActionSignals.send(this, "app", mapOf("name" to name))
    }

    companion object {
        var running: ActionAccess? = null
            private set
    }
}
