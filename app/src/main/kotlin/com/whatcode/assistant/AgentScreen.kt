package com.whatcode.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.ProjectsActivity
import com.whatcode.git.GitUi
import com.whatcode.lsp.Json
import com.whatcode.plugins.ui.PluginUiView
import com.whatcode.plugins.ui.UiParser
import com.whatcode.plugins.ui.UiValues
import com.whatcode.ui.AppTheme
import com.whatcode.ui.CappedScrollView
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.Loading
import com.whatcode.ui.VectorIcon
import java.io.File

/** The agent: longer work across the whole project, with its plan, thinking, tool inspector, questions and steps. */
class AgentScreen(private val activity: Activity, private val openMenu: () -> Unit) {

    private val palette = AppTheme.palette(activity)
    private val open = HashSet<AgentLine>()
    private val openDetails = HashSet<AgentLine>()
    private val openGroups = HashSet<String>()
    private val uiCodeView = HashSet<AgentLine>()
    private val uiStatus = HashMap<AgentLine, String>()
    private val uiValues = HashMap<AgentLine, UiValues>()
    private var planExpanded = false
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var log: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var planDock: LinearLayout
    private lateinit var card: LinearLayout
    private lateinit var input: EditText
    private lateinit var folderLine: TextView
    private lateinit var statusPill: TextView
    private lateinit var metaBar: TextView
    private lateinit var modelChip: TextView
    private lateinit var sessionChip: TextView
    private lateinit var send: TextView
    private lateinit var talk: TextView
    private var liveTimerView: TextView? = null
    private var shown = false
    private var asked: String? = null
    private val voice = AgentVoice(activity, ::heard) { if (::talk.isInitialized) talk.text = it }

    private val tick = object : Runnable {
        override fun run() {
            if (!shown || AgentRun.working == null) return
            liveTimerView?.text = formatElapsed()
            ui.postDelayed(this, 1_000L)
        }
    }

    val view: LinearLayout = build()

    fun show() {
        shown = true
        AgentRun.changed = { if (shown) draw() }
        AgentRun.open(activity.applicationContext)
        draw()
        offerGit()
    }

    private fun offerGit() {
        val path = AgentRun.needsGit() ?: return
        if (asked == path) return
        asked = path
        val dialog = AppTheme.dialogBuilder(activity).setTitle(str(R.string.agent_git_init_title))
            .setMessage(str(R.string.agent_git_init_message, File(path).name))
            .setPositiveButton(str(R.string.agent_git_init_yes)) { _, _ -> AgentRun.initGit(activity.applicationContext, path, true) }
            .setNegativeButton(str(R.string.agent_git_init_no)) { _, _ -> AgentRun.initGit(activity.applicationContext, path, false) }
            .setOnDismissListener { asked = null }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    fun hide() {
        shown = false
        ui.removeCallbacks(tick)
        voice.stop()
    }

    fun close() {
        ui.removeCallbacks(tick)
        voice.close()
    }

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

    private fun str(id: Int, vararg args: Any): String =
        if (args.isEmpty()) activity.getString(id) else activity.getString(id, *args)

    private fun qty(id: Int, count: Int, vararg args: Any): String =
        activity.resources.getQuantityString(id, count, *args)

    private fun dp(v: Int) = GitUi.dp(activity, v)

    private fun withAlpha(color: Int, alpha: Int) = (alpha shl 24) or (color and 0xFFFFFF)

    private fun rounded(fill: Int, radiusDp: Float, stroke: Int = 0, strokeWidthDp: Float = 1f) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusDp * activity.resources.displayMetrics.density
            if (stroke != 0) setStroke((strokeWidthDp * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1), stroke)
        }

