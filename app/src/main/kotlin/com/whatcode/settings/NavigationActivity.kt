package com.whatcode.settings

import com.whatcode.R
import com.whatcode.editor.FoldBy
import com.whatcode.ui.SettingsPage

/**
 * The "Navigation" page, opened from Settings > Tools > Code editor. It holds the choices for finding your way in a file:
 * the switches for bookmarks and Back and Forward, and the
 * code folding switches and options. Each choice is saved at once; the editor screen reads it when it is shown again.
 */
class NavigationActivity : SettingsPage("Navigation") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_a_nav_section_moving)))
        switchRow(
            getString(R.string.set_a_nav_bookmarks), settings.bookmarks,
            note = getString(R.string.set_a_nav_bookmarks_note),
        ) { settings.bookmarks = it }
        switchRow(
            getString(R.string.set_a_nav_jump_history), settings.jumpHistory,
            note = getString(R.string.set_a_nav_jump_history_note),
        ) { settings.jumpHistory = it }

        content.addView(sectionTitle(getString(R.string.set_a_nav_section_folding)))
        switchRow(
            getString(R.string.set_a_nav_folding), settings.codeFolding,
            note = getString(R.string.set_a_nav_folding_note),
        ) {
            settings.codeFolding = it
            render()
        }
        switchRow(
            getString(R.string.set_a_nav_fold_markers), settings.foldMarkers,
            note = getString(R.string.set_a_nav_fold_markers_note),
            enabled = settings.codeFolding, why = getString(R.string.set_a_nav_folding_why),
        ) { settings.foldMarkers = it }
        content.addView(muted(getString(R.string.set_a_nav_find_blocks_by)))
        choices(FoldBy.entries.toList(), settings.foldBy, { it.label }, enabled = settings.codeFolding, why = getString(R.string.set_a_nav_folding_why)) {
            settings.foldBy = it
        }
        numberRow(
            getString(R.string.set_a_nav_min_hidden), settings.foldMinLines, listOf(1, 2, 3, 5),
            EditorSettings.MIN_FOLD_MIN_LINES, EditorSettings.MAX_FOLD_MIN_LINES,
            show = { if (it == 1) getString(R.string.set_a_nav_one_line) else getString(R.string.set_a_fmt_lines, it) },
            note = getString(R.string.set_a_nav_min_hidden_note),
            enabled = settings.codeFolding, why = getString(R.string.set_a_nav_folding_why),
        ) { settings.foldMinLines = it }

        content.addView(sectionTitle(getString(R.string.set_a_nav_section_inline)))
        switchRow(
            getString(R.string.set_a_nav_color_swatches), settings.colorSwatches,
            note = getString(R.string.set_a_nav_color_swatches_note),
        ) { settings.colorSwatches = it }
        switchRow(
            getString(R.string.set_a_nav_clickable_links), settings.clickableLinks,
            note = getString(R.string.set_a_nav_clickable_links_note),
        ) { settings.clickableLinks = it }

        defaultsSection(getString(R.string.set_a_nav_reset_question), getString(R.string.set_a_nav_reset_done)) { settings.resetNavigation() }
    }
}
