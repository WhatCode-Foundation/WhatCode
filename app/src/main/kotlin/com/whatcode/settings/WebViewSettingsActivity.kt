package com.whatcode.settings

import com.whatcode.R
import com.whatcode.run.ConsoleHistoryStore
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Preview and web view: scripts in the HTML preview and the console history. */
class WebViewSettingsActivity : SettingsPage("Preview and web view") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()
        switchRow(
            getString(R.string.set_b_wv_js_title), settings.previewJavascript,
            note = getString(R.string.set_b_wv_js_note),
        ) { settings.previewJavascript = it }
        switchRow(
            getString(R.string.set_b_wv_history_title), settings.consoleHistory,
            note = getString(R.string.set_b_wv_history_note),
        ) {
            settings.consoleHistory = it
            if (!it) ConsoleHistoryStore(this).clear()
        }

        defaultsSection(
            getString(R.string.set_b_wv_reset_question),
            getString(R.string.set_b_wv_reset_done),
        ) {
            settings.resetWebView()
            ConsoleHistoryStore(this).clear()
        }
    }
}
