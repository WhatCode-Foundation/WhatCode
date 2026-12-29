package com.whatcode.explorer

import android.app.Activity
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme

/** What the Terminal and Termux files panels ask of the screen. */
interface SidePanelHost {
    fun showTerminalTab(index: Int)
    fun newTerminalTab()
    fun typeInTerminal(command: String)
    fun checkTerminalSetup()
    fun openTermuxApp()
    fun termuxFolder(): String
    fun termuxPins(): List<String>
    fun setTermuxPin(path: String, pinned: Boolean)
    fun termuxRecent(): List<String>
    fun openTermuxFolder(path: String)
    fun openTermuxRecent(path: String)
}

/** A title, rows that are rebuilt each time the panel shows, and Settings at the bottom. */
abstract class SidePanel(
    protected val activity: Activity,
    protected val palette: AppTheme.Palette,
    heading: Int,
    protected val close: () -> Unit,
    settings: () -> Unit,
) {
    private val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    init {
        val title = row(activity.getString(heading)) {}.apply {
            textSize = 16f
            setBackgroundColor(palette.surface)
        }
        view.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        view.addView(ScrollView(activity).apply { addView(rows) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        view.addView(row(activity.getString(R.string.exp_settings)) {
            close()
            settings()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
    }

    protected fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    protected fun row(label: String, chosen: Boolean = false, hold: (() -> Unit)? = null, tap: () -> Unit) = TextView(activity).apply {
        text = label
        textSize = 15f
        setTextColor(palette.text)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
        isSelected = chosen
        background = AppTheme.pressable(activity, if (chosen) palette.accentSoft else palette.background, palette.ripple, 0f)
        setOnClickListener { tap() }
        if (hold != null) setOnLongClickListener {
            hold()
            true
        }
    }

    protected fun add(view: View) = rows.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

    protected fun divider() = rows.addView(View(activity).apply { setBackgroundColor(palette.surface) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)))

    protected fun note(text: Int) = add(row(activity.getString(text)) {}.apply {
        textSize = 13f
        setTextColor(palette.muted)
    })

    fun render() {
        rows.removeAllViews()
        fill()
    }

    protected abstract fun fill()

    protected fun confirmRemove(name: String, remove: () -> Unit) {
        AppTheme.dialogBuilder(activity)
            .setTitle(name)
            .setPositiveButton(R.string.side_remove) { _, _ ->
                remove()
                render()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }
}

class TerminalSidePanel(
    activity: Activity,
    palette: AppTheme.Palette,
    private val host: SidePanelHost,
    close: () -> Unit,
    settings: () -> Unit,
) : SidePanel(activity, palette, R.string.exp_terminal, close, settings) {

    private val pages = listOf(R.string.side_sessions, R.string.side_saved, R.string.side_setup)
    private var page = 0
    private val prefs = activity.getSharedPreferences("terminal_saved", Activity.MODE_PRIVATE)

    /** One command to a line, in the order saved. */
    private var saved: List<String>
        get() = prefs.getString("commands", "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("commands", v.joinToString("\n")).apply()

    private fun run(action: () -> Unit) {
        close()
        action()
    }

    override fun fill() {
        pages.forEachIndexed { i, name ->
            add(row(activity.getString(name), i == page) {
                page = i
                render()
            })
        }
        divider()
        when (page) {
            0 -> {
                TerminalHub.sessions.forEachIndexed { i, session ->
                    add(row("${i + 1}. ${session.title}", i == TerminalHub.active) { run { host.showTerminalTab(i) } })
                }
                add(row(activity.getString(R.string.side_new_session)) { run { host.newTerminalTab() } })
            }
            1 -> {
                for (command in saved) {
                    add(row(command, hold = { confirmRemove(command) { saved = saved - command } }) { run { host.typeInTerminal(command) } })
                }
                if (saved.isNotEmpty()) note(R.string.side_hold_remove)
                add(row(activity.getString(R.string.side_add_command)) { ask(R.string.side_add_command) { saved = (saved - it) + it } })
            }
            else -> {
                add(row(activity.getString(R.string.side_check_setup)) { run { host.checkTerminalSetup() } })
                add(row(activity.getString(R.string.side_open_termux)) { run { host.openTermuxApp() } })
                add(row(activity.getString(R.string.side_update_packages)) { run { host.typeInTerminal("pkg update && pkg upgrade") } })
                add(row(activity.getString(R.string.side_install_package)) {
                    ask(R.string.side_install_package) { name ->
                        // Package names only, so that nothing else reaches the shell.
                        if (name.matches(Regex("[a-z0-9][a-z0-9+.-]*"))) run { host.typeInTerminal("pkg install $name") }
                    }
                })
            }
        }
    }

    private fun ask(title: Int, done: (String) -> Unit) {
        val field = EditText(activity).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(field)
            .setPositiveButton(R.string.side_ok) { _, _ ->
                val text = field.text.toString().trim()
                if (text.isNotEmpty()) {
                    done(text)
                    render()
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }
}

class TermuxSidePanel(
    activity: Activity,
    palette: AppTheme.Palette,
    private val host: SidePanelHost,
    close: () -> Unit,
    settings: () -> Unit,
) : SidePanel(activity, palette, R.string.exp_termux_files, close, settings) {

    private var page = 0

    override fun fill() {
        listOf(R.string.side_shortcuts, R.string.side_recent).forEachIndexed { i, name ->
            add(row(activity.getString(name), i == page) {
                page = i
                render()
            })
        }
        divider()
        if (page == 0) {
            val pins = host.termuxPins()
            for (path in pins) {
                add(row(path.substringAfterLast('/').ifEmpty { path }, hold = { confirmRemove(path) { host.setTermuxPin(path, false) } }) {
                    close()
                    host.openTermuxFolder(path)
                })
            }
            if (pins.isNotEmpty()) note(R.string.side_hold_remove)
            add(row(activity.getString(R.string.side_add_folder)) {
                val here = host.termuxFolder()
                if (here.isNotEmpty()) host.setTermuxPin(here, true)
                render()
            })
        } else {
            val recent = host.termuxRecent()
            if (recent.isEmpty()) note(R.string.side_no_recent)
            for (path in recent) {
                add(row(path.substringAfterLast('/')) {
                    close()
                    host.openTermuxRecent(path)
                })
            }
        }
    }
}
