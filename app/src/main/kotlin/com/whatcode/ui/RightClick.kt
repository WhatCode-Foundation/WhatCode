package com.whatcode.ui

import android.view.InputDevice
import android.view.MotionEvent

/**
 * A right click of a mouse or touchpad on one view. The whole gesture is taken from the view, so it neither presses
 * nor selects anything, and [show] is called with the pointer's place in the view when the button comes up.
 * Fingers and pens are never taken.
 */
class RightClick(private val show: (x: Float, y: Float) -> Unit) {
    private var active = false

    /** For the view's touch events; true when the event belongs to a right click. */
    fun onTouch(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) active = secondary(event)
        if (!active) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            active = false
            show(event.x, event.y)
        } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            active = false
        }
        return true
    }

    /** For the view's generic motion events; true for the button events the platform would open its own menu for. */
    fun onButton(event: MotionEvent): Boolean =
        event.isFromSource(InputDevice.SOURCE_MOUSE) &&
            (event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS || event.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE) &&
            event.actionButton == MotionEvent.BUTTON_SECONDARY

    private fun secondary(event: MotionEvent): Boolean =
        event.isFromSource(InputDevice.SOURCE_MOUSE) && (event.buttonState and MotionEvent.BUTTON_SECONDARY) != 0
}
