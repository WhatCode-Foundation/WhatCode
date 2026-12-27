package com.whatcode.settings

import com.whatcode.R
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Files and recovery: crash recovery and watching for changes on disk. */
class FilesRecoveryActivity : SettingsPage("Files and recovery") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()
        switchRow(
            getString(R.string.set_a_rec_crash), settings.crashRecovery,
            note = getString(R.string.set_a_rec_crash_note),
        ) { settings.crashRecovery = it }
        switchRow(
            getString(R.string.set_a_rec_watch), settings.watchExternalChanges,
            note = getString(R.string.set_a_rec_watch_note),
        ) { settings.watchExternalChanges = it }

        defaultsSection(getString(R.string.set_a_rec_reset_question), getString(R.string.set_a_rec_reset_done)) {
            settings.resetFilesRecovery()
        }
    }
}
