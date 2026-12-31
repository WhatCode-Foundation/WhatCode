package com.whatcode.settings

import com.whatcode.ui.DownloadView
import com.whatcode.ui.ui
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.R
import com.whatcode.run.runStore
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.CheckOutcome
import com.whatcode.terminal.TermuxChecks
import com.whatcode.terminal.TermuxProblem
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.TerminalSetup
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Terminal: what the setup found and decided, and every choice about the terminal. */
class TerminalActivity : SettingsPage("Terminal") {

    private lateinit var settings: TerminalSettings
    private lateinit var setup: TerminalSetup

    /** What the last check found; null while one is running. */
    private class Status(
        val version: String?, val permission: Boolean, val outcome: CheckOutcome?, val running: String?, val shipped: String,
    )

    private var status: Status? = null
    private var checking = false
    private var busyWith: String? = null

    override fun onPrepare() {
        TerminalHub.init(this)
        settings = TerminalHub.settings
        setup = TerminalSetup(this)
    }

    override fun onResume() {
        super.onResume()
        setup.onResume()
        check()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        setup.onPermissionResult(requestCode)
        check()
    }

    private fun check() {
        if (checking) return
        checking = true
        status = null
        render()
        val bridge = TerminalHub.bridge
        Thread {
            val version = bridge.version()
            val permission = bridge.permissionGranted()
            val outcome = if (version != null && permission) runCatching { TermuxChecks.run(bridge) }.getOrNull() else null
            val found = Status(version, permission, outcome, TerminalHub.runningVersion(), TerminalHub.shippedVersion())
            runOnUiThread {
                checking = false
                status = found
                if (!isDestroyed) render()
            }
        }.start()
    }

