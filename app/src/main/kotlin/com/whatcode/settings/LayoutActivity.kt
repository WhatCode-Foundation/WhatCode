package com.whatcode.settings

import com.whatcode.R
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Layout and sidebar: split view, the docked sidebar and what the explorer's sidebar lists. */
class LayoutActivity : SettingsPage("Layout and sidebar") {

    private val settings by lazy { EditorSettings(this) }
    private val explorer by lazy { ExplorerSettings(this) }

    override fun render() {
        content.removeAllViews()
        content.addView(sectionTitle(getString(R.string.set_a_lay_section_wide)))
        switchRow(
            getString(R.string.set_a_lay_split_view), settings.splitView,
            note = getString(R.string.set_a_lay_split_view_note),
        ) { settings.splitView = it }
        switchRow(
            getString(R.string.set_a_lay_dock_sidebar), settings.dockSidebar,
            note = getString(R.string.set_a_lay_dock_sidebar_note),
        ) { settings.dockSidebar = it }

        content.addView(sectionTitle(getString(R.string.set_a_lay_section_adv_widths)))
        tweakRows(Tweaks.Group.LAYOUT)

        content.addView(sectionTitle(getString(R.string.set_a_lay_section_explorer)))
        switchRow(getString(R.string.set_a_lay_bookmarks), explorer.showBookmarks) { explorer.showBookmarks = it }
        switchRow(getString(R.string.set_a_lay_recent), explorer.showRecentFiles) { explorer.showRecentFiles = it }
        switchRow(getString(R.string.set_a_lay_storage), explorer.showStorageRoots) { explorer.showStorageRoots = it }

        defaultsSection(
            getString(R.string.set_a_lay_reset_question),
            getString(R.string.set_a_lay_reset_done),
        ) {
            settings.resetLayout()
            explorer.resetSidebar()
            TweakSettings(this).reset(Tweaks.Group.LAYOUT)
        }
    }
}
