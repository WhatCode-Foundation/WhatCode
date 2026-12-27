package com.whatcode.settings

import com.whatcode.R
import com.whatcode.bigfile.LargeFileConfig
import com.whatcode.bigfile.Saving
import com.whatcode.bigfile.SparseLineIndex
import com.whatcode.bigfile.ViewerOpen
import com.whatcode.bigfile.ViewerSearch
import com.whatcode.ui.SettingsPage

/**
 * The "Large files" page, opened from Settings > Tools > Code editor. It sets when a text counts as large and what the editor
 * then turns off, how long a line may be before the editor leaves it uncolored and unwrapped, and how the colors of a
 * long text follow typing and scrolling. Each choice is saved at once; the editor screen reads them when it next
 * colors the text or the text changes size.
 */
class LargeFileActivity : SettingsPage("Large files") {

    private val settings by lazy { LargeFileSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_a_lf_section_mode)))
        switchRow(
            getString(R.string.set_a_lf_mode), settings.largeFileMode,
            note = getString(R.string.set_a_lf_mode_note),
        ) { settings.largeFileMode = it; render() }
        numberRow(
            getString(R.string.set_a_lf_start_at), settings.largeAbove, LargeFileSettings.LARGE_PRESETS,
            LargeFileConfig.MIN_SIZE, LargeFileConfig.MAX_SIZE, ::characters,
            note = getString(R.string.set_a_lf_start_at_note),
            enabled = settings.largeFileMode, why = getString(R.string.set_a_lf_mode_why),
        ) { settings.largeAbove = it }
        numberRow(
            getString(R.string.set_a_lf_very_start_at), settings.veryLargeAbove, LargeFileSettings.VERY_LARGE_PRESETS,
            LargeFileConfig.MIN_SIZE, LargeFileConfig.MAX_SIZE, ::characters,
            note = getString(R.string.set_a_lf_very_start_at_note),
            enabled = settings.largeFileMode, why = getString(R.string.set_a_lf_mode_why),
        ) { settings.veryLargeAbove = it }

        content.addView(sectionTitle(getString(R.string.set_a_lf_section_off_large)))
        for (s in listOf(Saving.WRAP, Saving.MATCHING)) savingRow(s, very = false)
        content.addView(sectionTitle(getString(R.string.set_a_lf_section_off_very)))
        for (s in listOf(Saving.WHITESPACE, Saving.UNDO)) savingRow(s, very = true)
        numberRow(
            getString(R.string.set_a_lf_undo_steps), settings.undoSteps, LargeFileSettings.UNDO_PRESETS,
            LargeFileConfig.MIN_UNDO_STEPS, LargeFileConfig.NORMAL_UNDO_STEPS, ::steps,
            note = getString(R.string.set_a_lf_undo_steps_note, LargeFileConfig.NORMAL_UNDO_STEPS),
            enabled = settings.largeFileMode, why = getString(R.string.set_a_lf_mode_why),
        ) { settings.undoSteps = it }

        content.addView(sectionTitle(getString(R.string.set_a_lf_section_long_lines)))
        numberRow(
            getString(R.string.set_a_lf_longest_line), settings.longLineLimit, LargeFileSettings.LONG_LINE_PRESETS,
            LargeFileSettings.MIN_LONG_LINE, LargeFileSettings.MAX_LONG_LINE, ::characters,
            note = getString(R.string.set_a_lf_longest_line_note),
        ) { settings.longLineLimit = it }

        content.addView(sectionTitle(getString(R.string.set_a_lf_section_colors)))
        numberRow(
            getString(R.string.set_a_lf_delay), settings.highlightDelayMs, LargeFileSettings.DELAY_PRESETS,
            LargeFileSettings.MIN_DELAY, LargeFileSettings.MAX_DELAY, ::milliseconds,
            note = getString(R.string.set_a_lf_delay_note),
        ) { settings.highlightDelayMs = it }
        numberRow(
            getString(R.string.set_a_lf_margin), settings.highlightMargin, LargeFileSettings.MARGIN_PRESETS,
            LargeFileSettings.MIN_MARGIN, LargeFileSettings.MAX_MARGIN, ::lines,
            note = getString(R.string.set_a_lf_margin_note),
        ) { settings.highlightMargin = it }

        content.addView(sectionTitle(getString(R.string.set_a_lf_section_viewer)))
        numberRow(
            getString(R.string.set_a_lf_viewer_above), settings.viewerAbove, LargeFileSettings.VIEWER_PRESETS,
            LargeFileConfig.MIN_SIZE, LargeFileConfig.MAX_SIZE, ::bytesOrChars,
            note = getString(R.string.set_a_lf_viewer_above_note),
        ) { settings.viewerAbove = it }
        content.addView(muted(getString(R.string.set_a_lf_viewer_open_label)))
        choices(ViewerOpen.values().toList(), settings.viewerOpen, { it.label }) { settings.viewerOpen = it }
        switchRow(getString(R.string.set_a_lf_viewer_wrap), settings.viewerWrap) { settings.viewerWrap = it }
        switchRow(
            getString(R.string.set_a_lf_viewer_follow), settings.viewerFollowEnd,
            note = getString(R.string.set_a_lf_viewer_follow_note),
        ) { settings.viewerFollowEnd = it }
        numberRow(
            getString(R.string.set_a_lf_viewer_chunk), settings.viewerChunkLines, LargeFileSettings.CHUNK_PRESETS,
            SparseLineIndex.MIN_CHUNK_LINES, SparseLineIndex.MAX_CHUNK_LINES, ::lines,
            note = getString(R.string.set_a_lf_viewer_chunk_note),
        ) { settings.viewerChunkLines = it }
        numberRow(
            getString(R.string.set_a_lf_viewer_search_cap), settings.viewerSearchCap, LargeFileSettings.SEARCH_CAP_PRESETS,
            ViewerSearch.MIN_CAP, ViewerSearch.MAX_CAP, ::matches,
        ) { settings.viewerSearchCap = it }

        content.addView(sectionTitle(getString(R.string.set_a_lf_section_adv_viewer)))
        content.addView(muted(getString(R.string.set_a_lf_adv_viewer_note)))
        tweakRows(Tweaks.Group.VIEWER)

        defaultsSection(
            question = getString(R.string.set_a_reset_all_default_question),
            done = getString(R.string.set_a_lf_reset_done),
        ) {
            settings.resetToDefault()
            TweakSettings(this).reset(Tweaks.Group.VIEWER)
        }
    }

    /** One switch of the lists of what a big text turns off; on means that it is turned off. */
    private fun savingRow(saving: Saving, very: Boolean) {
        val on = (if (very) settings.veryLargeOff else settings.largeOff) and saving.bit != 0
        switchRow(saving.label, on, enabled = settings.largeFileMode, why = getString(R.string.set_a_lf_mode_why)) { settings.setSaving(very, saving, it) }
    }

    private fun steps(n: Int) = getString(R.string.set_a_lf_fmt_steps, n)
    private fun characters(n: Int) = getString(R.string.set_a_fmt_chars, n)
    private fun bytesOrChars(n: Int) = getString(R.string.set_a_lf_fmt_bytes, n)
    private fun matches(n: Int) = getString(R.string.set_a_lf_fmt_matches, n)
    private fun milliseconds(n: Int) = if (n % 1000 == 0) getString(R.string.set_a_fmt_s, n / 1000) else getString(R.string.set_a_fmt_ms, n)
    private fun lines(n: Int) = getString(R.string.set_a_fmt_lines, n)
}