    private fun add(label: String, onClick: () -> Unit) {
        content.addView(
            wide(label) {
                cancelReset()
                onClick()
            }.also { row -> lockedBecause?.let { disableRow(row, it) } },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
    }

    override fun render() {
        content.removeAllViews()
        lockedBecause = null

        content.addView(sectionTitle(getString(R.string.set_b_term_section_terminal)))
        switchRow(getString(R.string.set_b_term_title), settings.enabled, note = getString(R.string.set_b_term_note)) {
            settings.enabled = it
            if (!it) TerminalHub.stopServer { check() }
            render()
        }
        lockedBecause = getString(R.string.set_b_term_why_enable).takeUnless { settings.enabled }
        content.addView(muted(getString(R.string.set_b_term_backend_label)))
        choices(TerminalSettings.Backend.values().toList(), settings.backend, { it.label }) { picked ->
            if (picked != settings.backend) {
                busyWith = getString(R.string.set_b_term_switching)
                render()
                TerminalHub.switchBackend(picked) {
                    busyWith = null
                    check()
                }
            }
        }
        if (settings.ask == TerminalSettings.Ask.NEVER) {
            add(getString(R.string.set_b_term_ask_again)) {
                settings.askAgain()
                toast(getString(R.string.set_b_term_ask_again_toast))
                render()
            }
        }

        renderStatus()
        if (settings.backend == TerminalSettings.Backend.BUILTIN) {
            add(getString(R.string.set_b_term_env_check)) { startActivity(android.content.Intent(this, EnvCheckActivity::class.java)) }
        }

        content.addView(sectionTitle(getString(R.string.set_b_term_section_sessions)))
        numberRow(
            getString(R.string.set_b_term_keep_title), settings.keepSeconds, TerminalSettings.KEEP_PRESETS,
            TerminalSettings.KEEP_RANGE.first, TerminalSettings.KEEP_RANGE.last, TerminalSettings::keepLabel,
            note = getString(R.string.set_b_term_keep_note),
        ) {
            settings.keepSeconds = it
            TerminalHub.applyKeep()
        }
        switchRow(
            getString(R.string.set_b_term_keep_alive_title), settings.keepAlive,
            note = getString(R.string.set_b_term_keep_alive_note),
        ) {
            settings.keepAlive = it
            if (it && android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
        }
        add(getString(R.string.set_b_term_close_all)) {
            AppTheme.dialogBuilder(this)
                .setTitle(getString(R.string.set_b_term_close_all_title))
                .setMessage(getString(R.string.set_b_term_close_all_message))
                .setPositiveButton(getString(R.string.set_b_term_close_all)) { _, _ -> TerminalHub.closeAllSessions { toast(getString(R.string.set_b_term_close_all_toast)) } }
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show().also { AppTheme.styleDialog(it, this) }
        }

        content.addView(sectionTitle(getString(R.string.set_b_term_section_shell)))
        content.addView(muted(getString(R.string.set_b_term_shell_label)))
        add((if (settings.shell.isEmpty()) "✓  " else "     ") + getString(R.string.set_b_syntax_default)) {
            settings.shell = ""
            render()
        }
        add(if (settings.shell.isEmpty()) "     ${getString(R.string.set_b_term_shell_path)}" else "✓  ${settings.shell}") { askShell() }
        content.addView(muted(getString(R.string.set_b_term_new_tab_label)))
        choices(TerminalSettings.NewTab.values().toList(), settings.newTab, { it.label }) { settings.newTab = it }

        content.addView(sectionTitle(getString(R.string.set_b_hub_group_look)))
        numberRow(
            getString(R.string.set_b_term_font_size), settings.fontSize, TerminalSettings.FONT_PRESETS,
            TerminalSettings.FONT_RANGE.first, TerminalSettings.FONT_RANGE.last, { getString(R.string.set_b_term_font_size_sp, it) },
        ) { settings.fontSize = it }
        numberRow(
            getString(R.string.set_b_term_scrollback), settings.scrollback, TerminalSettings.SCROLLBACK_PRESETS,
            TerminalSettings.SCROLLBACK_RANGE.first, TerminalSettings.SCROLLBACK_RANGE.last, { getString(R.string.set_b_term_scrollback_lines, it) },
        ) {
            settings.scrollback = it
            TerminalHub.applyScrollback()
        }
        content.addView(muted(getString(R.string.set_b_term_cursor_label)))
        choices(TerminalSettings.CursorChoice.values().toList(), settings.cursor, { it.label }) { settings.cursor = it }
        switchRow(getString(R.string.set_b_term_cursor_blink), settings.cursorBlink) { settings.cursorBlink = it }
        content.addView(muted(getString(R.string.set_b_term_colors_label)))
        choices(TerminalSettings.Colors.values().toList(), settings.colors, { it.label }) { settings.colors = it }

        content.addView(sectionTitle(getString(R.string.set_b_term_section_input)))
        switchRow(getString(R.string.set_b_term_extra_keys), settings.extraKeys) {
            settings.extraKeys = it
            render()
        }
        add(getString(R.string.set_b_term_keys_in_row)) { askKeys() }
        if (!settings.extraKeys && lockedBecause == null) {
            disableRow(content.getChildAt(content.childCount - 1) as Button, getString(R.string.set_b_term_why_extra_keys))
        }
        add(getString(R.string.set_b_term_order_keys)) { askOrder() }
        if (!settings.extraKeys && lockedBecause == null) {
            disableRow(content.getChildAt(content.childCount - 1) as Button, getString(R.string.set_b_term_why_extra_keys))
        }
        switchRow(getString(R.string.set_b_term_mouse), settings.mouse, note = getString(R.string.set_b_term_mouse_note)) { settings.mouse = it }
        switchRow(getString(R.string.set_b_term_bracketed_paste), settings.bracketedPaste, note = getString(R.string.set_b_term_bracketed_paste_note)) {
            settings.bracketedPaste = it
        }
        switchRow(getString(R.string.set_b_term_haptic), settings.haptic) { settings.haptic = it }
        content.addView(muted(getString(R.string.set_b_term_bell_label)))
        choices(TerminalSettings.Bell.values().toList(), settings.bell, { it.label }) { settings.bell = it }

        content.addView(sectionTitle(getString(R.string.set_b_term_section_panel)))
        numberRow(
            getString(R.string.set_b_term_panel_height), settings.panelHeight, TerminalSettings.PANEL_PRESETS,
            TerminalSettings.PANEL_RANGE.first, TerminalSettings.PANEL_RANGE.last, { getString(R.string.set_b_term_panel_height_pct, it) },
        ) { settings.setPanelDefault(it) }
        switchRow(getString(R.string.set_b_term_panel_reopen), settings.panelReopen, note = getString(R.string.set_b_term_panel_reopen_note)) {
            settings.panelReopen = it
        }

        content.addView(sectionTitle(getString(R.string.set_b_term_section_run)))
        val runs = runStore(this)
        val remembered = runs.count()
        content.addView(
            muted(
                if (remembered == 0) getString(R.string.set_b_term_run_none)
                else resources.getQuantityString(R.plurals.set_b_term_run_remembered, remembered, remembered),
            ),
        )
        if (remembered > 0) {
            add(getString(R.string.set_b_term_forget_runs)) {
                AppTheme.dialogBuilder(this)
                    .setTitle(getString(R.string.set_b_term_forget_runs_title))
                    .setMessage(getString(R.string.set_b_term_forget_runs_message))
                    .setPositiveButton(getString(R.string.set_b_term_forget_button)) { _, _ ->
                        runs.forgetAll()
                        toast(getString(R.string.set_b_term_forget_toast))
                        render()
                    }
                    .setNegativeButton(getString(R.string.common_cancel), null)
                    .show().also { AppTheme.styleDialog(it, this) }
            }
        }

        content.addView(sectionTitle(getString(R.string.set_b_tabs_section_advanced)))
        tweakRows(Tweaks.Group.TERMINAL)

        lockedBecause = null
        defaultsSection(
            question = getString(R.string.set_b_term_reset_question),
            done = getString(R.string.set_b_term_reset_done),
            label = getString(R.string.set_b_term_reset_label),
        ) {
            settings.reset()
            TweakSettings(this).reset(Tweaks.Group.TERMINAL)
            TerminalHub.applyScrollback()
            TerminalHub.applyKeep()
        }
    }

    private fun renderStatus() {
        if (settings.backend == TerminalSettings.Backend.BUILTIN) {
            renderBuiltinStatus()
            return
        }
        content.addView(sectionTitle(getString(R.string.set_b_term_section_termux_status)))
        val s = status
        if (s == null) {
            content.addView(muted(getString(R.string.set_b_term_checking)))
            return
        }
        content.addView(muted(s.version?.let { getString(R.string.set_b_term_termux_installed, it) } ?: getString(R.string.set_b_term_termux_missing)))
        if (s.version == null) add(getString(R.string.set_b_term_download_termux)) { setup.offerDownload() }

        content.addView(muted(if (s.permission) getString(R.string.set_b_term_perm_granted) else getString(R.string.set_b_term_perm_denied)))
        if (s.version != null && !s.permission) add(getString(R.string.set_b_term_grant_perm)) { setup.requestPermission() }

        val failed = s.outcome as? CheckOutcome.Failed
        val external = when {
            s.outcome is CheckOutcome.Ready -> getString(R.string.set_b_term_ext_allowed)
            failed?.problem == TermuxProblem.EXTERNAL_APPS_OFF -> getString(R.string.set_b_term_ext_denied)
            failed != null -> getString(R.string.set_b_term_ext_unknown_why, failed.problem.explanation)
            else -> getString(R.string.set_b_term_ext_unknown)
        }
        content.addView(muted(getString(R.string.set_b_term_ext_label, external)))
        if (failed != null) add(getString(R.string.set_b_term_show_help)) { setup.showHelp(failed) }
        if (s.version != null) add(getString(R.string.set_b_term_open_termux)) { setup.openTermux() }
        content.addView(muted(if (s.running != null) getString(R.string.set_b_term_server_running) else getString(R.string.set_b_term_server_stopped)))
        restartNotice(s)
        add(getString(R.string.set_b_term_check_again)) { check() }

        content.addView(sectionTitle(getString(R.string.set_b_term_section_server)))
        val installed = (s.outcome as? CheckOutcome.Ready)?.let { it.installed ?: getString(R.string.set_b_term_none) } ?: getString(R.string.set_b_term_ext_unknown)
        content.addView(muted(getString(R.string.set_b_term_versions, installed, s.shipped)))
        val error = TerminalHub.lastError
        if (error != null) content.addView(muted(getString(R.string.set_b_term_last_error, error)))
        val doing = busyWith
        if (doing != null) {
            content.addView(muted(doing))
            return
        }
        // Restarting ends the shells of the running server.
        add(getString(R.string.set_b_term_reinstall)) { server(getString(R.string.set_b_term_reinstalling), reinstall = true) }
        add(getString(R.string.set_b_term_update)) { server(getString(R.string.set_b_term_updating), restart = true) }
        add(getString(R.string.set_b_term_start)) { server(getString(R.string.set_b_term_starting)) }
        add(getString(R.string.set_b_term_stop_ends)) {
            busyWith = getString(R.string.set_b_term_stopping)
            render()
            TerminalHub.stopServer {
                busyWith = null
                check()
            }
        }
        add(getString(R.string.set_b_term_restart_ends)) { server(getString(R.string.set_b_term_restarting), restart = true) }
    }

    private fun renderBuiltinStatus() {
        content.addView(sectionTitle(getString(R.string.set_b_term_section_builtin)))
        val alpine = BuiltinEnv.installedRelease(this)
        val arch = BuiltinEnv.alpineArch() ?: getString(R.string.set_b_term_unsupported)
        val wctermOk = BuiltinEnv.wctermBinary(this).isFile
        val running = status?.running != null
        content.addView(muted(alpine?.let { getString(R.string.set_b_term_alpine_installed, arch, it) } ?: getString(R.string.set_b_term_alpine_missing, arch)))
        if (BuiltinEnv.needsUpdate(this)) {
            content.addView(muted(getString(R.string.set_b_term_alpine_old, BuiltinEnv.MINIMUM_SERIES)))
        }
        content.addView(muted(if (wctermOk) getString(R.string.set_b_term_binary_ready) else getString(R.string.set_b_term_binary_missing)))
        content.addView(muted(if (running) getString(R.string.set_b_term_server_running) else getString(R.string.set_b_term_server_stopped)))
        status?.let { restartNotice(it) }
        val error = TerminalHub.lastError
        if (error != null) content.addView(muted(getString(R.string.set_b_term_last_error, error)))
        val doing = busyWith
        if (doing != null) {
            content.addView(DownloadView.of(this, doing, { BuiltinEnv.downloading }))
            return
        }
        add(if (alpine == null) getString(R.string.set_b_term_install_alpine) else getString(R.string.set_b_term_reinstall_alpine)) {
            server(getString(R.string.set_b_term_setting_up_alpine), reinstall = true)
        }
        add(getString(R.string.set_b_term_start)) { server(getString(R.string.set_b_term_starting)) }
        add(getString(R.string.set_b_term_stop_ends)) {
            busyWith = getString(R.string.set_b_term_stopping)
            render()
            TerminalHub.stopServer {
                busyWith = null
                check()
            }
        }
        add(getString(R.string.set_b_term_restart_ends)) { server(getString(R.string.set_b_term_restarting), restart = true) }
    }

    /** An older server is left running while it holds shells, so say that a restart is what updates it. */
    private fun restartNotice(s: Status) {
        val running = s.running ?: return
        if (running != s.shipped) content.addView(muted(getString(R.string.set_b_term_restart_to_update, running, s.shipped)))
    }

    private fun server(doing: String, reinstall: Boolean = false, restart: Boolean = false) {
        busyWith = doing
        render()
        TerminalHub.ensureServer(reinstall, restart) { failed ->
            busyWith = null
            if (isDestroyed) return@ensureServer
            if (failed != null) setup.showHelp(failed)
            check()
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, this.ui(msg), Toast.LENGTH_SHORT).show()

    private fun askShell() {
        val input = EditText(this).apply {
            setText(settings.shell)
            hint = "/data/data/com.termux/files/usr/bin/zsh"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle(getString(R.string.set_b_term_shell_dialog_title)).setView(box)
            .setPositiveButton(getString(R.string.set_b_term_set_button), null).setNegativeButton(getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val path = input.text.toString().trim()
            if (!TerminalSettings.isShell(path)) {
                input.error = getString(R.string.set_b_term_shell_error)
            } else {
                settings.shell = path
                dialog.dismiss()
                render()
            }
        }
    }

    private fun askOrder() {
        val input = android.widget.EditText(this).apply { setText(settings.keys.joinToString(" ")) }
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.set_b_term_order_keys))
            .setMessage(getString(R.string.set_b_term_order_message))
            .setView(input)
            .setPositiveButton(getString(R.string.set_b_term_set_button)) { _, _ ->
                if (!settings.order(input.text.toString())) {
                    Toast.makeText(this, getString(R.string.set_b_term_order_error), Toast.LENGTH_LONG).show()
                }
                render()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun askKeys() {
        val all = TerminalSettings.ALL_KEYS
        val chosen = settings.keys.toMutableSet()
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.set_b_term_keys_in_row))
            .setMultiChoiceItems(all.toTypedArray(), BooleanArray(all.size) { all[it] in chosen }) { _, i, on ->
                if (on) chosen.add(all[i]) else chosen.remove(all[i])
            }
            .setPositiveButton(getString(R.string.common_save)) { _, _ -> settings.keys = all.filter { it in chosen } }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private companion object {
        const val REQ_NOTIFICATIONS = 4101
    }
}
