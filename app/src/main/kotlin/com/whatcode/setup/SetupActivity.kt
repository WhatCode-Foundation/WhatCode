package com.whatcode.setup

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.whatcode.MainActivity
import com.whatcode.R
import com.whatcode.files.StorageAccess
import com.whatcode.git.GitCommands
import com.whatcode.git.GitRepo
import com.whatcode.git.GitUi
import com.whatcode.plugins.PluginSettingsActivity
import com.whatcode.settings.AgentSettingsActivity
import com.whatcode.settings.AssistantActivity
import com.whatcode.settings.TerminalSettings
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.TermuxBridge
import com.whatcode.tools.Tool
import com.whatcode.tools.ToolChoices
import com.whatcode.tools.Tools
import com.whatcode.ui.AppLocale
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.ThemeMode

/**
 * First-time setup. Every choice and the page are saved as they are made, and nothing is applied to the app until
 * the last page, so skipping or leaving changes nothing. Permissions are Android's and take effect at once.
 */
class SetupActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var body: LinearLayout
    private lateinit var choices: ToolChoices
    private var step = Step.WELCOME

    private val prefs by lazy { preferences(this) }
    private val rerun get() = prefs.getBoolean(DONE, false)
    private val termux get() = prefs.getString(TERMINAL, null) == TerminalSettings.Backend.TERMUX.key

    private val on get() = Tool.values().filter(choices::on).toSet()
    private val needs get() = SetupFlow.needs(on, termux).filter(::exists)
    private val steps get() = SetupFlow.steps(on, needs)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TerminalHub.init(this)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        // A draft that was left halfway is taken up again; otherwise it starts from what the app does now.
        if (!prefs.getBoolean(OPEN, false)) {
            val now = Tools.choices
            prefs.edit()
                .putBoolean(OPEN, true)
                .putString(STEP, Step.WELCOME.name)
                .putString(OFF, now.off.joinToString(",") { it.key })
                .putString(ORDER, now.order.joinToString(",") { it.key })
                .putString(START, now.startKey ?: ToolChoices.LAST)
                .putString(THEME, AppTheme.mode(this).key)
                .putString(TERMINAL, TerminalHub.settings.backend.key)
                .remove(GIT_NAME).remove(GIT_EMAIL)
                .apply()
        }
        val now = Tools.choices
        choices = ToolChoices.read(prefs.getString(ORDER, null), prefs.getString(OFF, null), null, null, prefs.getString(START, null))
            .copy(railOrder = now.railOrder, railHidden = now.railHidden, mix = now.mix, screenOff = now.screenOff)
        step = Step.values().firstOrNull { it.name == prefs.getString(STEP, null) } ?: Step.WELCOME
        render()
    }

    override fun onResume() {
        super.onResume()
        // A permission may have been given on one of Android's pages.
        if (step == Step.PERMISSIONS) render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val refused = grantResults.firstOrNull() == PackageManager.PERMISSION_DENIED
        // Android no longer asks after a second refusal; its page for the app is then the only way.
        if (refused && permissions.firstOrNull()?.let { !shouldShowRequestPermissionRationale(it) } == true) appPage()
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val first = step == steps.first()
        if (!first) return go(-1)
        if (rerun) {
            prefs.edit().putBoolean(OPEN, false).apply()
            finish()
        } else {
            finishAffinity()
        }
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun go(by: Int) {
        step = SetupFlow.move(steps, step, by)
        prefs.edit().putString(STEP, step.name).apply()
        render()
    }

    private fun keep(next: ToolChoices) {
        choices = next
        prefs.edit()
            .putString(OFF, next.off.joinToString(",") { it.key })
            .putString(ORDER, next.order.joinToString(",") { it.key })
            .putString(START, next.startKey ?: ToolChoices.LAST)
            .apply()
    }

    private fun put(name: String, value: String) = prefs.edit().putString(name, value).apply()

    // ------------------------------------------------------------------ pieces

    private fun words(text: String, size: Float = 15f, color: Int = palette.text) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun line(view: View) = body.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    private fun title(id: Int) = line(words(getString(id), 22f).apply { typeface = Typeface.DEFAULT_BOLD })

    private fun note(id: Int) = line(words(getString(id), 14f, palette.muted))

    private fun choice(label: String, chosen: Boolean, pick: () -> Unit) = line(
        RadioButton(this).apply {
            text = label
            textSize = 15f
            setTextColor(palette.text)
            isChecked = chosen
            minHeight = dp(48)
            setOnClickListener {
                pick()
                render()
            }
        },
    )

    private fun button(label: Int, primary: Boolean = false, tap: () -> Unit) =
        GitUi.smallButton(this, palette, getString(label), primary, tap)

    private fun field(hint: Int, name: String) = line(
        EditText(this).apply {
            this.hint = getString(hint)
            setSingleLine()
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setText(prefs.getString(name, ""))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = put(name, s.toString())
            })
        },
    )

    // ------------------------------------------------------------------ the pages

    private fun render() {
        step = SetupFlow.move(steps, step, 0)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        when (step) {
            Step.WELCOME -> {
                title(R.string.setup_welcome_title)
                note(R.string.setup_welcome_note)
                languagePicker()
            }
            Step.PURPOSE -> purpose()
            Step.TOOLS -> tools()
            Step.THEME -> theme()
            Step.TOOL_SETUP -> toolSetup()
            Step.PERMISSIONS -> permissions()
            Step.START -> start()
            Step.DONE -> summary()
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        when (step) {
            Step.WELCOME -> bar.addView(button(R.string.setup_skip) { skip() })
            else -> bar.addView(button(R.string.common_back) { go(-1) })
        }
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(
            when (step) {
                Step.WELCOME -> button(R.string.setup_start, true) { go(1) }
                Step.DONE -> button(R.string.setup_finish, true) { finishSetup() }
                else -> button(R.string.setup_next, true) { go(1) }
            },
        )
        root.addView(bar)
        AppTheme.fitSystemBars(root)
        setContentView(root)
    }

    private fun languagePicker() {
        line(words(getString(R.string.setup_language_title), 17f).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(18), 0, dp(4))
        })
        val active = AppLocale.current(this)
        for (lang in AppLocale.ALL) {
            val label = if (lang.tag.isEmpty()) getString(R.string.lang_system_default) else lang.label
            choice(label, active == lang.tag) {
                if (active == lang.tag) return@choice
                AppLocale.set(this, lang.tag)
                // On Android 13+, LocaleManager automatically recreates the activity.
                if (Build.VERSION.SDK_INT < 33) recreate()
            }
        }
    }

    private fun purpose() {
        title(R.string.setup_purpose_title)
        val names = mapOf(
            Preset.CODE to R.string.setup_preset_code, Preset.FILES to R.string.setup_preset_files,
            Preset.IDE to R.string.setup_preset_ide, Preset.DEVELOPER to R.string.setup_preset_developer,
            Preset.EVERYTHING to R.string.setup_preset_everything,
        )
        for (preset in Preset.values()) {
            choice(getString(names.getValue(preset)), on == preset.tools) { keep(choices.copy(off = Tool.values().toSet() - preset.tools)) }
        }
    }

    private fun tools() {
        title(R.string.setup_tools_title)
        note(R.string.setup_tools_note)
        for (tool in choices.order) {
            val name = getString(Tools.label(tool))
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(
                Switch(this).apply {
                    text = name
                    textSize = 15f
                    setTextColor(palette.text)
                    isChecked = choices.on(tool)
                    isEnabled = !choices.on(tool) || choices.removable(tool)
                    minHeight = dp(48)
                    setOnCheckedChangeListener { _, checked ->
                        keep(choices.set(tool, checked))
                        body.post { render() }
                    }
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            // The arrows do the same as dragging, for those who cannot drag.
            row.addView(Icons.button(this, Icon.UP, getString(R.string.tools_move_up, name), palette.muted) { keep(choices.move(tool, -1)); render() }, LinearLayout.LayoutParams(dp(40), dp(44)))
            row.addView(Icons.button(this, Icon.DOWN, getString(R.string.tools_move_down, name), palette.muted) { keep(choices.move(tool, 1)); render() }, LinearLayout.LayoutParams(dp(40), dp(44)))
            val drag = View.OnLongClickListener {
                row.startDragAndDrop(ClipData.newPlainText("", ""), View.DragShadowBuilder(row), tool, 0)
                true
            }
            row.setOnLongClickListener(drag)
            row.getChildAt(0).setOnLongClickListener(drag)
            row.setOnDragListener { _, event ->
                val moved = event.localState as? Tool ?: return@setOnDragListener false
                if (event.action == DragEvent.ACTION_DROP) {
                    keep(choices.move(moved, choices.order.indexOf(tool) - choices.order.indexOf(moved)))
                    body.post { render() }
                }
                true
            }
            line(row)
        }
    }

    private fun theme() {
        title(R.string.setup_theme_title)
        for (mode in ThemeMode.values()) {
            choice(mode.label, prefs.getString(THEME, null) == mode.key) { put(THEME, mode.key) }
        }
    }

    private fun toolSetup() {
        title(R.string.setup_tool_setup_title)
        note(R.string.setup_tool_setup_note)
        if (choices.on(Tool.TERMINAL)) {
            line(words(getString(R.string.tool_terminal), 17f))
            choice(getString(R.string.setup_terminal_builtin), !termux) {
                put(TERMINAL, TerminalSettings.Backend.values().first { it != TerminalSettings.Backend.TERMUX }.key)
            }
            choice(getString(R.string.setup_terminal_termux), termux) { put(TERMINAL, TerminalSettings.Backend.TERMUX.key) }
        }
        for ((tool, page) in listOf(Tool.AGENT to AgentSettingsActivity::class.java, Tool.ASSISTANT to AssistantActivity::class.java)) {
            if (!choices.on(tool)) continue
            line(words(getString(Tools.label(tool)), 17f))
            line(button(R.string.setup_ai_service) { startActivity(Intent(this, page)) })
        }
        if (choices.on(Tool.GIT)) {
            line(words(getString(R.string.tool_git), 17f))
            field(R.string.git_setting_user_name, GIT_NAME)
            field(R.string.git_setting_user_email, GIT_EMAIL)
        }
    }

    /** Whether this Android version has the permission at all. */
    private fun exists(need: Need): Boolean = when (need) {
        Need.NOTIFICATIONS -> Build.VERSION.SDK_INT >= 33
        Need.EXACT_ALARMS -> Build.VERSION.SDK_INT >= 31
        else -> true
    }

    private fun has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun granted(need: Need): Boolean = when (need) {
        Need.ALL_FILES -> StorageAccess.granted(this)
        Need.TERMUX_COMMANDS -> has(TermuxBridge.PERMISSION)
        Need.NOTIFICATIONS -> has(Manifest.permission.POST_NOTIFICATIONS)
        Need.EXACT_ALARMS -> Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        Need.MICROPHONE -> has(Manifest.permission.RECORD_AUDIO)
    }

    private fun allow(need: Need) {
        fun ask(permission: String) = requestPermissions(arrayOf(permission), need.ordinal + 1)
        when (need) {
            Need.ALL_FILES ->
                if (Build.VERSION.SDK_INT >= 30) StorageAccess.openSettings(this)
                else ask(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            Need.TERMUX_COMMANDS -> ask(TermuxBridge.PERMISSION)
            Need.NOTIFICATIONS -> ask(Manifest.permission.POST_NOTIFICATIONS)
            Need.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) {
                runCatching { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }
                    .onFailure { appPage() }
            }
            Need.MICROPHONE -> ask(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun appPage() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    }

    private fun permissions() {
        title(R.string.setup_permissions_title)
        val skipped = prefs.getString(NOT_NOW, "").orEmpty().split(',').toMutableSet()
        for (need in needs) {
            val (name, why) = when (need) {
                Need.ALL_FILES -> R.string.setup_need_files to R.string.setup_why_files
                Need.TERMUX_COMMANDS -> R.string.setup_need_termux to R.string.setup_why_termux
                Need.NOTIFICATIONS -> R.string.setup_need_notifications to R.string.setup_why_notifications
                Need.EXACT_ALARMS -> R.string.setup_need_alarms to R.string.setup_why_alarms
                Need.MICROPHONE -> R.string.setup_need_microphone to R.string.setup_why_microphone
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = AppTheme.card(this@SetupActivity, palette, 14f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            card.addView(words(getString(name), 16f).apply { typeface = Typeface.DEFAULT_BOLD })
            card.addView(words(getString(why), 14f, palette.muted))
            when {
                granted(need) -> card.addView(words(getString(R.string.setup_allowed), 14f, palette.accent))
                need.name in skipped -> card.addView(button(R.string.setup_allow) { allow(need) })
                else -> {
                    val buttons = LinearLayout(this)
                    buttons.addView(button(R.string.setup_allow, true) { allow(need) })
                    buttons.addView(button(R.string.setup_not_now) {
                        put(NOT_NOW, (skipped + need.name).joinToString(","))
                        render()
                    })
                    card.addView(buttons)
                }
            }
            body.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
    }

    private fun start() {
        title(R.string.tools_start_section)
        for (tool in choices.order.filter(choices::on)) {
            choice(getString(Tools.label(tool)), choices.startKey == tool.key) { keep(choices.withStart(tool.key)) }
        }
        for ((id, screen) in Tools.pluginScreens(this, choices.on(Tool.PLUGINS))) {
            if (id in choices.screenOff) continue
            val key = ToolChoices.PLUGIN + id
            choice(screen.title, choices.startKey == key) { keep(choices.withStart(key)) }
        }
        choice(getString(R.string.tools_start_last), choices.startKey == null) { keep(choices.withStart(null)) }
    }

    private fun summary() {
        title(R.string.setup_done_title)
        line(words(choices.order.filter(choices::on).joinToString("\n") { getString(Tools.label(it)) }))
        val start = choices.startPlugin?.let { Tools.pluginScreens(this, choices.on(Tool.PLUGINS))[it]?.title }
            ?: choices.start?.takeIf(choices::on)?.let { getString(Tools.label(it)) }
            ?: getString(R.string.tools_start_last)
        line(words(getString(R.string.setup_done_start, start)))
        note(R.string.setup_done_note)
    }

    // ------------------------------------------------------------------ the end

    private fun skip() {
        prefs.edit().putBoolean(DONE, true).putBoolean(OPEN, false).apply()
        finish()
    }

    private fun finishSetup() {
        val first = !rerun
        // A start screen that was switched off afterwards gives way to the first tool.
        val start = choices.start?.takeIf(choices::on) ?: choices.start?.let { choices.startScreen(null) }
        Tools.save(this, choices.copy(start = start))
        ThemeMode.from(prefs.getString(THEME, null)).let { AppTheme.setMode(this, it) }
        if (choices.on(Tool.TERMINAL)) {
            TerminalSettings.Backend.values().firstOrNull { it.key == prefs.getString(TERMINAL, null) }
                ?.let { TerminalHub.switchBackend(it) }
        }
        if (choices.on(Tool.GIT)) saveGitIdentity()
        prefs.edit().putBoolean(DONE, true).putBoolean(OPEN, false).remove(NOT_NOW).apply()
        // The first time, the app starts again on the chosen screen. A later run returns to where it was asked for.
        if (first) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        // A later run also offers the setup pages of plugins, each over the one before, so the first is shown first.
        else PluginSettingsActivity.setupIntents(this).asReversed().forEach { startActivity(it) }
        finish()
    }

    private fun saveGitIdentity() {
        val repo = GitRepo(filesDir.absolutePath)
        for ((key, name) in listOf("user.name" to GIT_NAME, "user.email" to GIT_EMAIL)) {
            val value = prefs.getString(name, null)?.trim()
            if (!value.isNullOrEmpty()) repo.change(GitCommands.setConfig(key, value)) { problem ->
                if (problem != null) GitUi.toast(applicationContext, problem)
            }
        }
    }

    companion object {
        private const val DONE = "done"
        private const val OPEN = "open"
        private const val STEP = "step"
        private const val OFF = "off"
        private const val ORDER = "order"
        private const val START = "start"
        private const val THEME = "theme"
        private const val TERMINAL = "terminal"
        private const val GIT_NAME = "git_name"
        private const val GIT_EMAIL = "git_email"
        private const val NOT_NOW = "not_now"

        private fun preferences(context: Context) = context.getSharedPreferences("setup", Context.MODE_PRIVATE)

        /** True until setup was finished or skipped once, and while a later run is halfway. */
        fun pending(context: Context): Boolean = preferences(context).let { !it.getBoolean(DONE, false) || it.getBoolean(OPEN, false) }

        /** Starts setup again from what is chosen now. */
        fun again(context: Context) {
            preferences(context).edit().putBoolean(OPEN, false).apply()
            context.startActivity(Intent(context, SetupActivity::class.java))
        }
    }
}
