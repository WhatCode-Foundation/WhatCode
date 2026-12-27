package com.whatcode.assistant

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.ui.AppTheme

/** The strip under the editor while proposed changes wait: where you are, and the buttons that decide. */
internal class ReviewBar(context: Context, actions: List<Pair<String, () -> Unit>>) {

    private val palette = AppTheme.palette(context)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    val title = TextView(context).apply {
        setTextColor(palette.muted)
        textSize = 12f
        setPadding(dp(12), dp(4), dp(12), 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.surface)
        visibility = View.GONE
        tag = TAG
    }

    init {
        val buttons = LinearLayout(context)
        for ((label, run) in actions) {
            val button = TextView(context).apply {
                text = label
                textSize = 14f
                setTextColor(palette.accent)
                gravity = Gravity.CENTER
                minWidth = dp(64)
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener { run() }
            }
            buttons.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        }
        view.addView(title)
        view.addView(HorizontalScrollView(context).apply { addView(buttons) })
    }

    companion object {
        /** Marks the bar, so that the assistant can never press its own review buttons. */
        const val TAG = "assistant.review"
    }
}
