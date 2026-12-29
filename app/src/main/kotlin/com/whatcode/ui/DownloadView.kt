package com.whatcode.ui

import java.util.concurrent.atomic.AtomicReference
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.whatcode.files.IoPlan

/** A card that stands out from a page while something downloads or installs: what it is, a bar and how far it is. */
object DownloadView {

    private const val POLL_MS = 200L

    /**
     * [bytes] gives what has arrived and the total (0 or less when not known), or null when there is nothing to count;
     * the bar then just moves. [note] is a line shown instead of the amount. When [finished] turns true, [onFinished]
     * runs once. All are called on the main thread for as long as the card is on screen.
     */
    fun of(
        context: Context,
        title: String,
        bytes: () -> LongArray?,
        note: () -> String? = { null },
        finished: () -> Boolean = { false },
        onFinished: () -> Unit = {},
    ): View {
        val palette = AppTheme.palette(context)
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
            progressTintList = ColorStateList.valueOf(palette.accent)
            indeterminateTintList = ColorStateList.valueOf(palette.accent)
        }
        val detail = TextView(context).apply {
            textSize = 13f
            setTextColor(palette.muted)
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(palette.surface)
                setStroke(dp(1), palette.accent)
                cornerRadius = dp(12).toFloat()
            }
            addView(TextView(context).apply {
                text = context.ui(title)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.text)
            })
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20)).apply { topMargin = dp(6) })
            addView(detail)
        }
        val poll = object : Runnable {
            override fun run() {
                if (finished()) return onFinished()
                val at = bytes()
                val percent = if (at == null) -1 else IoPlan.percent(at[0], at[1])
                bar.isIndeterminate = percent < 0
                if (percent >= 0) bar.progress = percent
                val amount = at?.let { IoPlan.describe(it[0], it[1]) + if (percent >= 0) " · $percent%" else "" }
                val line = note() ?: amount
                detail.text = line
                detail.visibility = if (line.isNullOrEmpty()) View.GONE else View.VISIBLE
                card.postDelayed(this, POLL_MS)
            }
        }
        card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                card.post(poll)
            }

            override fun onViewDetachedFromWindow(v: View) {
                card.removeCallbacks(poll)
            }
        })
        return card
    }
}

/** Keeps the last line of [output] that says something, for a [DownloadView] to show. */
fun AtomicReference<String>.keep(output: String) {
    output.lineSequence().lastOrNull { it.isNotBlank() }?.let { set(it.trim().take(120)) }
}
