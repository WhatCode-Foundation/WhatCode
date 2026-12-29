package com.whatcode.explorer

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.whatcode.R
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.ui.AppTheme

/**
 * Pull to refresh for a list: a round indicator follows the finger down, and spins while the folder is read again.
 * It only watches the touches it is given. A drag down that starts while the list is at its top and is long enough
 * calls [onRefresh] when it is let go; [done] takes the indicator away. Put [view] over the list with [layoutParams].
 */
internal class PullToRefresh(activity: Activity, palette: AppTheme.Palette, private val onRefresh: () -> Unit) {

    private val density = activity.resources.displayMetrics.density
    private val tweaks = TweakSettings(activity)
    private val spinner = Spinner(activity, palette)
    private var start = 0f
    private var far = 0f
    private var downX = 0f
    private var downY = -1f
    private var pulling = false
    private var ready = false
    private var refreshing = false
    private var since = 0L
    private val hide = Runnable { reset() }

    val view: View get() = spinner

    fun layoutParams(): FrameLayout.LayoutParams {
        val size = (SIZE * density).toInt()
        return FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
    }

    /** True when this touch is a pull, so that a caller can keep it from also tapping a row. */
    fun onTouch(list: View, event: MotionEvent): Boolean {
        if (refreshing) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                start = tweaks[Tweaks.PULL_START] * density
                far = tweaks[Tweaks.PULL_FAR] * density
                downX = event.x
                downY = if (list.canScrollVertically(-1)) -1f else event.y
                pulling = false
                ready = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (downY < 0) return false
                val pulled = event.y - downY
                // A drag to the side belongs to someone else.
                if (list.canScrollVertically(-1) || (!pulling && Math.abs(event.x - downX) > Math.max(pulled, start))) {
                    downY = -1f
                    reset()
                    return false
                }
                if (pulled < start) {
                    reset()
                    return false
                }
                pulling = true
                val now = pulled >= far
                if (now && !ready) list.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                ready = now
                spinner.drag(pulled / far)
            }
            MotionEvent.ACTION_UP -> {
                val was = pulling
                downY = -1f
                if (ready) {
                    pulling = false
                    ready = false
                    refreshing = true
                    since = SystemClock.uptimeMillis()
                    spinner.spin()
                    onRefresh()
                } else {
                    reset()
                }
                return was
            }
            MotionEvent.ACTION_CANCEL -> {
                downY = -1f
                reset()
            }
        }
        return pulling
    }

    /** The folder was read again (or something else read it). A quick read still shows the spinner for a moment. */
    fun done() {
        if (!refreshing) return
        spinner.removeCallbacks(hide)
        spinner.postDelayed(hide, (MIN_SHOWN_MS - (SystemClock.uptimeMillis() - since)).coerceAtLeast(0))
    }

    private fun reset() {
        pulling = false
        ready = false
        refreshing = false
        spinner.gone()
    }

    private class Spinner(activity: Activity, private val palette: AppTheme.Palette) : View(activity) {
        private val density = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arc = RectF()
        private var fraction = 0f
        private var spinning = false

        init {
            visibility = GONE
            elevation = 4 * density
            contentDescription = activity.getString(R.string.exp_refreshing)
        }

        fun drag(value: Float) {
            spinning = false
            fraction = value.coerceAtLeast(0f)
            visibility = VISIBLE
            // It comes down with the finger, ever more slowly past the point where letting go refreshes.
            val shown = if (fraction <= 1f) fraction else 1f + (fraction - 1f).coerceAtMost(1f) * 0.25f
            translationY = (shown * (REST + SIZE) - SIZE) * density
            alpha = fraction.coerceAtMost(1f)
            invalidate()
        }

        fun spin() {
            spinning = true
            visibility = VISIBLE
            alpha = 1f
            animate().translationY(REST * density).setDuration(120).start()
            invalidate()
        }

        fun gone() {
            animate().cancel()
            spinning = false
            visibility = GONE
        }

        override fun onDraw(canvas: Canvas) {
            val middle = width / 2f
            paint.style = Paint.Style.FILL
            paint.color = palette.raised
            canvas.drawCircle(middle, middle, middle - density, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.5f * density
            paint.color = if (spinning || fraction >= 1f) palette.accent else palette.muted
            val inset = 11 * density
            arc.set(inset, inset, width - inset, height - inset)
            if (spinning) {
                canvas.drawArc(arc, (SystemClock.uptimeMillis() % 900) * 0.4f, 270f, false, paint)
                postInvalidateOnAnimation()
            } else {
                canvas.drawArc(arc, -90f + fraction * 120f, 300f * fraction.coerceAtMost(1f), false, paint)
            }
        }
    }

    private companion object {
        const val SIZE = 40
        const val REST = 12
        const val MIN_SHOWN_MS = 450L
    }
}
