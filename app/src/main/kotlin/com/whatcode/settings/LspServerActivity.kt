package com.whatcode.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import com.whatcode.R
import com.whatcode.lsp.InstallOp
import com.whatcode.lsp.InstallState
import com.whatcode.lsp.LspCatalog
import com.whatcode.lsp.LspInstaller
import com.whatcode.lsp.LspInstalls
import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.ServerDef
import com.whatcode.lsp.lspStore
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The page of one language server, opened from Settings > Tools > Language servers: whether it may run, how long it may
 * take to start, installing it with a progress bar, its initialization options and its features.
 */
class LspServerActivity : SettingsPage("Language server") {

    private val settings by lazy { LspServerSettings(lspStore(this)) }
    private var def: ServerDef? = null
    private var shown = ""
    private val changed: () -> Unit = { if (!isDestroyed && describe() != shown) render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        TerminalHub.init(this)
        def = LspCatalog.byId(intent.getStringExtra(EXTRA_ID).orEmpty())
        super.onCreate(savedInstanceState)
        if (def == null) finish()
    }

    override fun onStart() {
        super.onStart()
        LspInstalls.listen(changed)
        if (def != null) render()
    }

    override fun onStop() {
        super.onStop()
        LspInstalls.forget(changed)
    }

    /** What the installation part shows, so the page is only drawn again when that changes. */
    private fun describe(): String {
        val d = def ?: return ""
        val job = LspInstalls.jobFor(this, d.id)
        return "${LspInstalls.state(this, d.id)} ${job?.id} ${job?.phase} ${job?.stage} ${job?.fraction?.let { (it * 100).toInt() }}"
    }

    override fun render() {
        val d = def ?: return
        shown = describe()
        content.removeAllViews()
        content.addView(sectionTitle(d.spec.name.uppercase()))
        content.addView(muted(getString(R.string.set_a_lsps_languages_fmt, d.description, d.spec.languages.joinToString())))
        switchRow(getString(R.string.set_a_lsps_enabled), settings.enabled(d.id, d.defaultEnabled), getString(R.string.set_a_lsps_enabled_note)) {
            settings.setEnabled(d.id, it)
            render()
        }
        val off = getString(R.string.set_a_lsps_enabled_why).takeUnless { settings.enabled(d.id, d.defaultEnabled) }
        lockedBecause = off
        numberRow(
            getString(R.string.set_a_lsps_startup_timeout), settings.startTimeoutSeconds(d.id), LspServerSettings.TIMEOUT_PRESETS,
            LspServerSettings.TIMEOUT_RANGE.first, LspServerSettings.TIMEOUT_RANGE.last, show = { getString(R.string.set_a_fmt_seconds, it) },
        ) { settings.setStartTimeoutSeconds(d.id, it) }

        lockedBecause = null
        installation(d)
        lockedBecause = off

        content.addView(sectionTitle(getString(R.string.set_a_lsps_section_init)))
        val options = settings.initOptions(d.id)
        content.addView(muted(options.ifEmpty { getString(R.string.set_a_lsps_none) }).apply { setTextIsSelectable(true) })
        add(wide(getString(R.string.set_a_lsps_edit_options)) { editOptions(d) }.also { if (off != null) disableRow(it, off) })

        content.addView(sectionTitle(getString(R.string.set_a_lsps_section_features)))
        for (f in listOf(
            LspServerSettings.Feature.HOVER, LspServerSettings.Feature.COMPLETION, LspServerSettings.Feature.SIGNATURE,
            LspServerSettings.Feature.DIAGNOSTICS, LspServerSettings.Feature.CODE_ACTIONS,
            LspServerSettings.Feature.NAVIGATION, LspServerSettings.Feature.FORMATTING,
            LspServerSettings.Feature.SEMANTIC_TOKENS, LspServerSettings.Feature.INLAY_HINTS,
            LspServerSettings.Feature.CODE_LENS, LspServerSettings.Feature.HIERARCHY, LspServerSettings.Feature.SELECTION_RANGES,
            LspServerSettings.Feature.FOLDING, LspServerSettings.Feature.LINKS,
        )) {
            switchRow(f.label, settings.feature(d.id, f)) { settings.setFeature(d.id, f, it) }
        }

        lockedBecause = null
        defaultsSection(
            question = getString(R.string.set_a_lsps_reset_question, d.spec.name),
            done = getString(R.string.set_a_lsps_reset_done, d.spec.name),
        ) { settings.reset(d.id) }
    }

