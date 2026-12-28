package com.whatcode.settings

import android.content.Intent
import android.provider.Settings
import com.whatcode.R
import com.whatcode.assistant.assistantSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/** Settings > Experimental: features that are not finished yet. Each one is off until the person turns it on. */
class ExperimentalActivity : SettingsPage("Experimental") {

    private val settings by lazy { assistantSettings(this) }

    override val pageTitle: String get() = getString(R.string.set_experimental_title)

    override fun render() {
        content.removeAllViews()
        content.addView(muted(getString(R.string.set_experimental_about)))
        switchRow(
            getString(R.string.asst_phone_title), settings.enabled && settings.phone, getString(R.string.asst_phone_note),
            enabled = settings.enabled, why = getString(R.string.set_experimental_needs_assistant),
        ) {
            if (it) askForPhone() else settings.phone = false
            render()
        }
        if (settings.enabled && settings.phone) {
            switchRow(getString(R.string.asst_phone_auto), settings.phoneAuto, getString(R.string.asst_phone_auto_note)) {
                settings.phoneAuto = it
                render()
            }
            content.addView(muted(getString(R.string.asst_phone_default_note)))
            content.addView(wide(getString(R.string.asst_phone_default)) {
                openAssistantChoice()
            })
        }
        defaultsSection(
            question = getString(R.string.set_experimental_reset_question),
            done = getString(R.string.set_experimental_reset_done),
        ) {
            settings.phone = false
            settings.phoneAuto = false
        }
    }

    private fun openAssistantChoice() {
        runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    /** Says what is read and sent before the system's assistant page is opened. */
    private fun askForPhone() {
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(R.string.asst_phone_title)
            .setMessage(R.string.asst_phone_disclosure)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.asst_phone_agree) { _, _ ->
                settings.phone = true
                render()
                openAssistantChoice()
            }
            .show()
        AppTheme.styleDialog(dialog, this)
    }
}
