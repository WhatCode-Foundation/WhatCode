package com.whatcode.settings

import com.whatcode.R
import com.whatcode.ui.SettingsPage

/**
 * The "Multiple cursors" page, opened from Settings > Tools > Code editor: whether several cursors can be used, how many at
 * most, how the next place with the same text is found, and whether a paste with one line for each cursor is split.
 * Each choice is saved at once; the editor screen reads it when it is shown again.
 */
class MultiCursorActivity : SettingsPage("Multiple cursors") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        switchRow(
            getString(R.string.set_a_mc_title), settings.multiCursor,
            note = getString(R.string.set_a_mc_note),
        ) {
            settings.multiCursor = it
            render()
        }

        val on = settings.multiCursor
        content.addView(sectionTitle(getString(R.string.set_a_mc_section_finding)))
        switchRow(
            getString(R.string.set_a_mc_match_case), settings.multiCursorMatchCase, enabled = on, why = getString(R.string.set_a_mc_why),
            note = getString(R.string.set_a_mc_match_case_note),
        ) { settings.multiCursorMatchCase = it }
        switchRow(
            getString(R.string.set_a_mc_whole_word), settings.multiCursorWholeWord, enabled = on, why = getString(R.string.set_a_mc_why),
            note = getString(R.string.set_a_mc_whole_word_note),
        ) { settings.multiCursorWholeWord = it }
        numberRow(
            getString(R.string.set_a_mc_max), settings.multiCursorMax, listOf(50, 200, 500, 1000), EditorSettings.MIN_MULTI_CURSOR_MAX,
            EditorSettings.MAX_MULTI_CURSOR_MAX,
            show = { getString(R.string.set_a_mc_max_fmt, it) },
            note = getString(R.string.set_a_mc_max_note),
            enabled = on, why = getString(R.string.set_a_mc_why),
        ) { settings.multiCursorMax = it }

        content.addView(sectionTitle(getString(R.string.set_a_mc_section_paste)))
        switchRow(
            getString(R.string.set_a_mc_paste_lines), settings.multiCursorPasteLines, enabled = on, why = getString(R.string.set_a_mc_why),
            note = getString(R.string.set_a_mc_paste_lines_note),
        ) { settings.multiCursorPasteLines = it }

        defaultsSection(getString(R.string.set_a_mc_reset_question), getString(R.string.set_a_mc_reset_done)) { settings.resetMultiCursor() }
    }
}
