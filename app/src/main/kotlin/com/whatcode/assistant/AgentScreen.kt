package com.whatcode.assistant

import com.whatcode.ui.ui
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
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.ProjectsActivity
import com.whatcode.git.GitUi
import com.whatcode.lsp.InstallOp
import com.whatcode.lsp.Json
import com.whatcode.lsp.LspInstalls
import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.lspStore
import com.whatcode.plugins.ui.PluginUiView
import com.whatcode.plugins.ui.UiParser
import com.whatcode.plugins.ui.UiValues
import com.whatcode.settings.LspServerActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.CappedScrollView
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.Loading
import com.whatcode.ui.VectorIcon
import java.io.File

/** The agent: longer work across the whole project, with its plan, thinking, tool inspector, questions and steps. */
class AgentScreen(internal val activity: Activity, internal val openMenu: () -> Unit) {

    internal val palette = AppTheme.palette(activity)
    internal val open = HashSet<AgentLine>()
    internal val openDetails = HashSet<AgentLine>()
    internal val openGroups = HashSet<String>()
    internal val uiCodeView = HashSet<AgentLine>()
    internal val uiStatus = HashMap<AgentLine, String>()
    internal val uiValues = HashMap<AgentLine, UiValues>()
    internal var planExpanded = false
    internal val ui = Handler(Looper.getMainLooper())

    internal lateinit var log: LinearLayout
    internal lateinit var scroll: ChatScrollView
    /** Rows already built, by what they show. A row that did not change stays where it is. */
    internal var rows = HashMap<Any, View>()
    internal var workingView: Pair<String, View>? = null
    internal var session: AgentSession? = null
    internal lateinit var planDock: LinearLayout
    internal lateinit var card: LinearLayout
    internal lateinit var input: EditText
    internal lateinit var folderLine: TextView
    internal lateinit var statusPill: TextView
    internal lateinit var metaBar: TextView
    internal lateinit var modelChip: TextView
    internal lateinit var sessionChip: TextView
    internal lateinit var send: TextView
    internal lateinit var planToggle: TextView
    internal lateinit var talk: TextView
    internal lateinit var composer: LinearLayout
    internal lateinit var typing: LinearLayout
    internal lateinit var voicePanel: LinearLayout
    internal lateinit var voiceStatus: TextView
    internal lateinit var voiceWords: TextView
    internal lateinit var voicePause: TextView
    internal lateinit var voiceSend: TextView
    internal var liveTimerView: TextView? = null
    internal var liveDetail: TextView? = null
    internal var liveReply: LinearLayout? = null
    internal val helperRows = ArrayList<Pair<HelperRecord, TextView>>()
    internal val markdown = MarkdownView(activity, palette)
    internal var shown = false
    internal var asked: String? = null
    /** The project whose files were last looked through for language servers. */
    internal var looked: String? = null
    internal val voice = AgentVoice(activity, ::heard) { showVoice() }

    internal val tick = object : Runnable {
        override fun run() {
            if (!shown || AgentRun.working == null) return
            liveTimerView?.text = formatElapsed()
            for ((record, view) in helperRows) view.text = HelperViews.line(activity, record)
            ui.postDelayed(this, 1_000L)
        }
    }

    val view: LinearLayout = build()

    fun show() {
        shown = true
        AgentRun.changed = { if (shown) draw() }
        AgentRun.streamed = { if (shown) drawStream() }
        AgentRun.open(activity.applicationContext)
        draw()
        offerGit()
    }

