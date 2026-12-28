package com.whatcode.settings

import com.whatcode.ui.ui
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.editor.Family
import com.whatcode.editor.Highlighter
import com.whatcode.lsp.InstallState
import com.whatcode.lsp.LspCatalog
import com.whatcode.lsp.LspInstalls
import com.whatcode.lsp.LspManager
import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.LspUiSettings
import com.whatcode.lsp.lspStore
import com.whatcode.terminal.TerminalHub
import com.whatcode.lsp.LspSettings
import com.whatcode.lsp.lspSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import com.whatcode.ui.ThemedPopup

/**
 * The "Language servers" page, opened from Settings > Tools. It is long, so it is in parts that open and close: the
 * servers the app runs itself, what is drawn for errors and warnings, the card that a tap opens, suggestions, editing,
 * the limits on running servers, and the addresses of remote servers. The editor reads the choices when it comes back.
 */
class LspActivity : SettingsPage("Language servers") {

    enum class Part(val title: String) {
        SERVERS("Servers on this phone"),
        PROBLEMS("Errors and warnings"),
        POPUP("Tap popup"),
        SUGGEST("Suggestions and signatures"),
        EDITING("Editing"),
        RUNNING("Running"),
        REMOTE("Remote servers"), ADVANCED("Advanced"),
    }

    private val settings by lazy { lspSettings(this) }
    private val look by lazy { LspUiSettings(lspStore(this)) }
    private val ui = Handler(Looper.getMainLooper())
    private val manager by lazy { LspManager({ settings }, { ui.post(it) }) }
    private val opened = HashSet<Part>().apply { add(Part.SERVERS) }

