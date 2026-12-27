package com.whatcode.settings

import com.whatcode.R
import com.whatcode.ui.SettingsPage

/**
 * The "Bars and chrome" page, opened from Settings > Tools > Code editor: what is around the text of the editor, which
 * is the rows of extra keys and the status bar. Each choice is saved at once; the editor screen reads it when it is
 * shown again.
 */
class BarsActivity : SettingsPage("Bars and chrome") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_a_bars_section_keys)))
        switchRow(
            getString(R.string.set_a_bars_show_keys), settings.showKeyRows,
            note = getString(R.string.set_a_bars_show_keys_note),
        ) {
            settings.showKeyRows = it
            render()
        }
        switchRow(
            getString(R.string.set_a_bars_hide_hw_kb), settings.hideKeysWithKeyboard,
            note = getString(R.string.set_a_bars_hide_hw_kb_note),
            enabled = settings.showKeyRows, why = getString(R.string.set_a_bars_show_keys_why),
        ) { settings.hideKeysWithKeyboard = it }

        content.addView(sectionTitle(getString(R.string.set_a_bars_section_status)))
        switchRow(
            getString(R.string.set_a_bars_show_status), settings.showStatusBar,
            note = getString(R.string.set_a_bars_show_status_note),
        ) {
            settings.showStatusBar = it
            render()
        }
        switchRow(
            getString(R.string.set_a_bars_show_scope), settings.showScope,
            note = getString(R.string.set_a_bars_show_scope_note),
            enabled = settings.showStatusBar, why = getString(R.string.set_a_bars_show_status_why),
        ) { settings.showScope = it }

        content.addView(sectionTitle(getString(R.string.set_a_bars_section_adv_keys)))
        tweakRows(Tweaks.Group.KEYS)
        content.addView(sectionTitle(getString(R.string.set_a_bars_section_adv_status)))
        tweakRows(Tweaks.Group.STATUS)

        defaultsSection(
            getString(R.string.set_a_bars_reset_question),
            getString(R.string.set_a_bars_reset_done),
        ) {
            settings.resetBars()
            TweakSettings(this).reset(Tweaks.Group.KEYS, Tweaks.Group.STATUS)
        }
    }
}