    private fun words(text: CharSequence, size: Float = 14f, color: Int = palette.text) = TextView(activity).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        setLineSpacing(0f, 1.2f)
    }

    private fun mono(text: CharSequence, size: Float = 12f, color: Int = palette.text) = TextView(activity).apply {
        this.text = text
        textSize = size
        typeface = Typeface.MONOSPACE
        setTextColor(color)
        setLineSpacing(0f, 1.2f)
    }

    private fun pill(label: String, fill: Int, ink: Int, stroke: Int = 0, size: Float = 11f) = TextView(activity).apply {
        text = label
        textSize = size
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(ink)
        background = rounded(fill, 999f, stroke)
        setPadding(dp(8), dp(2), dp(8), dp(2))
    }

    private fun button(label: String, primary: Boolean = false, tap: () -> Unit) =
        GitUi.smallButton(activity, palette, label, primary, tap)

    private fun copyText(label: String, content: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, content))
        Toast.makeText(activity, str(R.string.common_copied), Toast.LENGTH_SHORT).show()
    }

    private fun iconView(icon: Icon, sizeDp: Int, color: Int, description: String? = null) = ImageView(activity).apply {
        setImageDrawable(VectorIcon(icon, dp(sizeDp)))
        setColorFilter(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = description
    }

    private fun divider() = View(activity).apply {
        setBackgroundColor(palette.outline)
    }

    private fun formatTokens(count: Int): String = when {
        count >= 1_000_000 -> "%.1fM".format(count / 1_000_000f)
        count >= 1_000 -> "%.1fk".format(count / 1_000f)
        else -> "$count"
    }

    private fun formatElapsed(): String {
        val start = AgentRun.turnStartedAt
        if (start <= 0L) return ""
        val sec = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
        return if (sec >= 60L) "${sec / 60}m ${sec % 60}s" else "${sec}s"
    }

    private fun build(): LinearLayout {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }

        // Header bar
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(6), dp(8), dp(8), dp(6))
        }
        bar.addView(
            Icons.button(activity, Icon.MENU, str(R.string.agent_sidebar), palette.text) { openMenu() },
            LinearLayout.LayoutParams(dp(40), dp(40)),
        )

        val heading = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(8), 0)
        }
        val titleRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(words(str(R.string.agent_title), 17f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
        statusPill = pill(str(R.string.agent_status_ready), palette.accentSoft, palette.accent, size = 10f)
        titleRow.addView(statusPill, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        heading.addView(titleRow)

        val folderRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, 0)
        }
        folderRow.addView(
            iconView(Icon.FOLDER, 13, palette.muted),
            LinearLayout.LayoutParams(dp(13), dp(13)).apply { marginEnd = dp(5) },
        )
        folderLine = words("", 12f, palette.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        folderRow.addView(folderLine, LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(folderRow)
        heading.setOnClickListener { if (AgentRun.working == null) Assistant.app()?.assistantPickFolder() }
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))

        bar.addView(
            Icons.button(activity, Icon.MORE_VERT, str(R.string.agent_menu_desc), palette.text) { menu() },
            LinearLayout.LayoutParams(dp(40), dp(40)),
        )
        root.addView(bar)

        // Sub-header strip: session switcher, model badge, round/token counter
        val chipRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(12), 0, dp(12), dp(8))
        }
        sessionChip = pill(str(R.string.agent_sessions), palette.key, palette.text, palette.outline, size = 11f).apply {
            setOnClickListener { pickSession() }
        }
        chipRow.addView(sessionChip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })

        modelChip = pill("", palette.code, palette.muted, palette.outline, size = 10.5f).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        chipRow.addView(modelChip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })

        metaBar = words("", 11f, palette.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        chipRow.addView(metaBar, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(palette.surface)
            addView(chipRow)
        })
        root.addView(divider(), LinearLayout.LayoutParams(-1, 1))

        // Approved plan pinned dock
        planDock = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), 0)
        }
        root.addView(planDock)

        // Message stream
        log = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(16))
        }
        scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(log)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Active status / approval / question / undo dock
        card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(6))
        }
        root.addView(card)

        // Modern rounded composer
        val composer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 16f, palette.outline)
            setPadding(dp(12), dp(8), dp(8), dp(8))
        }
        input = EditText(activity).apply {
            hint = str(R.string.agent_input_hint)
            textSize = 14f
            maxLines = 6
            minLines = 1
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(0, dp(2), 0, dp(6))
        }
        composer.addView(input, LinearLayout.LayoutParams(-1, -2))

        val actionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val attachFile = TextView(activity).apply {
            text = str(R.string.agent_attach_file)
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.accent)
            background = rounded(palette.accentSoft, 10f, withAlpha(palette.accent, 0x40))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { pickContextFile() }
        }
        actionRow.addView(attachFile, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        actionRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))

        talk = TextView(activity).apply {
            text = str(R.string.common_voice)
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.text)
            background = rounded(palette.key, 10f, palette.outline)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { voice.toggle() }
        }
        actionRow.addView(talk, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })

        send = TextView(activity).apply {
            text = str(R.string.common_send)
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.onAccent)
            gravity = Gravity.CENTER
            background = rounded(palette.accent, 10f)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener { sendOrStop() }
        }
        actionRow.addView(send, LinearLayout.LayoutParams(-2, -2))
        composer.addView(actionRow, LinearLayout.LayoutParams(-1, -2))

        root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(10), dp(2), dp(10), dp(10))
        })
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

    // ------------------------------------------------------------------ rendering

    private fun draw(follow: Boolean = true) {
        val project = AgentRun.project
        folderLine.text = project?.let { str(R.string.agent_folder_change, it.trimEnd('/').substringAfterLast('/')) }
            ?: Assistant.app()?.assistantFolderProblem()?.let { str(R.string.agent_folder_problem, it) }
            ?: str(R.string.agent_folder_tap_open)

        val settingsModel = AgentRun.modelLabel.ifEmpty { assistantSettings(activity.applicationContext).model }
        modelChip.text = if (settingsModel.isEmpty()) str(R.string.agent_no_model) else settingsModel.substringAfterLast('/').take(24)
        sessionChip.text = AgentRun.session.title.take(18).ifBlank { str(R.string.agent_new_session) } + " ▾"

        val parts = ArrayList<String>()
        if (AgentRun.currentRound > 0) parts.add(str(R.string.agent_round_progress, AgentRun.currentRound, AgentRun.maxRounds))
        if (AgentRun.session.totalTokens > 0) parts.add(str(R.string.agent_tokens_short, formatTokens(AgentRun.session.totalTokens)))
        metaBar.text = parts.joinToString(" · ")

        val working = AgentRun.working
        val pending = AgentRun.pending
        val asking = AgentRun.asking
        when {
            pending != null -> {
                statusPill.text = str(R.string.agent_status_approve)
                statusPill.setTextColor(WARN)
                statusPill.background = rounded(withAlpha(WARN, 0x26), 999f)
            }
            asking != null -> {
                statusPill.text = str(R.string.agent_status_waiting)
                statusPill.setTextColor(palette.accent)
                statusPill.background = rounded(palette.accentSoft, 999f)
            }
            working != null -> {
                statusPill.text = str(R.string.agent_status_working)
                statusPill.setTextColor(palette.accent)
                statusPill.background = rounded(palette.accentSoft, 999f)
            }
            else -> {
                statusPill.text = str(R.string.agent_status_ready)
                statusPill.setTextColor(OK)
                statusPill.background = rounded(withAlpha(OK, 0x22), 999f)
            }
        }

        // Approved plan dock
        planDock.removeAllViews()
        AgentRun.activePlan?.let { planDock.addView(activePlanCard(it)) }

        // Message stream with consecutive tool/think grouping
        log.removeAllViews()
        val lines = AgentRun.session.lines
        if (lines.isEmpty()) {
            log.addView(emptyState(project))
        } else {
            val todo = lines.lastOrNull { it.who == "todo" }
            val visible = lines.filter { !(it.who == "todo" && it !== todo) }
            var i = 0
            while (i < visible.size) {
                val line = visible[i]
                if (isGroupable(line)) {
                    val group = ArrayList<AgentLine>()
                    while (i < visible.size && isGroupable(visible[i])) {
                        group.add(visible[i])
                        i++
                    }
                    if (group.size >= 3) {
                        log.addView(stepGroupCard(group), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                    } else {
                        for (g in group) {
                            log.addView(entry(g), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                        }
                    }
                } else {
                    log.addView(entry(line), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                    i++
                }
            }
        }

        // Active dock
        card.removeAllViews()
        liveTimerView = null
        ui.removeCallbacks(tick)
        when {
            pending != null -> card.addView(approvalCard(pending))
            asking != null -> card.addView(questionCard(asking))
            working != null -> {
                card.addView(workingBar(working))
                ui.postDelayed(tick, 1_000L)
            }
            AgentRun.undoable > 0 -> card.addView(changedFilesBar())
        }

        when {
            asking != null -> {
                send.text = str(R.string.common_answer)
                send.setTextColor(palette.onAccent)
                send.background = rounded(palette.accent, 10f)
            }
            working != null -> {
                send.text = str(R.string.common_stop)
                send.setTextColor(0xFFFFFFFF.toInt())
                send.background = rounded(FAILED, 10f)
            }
            else -> {
                send.text = str(R.string.common_send)
                send.setTextColor(palette.onAccent)
                send.background = rounded(palette.accent, 10f)
            }
        }

        voice.update(
            working != null,
            pending != null,
            asking?.current?.text,
            lines.lastOrNull { it.who == "agent" }?.text,
        )
        if (follow) scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun isGroupable(line: AgentLine) = line.who == "tool" || line.who == "fail" || line.who == "think"

    private fun stepGroupCard(group: List<AgentLine>): View {
        val key = "${group.first().hashCode()}_${group.size}"
        val expanded = key in openGroups
        val toolCount = group.count { it.who == "tool" || it.who == "fail" }
        val failCount = group.count { it.who == "fail" }
        val thinkCount = group.count { it.who == "think" }
        val label = buildString {
            if (toolCount > 0) append(qty(R.plurals.agent_ran_tools, toolCount, toolCount))
            if (thinkCount > 0) {
                if (isNotEmpty()) append(" · ")
                append(qty(R.plurals.agent_thoughts_count, thinkCount, thinkCount))
            }
        }
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 12f, if (failCount > 0) withAlpha(FAILED, 0x80) else palette.outline)
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            setOnClickListener {
                if (!openGroups.remove(key)) openGroups.add(key)
                draw(false)
            }
        }
        head.addView(
            iconView(if (expanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT, 14, palette.muted),
            LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(8) },
        )
        head.addView(words(label, 12.5f, palette.text).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (failCount > 0) {
            head.addView(pill(str(R.string.agent_failed_count, failCount), withAlpha(FAILED, 0x22), FAILED, size = 10f))
        } else {
            head.addView(pill("${group.size}", palette.code, palette.muted, size = 10f))
        }
        wrap.addView(head)

        if (expanded) {
            wrap.addView(divider(), LinearLayout.LayoutParams(-1, 1))
            val inner = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(8))
            }
            for (item in group) {
                inner.addView(entry(item), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            }
            wrap.addView(inner)
        }
        return wrap
    }

    private fun activePlanCard(plan: AgentPlan): View {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 12f, withAlpha(palette.accent, 0x60))
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener {
                planExpanded = !planExpanded
                draw(false)
            }
        }
        head.addView(pill(str(R.string.agent_badge_plan), palette.accentSoft, palette.accent, size = 10f))
        head.addView(words(plan.summary, 12f, palette.text).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        head.addView(words(str(R.string.agent_revoke), 11f, FAILED).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(6), dp(2))
            setOnClickListener { AgentRun.revokePlan(activity.applicationContext) }
        })
        head.addView(iconView(if (planExpanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT, 13, palette.muted), LinearLayout.LayoutParams(dp(13), dp(13)))
        box.addView(head)
        if (planExpanded) {
            box.addView(divider(), LinearLayout.LayoutParams(-1, 1))
            box.addView(words(plan.detail(), 11.5f, palette.muted).apply {
                setTextIsSelectable(true)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            })
        }
        return box
    }

    private fun changedFilesBar(): View {
        val count = AgentRun.undoable
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(palette.surface, 12f, palette.outline)
            setPadding(dp(12), dp(8), dp(8), dp(8))
            setOnClickListener { showChangedFilesSheet() }
        }
        bar.addView(
            words(qty(R.plurals.agent_files_changed_review, count, count), 12f, palette.text),
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        bar.addView(button(str(R.string.agent_undo_all)) { AgentRun.undo(activity.applicationContext) })
        return bar
    }

    private fun showChangedFilesSheet() {
        val changed = AgentRun.changedFiles()
        if (changed.isEmpty()) return
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(str(R.string.agent_changed_files_title, changed.size))
            .setView(CappedScrollView(activity, dp(360)).apply { addView(list) })
            .setPositiveButton(str(R.string.agent_undo_all)) { _, _ -> AgentRun.undo(activity.applicationContext) }
            .setNegativeButton(str(R.string.common_close), null)
            .show()
        for (item in changed) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(palette.surface, 10f, palette.outline)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            val top = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(mono(item.relative, 12f, palette.text).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (!item.existed) top.addView(pill(str(R.string.agent_badge_new), withAlpha(OK, 0x22), OK, size = 9.5f))
            row.addView(top)

            val acts = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(6), 0, 0)
            }
            acts.addView(button(str(R.string.agent_diff)) {
                val d = AppTheme.dialogBuilder(activity).setTitle(item.relative)
                    .setView(CappedScrollView(activity, dp(380)).apply {
                        addView(mono(formatDetail(item.diff), 11f, palette.text).apply {
                            setTextIsSelectable(true)
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                        })
                    })
                    .setPositiveButton(str(R.string.common_close), null).show()
                AppTheme.styleDialog(d, activity)
            })
            if (item.file.isFile) {
                acts.addView(button(str(R.string.common_open)) {
                    dialog.dismiss()
                    Assistant.app()?.assistantOpenFile(item.relative, 0)
                })
            }
            acts.addView(button(str(R.string.agent_undo)) {
                AgentRun.undoFile(activity.applicationContext, item.file)
                dialog.dismiss()
            })
            row.addView(acts)
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        AppTheme.styleDialog(dialog, activity)
    }

    private fun emptyState(project: String?): View {
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(32), dp(16), dp(24))
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 16f, palette.outline)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        box.addView(words(str(if (project != null) R.string.agent_empty_title else R.string.agent_empty_title_no_project), 17f).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        box.addView(
            words(str(R.string.agent_empty_body), 13f, palette.muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) },
        )
        val starters = listOf(
            str(R.string.agent_starter_explain),
            str(R.string.agent_starter_bugs),
            str(R.string.agent_starter_tests),
        )
        val chips = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        for (prompt in starters) {
            val chip = words(prompt, 13f, palette.accent).apply {
                background = rounded(palette.accentSoft, 10f, withAlpha(palette.accent, 0x40))
                setPadding(dp(12), dp(9), dp(12), dp(9))
                setOnClickListener {
                    input.setText(prompt)
                    input.setSelection(prompt.length)
                }
            }
            chips.addView(chip, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        box.addView(chips)
        wrap.addView(box, LinearLayout.LayoutParams(-1, -2))
        return wrap
    }

    private fun entry(line: AgentLine): View = when (line.who) {
        "you" -> userBubble(line)
        "think" -> thinkingCard(line)
        "tool", "fail" -> toolCard(line)
        "todo" -> todoCard(line)
        "ui" -> uiProposalCard(line)
        "sub" -> helperCard(line)
        "step" -> stepNotice(line)
        else -> agentMessage(line)
    }

    /** Live interactive preview of a UI proposed by the agent using WhatCode's native [PluginUiView]. */
    private fun uiProposalCard(line: AgentLine): View {
        val showCode = line in uiCodeView
        val state = uiStatus[line]
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(
                palette.surface,
                14f,
                when (state) {
                    "accepted" -> OK
                    "dismissed" -> palette.outline
                    else -> palette.accent
                },
                1.5f,
            )
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badgeColor = when (state) {
            "accepted" -> OK
            "dismissed" -> palette.muted
            else -> palette.accent
        }
        val badgeText = when (state) {
            "accepted" -> str(R.string.agent_badge_accepted_ui)
            "dismissed" -> str(R.string.agent_badge_dismissed_ui)
            else -> str(R.string.agent_badge_proposed_ui)
        }
        head.addView(pill(badgeText, withAlpha(badgeColor, 0x22), badgeColor, size = 10f))
        head.addView(
            words(line.text.ifBlank { str(R.string.agent_badge_proposed_ui) }, 13.5f, palette.text).apply {
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) },
        )
        head.addView(words(str(if (showCode) R.string.agent_preview else R.string.agent_code), 11.5f, palette.accent).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(2), dp(2))
            setOnClickListener {
                if (!uiCodeView.remove(line)) uiCodeView.add(line)
                draw(false)
            }
        })
        card.addView(head)
        card.addView(divider(), LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(8); bottomMargin = dp(8) })

        if (showCode) {
            val code = mono(line.detail, 11f, palette.text).apply {
                setTextIsSelectable(true)
                background = rounded(palette.code, 8f, palette.outline)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            card.addView(CappedScrollView(activity, dp(260)).apply { addView(code) })
        } else {
            val parsed = runCatching { UiParser.parse(Json.parse(line.detail)) }.getOrNull()
            val doc = parsed?.document
            if (doc == null) {
                card.addView(words(str(R.string.agent_ui_render_error, parsed?.error ?: "invalid JSON"), 12f, FAILED))
            } else {
                val values = uiValues.getOrPut(line) { UiValues() }
                values.show(doc)
                val preview = PluginUiView(activity, palette, values) { action, item ->
                    val label = if (item != null) "$action ($item)" else action
                    Toast.makeText(activity, str(R.string.agent_ui_action_toast, label), Toast.LENGTH_SHORT).show()
                }.render(doc)
                card.addView(preview)
            }
        }

        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        footer.addView(button(str(R.string.common_copy)) { copyText(line.text, line.detail) })
        if (AgentRun.project != null) {
            footer.addView(button(str(R.string.common_save)) {
                val slug = line.text.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "proposed-ui" }
                val dir = File(AgentRun.project!!, "ui").apply { mkdirs() }
                val target = File(dir, "$slug.json")
                runCatching { target.writeText(line.detail) }
                    .onSuccess {
                        Assistant.app()?.assistantFilesChanged()
                        Toast.makeText(activity, str(R.string.agent_ui_saved, target.name), Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { Toast.makeText(activity, str(R.string.agent_ui_save_failed, it.message.orEmpty()), Toast.LENGTH_LONG).show() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        }
        if (state == null) {
            footer.addView(button(str(R.string.common_dismiss)) {
                uiStatus[line] = "dismissed"
                draw(false)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
            footer.addView(button(str(R.string.common_accept), true) {
                uiStatus[line] = "accepted"
                draw(false)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        }
        card.addView(footer)
        return card
    }

    private fun userBubble(line: AgentLine): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val bubble = words(line.text, 14f, palette.text).apply {
            setTextIsSelectable(true)
            background = rounded(palette.accentSoft, 14f, withAlpha(palette.accent, 0x50))
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        val maxW = (activity.resources.displayMetrics.widthPixels * 0.84f).toInt()
        row.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(32) })
        bubble.maxWidth = maxW
        return row
    }

    private fun agentMessage(line: AgentLine): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 14f, palette.outline)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(pill(str(R.string.agent_badge_agent), palette.accentSoft, palette.accent, size = 10f))
        head.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(words(str(R.string.common_copy), 11f, palette.muted).apply {
            setPadding(dp(6), dp(2), dp(2), dp(2))
            setOnClickListener { copyText("Agent reply", line.text) }
        })
        card.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        renderMarkdownInto(card, line.text)
        return card
    }

    private fun thinkingCard(line: AgentLine): View {
        val expanded = line in open
        val preview = line.text.trim().lineSequence().firstOrNull().orEmpty().take(90)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.raised, 12f, palette.outline)
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener {
                if (!open.remove(line)) open.add(line)
                draw(false)
            }
        }
        head.addView(
            iconView(if (expanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT, 14, palette.muted),
            LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) },
        )
        head.addView(pill(str(R.string.agent_badge_thought), palette.code, palette.muted, size = 10f))
        if (!expanded && preview.isNotEmpty()) {
            head.addView(
                words(preview, 12f, palette.muted).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) },
            )
        } else {
            head.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
            head.addView(words(str(R.string.common_copy), 11f, palette.muted).apply {
                setPadding(dp(6), dp(2), dp(2), dp(2))
                setOnClickListener { copyText("Thinking", line.text) }
            })
        }
        card.addView(head)

        if (expanded) {
            card.addView(divider(), LinearLayout.LayoutParams(-1, 1))
            val body = words(line.text.trim(), 12.5f, palette.muted).apply {
                setTextIsSelectable(true)
                setPadding(dp(12), dp(8), dp(12), dp(10))
                setLineSpacing(0f, 1.25f)
            }
            card.addView(CappedScrollView(activity, dp(240)).apply { addView(body) }, LinearLayout.LayoutParams(-1, -2))
        }
        return card
    }

    private fun extractFilePath(line: AgentLine): String? {
        val label = line.text.substringBefore('\n')
        val name = label.substringBefore('(')
        if (name !in setOf("Read", "Edit", "Write", "Propose")) return null
        val path = label.substringAfter('(', "").removeSuffix(")").trim()
        return path.takeIf { it.isNotEmpty() && !it.endsWith("…") }
    }

    private fun toolCard(line: AgentLine): View {
        val ok = line.who == "tool"
        val expanded = line in open
        val parts = line.text.split('\n')
        val label = parts.firstOrNull().orEmpty()
        val summary = parts.drop(1).joinToString("\n").trim()
        val toolName = label.substringBefore('(').ifBlank { if (ok) "Tool" else "Failed" }
        val target = if ('(' in label && label.endsWith(')')) {
            label.substringAfter('(').removeSuffix(")")
        } else {
            ""
        }
        val statusColor = if (ok) OK else FAILED
        val hasDetail = line.detail.isNotEmpty() || summary.isNotEmpty()
        val filePath = extractFilePath(line)

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 12f, if (ok) palette.outline else withAlpha(FAILED, 0x80))
        }

        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            if (hasDetail) {
                setOnClickListener {
                    if (!open.remove(line)) open.add(line)
                    draw(false)
                }
            }
        }
        head.addView(View(activity).apply { background = rounded(statusColor, 999f) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
        head.addView(pill(toolName, withAlpha(statusColor, 0x22), statusColor, size = 10f))
        val titleText = target.ifEmpty { summary.lineSequence().firstOrNull().orEmpty() }
        head.addView(
            mono(titleText, 12f, palette.text).apply {
                maxLines = if (expanded) 3 else 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8); marginEnd = dp(6) },
        )
        if (hasDetail) {
            head.addView(
                iconView(
                    if (expanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT,
                    14,
                    palette.muted,
                    str(if (expanded) R.string.agent_collapse_tool else R.string.agent_expand_tool),
                ),
                LinearLayout.LayoutParams(dp(14), dp(14)),
            )
        }
        card.addView(head)

        if (!expanded) {
            if (summary.isNotEmpty() && target.isNotEmpty()) {
                card.addView(
                    mono(summary.replace('\n', ' '), 11f, palette.muted).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(26), 0, dp(12), dp(8))
                    },
                )
            }
            return card
        }

        card.addView(divider(), LinearLayout.LayoutParams(-1, 1))
        val bodyWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.code)
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }
        val content = line.detail.ifEmpty { summary.ifEmpty { str(R.string.agent_no_output) } }
        val toolbar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        toolbar.addView(words(str(if (ok) R.string.agent_details else R.string.agent_error_details), 11f, palette.muted).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (filePath != null) {
            toolbar.addView(words(str(R.string.agent_open_file), 11f, palette.accent).apply {
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(8), dp(2), dp(8), dp(2))
                setOnClickListener {
                    if (Assistant.app()?.assistantOpenFile(filePath, 0) != true) {
                        Toast.makeText(activity, str(R.string.agent_open_file_failed, filePath), Toast.LENGTH_SHORT).show()
                    }
                }
            })
        }
        toolbar.addView(words(str(R.string.common_copy), 11f, palette.accent).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(2), dp(2))
            setOnClickListener { copyText(label, content) }
        })
        bodyWrap.addView(toolbar)

        val detailView = mono(formatDetail(content), 11.5f, palette.text).apply { setTextIsSelectable(true) }
        bodyWrap.addView(CappedScrollView(activity, dp(280)).apply { addView(detailView) })
        card.addView(bodyWrap)
        return card
    }

    /** Formats tool input/output and diffs with clear section headers and red/green line coloring. */
    private fun formatDetail(text: String): CharSequence {
        val out = SpannableStringBuilder()
        val lines = text.lines()
        lines.forEachIndexed { i, raw ->
            val start = out.length
            out.append(raw)
            val end = out.length
            when {
                raw == "Input:" || raw == "Output:" || raw == "Error:" -> {
                    out.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(if (raw == "Error:") FAILED else palette.accent), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                raw.startsWith("- ") -> {
                    out.setSpan(ForegroundColorSpan(FAILED), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(withAlpha(FAILED, 0x1F)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                raw.startsWith("+ ") -> {
                    out.setSpan(ForegroundColorSpan(OK), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(withAlpha(OK, 0x1F)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                raw.startsWith("Line ") && raw.drop(5).all { it.isDigit() } -> {
                    out.setSpan(ForegroundColorSpan(palette.muted), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (i < lines.lastIndex) out.append('\n')
        }
        return out
    }

    private fun todoCard(line: AgentLine): View {
        val tasks = line.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val doneCount = tasks.count { it.startsWith("[x]") }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 12f, palette.outline)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        head.addView(words(str(R.string.agent_tasks), 13f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(pill("$doneCount/${tasks.size}", palette.accentSoft, palette.accent, size = 10f))
        card.addView(head)

        for (task in tasks) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val (symbol, color, label) = when {
                task.startsWith("[x]") -> Triple("✓", OK, task.drop(3).trim())
                task.startsWith("[~]") -> Triple("●", palette.accent, task.drop(3).trim())
                else -> Triple("○", palette.muted, task.removePrefix("[ ]").trim())
            }
            row.addView(words(symbol, 13f, color).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(dp(18), -2))
            row.addView(words(label, 13f, if (task.startsWith("[x]")) palette.muted else palette.text), LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(row)
        }
        return card
    }

    /** A helper's work: its name and count, and after a tap its actions, tool details, report and screenshots. */
    private fun helperCard(line: AgentLine): View {
        val parts = line.text.split('\n')
        val expanded = line in open
        val detailsOpen = line in openDetails
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 12f, palette.outline)
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            setOnClickListener {
                if (!open.remove(line)) open.add(line)
                draw(false)
            }
        }
        head.addView(View(activity).apply { background = rounded(OK, 999f) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
        head.addView(pill(str(R.string.agent_badge_helper), palette.accentSoft, palette.accent, size = 10f))
        val info = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, dp(6), 0)
        }
        info.addView(mono(parts.firstOrNull().orEmpty(), 12f, palette.text).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        info.addView(words(parts.getOrNull(1).orEmpty(), 11f, palette.muted))
        head.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(iconView(if (expanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT, 14, palette.muted), LinearLayout.LayoutParams(dp(14), dp(14)))
        card.addView(head)

        if (!expanded) return card

        card.addView(divider(), LinearLayout.LayoutParams(-1, 1))
        val bodyWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        val (shots, body) = parts.drop(2).partition { it.startsWith(AgentRun.SHOT) }
        bodyWrap.addView(mono(body.joinToString("\n"), 11.5f, palette.muted).apply { setTextIsSelectable(true) })
        if (line.detail.isNotEmpty()) {
            val toggle = words(str(if (detailsOpen) R.string.agent_hide_tool_details else R.string.agent_show_tool_details), 12f, palette.accent).apply {
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(0, dp(8), 0, dp(4))
                setOnClickListener {
                    if (!openDetails.remove(line)) openDetails.add(line)
                    draw(false)
                }
            }
            bodyWrap.addView(toggle)
            if (detailsOpen) {
                val detailBox = mono(formatDetail(line.detail), 11f, palette.text).apply {
                    setTextIsSelectable(true)
                    background = rounded(palette.code, 8f, palette.outline)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                }
                bodyWrap.addView(CappedScrollView(activity, dp(260)).apply { addView(detailBox) })
            }
        }
        for (shot in shots) {
            val bitmap = BitmapFactory.decodeFile(
                shot.removePrefix(AgentRun.SHOT),
                BitmapFactory.Options().apply { inSampleSize = 3 },
            ) ?: continue
            bodyWrap.addView(
                ImageView(activity).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    contentDescription = str(R.string.agent_screenshot)
                },
                LinearLayout.LayoutParams(-1, dp(260)).apply { topMargin = dp(8) },
            )
        }
        card.addView(bodyWrap)
        return card
    }

    private fun stepNotice(line: AgentLine): View {
        val isLast = line === AgentRun.session.lines.lastOrNull()
        val canRecover = isLast && AgentRun.working == null && (
            line.text.startsWith("Stopped") ||
                line.text.contains("did not work", ignoreCase = true) ||
                line.text.contains("error", ignoreCase = true) ||
                line.text.contains("timed out", ignoreCase = true) ||
                line.text.contains("too long", ignoreCase = true)
            )
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
            addView(words(line.text, 12f, palette.muted).apply { setTextIsSelectable(true) })
            if (canRecover) {
                val actions = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(6), 0, 0)
                }
                actions.addView(button(str(R.string.common_continue), primary = true) {
                    AgentRun.continueTask(activity)?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }
                })
                if (AgentRun.lastRequest != null) {
                    actions.addView(button(str(R.string.common_retry)) {
                        AgentRun.retry(activity)?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                }
                addView(actions)
            }
        }
    }

    private fun workingBar(status: String): View {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 12f, withAlpha(palette.accent, 0x60))
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(Loading.spinner(activity, palette), LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(10) })
        row.addView(words("$status…", 13f, palette.text).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val timer = words(formatElapsed(), 11.5f, palette.muted)
        liveTimerView = timer
        row.addView(timer, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        box.addView(row)

        if (AgentRun.streamingThinking.isNotBlank()) {
            box.addView(
                words(str(R.string.agent_thinking_prefix, AgentRun.streamingThinking.replace('\n', ' ').takeLast(140)), 11.5f, palette.muted).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.START
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); marginStart = dp(26) },
            )
        }
        if (AgentRun.streamingText.isNotBlank()) {
            box.addView(
                mono(AgentRun.streamingText.takeLast(160), 11f, palette.text).apply {
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.START
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); marginStart = dp(26) },
            )
        }
        if (AgentRun.live.isNotEmpty()) {
            box.addView(
                mono(AgentRun.live.joinToString("\n"), 11f, palette.muted),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); marginStart = dp(26) },
            )
        }
        return box
    }

    private fun questionCard(asking: Asking): View {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.raised, 14f, palette.accent)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        box.addView(pill(str(R.string.agent_badge_question), palette.accentSoft, palette.accent, size = 10f))
        box.addView(words(asking.current.text, 14f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(8) })
        for (option in asking.current.options) {
            val opt = words(option, 13f, palette.text).apply {
                background = rounded(palette.surface, 10f, palette.outline)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                setOnClickListener { AgentRun.reply(option) }
            }
            box.addView(opt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }
        return box
    }

    private fun approvalCard(pending: Pending): View {
        val step = pending.step
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.raised, 14f, WARN, 1.5f)
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(pill(str(R.string.agent_badge_approval), withAlpha(WARN, 0x26), WARN, size = 10f))
        head.addView(words(step.title, 14f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        box.addView(head)

        val detailView = mono(formatDetail(step.detail), 11.5f, palette.text).apply {
            setTextIsSelectable(true)
            background = rounded(palette.code, 8f, palette.outline)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        box.addView(
            CappedScrollView(activity, dp(if (step.kind == ActionKind.REVIEW) 240 else 170)).apply { addView(detailView) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) },
        )

        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8), 0, 0)
        }
        buttons.addView(button(str(R.string.common_deny)) { AgentRun.answer(Decision.DENY) })
        if (step.kind.automatable) buttons.addView(button(str(R.string.common_always)) { AgentRun.answer(Decision.ALWAYS) })
        if (step.kind == ActionKind.REVIEW && step.title.startsWith(AgentRun.REVIEW)) {
            buttons.addView(button(str(R.string.agent_accept_rest)) { AgentRun.acceptRest() })
        }
        buttons.addView(button(str(R.string.common_accept), true) { AgentRun.answer(Decision.ACCEPT) })
        box.addView(buttons)
        return box
    }

    /** Renders prose with fenced code blocks, headings, bullets, numbered lists, rules, inline `code`, and **bold**. */
    private fun renderMarkdownInto(container: LinearLayout, text: String) {
        val parts = text.split("```")
        for (i in parts.indices) {
            val chunk = parts[i]
            if (i % 2 == 1) {
                val lang = chunk.substringBefore('\n', "").trim().takeIf { it.length in 1..20 && !it.contains(' ') }
                val code = if (lang != null) chunk.substringAfter('\n', "") else chunk
                val codeBox = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(palette.code, 10f, palette.outline)
                    setPadding(dp(10), dp(7), dp(10), dp(8))
                }
                val top = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                top.addView(words(lang ?: "code", 10.5f, palette.muted), LinearLayout.LayoutParams(0, -2, 1f))
                top.addView(words(str(R.string.common_copy), 10.5f, palette.accent).apply {
                    setOnClickListener { copyText("Code", code.trimEnd()) }
                })
                codeBox.addView(top)
                codeBox.addView(mono(code.trimEnd(), 12f, palette.text).apply { setTextIsSelectable(true) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
                container.addView(codeBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(4) })
            } else {
                val prose = chunk.trim()
                if (prose.isEmpty()) continue
                val formatted = SpannableStringBuilder()
                val rawLines = prose.lines()
                rawLines.forEachIndexed { idx, raw ->
                    val trimmed = raw.trim()
                    val start = formatted.length
                    when {
                        trimmed == "---" || trimmed == "***" -> {
                            formatted.append("────────────────")
                            formatted.setSpan(ForegroundColorSpan(palette.outline), start, formatted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        trimmed.startsWith("### ") -> {
                            formatted.append(formatInline(trimmed.removePrefix("### ")))
                            formatted.setSpan(StyleSpan(Typeface.BOLD), start, formatted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        trimmed.startsWith("## ") -> {
                            formatted.append(formatInline(trimmed.removePrefix("## ")))
                            formatted.setSpan(StyleSpan(Typeface.BOLD), start, formatted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            formatted.setSpan(ForegroundColorSpan(palette.accent), start, formatted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        trimmed.startsWith("# ") -> {
                            formatted.append(formatInline(trimmed.removePrefix("# ")))
                            formatted.setSpan(StyleSpan(Typeface.BOLD), start, formatted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                            formatted.append("  • ")
                            formatted.append(formatInline(trimmed.drop(2)))
                        }
                        else -> formatted.append(formatInline(raw))
                    }
                    if (idx < rawLines.lastIndex) formatted.append('\n')
                }
                container.addView(
                    words(formatted, 14f, palette.text).apply {
                        setTextIsSelectable(true)
                        setLineSpacing(0f, 1.3f)
                    },
                    LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(4) },
                )
            }
        }
    }

    private fun formatInline(text: String): CharSequence {
        val out = SpannableStringBuilder()
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        val s = out.length
                        out.append(text.substring(i + 2, end))
                        out.setSpan(StyleSpan(Typeface.BOLD), s, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = end + 2
                    } else {
                        out.append('*')
                        i++
                    }
                }
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1 && '\n' !in text.substring(i + 1, end)) {
                        val s = out.length
                        out.append(text.substring(i + 1, end))
                        out.setSpan(TypefaceSpan("monospace"), s, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        out.setSpan(BackgroundColorSpan(palette.code), s, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = end + 1
                    } else {
                        out.append('`')
                        i++
                    }
                }
                else -> {
                    out.append(text[i])
                    i++
                }
            }
        }
        return out
    }

    private fun pickContextFile() {
        val rootPath = AgentRun.project
        if (rootPath == null) {
            Toast.makeText(activity, str(R.string.agent_open_folder_first), Toast.LENGTH_SHORT).show()
            return
        }
        val root = File(rootPath)
        val activeName = Assistant.app()?.assistantFileName().orEmpty().takeIf { it.isNotBlank() }
        val files = runCatching {
            Transcript.glob(root, "**/*").lines().filter { it.isNotBlank() && it != Transcript.NOTHING }.take(60)
        }.getOrDefault(emptyList())
        val items = ArrayList<String>()
        if (activeName != null) items.add("Current file: $activeName")
        items.addAll(files)
        if (items.isEmpty()) {
            Toast.makeText(activity, str(R.string.agent_no_files_found), Toast.LENGTH_SHORT).show()
            return
        }
        GitUi.choose(activity, str(R.string.agent_attach_file_title), items) { idx ->
            val picked = items[idx].removePrefix("Current file: ")
            val current = input.text.toString()
            val addition = if (current.isBlank() || current.endsWith(" ")) "@$picked " else " @$picked "
            input.append(addition)
            input.setSelection(input.text.length)
        }
    }

    private fun pickSession() {
        val all = AgentRun.sessions(activity.applicationContext)
        val labels = listOf(str(R.string.agent_new_session_plus)) + all.map { it.title }
        GitUi.choose(activity, str(R.string.agent_sessions), labels) { i ->
            if (AgentRun.working != null) {
                Toast.makeText(activity, str(R.string.agent_stop_current_first), Toast.LENGTH_SHORT).show()
                return@choose
            }
            if (i == 0) AgentRun.show(AgentSession(System.currentTimeMillis()))
            else AgentRun.show(all[i - 1])
        }
    }

    private fun menu() {
        GitUi.choose(
            activity,
            str(R.string.agent_title),
            listOf(
                str(R.string.agent_menu_projects),
                str(R.string.agent_menu_open_project),
                str(R.string.agent_menu_new_project),
                str(R.string.agent_new_session),
                str(R.string.agent_menu_earlier_sessions),
                str(R.string.agent_memory_title),
                str(R.string.agent_menu_review),
            ),
        ) { i ->
            if (i in 1..2 && AgentRun.working != null) return@choose
            when (i) {
                0 -> activity.startActivity(Intent(activity, ProjectsActivity::class.java))
                1 -> Assistant.app()?.assistantPickFolder()
                2 -> Assistant.app()?.assistantNewProject()
                3 -> AgentRun.show(AgentSession(System.currentTimeMillis()))
                4 -> {
                    val all = AgentRun.sessions(activity.applicationContext)
                    GitUi.choose(activity, str(R.string.agent_sessions), all.map { it.title }) { AgentRun.show(all[it]) }
                }
                5 -> memory()
                else -> Assistant.app()?.assistantReview()
            }
        }
    }

    private fun memory() {
        val box = EditText(activity).apply {
            setText(AgentRun.memory(activity.applicationContext))
            hint = str(R.string.agent_memory_hint)
            textSize = 13f
            gravity = Gravity.TOP
            minLines = 8
            maxLines = 14
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val dialog = AppTheme.dialogBuilder(activity).setTitle(str(R.string.agent_memory_title)).setView(box)
            .setPositiveButton(str(R.string.common_save)) { _, _ -> AgentRun.setMemory(activity.applicationContext, box.text.toString()) }
            .setNegativeButton(str(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, activity)
    }

    companion object {
        /** Marks the screen, so that the orb cannot press what is on it. */
        const val TAG = "agent-screen"
        private const val OK = 0xFF4CAF50.toInt()
        private const val FAILED = 0xFFE5534B.toInt()
        private const val WARN = 0xFFE09B3D.toInt()
    }
}
