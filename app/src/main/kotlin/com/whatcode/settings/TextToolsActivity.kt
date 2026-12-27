package com.whatcode.settings

import com.whatcode.R
import com.whatcode.editor.TextTools
import com.whatcode.ui.SettingsPage

/**
 * The "Text tools" page, opened from Settings > Tools > Code editor: whether the text tools can be used, how lines are sorted
 * and compared, and how wide a tab is when the indentation is converted. Each choice is saved at once.
 */
class TextToolsActivity : SettingsPage("Text tools") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        switchRow(
            getString(R.string.set_b_txt_title), settings.textTools,
            note = getString(R.string.set_b_txt_note),
        ) {
            settings.textTools = it
            render()
        }

        val on = settings.textTools
        content.addView(sectionTitle(getString(R.string.set_b_txt_section_sort)))
        switchRow(getString(R.string.set_b_txt_sort_ignore_case), settings.sortIgnoreCase, enabled = on, why = getString(R.string.set_b_txt_why_enable)) { settings.sortIgnoreCase = it }
        switchRow(getString(R.string.set_b_txt_sort_natural), settings.sortNatural, note = getString(R.string.set_b_txt_sort_natural_note), enabled = on, why = getString(R.string.set_b_txt_why_enable)) {
            settings.sortNatural = it
        }

        content.addView(sectionTitle(getString(R.string.set_b_txt_section_dup)))
        switchRow(getString(R.string.set_b_txt_dup_ignore_case), settings.uniqueIgnoreCase, enabled = on, why = getString(R.string.set_b_txt_why_enable)) { settings.uniqueIgnoreCase = it }

        content.addView(sectionTitle(getString(R.string.set_b_txt_section_indent)))
        numberRow(
            getString(R.string.set_b_txt_tab_width), settings.tabWidth, listOf(2, 4, 8), EditorSettings.MIN_TAB_WIDTH, EditorSettings.MAX_TAB_WIDTH,
            show = { resources.getQuantityString(R.plurals.set_b_txt_columns, it, it) },
            note = getString(R.string.set_b_txt_tab_width_note),
            enabled = on, why = getString(R.string.set_b_txt_why_enable),
        ) { settings.tabWidth = it }

        content.addView(sectionTitle(getString(R.string.set_b_txt_section_json)))
        numberRow(
            getString(R.string.set_b_txt_json_indent), settings.jsonIndent, listOf(0, 2, 4, 8), 0, TextTools.MAX_JSON_INDENT,
            show = { if (it == 0) getString(R.string.set_b_txt_a_tab) else resources.getQuantityString(R.plurals.set_b_txt_spaces, it, it) },
            note = getString(R.string.set_b_txt_json_indent_note),
            enabled = on, why = getString(R.string.set_b_txt_why_enable),
        ) { settings.jsonIndent = it }

        defaultsSection(getString(R.string.set_b_txt_reset_question), getString(R.string.set_b_txt_reset_done)) { settings.resetTextTools() }
    }
}
