package com.whatcode.editor

import android.view.MotionEvent

/** A two-finger swipe over the selected lines indents them (to the right) or takes a level away (to the left). */
internal class SwipeIndent(private val editor: CodeEditText) {
    private val density = editor.resources.displayMetrics.density
    private val swipe = TwoFingerSwipe(24 * density, 56 * density, 40 * density)

    /** True once the gesture is ours: nothing else may act on it until the last finger is up. */
    private var taken = false
    private var startScrollX = 0
    private var startScrollY = 0

    /** True when the event belongs to a swipe. [platform] passes an event to the text view underneath. */
    fun onTouch(event: MotionEvent, platform: (MotionEvent) -> Unit): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            taken = false
            swipe.cancel()
        }
        if (taken) {
            if (action == MotionEvent.ACTION_MOVE && event.pointerCount >= 2) move(event)
            if (action == MotionEvent.ACTION_POINTER_UP) apply()
            return true
        }
        when (action) {
            MotionEvent.ACTION_POINTER_DOWN ->
                if (event.pointerCount == 2 && onSelection(event.getY(0)) && onSelection(event.getY(1))) {
                    startScrollX = editor.scrollX
                    startScrollY = editor.scrollY
                    swipe.start(event.getX(0), event.getY(0), event.getX(1), event.getY(1))
                } else {
                    swipe.cancel()
                }
            MotionEvent.ACTION_MOVE ->
                if (event.pointerCount == 2 && move(event) == TwoFingerSwipe.State.SWIPING) {
                    taken = true
                    val cancel = MotionEvent.obtain(event).apply { this.action = MotionEvent.ACTION_CANCEL }
                    platform(cancel)
                    cancel.recycle()
                    // What the first finger panned before the swipe was recognised is put back.
                    editor.scrollTo(startScrollX, startScrollY)
                    return true
                }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swipe.cancel()
        }
        return false
    }

    fun cancel() = swipe.cancel()

    private fun move(event: MotionEvent) = swipe.move(event.getX(0), event.getY(0), event.getX(1), event.getY(1))

    private fun apply() {
        val direction = swipe.finish()
        if (direction != 0 && !editor.readOnly) EditOps.indent(editor, outdent = direction < 0)
    }

    private fun onSelection(y: Float): Boolean {
        val layout = editor.layout ?: return false
        val from = minOf(editor.selectionStart, editor.selectionEnd)
        val to = maxOf(editor.selectionStart, editor.selectionEnd)
        if (editor.readOnly || from < 0 || from == to) return false
        val row = layout.getLineForVertical((y + editor.scrollY - editor.totalPaddingTop).toInt().coerceAtLeast(0))
        return row in layout.getLineForOffset(from)..layout.getLineForOffset(to)
    }
}
