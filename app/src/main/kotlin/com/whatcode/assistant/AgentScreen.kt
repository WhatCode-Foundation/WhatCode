package com.whatcode.assistant

import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import java.io.File
import android.app.Activity
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.graphics.BitmapFactory
import android.widget.EditText
import android.widget.ImageView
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
    private lateinit var folderLine: TextView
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
        offerGit()
    }

    private var asked: String? = null

    private fun offerGit() {
        val path = AgentRun.needsGit() ?: return
        if (asked == path) return
        asked = path
        val dialog = AppTheme.dialogBuilder(activity).setTitle("Initialize Git?")
            .setMessage("${File(path).name} is not a Git repository. With Git you can see and undo what the agent changes.")
            .setPositiveButton("Initialize") { _, _ -> AgentRun.initGit(activity.applicationContext, path, true) }
            .setNegativeButton("Not now") { _, _ -> AgentRun.initGit(activity.applicationContext, path, false) }
            .setOnDismissListener { asked = null }
            .show()
        AppTheme.styleDialog(dialog, activity)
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
        val heading = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(words("Agent", 16f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
        folderLine = words("", 12f).apply {
            setTextColor(palette.muted)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        heading.addView(folderLine)
        heading.setOnClickListener { if (AgentRun.working == null) Assistant.app()?.assistantPickFolder() }
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Icons.button(activity, Icon.MORE_VERT, "Projects, sessions and memory", palette.text) { menu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(bar)

        log = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        scroll = ScrollView(activity).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        root.addView(card)

        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(4), 0)
            background = AppTheme.rounded(activity, palette.background, 10f, palette.outline)
        }
        row.addView(mono(">", 15f, palette.muted))
        input = EditText(activity).apply {
            hint = "Describe a task"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            maxLines = 6
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        talk = button("Voice") { voice.toggle() }
        row.addView(talk)
        send = button("⏎", true) { sendOrStop() }
        row.addView(send)
        root.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), dp(4), dp(8), dp(8)) })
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

    private val open = HashSet<AgentLine>()

    private fun mono(text: CharSequence, size: Float = 13f, color: Int = palette.text) = words("", size).apply {
        this.text = text
        typeface = Typeface.MONOSPACE
        setTextColor(color)
    }

    /** A coloured mark and bold words, then quieter lines under them. */
    private fun block(mark: Int, head: String, under: String = ""): CharSequence {
        val text = SpannableStringBuilder("● ").append(head)
        text.setSpan(ForegroundColorSpan(mark), 0, 1, 0)
        text.setSpan(StyleSpan(Typeface.BOLD), 2, text.length, 0)
        if (under.isNotEmpty()) {
            val start = text.length
            text.append("\n  ⎿ ").append(under.replace("\n", "\n    "))
            text.setSpan(ForegroundColorSpan(palette.muted), start, text.length, 0)
        }
        return text
    }

    private fun entry(line: AgentLine): View {
        val parts = line.text.split('\n')
        return when (line.who) {
            "you" -> mono("> " + line.text).apply {
                setBackgroundColor(palette.surface)
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }
            "tool", "fail" -> mono(block(if (line.who == "tool") OK else FAILED, parts.first(), parts.drop(1).joinToString("\n")))
            "todo" -> mono(block(palette.text, "Todos", parts.joinToString("\n") {
                val task = it.trim()
                when {
                    task.startsWith("[x]") -> "☒" + task.drop(3)
                    task.startsWith("[~]") -> "◼" + task.drop(3)
                    else -> "☐ " + task.removePrefix("[ ]").trim()
                }
            }))
            "sub" -> task(line, parts)
            "step" -> mono(line.text, 12f, palette.muted)
            else -> mono(block(palette.text, line.text)).apply {
                text = SpannableStringBuilder("● ").append(line.text)
            }
        }
    }

    /** A helper's work: its name and count, and after a tap its actions, report and screenshots. */
    private fun task(line: AgentLine, parts: List<String>): View {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val expanded = line in open
        val meta = parts.getOrNull(1).orEmpty() + if (expanded) " (tap to close)" else " (tap to open)"
        box.addView(mono(block(OK, parts.first(), meta)).apply {
            setOnClickListener {
                if (!open.remove(line)) open.add(line)
                draw(false)
            }
        })
        if (!expanded) return box
        val (shots, body) = parts.drop(2).partition { it.startsWith(AgentRun.SHOT) }
        box.addView(mono(body.joinToString("\n"), 12f, palette.muted).apply {
            setTextIsSelectable(true)
            setPadding(dp(28), dp(2), 0, 0)
        })
        for (shot in shots) {
            // Pictures are in the cache, so an old session may have lost them.
            val bitmap = BitmapFactory.decodeFile(shot.removePrefix(AgentRun.SHOT), BitmapFactory.Options().apply { inSampleSize = 3 }) ?: continue
            box.addView(ImageView(activity).apply {
                setImageBitmap(bitmap)
                adjustViewBounds = true
                contentDescription = "Screenshot"
            }, LinearLayout.LayoutParams(-1, dp(260)).apply { topMargin = dp(6) })
        }
        return box
    }

    private fun draw(follow: Boolean = true) {
        folderLine.text = AgentRun.project?.let { "${it.trimEnd('/').substringAfterLast('/')} · change" }
            ?: Assistant.app()?.assistantFolderProblem()?.let { "$it Tap to open a phone folder." }
            ?: "Tap to open a folder"
        folderLine.maxLines = 2
        log.removeAllViews()
        // Only the newest task list is worth its room.
        val todo = AgentRun.session.lines.lastOrNull { it.who == "todo" }
        for (line in AgentRun.session.lines) {
            if (line.who == "todo" && line !== todo) continue
            val view = entry(line)
            if (view is TextView && line.who != "sub") view.setTextIsSelectable(true)
            log.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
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
            AgentRun.working != null -> card.addView(mono((listOf("✻ " + AgentRun.working.orEmpty() + "…") + AgentRun.live.map { "  $it" }).joinToString("\n"), 12f, palette.muted))
            AgentRun.undoable > 0 -> card.addView(button("Undo file changes (${AgentRun.undoable})") { AgentRun.undo(activity.applicationContext) })
        }
        send.text = when {
            asking != null -> "Answer"
            AgentRun.working != null -> "■"
            else -> "⏎"
        }
        voice.update(AgentRun.working != null, AgentRun.pending != null, asking?.current?.text,
            AgentRun.session.lines.lastOrNull { it.who == "agent" }?.text)
        if (follow) scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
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
        GitUi.choose(activity, "Agent", listOf("Open project", "New project", "New session", "Earlier sessions", "Project memory", "Review proposed changes")) { i ->
            if (i < 2 && AgentRun.working != null) return@choose
            when (i - 2) {
                -2 -> Assistant.app()?.assistantPickFolder()
                -1 -> Assistant.app()?.assistantNewProject()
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
        private const val OK = 0xFF4CAF50.toInt()
        private const val FAILED = 0xFFE5534B.toInt()
    }
}
