package com.whatcode.settings

import com.whatcode.R
import com.whatcode.ui.SettingsPage

/**
 * The "Tabs" page, opened from Settings > Tools > Code editor. Its switches decide whether opening a file adds a tab
 * for it or replaces the file in the editor, and whether the last open files come back on start. Choices are saved at once.
 */
class TabsActivity : SettingsPage("Tabs") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(toggle(getString(R.string.set_b_tabs_open_title), settings.openInTabs) { settings.openInTabs = it })
        content.addView(muted(getString(R.string.set_b_tabs_open_note1)))
        content.addView(muted(getString(R.string.set_b_tabs_open_note2)))

        content.addView(sectionTitle(getString(R.string.set_b_tabs_section_start)))
        content.addView(toggle(getString(R.string.set_b_tabs_reopen_title), settings.reopenLastFiles) { settings.reopenLastFiles = it })
        content.addView(muted(getString(R.string.set_b_tabs_reopen_note)))

        content.addView(sectionTitle(getString(R.string.set_b_tabs_section_advanced)))
        tweakRows(Tweaks.Group.TABS)

        defaultsSection(getString(R.string.set_b_tabs_reset_question), getString(R.string.set_b_tabs_reset_done)) {
            settings.resetTabs()
            TweakSettings(this).reset(Tweaks.Group.TABS)
        }
    }
}
