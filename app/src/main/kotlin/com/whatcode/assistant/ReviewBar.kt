package com.whatcode.assistant

import com.whatcode.ui.ui
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** The strip under the editor while proposed changes wait: where you are, and the buttons that decide. */
internal class ReviewBar(context: Context, actions: List<Pair<String, () -> Unit>>) {

    private val palette = AppTheme.palette(context)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    val title = TextView(context).apply {
        setTextColor(palette.text)
        textSize = 12.5f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(12), dp(8), dp(12), dp(2))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = AppTheme.rounded(context, palette.surface, 0f, palette.outline)
        visibility = View.GONE
        tag = TAG
    }

    init {
        view.addView(View(context).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        view.addView(title)
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(8))
        }
        for ((index, entry) in actions.withIndex()) {
            val (label, run) = entry
            val primary = label.equals(context.getString(R.string.common_accept), ignoreCase = true) ||
                label.equals(context.getString(R.string.asst_review_accept_all), ignoreCase = true)
            val button = TextView(context).apply {
                text = context.ui(label)
                textSize = 12.5f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(if (primary) palette.onAccent else palette.accent)
                gravity = Gravity.CENTER
                minWidth = dp(64)
                background = AppTheme.pressable(
                    context,
                    if (primary) palette.accent else palette.accentSoft,
                    palette.ripple,
                    10f,
                    if (primary) null else palette.outline,
                )
                setPadding(dp(12), dp(7), dp(12), dp(7))
                isClickable = true
                isFocusable = true
                setOnClickListener { run() }
            }
            buttons.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) marginStart = dp(6)
            })
        }
        view.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(buttons)
        })
    }

    companion object {
        /** Marks the bar, so that the assistant can never press its own review buttons. */
        const val TAG = "assistant.review"
    }
}
