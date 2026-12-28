package com.whatcode.assistant

import android.app.Activity
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.ui.AppTheme

/** The list of the session's helpers, and the history of one of them. */
object HelperViews {

    fun line(activity: Activity, record: HelperRecord): String {
        val state = if (record.running) record.now.ifEmpty { record.status } else record.status
        val seconds = if (record.running) (System.currentTimeMillis() - record.since) / 1000 else record.seconds()
        return activity.getString(R.string.agent_helper_line, "${record.title} ${record.id}", state, seconds.toInt(), record.tokens)
    }

    /** Fills [list] with one row per helper; a tap shows its history. */
    fun list(activity: Activity, list: LinearLayout, palette: AppTheme.Palette) {
        list.removeAllViews()
        fun row(words: String, color: Int) = TextView(activity).apply {
            text = words
            textSize = 13f
            setTextColor(color)
            setPadding(GitUi.dp(activity, 14), GitUi.dp(activity, 8), GitUi.dp(activity, 14), GitUi.dp(activity, 8))
            list.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        row(activity.getString(R.string.agent_helpers), palette.text).setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        if (AgentRun.helpers.isEmpty()) row(activity.getString(R.string.agent_helpers_none), palette.muted)
        for (record in AgentRun.helpers.asReversed()) {
            row(line(activity, record) + "\n" + record.task.lineSequence().first().take(80), palette.text).apply {
                background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
                setOnClickListener { show(activity, record) }
            }
        }
    }

    private fun history(activity: Activity, record: HelperRecord): String = buildString {
        append(line(activity, record)).append('\n')
        if (record.reason.isNotEmpty()) append(record.reason).append('\n')
        for (event in record.events) {
            append('\n')
            when (event.who) {
                "parent" -> append("▶ ").append(activity.getString(R.string.agent_helper_from_parent)).append('\n')
                "report" -> append("◀ ").append(activity.getString(R.string.agent_helper_to_parent)).append('\n')
                "think" -> append(activity.getString(R.string.agent_helper_thought)).append(": ")
                "fail" -> append("✗ ")
                else -> append("✓ ")
            }
            append(event.text).append('\n')
            if (event.detail.isNotEmpty()) append(event.detail.prependIndent("    ")).append('\n')
        }
    }

    /** The history as it grows, while the box is open. */
    fun show(activity: Activity, record: HelperRecord) {
        val text = TextView(activity).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            val pad = GitUi.dp(activity, 16)
            setPadding(pad, pad, pad, pad)
            text = history(activity, record)
        }
        val builder = AppTheme.dialogBuilder(activity).setTitle("${record.title} ${record.id}")
            .setView(ScrollView(activity).apply { addView(text) })
            .setPositiveButton(android.R.string.ok, null)
        if (record.running) builder.setNegativeButton(R.string.common_stop) { _, _ -> AgentRun.stopHelper(record.id) }
        val dialog = builder.show()
        AppTheme.styleDialog(dialog, activity)
        val ui = Handler(Looper.getMainLooper())
        var last = ""
        ui.post(object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                val now = history(activity, record)
                if (now != last) {
                    last = now
                    text.text = now
                }
                if (record.running) ui.postDelayed(this, 1_000L)
            }
        })
    }
}
