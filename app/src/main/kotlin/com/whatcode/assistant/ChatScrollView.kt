package com.whatcode.assistant

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.widget.ScrollView

/**
 * The chat's scrolling page. Only the person moves it, except that while they are at the end it stays there as more
 * arrives. Text that takes the focus, or asks to be shown, does not move it.
 */
class ChatScrollView(context: Context) : ScrollView(context) {

    /** True while the newest words should stay in view. */
    var follow = true

    private var touching = false

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect?): Int = 0

    private fun end() = ((getChildAt(0)?.height ?: 0) + paddingTop + paddingBottom - height).coerceAtLeast(0)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> touching = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touching = false
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        follow = end() - t <= SLACK * resources.displayMetrics.density
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (follow && !touching) scrollTo(0, end())
    }

    private companion object {
        const val SLACK = 48
    }
}
