package com.whatcode.settings

import java.util.concurrent.atomic.AtomicReference
import com.whatcode.ui.keep
import com.whatcode.ui.DownloadView
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.ErrorLog
import com.whatcode.debug.DebugAdapter
import com.whatcode.debug.DebugHost
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.SettingsPage

/** Settings > Runtime and tools > Debuggers: what each debugger downloads, whether it is installed, and install and uninstall. */
class DebuggersActivity : SettingsPage("Debuggers") {

    private val host by lazy { DebugHost(this) }

    /** What is known of each debugger; none yet means it has not been looked for. */
    private val installed = HashMap<DebugAdapter, Boolean>()

    /** The debugger being worked on, and what is being done. */
    private var busy: Pair<DebugAdapter, String>? = null
    private var problem: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        TerminalHub.init(this)
        super.onCreate(savedInstanceState)
    }

    override fun onStart() {
        super.onStart()
        installed.clear()
        render()
        if (TerminalHub.settings.enabled && busy == null) look()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(muted(getString(R.string.set_a_dbg_intro)))
        if (!TerminalHub.settings.enabled) {
            content.addView(muted(getString(R.string.set_a_dbg_env_off)))
            action(getString(R.string.set_a_terminal_settings)) { startActivity(Intent(this, TerminalActivity::class.java)) }
            advanced()
            return
        }
        for (adapter in DebugAdapter.values()) {
            content.addView(sectionTitle(adapter.label.uppercase()))
            content.addView(muted(getString(R.string.set_a_dbg_downloads, adapter.download)))
            val working = busy
            val there = installed[adapter]
            if (working?.first == adapter) {
                content.addView(DownloadView.of(this, working.second, { null }, note = { lastLine.get() }))
            } else content.addView(
                muted(
                    when {
                        there == null -> getString(R.string.set_a_dbg_looking)
                        there -> getString(R.string.set_a_installed)
                        else -> getString(R.string.set_a_not_installed)
                    },
                ),
            )
            if (working != null || there == null) continue
            if (there) action(getString(R.string.set_a_uninstall)) { change(adapter, getString(R.string.set_a_dbg_uninstalling), adapter.removeScript()) }
            else action(getString(R.string.set_a_install)) { change(adapter, getString(R.string.set_a_dbg_installing), null) }
        }
        problem?.let { content.addView(muted(it).apply { setTextIsSelectable(true) }) }
        advanced()
    }

    private fun advanced() {
        content.addView(sectionTitle(getString(R.string.set_a_dbg_section_adv_debug)))
        tweakRows(Tweaks.Group.DEBUG)
        content.addView(sectionTitle(getString(R.string.set_a_dbg_section_adv_tasks)))
        tweakRows(Tweaks.Group.TASKS)
        defaultsSection(
            getString(R.string.set_a_dbg_reset_question),
            getString(R.string.set_a_dbg_reset_done),
        ) { TweakSettings(this).reset(Tweaks.Group.DEBUG, Tweaks.Group.TASKS) }
    }

    private val lastLine = AtomicReference("")

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun look() = background(getString(com.whatcode.R.string.sc_dbg_look)) {
        for (adapter in DebugAdapter.values()) {
            val there = host.installed(adapter)
            show { installed[adapter] = there }
        }
    }

    /** Installs [adapter] when [removal] is null, else runs that script to remove it. */
    private fun change(adapter: DebugAdapter, doing: String, removal: String?) {
        if (busy != null) return
        busy = adapter to doing
        lastLine.set("")
        problem = null
        render()
        background(getString(com.whatcode.R.string.sc_dbg_change)) {
            val (code, log) =
                if (removal == null) host.install(adapter) { out -> lastLine.keep(out) } else host.run("Uninstall " + adapter.label, removal)
            val there = host.installed(adapter)
            show {
                busy = null
                installed[adapter] = there
                if (code != 0) problem = getString(R.string.set_a_dbg_failed, log.takeLast(1500))
            }
        }
    }

    private fun show(update: () -> Unit) = runOnUiThread {
        if (isDestroyed) return@runOnUiThread
        update()
        render()
    }

    private fun background(what: String, work: () -> Unit) {
        Thread({
            try {
                work()
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, what, e)
                show {
                    busy = null
                    problem = getString(R.string.set_a_dbg_task_failed, what, e.message)
                }
            }
        }, "debuggers").apply { isDaemon = true }.start()
    }
}
