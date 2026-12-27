package com.whatcode.ui

import android.content.Context
import android.view.MotionEvent
import android.widget.ScrollView

/** A scrolling box that grows with its content up to [maxHeight] pixels, and scrolls by itself inside a longer page. */
class CappedScrollView(context: Context, private val maxHeight: Int) : ScrollView(context) {

    private var downY = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
    }

    /** The box keeps a drag only while it can move that way; at its top or end the page takes it. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                if (canScrollVertically(1) || canScrollVertically(-1)) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = downY - event.y
                if (dy != 0f && !canScrollVertically(if (dy > 0) 1 else -1)) parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.dispatchTouchEvent(event)
    }
}
