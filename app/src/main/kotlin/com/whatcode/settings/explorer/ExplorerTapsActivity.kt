package com.whatcode.settings.explorer

import com.whatcode.R
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.ui.SettingsPage

/** Settings > Tools > File explorer > Taps: the ⋮ button, pressing and holding, and what tapping a file does. */
class ExplorerTapsActivity : SettingsPage("Taps") {

    private val settings by lazy { ExplorerSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_b_ex_taps_section_menu)))
        switchRow(
            getString(R.string.set_b_ex_taps_menu_btn), settings.menuButton,
            note = getString(R.string.set_b_ex_taps_menu_btn_note),
        ) { settings.menuButton = it }

        content.addView(sectionTitle(getString(R.string.set_b_ex_taps_section_long)))
        choices(ExplorerSettings.LongPress.values().toList(), settings.longPress, { it.label }) { settings.longPress = it }
        content.addView(muted(getString(R.string.set_b_ex_taps_long_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_taps_section_text)))
        choices(ExplorerSettings.TextTap.values().toList(), settings.textTap, { it.label }) { settings.textTap = it }
        content.addView(muted(getString(R.string.set_b_ex_taps_text_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_taps_section_other)))
        choices(ExplorerSettings.OtherTap.values().toList(), settings.otherTap, { it.label }) { settings.otherTap = it }
        content.addView(muted(getString(R.string.set_b_ex_taps_other_note)))

        defaultsSection(
            question = getString(R.string.set_b_ex_taps_reset_question),
            done = getString(R.string.set_b_ex_taps_reset_done),
        ) { settings.resetTaps() }
    }
}
