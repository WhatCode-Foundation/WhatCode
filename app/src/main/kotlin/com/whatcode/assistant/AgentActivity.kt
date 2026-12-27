package com.whatcode.assistant

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.git.GitUi
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/** The agent: longer work across the whole project, with its plan, questions and steps in one place. */
class AgentActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var log: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var card: LinearLayout
    private lateinit var input: EditText
    private lateinit var send: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        build()
    }

    override fun onResume() {
        super.onResume()
        AgentRun.changed = { draw() }
        AgentRun.open(applicationContext)
        draw()
    }

    override fun onPause() {
        AgentRun.changed = {}
        super.onPause()
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun words(text: String, size: Float = 14f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(palette.text)
    }

    private fun button(label: String, primary: Boolean = false, tap: () -> Unit) =
        GitUi.smallButton(this, palette, label, primary, tap)

    private fun build() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(8), dp(4))
        }
        bar.addView(Icons.button(this, Icon.CLOSE, "Close", palette.text) { finish() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        bar.addView(words("Agent", 16f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Icons.button(this, Icon.MORE_VERT, "Sessions and memory", palette.text) { menu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(bar)

        log = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        root.addView(card)

        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        input = EditText(this).apply {
            hint = "What should be done in this project?"
            textSize = 14f
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        send = button("Send", true) { sendOrStop() }
        row.addView(send)
        root.addView(row)
        AppTheme.fitSystemBars(root)
        setContentView(root)
    }

    private fun sendOrStop() {
        val text = input.text.toString().trim()
        if (AgentRun.asking != null) {
            input.setText("")
            return AgentRun.reply(text)
        }
        if (AgentRun.working != null) return AgentRun.stop()
        if (text.isEmpty()) return
        val refused = AgentRun.ask(this, text)
        if (refused == null) input.setText("") else Toast.makeText(this, refused, Toast.LENGTH_LONG).show()
    }

    private fun draw() {
        log.removeAllViews()
        for (line in AgentRun.session.lines) {
            val view = words(line.text).apply {
                setTextIsSelectable(true)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                when (line.who) {
                    "you" -> background = AppTheme.rounded(context, palette.surface, 10f, palette.outline)
                    "step" -> {
                        textSize = 12f
                        setTextColor(palette.muted)
                    }
                }
            }
            log.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }

        card.removeAllViews()
        val pending = AgentRun.pending
        val asking = AgentRun.asking
        when {
            pending != null -> approval(pending)
            asking != null -> {
                card.addView(words(asking.current.text))
                for (option in asking.current.options) card.addView(button(option) { AgentRun.reply(option) })
            }
            AgentRun.working != null -> card.addView(words(AgentRun.working.orEmpty() + "…", 12f))
            AgentRun.undoable > 0 -> card.addView(button("Undo file changes (${AgentRun.undoable})") { AgentRun.undo(applicationContext) })
        }
        send.text = when {
            asking != null -> "Answer"
            AgentRun.working != null -> "Stop"
            else -> "Send"
        }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun approval(pending: Pending) {
        val step = pending.step
        card.addView(words(step.title).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
        val detail = words(step.detail, 12f).apply { typeface = Typeface.MONOSPACE }
        card.addView(ScrollView(this).apply { addView(detail) }, LinearLayout.LayoutParams(-1, dp(180)))
        val buttons = LinearLayout(this).apply { gravity = Gravity.END }
        buttons.addView(button("Deny") { AgentRun.answer(Decision.DENY) })
        if (step.kind.automatable) buttons.addView(button("Always") { AgentRun.answer(Decision.ALWAYS) })
        buttons.addView(button("Accept", true) { AgentRun.answer(Decision.ACCEPT) })
        card.addView(buttons)
    }

    private fun menu() {
        GitUi.choose(this, "Agent", listOf("New session", "Earlier sessions", "Project memory", "Review proposed changes")) { i ->
            when (i) {
                0 -> AgentRun.show(AgentSession(System.currentTimeMillis()))
                1 -> {
                    val all = AgentRun.sessions(applicationContext)
                    GitUi.choose(this, "Sessions", all.map { it.title }) { AgentRun.show(all[it]) }
                }
                2 -> memory()
                else -> {
                    finish()
                    Assistant.app()?.assistantReview()
                }
            }
        }
    }

    private fun memory() {
        val box = EditText(this).apply {
            setText(AgentRun.memory(applicationContext))
            hint = "Notes the agent reads with every request in this project"
            textSize = 13f
            gravity = Gravity.TOP
            minLines = 8
            maxLines = 14
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle("Project memory").setView(box)
            .setPositiveButton("Save") { _, _ -> AgentRun.setMemory(applicationContext, box.text.toString()) }
            .setNegativeButton("Cancel", null).show()
        AppTheme.styleDialog(dialog, this)
    }

    companion object {
        fun open(context: Context) = context.startActivity(Intent(context, AgentActivity::class.java))
    }
}
