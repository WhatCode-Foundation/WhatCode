package com.whatcode.assistant

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.ui.AppTheme
import com.whatcode.ui.CappedScrollView
import com.whatcode.ui.Loading

/** The list of the session's helpers, and what one of them is doing, as a checklist of its steps. */
object HelperViews {

    private const val OK = 0xFF4CAF50.toInt()
    private const val BAD = 0xFFE5534B.toInt()
    /** After this many seconds without a word from the model, the person is told. */
    private const val QUIET_SECONDS = 45

    fun line(activity: Activity, record: HelperRecord): String {
        val state = if (record.running) record.now.ifEmpty { record.status } else record.status
        val seconds = if (record.running) (System.currentTimeMillis() - record.since) / 1000 else record.seconds()
        return activity.getString(R.string.agent_helper_line, "${record.title} ${record.id}", state, seconds.toInt(), record.tokens)
    }

    private fun words(activity: Activity, text: CharSequence, size: Float, color: Int, bold: Boolean = false) =
        TextView(activity).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setLineSpacing(0f, 1.2f)
        }

    private fun rounded(activity: Activity, fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = GitUi.dp(activity, 12).toFloat()
    }

    /** A spinner while it works, then a mark for how it ended. */
    private fun mark(activity: Activity, record: HelperRecord, palette: AppTheme.Palette): View {
        if (record.running) return Loading.spinner(activity, palette)
        val (sign, color) = when (record.status) {
            HelperRecord.DONE -> "\u2713" to OK
            HelperRecord.FAILED -> "\u2717" to BAD
            else -> "\u25a0" to palette.muted
        }
        return words(activity, sign, 14f, color, bold = true).apply { gravity = Gravity.CENTER }
    }

    private fun state(activity: Activity, record: HelperRecord): String = when {
        record.running -> record.now.ifEmpty { activity.getString(R.string.agent_helper_waiting) } +
            " \u00b7 " + (System.currentTimeMillis() - record.since) / 1000 + " s"
        else -> activity.getString(
            when (record.status) {
                HelperRecord.DONE -> R.string.agent_helper_done
                HelperRecord.FAILED -> R.string.agent_helper_failed
                else -> R.string.agent_helper_was_stopped
            },
        ) + " \u00b7 " + record.seconds() + " s"
    }

    /** Fills [list] with one row per helper; a tap shows its steps. */
    fun list(activity: Activity, list: LinearLayout, palette: AppTheme.Palette) {
        list.removeAllViews()
        fun dp(v: Int) = GitUi.dp(activity, v)
        list.addView(
            words(activity, activity.getString(R.string.agent_helpers), 13f, palette.text, bold = true)
                .apply { setPadding(dp(14), dp(8), dp(14), dp(8)) },
        )
        if (AgentRun.helpers.isEmpty()) {
            list.addView(
                words(activity, activity.getString(R.string.agent_helpers_none), 13f, palette.muted)
                    .apply { setPadding(dp(14), 0, dp(14), dp(8)) },
            )
        }
        for (record in AgentRun.helpers.asReversed()) {
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
                setOnClickListener { show(activity, record) }
            }
            row.addView(mark(activity, record, palette), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
            val text = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            text.addView(words(activity, "${record.title} ${record.id}", 14f, palette.text).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            text.addView(words(activity, state(activity, record), 12f, palette.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** The task, the steps as they happen and the report, kept up to date while the box is open. */
    fun show(activity: Activity, record: HelperRecord) {
        val palette = AppTheme.palette(activity)
        fun dp(v: Int) = GitUi.dp(activity, v)
        val markdown = MarkdownView(activity, palette)
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }

        // Where it stands now.
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, palette.accentSoft)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val head = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val marked = LinearLayout(activity).apply { gravity = Gravity.CENTER }
        head.addView(marked, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
        val now = words(activity, "", 14f, palette.text, bold = true)
        head.addView(now, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)
        val about = words(activity, "", 12f, palette.muted)
        card.addView(about, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        val quiet = words(activity, activity.getString(R.string.agent_helper_quiet), 12f, palette.text)
        card.addView(quiet, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        page.addView(card)

        fun heading(id: Int) = page.addView(
            words(activity, activity.getString(id), 13f, palette.muted, bold = true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(4) },
        )
        heading(R.string.agent_helper_task)
        // A long task shows its start; a tap shows all of it.
        page.addView(words(activity, record.task, 14f, palette.text).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { maxLines = if (maxLines == 3) Int.MAX_VALUE else 3 }
        })

        val steps = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        page.addView(steps)
        val open = HashSet<HelperEvent>()
        var drawn: Pair<Int, HelperEvent?>? = null

        fun drawSteps() {
            steps.removeAllViews()
            val done = record.events.filter { it.who != "parent" && it.who != "report" }
            if (done.isNotEmpty()) {
                steps.addView(
                    words(activity, activity.getString(R.string.agent_helper_steps), 13f, palette.muted, bold = true),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(4) },
                )
            }
            for (event in done) {
                val row = LinearLayout(activity).apply { setPadding(0, dp(8), 0, dp(8)) }
                val (sign, color) = when (event.who) {
                    "fail" -> "\u2717" to BAD
                    "think" -> "\u2022" to palette.muted
                    else -> "\u2713" to OK
                }
                row.addView(words(activity, sign, 14f, color, bold = true), LinearLayout.LayoutParams(dp(24), -2))
                val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                val thought = event.who == "think"
                body.addView(words(activity, event.text, 13f, if (thought) palette.muted else palette.text).apply {
                    if (event in open) return@apply
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
                if (event in open && event.detail.isNotEmpty()) {
                    body.addView(
                        words(activity, event.detail, 11f, palette.muted).apply {
                            typeface = Typeface.MONOSPACE
                            background = rounded(activity, palette.code)
                            setPadding(dp(8), dp(8), dp(8), dp(8))
                        },
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) },
                    )
                }
                row.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
                row.setOnClickListener {
                    if (!open.remove(event)) open.add(event)
                    drawSteps()
                }
                steps.addView(row)
            }
            val report = record.events.lastOrNull { it.who == "report" } ?: return
            val (shots, lines) = report.text.lines().partition { it.startsWith(AgentRun.SHOT) }
            steps.addView(
                words(activity, activity.getString(R.string.agent_helper_report), 13f, palette.muted, bold = true),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(4) },
            )
            val answer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            markdown.render(answer, lines.joinToString("\n"))
            steps.addView(answer)
            if (shots.isNotEmpty()) {
                steps.addView(words(activity, activity.getString(R.string.agent_helper_screenshots, shots.size), 12f, palette.muted))
            }
        }

        var marking: String? = null
        fun update() {
            if (marking != record.status) {
                marking = record.status
                marked.removeAllViews()
                marked.addView(mark(activity, record, palette), LinearLayout.LayoutParams(-1, -1))
            }
            now.text = state(activity, record)
            about.text = listOf(
                record.model.substringAfterLast('/'),
                if (record.tokens > 0) "${record.tokens} tokens" else "",
                record.reason,
            ).filter { it.isNotEmpty() }.joinToString(" \u00b7 ")
            about.visibility = if (about.text.isEmpty()) View.GONE else View.VISIBLE
            val silent = record.running && record.now == activity.getString(R.string.agent_helper_waiting) &&
                (System.currentTimeMillis() - record.since) / 1000 >= QUIET_SECONDS
            quiet.visibility = if (silent) View.VISIBLE else View.GONE
            // Redrawn only for a new step, so that what is being read stays put.
            val latest = record.events.size to record.events.lastOrNull()
            if (latest != drawn) {
                drawn = latest
                drawSteps()
            }
        }
        update()

        val builder = AppTheme.dialogBuilder(activity).setTitle("${record.title} ${record.id}")
            .setView(CappedScrollView(activity, dp(440)).apply { addView(page) })
            .setPositiveButton(R.string.common_close, null)
        if (record.running) builder.setNegativeButton(R.string.common_stop) { _, _ -> AgentRun.stopHelper(record.id) }
        val dialog = builder.show()
        AppTheme.styleDialog(dialog, activity)
        val ui = Handler(Looper.getMainLooper())
        ui.post(object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                update()
                if (record.running) ui.postDelayed(this, 1_000L)
            }
        })
    }
}
