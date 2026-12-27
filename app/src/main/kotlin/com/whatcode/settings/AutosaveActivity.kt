package com.whatcode.settings

import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.ui.SettingsPage

/**
 * The "Autosave" page, opened from Settings > Tools > Code editor. It has the switch for autosave, how long to wait
 * after typing stops, whether to also save when the app is left, and a button that puts all three back to
 * their defaults. Each choice is saved at once; the editor screen reads them when it needs them.
 */
class AutosaveActivity : SettingsPage("Autosave") {

    private val settings by lazy { AutosaveSettings(this) }

    /** Redraws the page from the saved settings. */
    override fun render() {
        content.removeAllViews()
        val on = settings.enabled

        content.addView(toggle(getString(R.string.set_a_auto_title), on) {
            settings.enabled = it
            render()
        })
        content.addView(muted(getString(R.string.set_a_auto_note)))

        // How long to wait after typing stops.
        content.addView(sectionTitle(getString(R.string.set_a_auto_section_delay)))
        for (seconds in AutosaveSettings.DELAYS) {
            content.addView(
                choice(AutosaveSettings.label(seconds), seconds == settings.delaySeconds, enabled = on, why = getString(R.string.set_a_auto_turn_on_first)) {
                    settings.delaySeconds = seconds
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, 0, 0, dp(4)) }
            )
        }
        content.addView(muted(getString(R.string.set_a_auto_delay_note)))

        // Also when leaving the app.
        content.addView(sectionTitle(getString(R.string.set_a_auto_section_leave)))
        content.addView(toggle(getString(R.string.set_a_auto_save_on_leave), settings.saveOnLeave, enabled = on, why = getString(R.string.set_a_auto_turn_on_first)) { settings.saveOnLeave = it })
        content.addView(muted(getString(R.string.set_a_auto_save_on_leave_note)))

        // Back to the defaults.
        defaultsSection(
            question = getString(R.string.set_a_auto_reset_question, AutosaveSettings.label(AutosaveSettings.DEFAULT_DELAY)),
            done = getString(R.string.set_a_auto_reset_done),
        ) { settings.resetToDefault() }
    }
}