    private fun add(view: android.view.View) = content.addView(
        view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun installation(d: ServerDef) {
        content.addView(sectionTitle(getString(R.string.set_a_lsps_section_install)))
        if (d.external) {
            content.addView(muted(getString(R.string.set_a_lsps_plugin_note, d.launch.joinToString(" "))).apply { setTextIsSelectable(true) })
            return
        }
        val backend = TerminalHub.settings.backend
        val source = d.sourcesFor(backend).firstOrNull()
        if (source == null) {
            content.addView(muted(getString(R.string.set_a_lsps_not_available)))
            return
        }
        val where = getString(if (backend == TerminalSettings.Backend.TERMUX) R.string.set_a_lsps_where_termux else R.string.set_a_lsps_where_linux)
        content.addView(muted(getString(R.string.set_a_lsps_source_fmt, where, source.kind.name.lowercase().replace('_', ' '), source.packages.joinToString())))
        if (!source.verified) content.addView(muted(getString(R.string.set_a_lsps_unverified, source.note)))
        if (!com.whatcode.tools.Tools.on(com.whatcode.tools.Tool.TERMINAL)) {
            content.addView(muted(getString(R.string.tools_needs_terminal)))
            add(wide(getString(R.string.tool_turn_on)) { com.whatcode.tools.Tools.ask(this, com.whatcode.tools.Tool.TERMINAL) { render() } })
            return
        }
        if (!TerminalHub.settings.enabled) {
            content.addView(muted(getString(R.string.set_a_lsps_env_off)))
            add(wide(getString(R.string.set_a_terminal_settings)) { startActivity(android.content.Intent(this, TerminalActivity::class.java)) })
            return
        }
        val job = LspInstalls.jobFor(this, d.id)
        if (job != null && !job.finished) {
            content.addView(muted(job.stage))
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                val fraction = job.fraction
                isIndeterminate = fraction == null
                max = 100
                if (fraction != null) progress = (fraction * 100).toInt()
                progressTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                indeterminateTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                minimumHeight = dp(8)
                setPadding(0, 0, 0, 0)
                foregroundGravity = Gravity.CENTER
            }
            content.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16)))
            add(wide(getString(R.string.common_cancel)) { LspInstalls.cancel(this, job) })
            return
        }
        val state = LspInstalls.state(this, d.id)
        content.addView(
            muted(
                getString(
                    when (state) {
                        InstallState.State.NOT_INSTALLED -> R.string.set_a_not_installed
                        InstallState.State.INSTALLING -> R.string.set_a_installing
                        InstallState.State.INSTALLED -> R.string.set_a_installed
                        InstallState.State.UPDATE_AVAILABLE -> R.string.set_a_update_available
                    },
                ),
            ),
        )
        if (job?.phase == LspInstaller.Phase.FAILED) {
            content.addView(muted(job.error ?: getString(R.string.set_a_lsps_failed)))
            add(wide(getString(R.string.set_a_lsps_copy_log)) { copy(job.logText()) })
        } else if (job?.phase == LspInstaller.Phase.SUCCEEDED && job.op != InstallOp.CHECK) {
            content.addView(muted(getString(R.string.set_a_done)))
        }
        if (state == InstallState.State.NOT_INSTALLED) {
            add(wide(getString(R.string.set_a_install)) { LspInstalls.enqueue(this, d, InstallOp.INSTALL) })
        } else {
            if (state == InstallState.State.UPDATE_AVAILABLE) add(wide(getString(R.string.set_a_lsps_update)) { LspInstalls.enqueue(this, d, InstallOp.UPDATE) })
            else add(wide(getString(R.string.set_a_lsps_check_update)) { LspInstalls.enqueue(this, d, InstallOp.CHECK) })
            add(wide(getString(R.string.set_a_uninstall)) { LspInstalls.enqueue(this, d, InstallOp.UNINSTALL) })
        }
    }

    private fun copy(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.set_a_lsps_clip_label), text))
        Toast.makeText(this, getString(R.string.common_copied), Toast.LENGTH_SHORT).show()
    }

    private fun editOptions(d: ServerDef) {
        val input = EditText(this).apply {
            setText(settings.initOptions(d.id))
            hint = "{ }"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle(R.string.set_a_lsps_init_title).setView(box)
            .setPositiveButton(R.string.set_a_set, null).setNegativeButton(R.string.common_cancel, null).show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (settings.setInitOptions(d.id, input.text.toString())) {
                dialog.dismiss()
                render()
            } else {
                input.error = getString(R.string.set_a_lsps_init_invalid)
            }
        }
    }

    companion object {
        const val EXTRA_ID = "server"
    }
}
