package com.whatcode.actions

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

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

    /** Presses the first thing on screen that says [words]. Called on a run's thread. */
    fun tap(words: String) {
        val found = find { node -> says(node).equals(words, ignoreCase = true) }
            ?: find { node -> says(node).contains(words, ignoreCase = true) }
            ?: error("Nothing on screen says \"$words\".")
        var node: AccessibilityNodeInfo? = found
        while (node != null && !node.isClickable) node = node.parent
        if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) != true) error("\"$words\" cannot be pressed.")
    }

    /** Puts [words] into the focused text field, or the first one. Password fields are left alone. */
    fun type(words: String) {
        val field = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: find { it.isEditable && !it.isPassword } ?: error("There is no text field on screen.")
        if (field.isPassword) error("Passwords are never typed.")
        val value = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, words) }
        if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value)) error("The text could not be typed.")
    }

    /** The words on screen, one thing a line. Passwords are left out. */
    fun read(): String {
        val lines = StringBuilder()
        find { node ->
            val words = if (node.isPassword) "(hidden)" else says(node)
            if (words.isNotEmpty() || node.isEditable) {
                val kind = if (node.isEditable) "field" else if (node.isClickable) "button" else "text"
                if (lines.length < 6_000) lines.append(kind).append(": ").append(words.replace('\n', ' ').take(120)).append('\n')
            }
            false
        }
        return lines.toString().ifEmpty { "Nothing readable is on screen." }
    }

    fun scroll(direction: String) {
        val action = if (direction.trim().lowercase() == "up") AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        val list = find { it.isScrollable } ?: error("Nothing on screen scrolls.")
        if (!list.performAction(action)) error("It cannot scroll further.")
    }

    fun longPress(words: String) {
        var node: AccessibilityNodeInfo? = find { says(it).equals(words, ignoreCase = true) }
            ?: find { says(it).contains(words, ignoreCase = true) }
            ?: error("Nothing on screen says \"$words\".")
        while (node != null && !node.isLongClickable) node = node.parent
        if (node?.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) != true) error("\"$words\" cannot be long pressed.")
    }

    /** Moves a finger across the middle of the screen. */
    fun swipe(direction: String) {
        val (dx, dy) = when (direction.trim().lowercase()) {
            "up" -> 0f to -1f
            "down" -> 0f to 1f
            "left" -> -1f to 0f
            "right" -> 1f to 0f
            else -> error("The direction is up, down, left or right.")
        }
        val screen = resources.displayMetrics
        val x = screen.widthPixels / 2f
        val y = screen.heightPixels / 2f
        val reachX = screen.widthPixels * 0.35f
        val reachY = screen.heightPixels * 0.25f
        val path = Path().apply {
            moveTo(x - dx * reachX, y - dy * reachY)
            lineTo(x + dx * reachX, y + dy * reachY)
        }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build()
        if (!dispatchGesture(gesture, null, null)) error("The swipe could not be made.")
    }

    fun press(button: String) {
        val action = when (button.trim().lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            else -> error("The button is back, home or recents.")
        }
        performGlobalAction(action)
    }

    private fun says(node: AccessibilityNodeInfo) = (node.text ?: node.contentDescription)?.toString().orEmpty().trim()

    private fun find(wanted: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        rootInActiveWindow?.let(queue::add)
        var seen = 0
        while (queue.isNotEmpty() && seen++ < MAX_NODES) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser && wanted(node)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return null
    }

    companion object {
        private const val MAX_NODES = 2_000

        var running: ActionAccess? = null
            private set
    }
}
