package com.whatcode.settings

import android.app.AlertDialog
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Editor advanced: limits and lists that rarely need a change. */
class AdvancedEditorActivity : SettingsPage("Editor advanced") {

    private val settings by lazy { TuningSettings(this) }

    override fun render() {
        content.removeAllViews()
        val now = settings.read()

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_undo)))
        number(getString(R.string.set_a_adv_join_edits), TuningSettings.MERGE_MS, now.mergeMs, listOf(0, 500, 1000, 2000)) { getString(R.string.set_a_fmt_ms, it) }
        number(getString(R.string.set_a_adv_undo_steps), TuningSettings.UNDO_STEPS, now.undoSteps, listOf(200, 1000, 5000)) { getString(R.string.set_a_fmt_number, it) }
        number(getString(R.string.set_a_adv_undo_memory), TuningSettings.UNDO_CHARS, now.undoChars, listOf(1_000_000, 4_000_000, 16_000_000)) { getString(R.string.set_a_fmt_chars, it) }

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_pairs)))
        content.addView(muted(getString(R.string.set_a_adv_pairs_note)))
        pair(getString(R.string.set_a_adv_close_paren), '(', now.pairs)
        pair(getString(R.string.set_a_adv_close_bracket), '[', now.pairs)
        pair(getString(R.string.set_a_adv_close_brace), '{', now.pairs)
        pair(getString(R.string.set_a_adv_close_double_quote), '"', now.pairs)
        pair(getString(R.string.set_a_adv_close_single_quote), '\'', now.pairs)
        pair(getString(R.string.set_a_adv_close_backtick), '`', now.pairs)
        textRow(getString(R.string.set_a_adv_open_pair_before), TuningSettings.BEFORE_PAIR, now.beforePair,
            getString(R.string.set_a_adv_open_pair_before_note))

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_indent)))
        textRow(getString(R.string.set_a_adv_colon_langs), TuningSettings.COLON_LANGUAGES, now.colonLanguages.joinToString(", "),
            getString(R.string.set_a_adv_colon_langs_note))
        textRow(getString(R.string.set_a_adv_tab_langs), TuningSettings.TAB_LANGUAGES, now.tabLanguages.joinToString(", "),
            getString(R.string.set_a_adv_tab_langs_note))
        number(getString(R.string.set_a_adv_quote_search_len), TuningSettings.LINE_SCAN, now.lineScan, listOf(1000, 5000, 20_000)) { getString(R.string.set_a_fmt_chars, it) }
        number(getString(R.string.set_a_adv_indent_search_len), TuningSettings.INDENT_SCAN, now.indentScan, listOf(50_000, 200_000, 1_000_000)) { getString(R.string.set_a_fmt_chars, it) }

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_bracket)))
        number(getString(R.string.set_a_adv_bracket_search_dist), TuningSettings.BRACKET_SCAN, now.bracketScan, listOf(2000, 10_000, 50_000)) { getString(R.string.set_a_fmt_chars, it) }
        content.addView(toggle(getString(R.string.set_a_adv_match_angles), now.matchAngles) {
            settings.setFlag(TuningSettings.MATCH_ANGLES, it)
            render()
        })
        textRow(getString(R.string.set_a_adv_generic_langs), TuningSettings.GENERIC_LANGUAGES, now.genericLanguages.joinToString(", "),
            getString(R.string.set_a_adv_generic_langs_note))

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_drawing)))
        number(getString(R.string.set_a_adv_ws_alpha), TuningSettings.WHITESPACE_ALPHA, now.whitespaceAlpha, listOf(70, 130, 200, 255)) { getString(R.string.set_a_adv_ws_alpha_fmt, it) }
        number(getString(R.string.set_a_adv_ws_size), TuningSettings.MARK_PERCENT, now.markPercent, listOf(75, 100, 150, 200)) { getString(R.string.set_a_fmt_percent, it) }
        number(getString(R.string.set_a_adv_indent_guide_search), TuningSettings.GUIDE_ROWS, now.guideRows, listOf(50, 200, 1000)) { getString(R.string.set_a_adv_indent_guide_rows_fmt, it) }
        number(getString(R.string.set_a_adv_pinch_zoom_step), TuningSettings.ZOOM_STEP, now.zoomStep, listOf(10, 25, 50, 100)) { getString(R.string.set_a_adv_zoom_step_fmt, "${it / 100f}") }

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_find)))
        flag(getString(R.string.set_a_adv_find_case), TuningSettings.FIND_CASE, now.findCase)
        flag(getString(R.string.set_a_adv_find_word), TuningSettings.FIND_WORD, now.findWord)
        flag(getString(R.string.set_a_adv_find_regex), TuningSettings.FIND_REGEX, now.findRegex)
        number(getString(R.string.set_a_adv_find_fill), TuningSettings.FIND_FILL, now.findFill, listOf(0, 100, 500)) { getString(R.string.set_a_fmt_chars, it) }
        flag(getString(R.string.set_a_adv_find_fill_lines), TuningSettings.FIND_FILL_LINES, now.findFillLines)
        number(getString(R.string.set_a_adv_find_highlights), TuningSettings.FIND_HIGHLIGHTS, now.findHighlights, listOf(1000, 3000, 10_000)) { getString(R.string.set_a_fmt_number, it) }
        number(getString(R.string.set_a_adv_find_delay), TuningSettings.FIND_DELAY, now.findDelayMs, listOf(100, 300, 1000)) { getString(R.string.set_a_fmt_ms, it) }

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_words)))
        number(getString(R.string.set_a_adv_words_around), TuningSettings.WORDS_AROUND, now.wordsAround, listOf(20_000, 100_000, 500_000)) { getString(R.string.set_a_fmt_chars, it) }
        number(getString(R.string.set_a_adv_other_chars), TuningSettings.OTHER_CHARS, now.otherChars, listOf(50_000, 300_000, 1_000_000)) { getString(R.string.set_a_fmt_chars, it) }
        number(getString(R.string.set_a_adv_other_files), TuningSettings.OTHER_FILES, now.otherFiles, listOf(3, 10, 25)) { "$it" }
        number(getString(R.string.set_a_adv_word_length), TuningSettings.WORD_LENGTH, now.wordLength, listOf(32, 64, 128)) { getString(R.string.set_a_adv_word_length_fmt, it) }
        number(getString(R.string.set_a_adv_word_count), TuningSettings.WORD_COUNT, now.wordCount, listOf(4, 8, 16)) { "$it" }
        number(getString(R.string.set_a_adv_popup_rows), TuningSettings.POPUP_ROWS, now.popupRows, listOf(4, 6, 8)) { "$it" }
        number(getString(R.string.set_a_adv_popup_text), TuningSettings.POPUP_TEXT, now.popupText, listOf(13, 15, 18)) { getString(R.string.set_a_fmt_sp, it) }
        number(getString(R.string.set_a_adv_popup_width), TuningSettings.POPUP_WIDTH, now.popupWidth, listOf(120, 150, 220)) { getString(R.string.set_a_adv_popup_width_fmt, it) }
        number(getString(R.string.set_a_adv_plugin_share), TuningSettings.PLUGIN_SHARE, now.pluginShare, listOf(0, 25, 50)) { getString(R.string.set_a_fmt_percent, it) }
        textRow(getString(R.string.set_a_adv_plugin_triggers), TuningSettings.PLUGIN_TRIGGERS, now.pluginTriggers,
            getString(R.string.set_a_adv_plugin_triggers_note))

        content.addView(sectionTitle(getString(R.string.set_a_adv_section_snippets)))
        number(getString(R.string.set_a_adv_hint_delay), TuningSettings.HINT_DELAY, now.hintDelayMs, listOf(0, 150, 500)) { getString(R.string.set_a_fmt_ms, it) }
        textRow(getString(R.string.set_a_adv_not_after), TuningSettings.NOT_AFTER, now.notAfter,
            getString(R.string.set_a_adv_not_after_note))

        defaultsSection(
            getString(R.string.set_a_reset_all_default_question),
            getString(R.string.set_a_adv_reset_done)
        ) { settings.reset() }
    }

    private fun number(label: String, key: String, value: Int, presets: List<Int>, show: (Int) -> String) {
        val range = TuningSettings.BOUNDS.getValue(key)
        numberRow(label, value, presets, range.first, range.last, show) { settings.setNumber(key, it) }
    }

    private fun flag(label: String, key: String, on: Boolean) {
        content.addView(toggle(label, on) {
            settings.setFlag(key, it)
            render()
        })
    }

    private fun pair(label: String, opener: Char, pairs: String) {
        content.addView(toggle(label, opener in pairs) {
            settings.setFlag(TuningSettings.PAIRS.getValue(opener), it)
            render()
        })
    }

    private fun textRow(label: String, key: String, value: String, note: String) {
        content.addView(
            wide(getString(R.string.set_a_adv_text_row_fmt, label, value.ifEmpty { getString(R.string.set_a_none) })) { ask(label, key, value) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(0, dp(4), 0, dp(4)) }
        )
        content.addView(muted(note))
    }

    private fun ask(title: String, key: String, value: String) {
        val input = EditText(this).apply {
            setText(value)
            setSingleLine()
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(R.string.set_a_set) { _, _ ->
                cancelReset()
                settings.setText(key, input.text.toString().trim())
                render()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .create()
        dialog.show()
        AppTheme.styleDialog(dialog, this)
    }
}
