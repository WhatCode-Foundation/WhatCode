package com.whatcode.assistant

import android.app.Activity
import android.graphics.Typeface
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
class AgentScreen(private val activity: Activity, private val openMenu: () -> Unit) {


    private val palette = AppTheme.palette(activity)
    private lateinit var log: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var card: LinearLayout
    private lateinit var input: EditText
    private lateinit var send: TextView
    private lateinit var talk: TextView
    private var shown = false
    private val voice = AgentVoice(activity, ::heard) { if (::talk.isInitialized) talk.text = it }
    val view: LinearLayout = build()

    fun show() {
        shown = true
        AgentRun.changed = { if (shown) draw() }
        AgentRun.open(activity.applicationContext)
        draw()
    }

    fun hide() {
        shown = false
        voice.stop()
    }

    fun close() = voice.close()

    /** Puts a task from the orb in the box. The person sends it. */
    fun offer(task: String) = input.setText(task)

    private fun heard(text: String) {
        if (AgentRun.asking != null) return AgentRun.reply(text)
        if (AgentRun.working != null) return
        AgentRun.ask(activity, text)?.let {
            voice.stop()
            Toast.makeText(activity, it, Toast.LENGTH_LONG).show()
        }
    }

    private fun dp(v: Int) = GitUi.dp(activity, v)

    private fun words(text: String, size: Float = 14f) = TextView(activity).apply {
        this.text = text
        textSize = size
        setTextColor(palette.text)
    }

    private fun button(label: String, primary: Boolean = false, tap: () -> Unit) =
        GitUi.smallButton(activity, palette, label, primary, tap)

    private fun build(): LinearLayout {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(8), dp(4))
        }
        bar.addView(Icons.button(activity, Icon.MENU, "Sidebar", palette.text) { openMenu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        bar.addView(words("Agent", 16f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Icons.button(activity, Icon.MORE_VERT, "Sessions and memory", palette.text) { menu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(bar)

        log = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        scroll = ScrollView(activity).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        root.addView(card)

        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        input = EditText(activity).apply {
            hint = "What should be done in this project?"
            textSize = 14f
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        talk = button("Voice") { voice.toggle() }
        row.addView(talk)
        send = button("Send", true) { sendOrStop() }
        row.addView(send)
        root.addView(row)
        root.tag = TAG
        return root
    }

    private fun sendOrStop() {
        val text = input.text.toString().trim()
        if (AgentRun.asking != null) {
            input.setText("")
            return AgentRun.reply(text)
        }
        if (AgentRun.working != null) return AgentRun.stop()
        if (text.isEmpty()) return
        val refused = AgentRun.ask(activity, text)
        if (refused == null) input.setText("") else Toast.makeText(activity, refused, Toast.LENGTH_LONG).show()
    }

    private fun draw() {
        log.removeAllViews()
        for (line in AgentRun.session.lines) {
            val view = words(line.text).apply {
                setTextIsSelectable(true)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                when (line.who) {
                    "you" -> background = AppTheme.rounded(activity, palette.surface, 10f, palette.outline)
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
            AgentRun.undoable > 0 -> card.addView(button("Undo file changes (${AgentRun.undoable})") { AgentRun.undo(activity.applicationContext) })
        }
        send.text = when {
            asking != null -> "Answer"
            AgentRun.working != null -> "Stop"
            else -> "Send"
        }
        voice.update(AgentRun.working != null, AgentRun.pending != null, asking?.current?.text,
            AgentRun.session.lines.lastOrNull { it.who == "agent" }?.text)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun approval(pending: Pending) {
        val step = pending.step
        card.addView(words(step.title).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
        val detail = words(step.detail, 12f).apply { typeface = Typeface.MONOSPACE }
        card.addView(ScrollView(activity).apply { addView(detail) }, LinearLayout.LayoutParams(-1, dp(if (step.kind == ActionKind.REVIEW) 260 else 180)))
        val buttons = LinearLayout(activity).apply { gravity = Gravity.END }
        buttons.addView(button("Deny") { AgentRun.answer(Decision.DENY) })
        if (step.kind.automatable) buttons.addView(button("Always") { AgentRun.answer(Decision.ALWAYS) })
        if (step.kind == ActionKind.REVIEW && step.title.startsWith(AgentRun.REVIEW)) {
            buttons.addView(button("Accept rest") { AgentRun.acceptRest() })
        }
        buttons.addView(button("Accept", true) { AgentRun.answer(Decision.ACCEPT) })
        card.addView(buttons)
    }

    private fun menu() {
        GitUi.choose(activity, "Agent", listOf("New session", "Earlier sessions", "Project memory", "Review proposed changes")) { i ->
            when (i) {
                0 -> AgentRun.show(AgentSession(System.currentTimeMillis()))
                1 -> {
                    val all = AgentRun.sessions(activity.applicationContext)
                    GitUi.choose(activity, "Sessions", all.map { it.title }) { AgentRun.show(all[it]) }
                }
                2 -> memory()
                else -> {
                    Assistant.app()?.assistantReview()
                }
            }
        }
    }

    private fun memory() {
        val box = EditText(activity).apply {
            setText(AgentRun.memory(activity.applicationContext))
            hint = "Notes the agent reads with every request in this project"
            textSize = 13f
            gravity = Gravity.TOP
            minLines = 8
            maxLines = 14
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val dialog = AppTheme.dialogBuilder(activity).setTitle("Project memory").setView(box)
            .setPositiveButton("Save") { _, _ -> AgentRun.setMemory(activity.applicationContext, box.text.toString()) }
            .setNegativeButton("Cancel", null).show()
        AppTheme.styleDialog(dialog, activity)
    }

    companion object {
        /** Marks the screen, so that the orb cannot press what is on it. */
        const val TAG = "agent-screen"
    }
}
