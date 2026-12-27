package com.whatcode.editor

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Tells a two-finger sideways swipe from a pinch and from a scroll. [takeOver] is how far both fingers must travel
 * before the gesture counts as a swipe, [enough] how far before it does something, and [spanSlack] how much the
 * distance between the fingers may change before it is a pinch. All in pixels.
 */
class TwoFingerSwipe(private val takeOver: Float, private val enough: Float, private val spanSlack: Float) {
    enum class State { OFF, WATCHING, SWIPING }

    var state = State.OFF
        private set

    private var x0 = 0f
    private var y0 = 0f
    private var x1 = 0f
    private var y1 = 0f
    private var span = 0f
    private var travel = 0f

    fun start(ax: Float, ay: Float, bx: Float, by: Float) {
        x0 = ax
        y0 = ay
        x1 = bx
        y1 = by
        span = hypot(bx - ax, by - ay)
        travel = 0f
        state = State.WATCHING
    }

    fun move(ax: Float, ay: Float, bx: Float, by: Float): State {
        if (state == State.OFF) return state
        val dx0 = ax - x0
        val dx1 = bx - x1
        val dy0 = ay - y0
        val dy1 = by - y1
        if (abs(hypot(bx - ax, by - ay) - span) > spanSlack) cancel()
        else {
            val together = sign(dx0) == sign(dx1)
            val across = abs(dy0) <= abs(dx0) / 2 && abs(dy1) <= abs(dx1) / 2
            if (state == State.WATCHING) {
                if (maxOf(abs(dy0), abs(dy1)) > takeOver && !across) cancel()
                else if (together && across && minOf(abs(dx0), abs(dx1)) >= takeOver) state = State.SWIPING
            }
            if (state == State.SWIPING) travel = if (together) (dx0 + dx1) / 2 else 0f
        }
        return state
    }

    /** +1 for a swipe to the right, -1 to the left and 0 for neither. Ends the gesture. */
    fun finish(): Int {
        val result = if (state == State.SWIPING && abs(travel) >= enough) sign(travel).toInt() else 0
        cancel()
        return result
    }

    fun cancel() {
        state = State.OFF
    }
}
