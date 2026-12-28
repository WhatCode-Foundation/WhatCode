package com.whatcode.settings

import com.whatcode.ui.ui
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.processes.AppProcesses
import com.whatcode.processes.Kind
import com.whatcode.processes.ProcessInfo
import com.whatcode.processes.ProcessText
import com.whatcode.processes.Status
import com.whatcode.processes.StopResult
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import com.whatcode.ui.ThemedPopup
import java.util.concurrent.Executors

/**
 * Settings > Runtime and tools > Processes: everything the app runs, grouped by kind, read again every two seconds while the page
 * is open, with stop, force stop, restart and the log of each, and Stop all.
 */
class ProcessesActivity : SettingsPage("Processes") {

    override val emptyExperimental: Boolean get() = false

    private val ui = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor()
    private val actions = Executors.newCachedThreadPool()
    private var rows: List<ProcessInfo>? = null
    private var filter: Kind? = null
    private var visible = false
    private var reading = false

    private val refresh = object : Runnable {
        override fun run() {
            load()
            if (visible) ui.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppProcesses.init(this)
        super.onCreate(savedInstanceState)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        ui.post(refresh)
    }

    override fun onStop() {
        super.onStop()
        visible = false
        ui.removeCallbacks(refresh)
    }

    override fun onDestroy() {
        super.onDestroy()
        reader.shutdown()
        actions.shutdown()
    }

    private fun load() {
        if (reading || reader.isShutdown) return
        reading = true
        reader.execute {
            val found = runCatching { AppProcesses.registry.snapshot() }.getOrDefault(emptyList())
            ui.post {
                reading = false
                if (!isDestroyed) {
                    rows = found
                    render()
                }
            }
        }
    }

    override fun render() {
        content.removeAllViews()
        content.addView(muted(getString(R.string.set_b_proc_intro)))
        val all = rows
        if (all == null) {
            content.addView(muted(getString(R.string.set_b_proc_reading)))
            return
        }
        val pick = wide(getString(R.string.set_b_proc_show_format, filter?.label ?: getString(R.string.set_b_proc_everything))) {}
        pick.setOnClickListener {
            val popup = ThemedPopup(this, pick)
            popup.menu.add(0, 0, 0, getString(R.string.set_b_proc_everything))
            Kind.values().forEachIndexed { i, k -> popup.menu.add(0, i + 1, i + 1, k.label) }
            popup.setOnMenuItemClickListener { item ->
                filter = if (item.itemId == 0) null else Kind.values()[item.itemId - 1]
                render()
                true
            }
            popup.show()
        }
        add(pick)
        if (all.any { alive(it) }) add(wide(getString(R.string.set_b_proc_stop_all)) { confirmStopAll() })
        val shown = all.filter { filter == null || it.kind == filter }
        if (shown.isEmpty()) content.addView(muted(getString(R.string.set_b_proc_nothing_running)))
        val now = System.currentTimeMillis()
        for (kind in Kind.values()) {
            val group = shown.filter { it.kind == kind }
            if (group.isEmpty()) continue
            content.addView(sectionTitle(kind.label.uppercase()))
            for (p in group) content.addView(card(p, now), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(8)) })
        }
    }

    private fun alive(p: ProcessInfo) = p.status == Status.RUNNING || p.status == Status.STARTING

    private fun add(view: android.view.View) = content.addView(
        view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun card(p: ProcessInfo, now: Long) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = AppTheme.card(this@ProcessesActivity, palette, 14f)
        setPadding(dp(12), dp(10), dp(12), dp(8))
        addView(TextView(context).apply {
            text = p.name
            setTextColor(colorText)
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        addView(muted(ProcessText.details(p, now)))
        val buttons = ArrayList<Pair<String, () -> Unit>>()
        if (alive(p)) {
            buttons.add(getString(R.string.common_stop) to { confirmStop(p, force = false) })
            buttons.add(getString(R.string.set_b_proc_force_stop) to { confirmStop(p, force = true) })
        }
        if (p.canRestart) buttons.add(getString(R.string.set_b_proc_restart) to { restart(p) })
        if (p.hasLog) buttons.add(getString(R.string.set_b_proc_view_log) to { showLog(p) })
        // Two buttons to a line, so that their names fit a narrow screen.
        for (pair in buttons.chunked(2)) {
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((label, act) in pair) {
                line.addView(button(label, act), LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            addView(line)
        }
    }

    private fun confirmStop(p: ProcessInfo, force: Boolean) {
        val busy = p.kind == Kind.TERMINAL && p.busy || p.kind == Kind.TERMINAL_SERVER && anySessionBusy()
        if (busy) {
            ask(getString(R.string.set_b_proc_busy_title), getString(R.string.set_b_proc_busy_message, p.name), getString(R.string.set_b_proc_stop_anyway)) { stop(p, force) }
        } else if (p.kind == Kind.TERMINAL_SERVER) {
            ask(getString(R.string.set_b_proc_stop_server_title), getString(R.string.set_b_proc_stop_server_message), getString(R.string.common_stop)) { stop(p, force) }
        } else {
            stop(p, force)
        }
    }

    private fun anySessionBusy(): Boolean = rows.orEmpty().any { it.kind == Kind.TERMINAL && it.busy && alive(it) }

    private fun stop(p: ProcessInfo, force: Boolean) = run {
        val result = if (force) AppProcesses.registry.forceStop(p.id) else AppProcesses.registry.stop(p.id)
        when (result) {
            StopResult.GONE -> getString(R.string.set_b_proc_already_ended, p.name)
            StopResult.NOT_MANAGED -> getString(R.string.set_b_proc_not_listed, p.name)
            else -> getString(R.string.set_b_proc_stopped_name, p.name)
        }
    }

    private fun restart(p: ProcessInfo) = run {
        if (AppProcesses.registry.restart(p.id)) getString(R.string.set_b_proc_restarting, p.name) else getString(R.string.set_b_proc_cannot_restart, p.name)
    }

    private fun confirmStopAll() {
        val targets = rows.orEmpty().filter { alive(it) }
        val busy = targets.any { it.kind == Kind.TERMINAL && it.busy }
        ask(
            if (busy) getString(R.string.set_b_proc_stop_all_busy_title) else getString(R.string.set_b_proc_stop_all_title),
            if (busy) getString(R.string.set_b_proc_stop_all_busy_message)
            else getString(R.string.set_b_proc_stop_all_message, targets.size),
            if (busy) getString(R.string.set_b_proc_stop_all_anyway) else getString(R.string.set_b_proc_stop_all),
        ) {
            run {
                AppProcesses.registry.stopAll()
                getString(R.string.set_b_proc_stopped)
            }
        }
    }

    private fun ask(title: String, message: String, yes: String, onYes: () -> Unit) {
        val dialog = AppTheme.dialogBuilder(this).setTitle(title).setMessage(this.ui(message))
            .setPositiveButton(yes) { _, _ -> onYes() }.setNegativeButton(getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, this)
    }

    /** Does [work] away from the main thread, then says what came of it and reads the list again. */
    private fun run(work: () -> String) {
        actions.execute {
            val said = runCatching(work).getOrElse { it.message ?: getString(R.string.set_b_proc_did_not_work) }
            ui.post {
                if (!isDestroyed) {
                    Toast.makeText(this, this.ui(said), Toast.LENGTH_SHORT).show()
                    load()
                }
            }
        }
    }

    private fun showLog(p: ProcessInfo) {
        actions.execute {
            val log = AppProcesses.registry.log(p.id)
            ui.post {
                if (isDestroyed) return@post
                val text = log?.takeLast(MAX_LOG)?.ifEmpty { getString(R.string.set_b_proc_log_empty) } ?: getString(R.string.set_b_proc_log_unreadable)
                val view = ScrollView(this).apply {
                    addView(TextView(this@ProcessesActivity).apply {
                        this.text = context.ui(text)
                        setTextColor(colorText)
                        textSize = 11f
                        typeface = android.graphics.Typeface.MONOSPACE
                        setTextIsSelectable(true)
                        setPadding(dp(20), dp(8), dp(20), dp(8))
                    })
                }
                val dialog = AppTheme.dialogBuilder(this).setTitle(p.name).setView(view)
                    .setPositiveButton(getString(R.string.common_close), null)
                    .setNeutralButton(getString(R.string.common_copy)) { _, _ ->
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.set_b_proc_log_label), text))
                    }.show()
                AppTheme.styleDialog(dialog, this)
            }
        }
    }

    private companion object {
        const val REFRESH_MS = 2_000L
        const val MAX_LOG = 100_000
    }
}