    /** Another page can ask for one part to be the open one. A restored page keeps what was open. */
    override fun onPrepare() {
        val asked = Part.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_PART) } ?: return
        opened.clear()
        opened.add(asked)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArray(OPENED, opened.map { it.name }.toTypedArray())
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        val names = savedInstanceState.getStringArray(OPENED) ?: return
        opened.clear()
        opened.addAll(Part.values().filter { it.name in names })
    }

    override fun onDestroy() {
        super.onDestroy()
        manager.shutdown()
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(muted(getString(R.string.set_a_lsp_intro)))
        part(Part.SERVERS) { serversOnThisPhone() }
        part(Part.PROBLEMS) { problemChoices() }
        part(Part.POPUP) { popupChoices() }
        part(Part.SUGGEST) { suggestionChoices() }
        part(Part.EDITING) { editingChoices() }
        part(Part.RUNNING) { runningChoices() }
        part(Part.REMOTE) { remoteServers() }
        part(Part.ADVANCED) { tweakRows(Tweaks.Group.LSP) }
        defaultsSection(
            getString(R.string.set_a_lsp_reset_question),
            getString(R.string.set_a_lsp_reset_done),
        ) {
            look.reset()
            TweakSettings(this).reset(Tweaks.Group.LSP)
            val store = lspStore(this)
            for (key in listOf(LspServerSettings.MAX, LspServerSettings.IDLE, LspServerSettings.LAZY, LspServerSettings.LOOSE)) {
                store.put(key, null)
            }
        }
    }

    private fun partTitle(part: Part): String = getString(
        when (part) {
            Part.SERVERS -> R.string.set_a_lsp_part_servers
            Part.PROBLEMS -> R.string.set_a_lsp_part_problems
            Part.POPUP -> R.string.set_a_lsp_part_popup
            Part.SUGGEST -> R.string.set_a_lsp_part_suggest
            Part.EDITING -> R.string.set_a_lsp_part_editing
            Part.RUNNING -> R.string.set_a_lsp_part_running
            Part.REMOTE -> R.string.set_a_lsp_part_remote
            Part.ADVANCED -> R.string.set_a_lsp_part_advanced
        }
    )

    /** A heading that opens and closes the rows [body] adds under it. */
    private fun part(part: Part, body: () -> Unit) {
        val open = part in opened
        val head = wide((if (open) "\u25BE  " else "\u25B8  ") + partTitle(part)) {
            cancelReset()
            if (!opened.remove(part)) opened.add(part)
            render()
        }
        head.setTextColor(colorAccent)
        head.background = AppTheme.pressable(this, palette.surface, palette.ripple, 12f, palette.outline)
        content.addView(
            head,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { setMargins(0, dp(10), 0, dp(4)) },
        )
        if (open) body()
    }

    private fun flagRow(
        label: String, on: Boolean, note: String? = null, enabled: Boolean = true,
        why: String? = null, set: (Boolean) -> Unit,
    ) {
        switchRow(label, on, note, enabled, why) {
            set(it)
            // Some rows are dimmed by others, so the page is drawn again.
            ui.post { render() }
        }
    }

    /** A row that shows the chosen one of a short list, which a tap opens. */
    private fun <E : LspUiSettings.Keyed> pickRow(
        label: String, all: Array<E>, chosen: E, note: String? = null, off: String? = null,
        pick: (E) -> Unit,
    ) {
        val row = wide("$label\n${this@LspActivity.ui(chosen.label)}  \u25BE") {}
        row.textSize = 14f
        row.setOnClickListener {
            cancelReset()
            val popup = ThemedPopup(this, row)
            all.forEachIndexed { i, v -> popup.menu.add(0, i, i, this@LspActivity.ui(v.label)).apply { isCheckable = true; isChecked = v == chosen } }
            popup.setOnMenuItemClickListener { item ->
                pick(all[item.itemId])
                render()
                true
            }
            popup.show()
        }
        row.background = AppTheme.pressable(this, palette.surface, palette.ripple, 12f, palette.outline)
        if (off != null) disableRow(row, off)
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(62)).apply { setMargins(0, dp(4), 0, dp(4)) })
        if (note != null) content.addView(muted(note))
    }

    private fun problemChoices() {
        pickRow(getString(R.string.set_a_lsp_underline), LspUiSettings.Shown.values(), look.shown) { look.shown = it }
        pickRow(getString(R.string.set_a_lsp_inline_words), LspUiSettings.Inline.values(), look.inline) { look.inline = it }
        flagRow(getString(R.string.set_a_lsp_edge_marks), look.edgeMarks) { look.edgeMarks = it }
        flagRow(getString(R.string.set_a_lsp_easy_taps), look.easyTaps, getString(R.string.set_a_lsp_easy_taps_note)) { look.easyTaps = it }
        flagRow(getString(R.string.set_a_lsp_fade_unused), look.fadeUnused) { look.fadeUnused = it }
        flagRow(getString(R.string.set_a_lsp_strike_deprecated), look.strikeDeprecated) { look.strikeDeprecated = it }
        flagRow(getString(R.string.set_a_lsp_status_chip), look.statusChip) { look.statusChip = it }
        flagRow(
            getString(R.string.set_a_lsp_chip_hints), look.chipHints, getString(R.string.set_a_lsp_chip_hints_note),
            enabled = look.statusChip, why = getString(R.string.set_a_lsp_chip_hints_why),
        ) { look.chipHints = it }
    }

    private fun popupChoices() {
        pickRow(getString(R.string.set_a_lsp_what_opens), LspUiSettings.Tap.values(), look.tap) { look.tap = it }
        flagRow(getString(R.string.set_a_lsp_popup_expanded), look.popupExpanded, getString(R.string.set_a_lsp_popup_expanded_note)) { look.popupExpanded = it }
        numberRow(
            getString(R.string.set_a_lsp_popup_lines), look.popupLines, LspUiSettings.POPUP_LINES_PRESETS,
            LspUiSettings.POPUP_LINES_RANGE.first, LspUiSettings.POPUP_LINES_RANGE.last,
            enabled = !look.popupExpanded, why = getString(R.string.set_a_lsp_popup_lines_why),
        ) { look.popupLines = it }
        numberRow(
            getString(R.string.set_a_lsp_popup_height), look.popupHeight, LspUiSettings.POPUP_HEIGHT_PRESETS,
            LspUiSettings.POPUP_HEIGHT_RANGE.first, LspUiSettings.POPUP_HEIGHT_RANGE.last, show = { getString(R.string.set_a_lsp_popup_height_fmt, it) },
        ) { look.popupHeight = it }
        numberRow(
            getString(R.string.set_a_lsp_popup_seconds), look.popupSeconds, LspUiSettings.POPUP_SECONDS_PRESETS,
            LspUiSettings.POPUP_SECONDS_RANGE.first, LspUiSettings.POPUP_SECONDS_RANGE.last,
            show = { if (it == 0) getString(R.string.set_a_lsp_never) else getString(R.string.set_a_lsp_after_seconds, it) },
        ) { look.popupSeconds = it }
        flagRow(getString(R.string.set_a_lsp_popup_actions), look.popupActions, getString(R.string.set_a_lsp_popup_actions_note)) { look.popupActions = it }
        flagRow(getString(R.string.set_a_lsp_offer_fixes), look.fixesInPopup, enabled = look.popupActions, why = getString(R.string.set_a_lsp_offer_fixes_why)) { look.fixesInPopup = it }
        flagRow(getString(R.string.set_a_lsp_styled_text), look.markdown, getString(R.string.set_a_lsp_styled_text_note)) { look.markdown = it }
        numberRow(
            getString(R.string.set_a_lsp_hover_delay), look.hoverDelay, LspUiSettings.HOVER_DELAY_PRESETS,
            LspUiSettings.HOVER_DELAY_RANGE.first, LspUiSettings.HOVER_DELAY_RANGE.last,
            show = { if (it == 0) getString(R.string.set_a_lsp_off) else getString(R.string.set_a_fmt_ms, it) }, note = getString(R.string.set_a_lsp_hover_delay_note),
        ) { look.hoverDelay = it }
    }

    private fun suggestionChoices() {
        content.addView(muted(getString(R.string.set_a_lsp_suggest_note)))
        content.addView(
            wide(getString(R.string.set_a_lsp_word_suggestions_link)) { startActivity(Intent(this, CompletionActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
        flagRow(getString(R.string.set_a_lsp_completion_details), look.completionDetails) { look.completionDetails = it }
        flagRow(getString(R.string.set_a_lsp_completion_kinds), look.completionKinds, getString(R.string.set_a_lsp_completion_kinds_note)) { look.completionKinds = it }
        flagRow(getString(R.string.set_a_lsp_completion_imports), look.completionImports) { look.completionImports = it }
        flagRow(getString(R.string.set_a_lsp_completion_fuzzy), look.completionFuzzy, getString(R.string.set_a_lsp_completion_fuzzy_note)) { look.completionFuzzy = it }
        numberRow(
            getString(R.string.set_a_lsp_completion_max), look.completionMax, LspUiSettings.COMPLETION_MAX_PRESETS,
            LspUiSettings.COMPLETION_MAX_RANGE.first, LspUiSettings.COMPLETION_MAX_RANGE.last,
        ) { look.completionMax = it }
        numberRow(
            getString(R.string.set_a_lsp_completion_rows), look.completionRows, LspUiSettings.COMPLETION_ROWS_PRESETS,
            LspUiSettings.COMPLETION_ROWS_RANGE.first, LspUiSettings.COMPLETION_ROWS_RANGE.last,
        ) { look.completionRows = it }
        flagRow(getString(R.string.set_a_lsp_signature), look.signature, getString(R.string.set_a_lsp_signature_note)) { look.signature = it }
        flagRow(getString(R.string.set_a_lsp_signature_follows), look.signatureFollows, enabled = look.signature, why = getString(R.string.set_a_lsp_signature_follows_why)) { look.signatureFollows = it }
    }

    private fun editingChoices() {
        flagRow(getString(R.string.set_a_lsp_format_on_save), look.formatOnSave, getString(R.string.set_a_lsp_format_on_save_note)) { look.formatOnSave = it }
        flagRow(getString(R.string.set_a_lsp_highlight_uses), look.highlightUses, getString(R.string.set_a_lsp_highlight_uses_note)) { look.highlightUses = it }
        flagRow(
            getString(R.string.set_a_lsp_semantic_colors), look.semanticColors,
            getString(R.string.set_a_lsp_semantic_colors_note),
        ) { look.semanticColors = it }
        numberRow(
            getString(R.string.set_a_lsp_semantic_max), look.semanticMax, LspUiSettings.SEMANTIC_MAX_PRESETS,
            LspUiSettings.SEMANTIC_MAX_RANGE.first, LspUiSettings.SEMANTIC_MAX_RANGE.last,
            show = { getString(R.string.set_a_fmt_k_chars, it / 1000) }, enabled = look.semanticColors, why = getString(R.string.set_a_lsp_semantic_max_why),
            note = getString(R.string.set_a_lsp_semantic_max_note),
        ) { look.semanticMax = it }
        flagRow(
            getString(R.string.set_a_lsp_inlay_hints), look.inlayHints,
            getString(R.string.set_a_lsp_inlay_hints_note),
        ) { look.inlayHints = it }
        pickRow(getString(R.string.set_a_lsp_inlay_kinds), LspUiSettings.InlayKinds.values(), look.inlayKinds,
            off = getString(R.string.set_a_lsp_inlay_why).takeUnless { look.inlayHints },
        ) { look.inlayKinds = it }
        flagRow(
            getString(R.string.set_a_lsp_inlay_hide_typing), look.inlayHideTyping,
            getString(R.string.set_a_lsp_inlay_hide_typing_note),
            enabled = look.inlayHints || look.codeLens, why = getString(R.string.set_a_lsp_inlay_hide_typing_why),
        ) { look.inlayHideTyping = it }
        numberRow(
            getString(R.string.set_a_lsp_inlay_max), look.inlayMax, LspUiSettings.INLAY_MAX_PRESETS,
            LspUiSettings.INLAY_MAX_RANGE.first, LspUiSettings.INLAY_MAX_RANGE.last,
            show = { getString(R.string.set_a_fmt_k_chars, it / 1000) }, enabled = look.inlayHints, why = getString(R.string.set_a_lsp_inlay_why),
            note = getString(R.string.set_a_lsp_inlay_max_note),
        ) { look.inlayMax = it }
        flagRow(
            getString(R.string.set_a_lsp_code_lens), look.codeLens,
            getString(R.string.set_a_lsp_code_lens_note),
        ) { look.codeLens = it }
        pickRow(getString(R.string.set_a_lsp_lens_kinds), LspUiSettings.LensKinds.values(), look.lensKinds,
            off = getString(R.string.set_a_lsp_lens_why).takeUnless { look.codeLens },
        ) { look.lensKinds = it }
        numberRow(
            getString(R.string.set_a_lsp_lens_max), look.lensMax, LspUiSettings.LENS_MAX_PRESETS,
            LspUiSettings.LENS_MAX_RANGE.first, LspUiSettings.LENS_MAX_RANGE.last,
            show = { getString(R.string.set_a_fmt_k_chars, it / 1000) }, enabled = look.codeLens, why = getString(R.string.set_a_lsp_lens_why),
            note = getString(R.string.set_a_lsp_lens_max_note),
        ) { look.lensMax = it }
        pickRow(
            getString(R.string.set_a_lsp_symbol_kinds), LspUiSettings.SymbolKinds.values(), look.symbolKinds,
            getString(R.string.set_a_lsp_symbol_kinds_note),
        ) { look.symbolKinds = it }
        numberRow(
            getString(R.string.set_a_lsp_symbol_max), look.symbolMax, LspUiSettings.SYMBOL_MAX_PRESETS,
            LspUiSettings.SYMBOL_MAX_RANGE.first, LspUiSettings.SYMBOL_MAX_RANGE.last,
            note = getString(R.string.set_a_lsp_symbol_max_note),
        ) { look.symbolMax = it }
        flagRow(
            getString(R.string.set_a_lsp_hierarchy), look.hierarchy,
            getString(R.string.set_a_lsp_hierarchy_note),
        ) { look.hierarchy = it }
        numberRow(
            getString(R.string.set_a_lsp_hierarchy_depth), look.hierarchyDepth, LspUiSettings.HIERARCHY_DEPTH_PRESETS,
            LspUiSettings.HIERARCHY_DEPTH_RANGE.first, LspUiSettings.HIERARCHY_DEPTH_RANGE.last,
            show = { getString(R.string.set_a_lsp_hierarchy_depth_fmt, it) }, enabled = look.hierarchy, why = getString(R.string.set_a_lsp_hierarchy_why),
            note = getString(R.string.set_a_lsp_hierarchy_depth_note),
        ) { look.hierarchyDepth = it }
        numberRow(
            getString(R.string.set_a_lsp_hierarchy_max), look.hierarchyMax, LspUiSettings.HIERARCHY_MAX_PRESETS,
            LspUiSettings.HIERARCHY_MAX_RANGE.first, LspUiSettings.HIERARCHY_MAX_RANGE.last,
            enabled = look.hierarchy, why = getString(R.string.set_a_lsp_hierarchy_why),
            note = getString(R.string.set_a_lsp_hierarchy_max_note),
        ) { look.hierarchyMax = it }
        flagRow(
            getString(R.string.set_a_lsp_selection_ranges), look.selectionRanges,
            getString(R.string.set_a_lsp_selection_ranges_note),
        ) { look.selectionRanges = it }
        flagRow(
            getString(R.string.set_a_lsp_folding_ranges), look.foldingRanges,
            getString(R.string.set_a_lsp_folding_ranges_note),
        ) { look.foldingRanges = it }
        flagRow(
            getString(R.string.set_a_lsp_doc_links), look.documentLinks,
            getString(R.string.set_a_lsp_doc_links_note),
        ) { look.documentLinks = it }
        flagRow(
            getString(R.string.set_a_lsp_links_marked), look.linksMarked, getString(R.string.set_a_lsp_links_marked_note),
            enabled = look.documentLinks, why = getString(R.string.set_a_lsp_links_why),
        ) { look.linksMarked = it }
        flagRow(
            getString(R.string.set_a_lsp_breadcrumbs), look.breadcrumbs,
            getString(R.string.set_a_lsp_breadcrumbs_note),
        ) { look.breadcrumbs = it }
    }

    private fun runningChoices() {
        val choices = LspServerSettings(lspStore(this))
        flagRow(
            getString(R.string.set_a_lsp_loose_files), choices.looseFiles,
            getString(R.string.set_a_lsp_loose_files_note),
        ) { choices.looseFiles = it }
        numberRow(
            getString(R.string.set_a_lsp_max_running), choices.maxRunning, LspServerSettings.MAX_PRESETS,
            LspServerSettings.MAX_RANGE.first, LspServerSettings.MAX_RANGE.last,
        ) { choices.maxRunning = it }
        numberRow(
            getString(R.string.set_a_lsp_idle_seconds), choices.idleSeconds, LspServerSettings.IDLE_PRESETS + LspServerSettings.NEVER,
            LspServerSettings.IDLE_RANGE.first, LspServerSettings.IDLE_RANGE.last,
            show = { if (it == LspServerSettings.NEVER) getString(R.string.set_a_lsp_never) else getString(R.string.set_a_fmt_seconds, it) },
        ) { choices.idleSeconds = it }
        flagRow(getString(R.string.set_a_lsp_only_when_needed), choices.onlyWhenNeeded, getString(R.string.set_a_lsp_only_when_needed_note)) {
            choices.onlyWhenNeeded = it
        }
    }

    /** The servers the app can install and start itself, each with a page of its own. */
    private fun serversOnThisPhone() {
        TerminalHub.init(this)
        val choices = LspServerSettings(lspStore(this))
        flagRow(
            getString(R.string.set_a_lsp_offer_setup), look.offerSetup,
            getString(R.string.set_a_lsp_offer_setup_note),
        ) { look.offerSetup = it }
        content.addView(muted(getString(R.string.set_a_lsp_servers_note)))
        val backend = TerminalHub.settings.backend
        for (def in LspCatalog.all) {
            val state = if (def.external) {
                getString(if (choices.enabled(def.id, def.defaultEnabled)) R.string.set_a_lsp_state_plugin else R.string.set_a_lsp_state_plugin_off)
            } else when (LspInstalls.state(this, def.id)) {
                InstallState.State.NOT_INSTALLED -> getString(R.string.set_a_not_installed)
                InstallState.State.INSTALLING -> getString(R.string.set_a_installing)
                InstallState.State.INSTALLED -> getString(if (choices.enabled(def.id, def.defaultEnabled)) R.string.set_a_lsp_state_installed_on else R.string.set_a_lsp_state_installed_off)
                InstallState.State.UPDATE_AVAILABLE -> getString(R.string.set_a_update_available)
            }
            val source = if (def.external) getString(R.string.set_a_lsp_source_started_with, def.launch.first()) else def.sourcesFor(backend).firstOrNull()?.kind?.name?.lowercase()?.replace('_', ' ') ?: getString(R.string.set_a_lsp_source_not_available)
            val row = wide(getString(R.string.set_a_lsp_server_row_fmt, def.spec.name, state, def.spec.languages.joinToString(), source)) {
                startActivity(Intent(this, LspServerActivity::class.java).putExtra(LspServerActivity.EXTRA_ID, def.id))
            }
            row.textSize = 13f
            content.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(62)).apply { setMargins(0, dp(4), 0, dp(4)) },
            )
        }
    }

    private fun remoteServers() {
        content.addView(
            wide(getString(R.string.set_a_lsp_ssh_link)) { startActivity(Intent(this, RemoteServersActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(8)) },
        )
        content.addView(muted(getString(R.string.set_a_lsp_remote_note1)))
        content.addView(muted(getString(R.string.set_a_lsp_remote_note2)).apply { setPadding(0, dp(8), 0, 0) })
        for (lang in Highlighter.languages) {
            if (lang.family == Family.PLAIN) continue
            content.addView(languageCard(lang.name))
        }
    }

    private fun languageCard(language: String): View {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (settings.enabled(language)) View.VISIBLE else View.GONE
        }
        val status = muted("").apply { setPadding(dp(4), dp(2), 0, dp(6)) }

        card.addView(
            toggle(language, settings.enabled(language)) { on ->
                settings.setEnabled(language, on)
                details.visibility = if (on) View.VISIBLE else View.GONE
                if (on && settings.addressText(language).isEmpty()) askAddress(language, details, status)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(4)) },
        )

        val addressRow = wide(addressLabel(language)) {}
        addressRow.setOnClickListener { askAddress(language, details, status) }
        addressRow.tag = "address"
        details.addView(addressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(dp(8), 0, 0, dp(4)) })
        details.addView(
            wide(getString(R.string.set_a_lsp_test_connection)) { test(language, status) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(dp(8), 0, 0, dp(4)) },
        )
        details.addView(status)
        card.addView(details)
        return card
    }

    private fun addressLabel(language: String): String {
        val text = settings.addressText(language)
        return getString(R.string.set_a_lsp_address_label, text.ifEmpty { getString(R.string.set_a_not_set) })
    }

    private fun refreshAddress(language: String, details: LinearLayout) {
        (details.findViewWithTag<View>("address") as? TextView)?.text = addressLabel(language)
    }

    private fun askAddress(language: String, details: LinearLayout, status: TextView) {
        val input = EditText(this).apply {
            setText(settings.addressText(language))
            hint = "192.168.1.20:2087"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle(getString(R.string.set_a_lsp_server_dialog_title, language)).setView(box)
            .setPositiveButton(R.string.set_a_set, null).setNegativeButton(R.string.common_cancel, null).setNeutralButton(R.string.set_a_clear, null).show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (settings.setAddress(language, input.text.toString())) {
                status.text = ""
                refreshAddress(language, details)
                dialog.dismiss()
            } else {
                input.error = getString(R.string.set_a_lsp_address_invalid)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            settings.setAddress(language, "")
            status.text = ""
            refreshAddress(language, details)
            dialog.dismiss()
        }
    }

    companion object {
        /** The name of the [Part] to open. */
        const val EXTRA_PART = "part"
        private const val OPENED = "opened"
    }

    private fun test(language: String, status: TextView) {
        val address = LspSettings.parse(settings.addressText(language))
        if (address == null) {
            status.setTextColor(colorAccent)
            status.text = getString(R.string.set_a_lsp_set_address_first)
            return
        }
        status.setTextColor(colorMuted)
        status.text = getString(R.string.set_a_lsp_connecting, address)
        manager.probe(address) { summary, problem ->
            if (isFinishing || isDestroyed) return@probe
            if (summary != null) {
                status.setTextColor(colorText)
                status.text = getString(R.string.set_a_lsp_connected, summary)
            } else {
                status.setTextColor(colorAccent)
                status.text = problem ?: getString(R.string.set_a_lsp_connect_failed)
            }
        }
    }
}