    internal fun offerGit() {
        val path = AgentRun.needsGit() ?: return offerServers()
        if (asked == path) return
        asked = path
        val dialog = AppTheme.dialogBuilder(activity).setTitle(str(R.string.agent_git_init_title))
            .setMessage(str(R.string.agent_git_init_message, File(path).name))
            .setPositiveButton(str(R.string.agent_git_init_yes)) { _, _ ->
                AgentRun.initGit(activity.applicationContext, path)
                offerServers()
            }
            .setNegativeButton(str(R.string.common_cancel), null)
            .setOnDismissListener { asked = null }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    /** Asks once for each project and server whether to download it and run it for this project. */
    internal fun offerServers() {
        val path = AgentRun.project ?: return
        if (AgentRun.needsGit() != null || looked == path) return
        looked = path
        val app = activity.applicationContext
        Thread {
            val languages = runCatching { ProjectServers.languages(File(path)) }.getOrDefault(emptyList())
            ui.post { askServers(path, languages) }
        }.start()
    }

    internal fun askServers(path: String, languages: List<String>) {
        val app = activity.applicationContext
        if (!shown || activity.isFinishing || AgentRun.project != path) {
            looked = null
            return
        }
        val prefs = app.getSharedPreferences("agent_lsp_offers", Context.MODE_PRIVATE)
        val servers = ProjectServers.missing(app, languages).filter { !prefs.getBoolean("$path|${it.id}", false) }
        if (servers.isEmpty()) return
        fun answered() = prefs.edit().apply { servers.forEach { putBoolean("$path|${it.id}", true) } }.apply()
        val names = servers.joinToString("\n") { "\u2022 ${it.spec.name} (${it.spec.languages.joinToString()})" }
        val dialog = AppTheme.dialogBuilder(activity).setTitle(str(R.string.agent_lsp_offer_title))
            .setMessage(str(R.string.agent_lsp_offer_message, File(path).name, names))
            .setPositiveButton(str(R.string.agent_lsp_offer_yes)) { _, _ ->
                answered()
                val choices = LspServerSettings(lspStore(app))
                for (server in servers) {
                    choices.setEnabled(server.id, true)
                    LspInstalls.enqueue(app, server, InstallOp.INSTALL)
                }
                // Its page shows how the download goes, and why if it does not work.
                activity.startActivity(
                    Intent(activity, LspServerActivity::class.java).putExtra(LspServerActivity.EXTRA_ID, servers.first().id),
                )
            }
            .setNegativeButton(str(R.string.agent_lsp_offer_no)) { _, _ -> answered() }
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

    internal fun heard(text: String) {
        if (AgentRun.asking != null) return AgentRun.reply(text)
        if (AgentRun.working != null) return
        AgentRun.ask(activity, text)?.let {
            offerGit()
            voice.stop()
            input.setText(text)
            Toast.makeText(activity, activity.ui(it), Toast.LENGTH_LONG).show()
        }
    }

    internal fun str(id: Int, vararg args: Any): String =
        if (args.isEmpty()) activity.getString(id) else activity.getString(id, *args)

    internal fun qty(id: Int, count: Int, vararg args: Any): String =
        activity.resources.getQuantityString(id, count, *args)

    internal fun dp(v: Int) = GitUi.dp(activity, v)

    internal fun withAlpha(color: Int, alpha: Int) = (alpha shl 24) or (color and 0xFFFFFF)

    internal fun rounded(fill: Int, radiusDp: Float, stroke: Int = 0, strokeWidthDp: Float = 1f) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusDp * activity.resources.displayMetrics.density
            if (stroke != 0) setStroke((strokeWidthDp * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1), stroke)
        }

    internal fun words(text: CharSequence, size: Float = 14f, color: Int = palette.text) = TextView(activity).apply {
        this.text = context.ui(text)
        textSize = size
        setTextColor(color)
        setLineSpacing(0f, 1.2f)
    }

    internal fun mono(text: CharSequence, size: Float = 12f, color: Int = palette.text) = TextView(activity).apply {
        this.text = context.ui(text)
        textSize = size
        typeface = Typeface.MONOSPACE
        setTextColor(color)
        setLineSpacing(0f, 1.2f)
    }

    internal fun pill(label: String, fill: Int, ink: Int, stroke: Int = 0, size: Float = 11f) = TextView(activity).apply {
        text = context.ui(label)
        textSize = size
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(ink)
        background = rounded(fill, 999f, stroke)
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(2), dp(8), dp(2))
    }

    internal fun button(label: String, primary: Boolean = false, tap: () -> Unit) =
        GitUi.smallButton(activity, palette, label, primary, tap)

    internal fun copyText(label: String, content: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, content))
        Toast.makeText(activity, str(R.string.common_copied), Toast.LENGTH_SHORT).show()
    }

    internal fun iconView(icon: Icon, sizeDp: Int, color: Int, description: String? = null) = ImageView(activity).apply {
        setImageDrawable(VectorIcon(icon, dp(sizeDp)))
        setColorFilter(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = context.ui(description)
    }

    internal fun divider() = View(activity).apply {
        setBackgroundColor(palette.outline)
    }

    internal fun formatTokens(count: Int): String = when {
        count >= 1_000_000 -> "%.1fM".format(count / 1_000_000f)
        count >= 1_000 -> "%.1fk".format(count / 1_000f)
        else -> "$count"
    }

    internal fun formatElapsed(): String {
        val start = AgentRun.turnStartedAt
        if (start <= 0L) return ""
        val sec = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
        return if (sec >= 60L) "${sec / 60}m ${sec % 60}s" else "${sec}s"
    }

    internal fun build(): LinearLayout {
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
        titleRow.addView(
            pill(str(R.string.agent_beta), palette.accentSoft, palette.accent, size = 10f),
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) },
        )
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

        // Under the header: the session on the left, the counter on the right.
        val sessionRow = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(14), 0, dp(14), 0)
        }
        sessionChip = words("", 13f).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(40)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { pickSession() }
        }
        sessionRow.addView(sessionChip, LinearLayout.LayoutParams(0, -2, 1f))
        metaBar = words("", 12f, palette.muted).apply { maxLines = 1 }
        sessionRow.addView(metaBar, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
        root.addView(sessionRow)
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
        scroll = ChatScrollView(activity).apply {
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
        composer = LinearLayout(activity).apply {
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
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (::send.isInitialized) styleSend()
            }
        })
        typing = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        typing.addView(input, LinearLayout.LayoutParams(-1, -2))

        val actionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actionRow.addView(
            Icons.button(activity, Icon.PLUS, str(R.string.agent_attach_file_title), palette.text) { pickContextFile() },
            LinearLayout.LayoutParams(dp(40), dp(40)),
        )
        planToggle = action(str(R.string.agent_plan_mode)) {
            if (AgentRun.working == null) {
                AgentRun.planMode = !AgentRun.planMode
                stylePlan()
            }
        }
        stylePlan()
        actionRow.addView(planToggle, LinearLayout.LayoutParams(-2, -2))

        modelChip = action("") { pickModel() }.apply {
            setTextColor(palette.muted)
            setTypeface(Typeface.DEFAULT, Typeface.NORMAL)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        actionRow.addView(modelChip, LinearLayout.LayoutParams(0, -2, 1f))

        talk = action(str(R.string.common_voice)) { voice.toggle() }
        actionRow.addView(talk, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })

        send = action(str(R.string.common_send)) { sendOrStop() }.apply {
            setTextColor(palette.onAccent)
            background = rounded(palette.accent, 999f)
            minWidth = dp(64)
        }
        actionRow.addView(send, LinearLayout.LayoutParams(-2, -2))
        typing.addView(actionRow, LinearLayout.LayoutParams(-1, -2))
        composer.addView(typing, LinearLayout.LayoutParams(-1, -2))
        voicePanel = voiceControls()
        composer.addView(voicePanel, LinearLayout.LayoutParams(-1, -2))

        root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(10), dp(2), dp(10), dp(10))
        })
        root.tag = TAG
        return root
    }

    /** What takes the place of the text box in voice mode: what is heard, then pause, send and end. */
    internal fun voiceControls() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        voiceStatus = words("", 13f, palette.accent).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(voiceStatus)
        voiceWords = words("", 15f).apply { minLines = 2 }
        addView(voiceWords, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(10) })
        val row = LinearLayout(activity)
        fun control(label: String, tap: () -> Unit) = action(label, tap).apply {
            minHeight = dp(48)
            background = rounded(palette.key, 999f)
        }
        voicePause = control(str(R.string.agent_voice_pause)) { voice.togglePause() }
        voiceSend = control(str(R.string.common_send)) { if (voiceStops()) AgentRun.stop() else voice.send() }
        val end = control(str(R.string.agent_voice_end)) { voice.stop() }.apply { setTextColor(FAILED) }
        listOf(voicePause, voiceSend, end).forEachIndexed { i, one ->
            row.addView(one, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    /** Working, and not waiting for an answer to a question. */
    internal fun voiceStops() = AgentRun.working != null && AgentRun.asking == null

    /** Swaps the text box and the voice controls, and keeps the controls up to date. */
    internal fun showVoice() {
        if (!::voicePanel.isInitialized) return
        val on = voice.on
        if (on != (voicePanel.visibility == View.VISIBLE)) {
            TransitionManager.beginDelayedTransition(
                view,
                TransitionSet().addTransition(Fade()).addTransition(ChangeBounds())
                    .setOrdering(TransitionSet.ORDERING_TOGETHER).setDuration(260L)
                    .setInterpolator(DecelerateInterpolator()),
            )
            typing.visibility = if (on) View.GONE else View.VISIBLE
            voicePanel.visibility = if (on) View.VISIBLE else View.GONE
            if (on) {
                input.clearFocus()
                (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.hideSoftInputFromWindow(composer.windowToken, 0)
                voicePanel.translationY = dp(24).toFloat()
                voicePanel.animate().translationY(0f).setDuration(260L).setInterpolator(DecelerateInterpolator()).start()
            }
        }
        if (!on) return
        voiceStatus.text = str(
            when (voice.phase) {
                AgentVoice.Phase.LISTENING -> R.string.agent_voice_listening
                AgentVoice.Phase.PAUSED -> R.string.agent_voice_paused
                AgentVoice.Phase.SENDING -> R.string.agent_voice_sending
                AgentVoice.Phase.SPEAKING -> R.string.agent_voice_speaking
                AgentVoice.Phase.WAITING -> R.string.agent_voice_waiting
            },
        )
        // A long dictation shows its latest words.
        val said = voice.transcript
        voiceWords.text = if (said.length > 160) "\u2026" + said.takeLast(160) else said
        voicePause.text = str(if (voice.phase == AgentVoice.Phase.PAUSED) R.string.agent_voice_resume else R.string.agent_voice_pause)
        // While the agent works there is nothing to send, so the same place stops it.
        val stops = voiceStops()
        voiceSend.text = str(if (stops) R.string.common_stop else R.string.common_send)
        voiceSend.setTextColor(if (stops) 0xFFFFFFFF.toInt() else palette.onAccent)
        voiceSend.background = rounded(if (stops) FAILED else palette.accent, 999f)
        voiceSend.isEnabled = stops || voice.canSend
        voiceSend.alpha = if (voiceSend.isEnabled) 1f else 0.4f
    }

    /** A word to tap under the box, tall enough for a thumb. */
    internal fun action(label: String, tap: () -> Unit) = words(label, 13f).apply {
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        minHeight = dp(40)
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { tap() }
    }

    internal fun stylePlan() {
        val on = AgentRun.planMode
        planToggle.isSelected = on
        planToggle.setTextColor(if (on) palette.onAccent else palette.text)
        planToggle.background = if (on) rounded(palette.accent, 999f) else null
    }

    /** The button answers, stops or sends, as things stand. */
    internal fun styleSend() {
        val asking = AgentRun.asking
        val stops = AgentRun.working != null && input.text.isBlank()
        send.text = str(
            when {
                asking != null -> R.string.common_answer
                stops -> R.string.common_stop
                else -> R.string.common_send
            },
        )
        val red = asking == null && stops
        send.setTextColor(if (red) 0xFFFFFFFF.toInt() else palette.onAccent)
        send.background = rounded(if (red) FAILED else palette.accent, 999f)
    }

    internal fun sendOrStop() {
        val text = input.text.toString().trim()
        if (AgentRun.asking != null) {
            input.setText("")
            return AgentRun.reply(text)
        }
        if (AgentRun.working != null) {
            if (text.isEmpty()) return AgentRun.stop()
            input.setText("")
            return AgentRun.tell(activity, text)
        }
        if (text.isEmpty()) return
        val refused = AgentRun.ask(activity, text)
        if (refused == null) return input.setText("")
        offerGit()
        Toast.makeText(activity, activity.ui(refused), Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------------ rendering

    internal fun draw(follow: Boolean = true) {
        val project = AgentRun.project
        folderLine.text = project?.let { it.trimEnd('/').substringAfterLast('/') + " ▾" }
            ?: str(R.string.agent_folder_tap_open)

        val saved = agentSettings(activity.applicationContext).model
        val settingsModel = if (AgentRun.working != null) AgentRun.modelLabel.ifEmpty { saved } else saved
        modelChip.text = if (settingsModel.isEmpty()) str(R.string.agent_no_model) else settingsModel.substringAfterLast('/').take(24)
        sessionChip.text = AgentRun.session.title.ifBlank { str(R.string.agent_new_session) } + " ▾"

        val parts = ArrayList<String>()
        if (AgentRun.currentRound > 0) parts.add(
            if (AgentRun.maxRounds == Int.MAX_VALUE) str(R.string.agent_round_open, AgentRun.currentRound)
            else str(R.string.agent_round_progress, AgentRun.currentRound, AgentRun.maxRounds),
        )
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
            else -> {}
        }
        statusPill.visibility = if (pending == null && asking == null && working == null) View.GONE else View.VISIBLE

        // Approved plan dock
        planDock.removeAllViews()
        AgentRun.activePlan?.let { planDock.addView(activePlanCard(it)) }

        // Message stream with consecutive tool/think grouping. A person reading further up is left there.
        val lines = AgentRun.session.lines
        if (session !== AgentRun.session) {
            session = AgentRun.session
            rows.clear()
            scroll.follow = true
        }
        // With nothing said yet, the starters rest just above the box.
        log.gravity = if (lines.isEmpty()) Gravity.BOTTOM else Gravity.TOP
        val built = HashMap<Any, View>()
        val shownRows = ArrayList<Pair<View, Int>>()
        fun row(key: Any, gap: Int, make: () -> View) {
            val view = rows[key] ?: built[key] ?: make()
            built[key] = view
            shownRows.add(view to gap)
        }
        // Everything a single line's view is drawn from.
        fun state(line: AgentLine) = listOf(
            line, line in open, line in openDetails, line in uiCodeView, uiStatus[line],
            line.who == "step" && line === lines.lastOrNull() && working == null,
        )
        if (lines.isEmpty()) {
            row(listOf("empty", project), 0) { emptyState(project) }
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
                    if (group.size >= 2) {
                        val key = listOf("${group.first().hashCode()}" in openGroups) + group.map { state(it) }
                        row(key, 8) { stepGroupCard(group) }
                    } else {
                        for (g in group) {
                            row(state(g), 8) { entry(g) }
                        }
                    }
                } else {
                    row(state(line), 8) { entry(line) }
                    i++
                }
            }
        }

        // The reply that is arriving, as words.
        if (working != null) {
            val live = liveReply ?: LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            liveReply = live
            shownRows.add(live to 14)
        } else {
            liveReply = null
        }
        rows = built
        place(shownRows)

        // Active dock. The working bar is kept while it says the same, so its spinner does not start over.
        val keptBar = workingView?.takeIf { working != null && pending == null && asking == null && it.first == working + helperState() }
        if (keptBar == null) {
            card.removeAllViews()
            liveTimerView = null
            liveDetail = null
            workingView = null
            helperRows.clear()
        }
        ui.removeCallbacks(tick)
        when {
            pending != null -> card.addView(approvalCard(pending))
            asking != null -> card.addView(questionCard(asking))
            working != null -> {
                if (keptBar == null) {
                    val bar = workingBar(working)
                    workingView = (working + helperState()) to bar
                    card.addView(bar)
                }
                ui.postDelayed(tick, 1_000L)
            }
            AgentRun.undoable > 0 -> card.addView(changedFilesBar())
        }

        styleSend()
        stylePlan()

        voice.update(
            working != null,
            pending != null,
            asking?.current?.text,
            lines.lastOrNull { it.who == "agent" }?.text,
        )
        drawStream()
        if (lines.lastOrNull()?.who == "you") scroll.follow = true
        // Opening or closing a card leaves the page where the person has it.
        if (!follow) scroll.follow = false
    }

    /** Makes the page hold [wanted], moving only what differs. */
    internal fun place(wanted: List<Pair<View, Int>>) {
        val keep = wanted.mapTo(HashSet()) { it.first }
        for (i in log.childCount - 1 downTo 0) if (log.getChildAt(i) !in keep) log.removeViewAt(i)
        wanted.forEachIndexed { i, (view, gap) ->
            if (log.getChildAt(i) !== view) {
                (view.parent as? ViewGroup)?.removeView(view)
                log.addView(view, i, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
            }
        }
    }

    internal fun drawStream() {
        val detail = AgentRun.streamingWriting.ifEmpty {
            AgentRun.streamingThinking.replace('\n', ' ').takeLast(140)
        }
        liveDetail?.text = detail
        liveDetail?.visibility = if (detail.isBlank()) View.GONE else View.VISIBLE
        liveReply?.let { markdown.update(it, AgentRun.streamingText) }
    }

    internal fun isGroupable(line: AgentLine) = line.who == "tool" || line.who == "fail" || line.who == "think"

    internal fun stepGroupCard(group: List<AgentLine>): View {
        // Keyed by its first line alone, so that it stays open while steps are added.
        val key = "${group.first().hashCode()}"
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
            background = rounded(palette.surface, 12f, if (failCount > 0) withAlpha(FAILED, 0x80) else 0)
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

    internal fun activePlanCard(plan: AgentPlan): View {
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

    internal fun changedFilesBar(): View {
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

    internal fun showChangedFilesSheet() {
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
                    Assistant.app()?.assistantOpenFile(inProject(item.relative), 0)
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

    internal fun emptyState(project: String?): View {
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(24), dp(8), 0)
        }
        wrap.addView(words(str(if (project != null) R.string.agent_empty_title else R.string.agent_empty_title_no_project), 24f).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        wrap.addView(
            words(str(R.string.agent_empty_body), 14f, palette.muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(16) },
        )
        if (project == null) {
            wrap.addView(button(str(R.string.exp_git_open_a_folder)) { Assistant.app()?.assistantPickFolder() })
            return wrap
        }
        val starters = listOf(
            str(R.string.agent_starter_explain),
            str(R.string.agent_starter_bugs),
            str(R.string.agent_starter_tests),
        )
        for (prompt in starters) {
            wrap.addView(divider(), LinearLayout.LayoutParams(-1, 1))
            val starter = words(prompt, 15f).apply {
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(52)
                setOnClickListener {
                    input.setText(prompt)
                    input.setSelection(prompt.length)
                }
            }
            wrap.addView(starter, LinearLayout.LayoutParams(-1, -2))
        }
        return wrap
    }

    /** Changes the model, between tasks only, so that one task is not split between two. */
    fun pickModel(small: Boolean = false) {
        if (AgentRun.working != null) {
            Toast.makeText(activity, str(R.string.agent_stop_current_first), Toast.LENGTH_SHORT).show()
            return
        }
        ModelPicker.show(activity, small) { if (shown) draw() }
    }

    companion object {
        /** Marks the screen, so that the orb cannot press what is on it. */
        const val TAG = "agent-screen"
        internal const val OK = 0xFF4CAF50.toInt()
        internal const val FAILED = 0xFFE5534B.toInt()
        internal const val WARN = 0xFFE09B3D.toInt()
    }
}
