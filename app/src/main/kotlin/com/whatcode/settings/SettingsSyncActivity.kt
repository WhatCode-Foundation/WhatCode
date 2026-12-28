package com.whatcode.settings

import com.whatcode.ui.ui
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.settings.sync.Force
import com.whatcode.settings.sync.Outcome
import com.whatcode.settings.sync.Place
import com.whatcode.settings.sync.SafTarget
import com.whatcode.settings.sync.SettingsSync
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import java.text.DateFormat
import java.util.Date

/**
 * Settings > Settings sync: the switch, the folder or file where the settings are kept in step, how
 * the last pass ended, and the buttons for a pass at once and for settling a conflict. The rules are in
 * [com.whatcode.settings.sync.SyncPlan] and [com.whatcode.settings.sync.SyncEngine].
 */
class SettingsSyncActivity : SettingsPage("Settings sync") {

    private val sync by lazy { SettingsSync.settings(this) }

    override fun onResume() {
        super.onResume()
        SettingsSync.onResult = { if (built) render() }
    }

    override fun onPause() {
        SettingsSync.onResult = null
        super.onPause()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(muted(getString(R.string.set_b_sync_intro)))
        switchRow(
            getString(R.string.set_b_sync_enabled_title), sync.enabled,
            getString(R.string.set_b_sync_enabled_note),
        ) {
            sync.enabled = it
            if (it && sync.place != null) SettingsSync.syncNow(this)
            render()
        }

        content.addView(sectionTitle(getString(R.string.set_b_sync_section_place)))
        val place = sync.place
        content.addView(
            muted(
                if (place == null) getString(R.string.set_b_sync_no_place)
                else if (place.kind == Place.Kind.FOLDER) getString(R.string.set_b_sync_folder_label, place.label, SafTarget.FILE_NAME)
                else getString(R.string.set_b_sync_file_label, place.label)
            )
        )
        action(getString(R.string.set_b_sync_choose_folder)) { pickFolder() }
        action(getString(R.string.set_b_sync_create_file)) { pickNewFile() }
        action(getString(R.string.set_b_sync_choose_existing)) { pickExistingFile() }
        if (place != null) action(getString(R.string.set_b_sync_stop_using)) { forget(place) }

        if (place != null) statusSection(place)

        defaultsSection(
            question = getString(R.string.set_b_sync_reset_question),
            done = getString(R.string.set_b_sync_reset_done),
        ) {
            sync.place?.let { release(it) }
            sync.reset()
        }
    }

    private fun statusSection(place: Place) {
        content.addView(sectionTitle(getString(R.string.set_b_sync_section_status)))
        content.addView(muted(status()))
        action(getString(R.string.set_b_sync_now)) { SettingsSync.syncNow(this) }
        when (sync.lastOutcome) {
            Outcome.CONFLICT -> {
                action(getString(R.string.set_b_sync_use_device)) {
                    confirm(
                        getString(R.string.set_b_sync_replace_file_title),
                        getString(R.string.set_b_sync_replace_file_message),
                        getString(R.string.set_b_sync_replace_file_button),
                    ) {
                        SettingsSync.syncNow(this, Force.SEND)
                    }
                }
                action(getString(R.string.set_b_sync_use_file)) {
                    confirm(
                        getString(R.string.set_b_sync_replace_local_title),
                        getString(R.string.set_b_sync_replace_local_message),
                        getString(R.string.set_b_sync_replace_local_button),
                    ) {
                        SettingsSync.syncNow(this, Force.RECEIVE)
                    }
                }
            }
            Outcome.BLOCKED -> action(getString(R.string.set_b_sync_blocked_button)) {
                confirm(
                    getString(R.string.set_b_sync_overwrite_title),
                    getString(R.string.set_b_sync_overwrite_message),
                    getString(R.string.set_b_sync_overwrite_button),
                ) { SettingsSync.syncNow(this, Force.SEND) }
            }
            else -> {}
        }
    }

    private fun status(): String {
        val words = sync.lastWords
        if (words.isEmpty()) return getString(R.string.set_b_sync_nothing_yet)
        val at = sync.lastAt
        val when_ = if (at > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at)) + "\n" else ""
        return when_ + words
    }

    // ------------------------------------------------------------------ choosing a place

    private fun grant(i: Intent) = i.addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
    )

    private fun start(i: Intent, request: Int) {
        try {
            startActivityForResult(grant(i), request)
        } catch (e: Exception) {
            GitUi.toast(this, getString(R.string.set_b_sync_no_picker))
        }
    }

    private fun pickFolder() = start(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER)

    private fun pickNewFile() = start(
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = SafTarget.MIME
            putExtra(Intent.EXTRA_TITLE, SafTarget.FILE_NAME)
        },
        REQ_NEW,
    )

    private fun pickExistingFile() = start(
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        },
        REQ_EXISTING,
    )

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        val kind = if (requestCode == REQ_FOLDER) Place.Kind.FOLDER else Place.Kind.FILE
        // The place has to stay usable after the app is closed, until the person stops using it.
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: Exception) {
            ErrorLog.log(applicationContext, "Keeping access to the sync place", e)
            return GitUi.toast(this, getString(R.string.set_b_sync_cannot_persist))
        }
        val chosen = Place.of(kind, uri.toString(), labelOf(kind, uri))
        if (chosen == null) return GitUi.toast(this, getString(R.string.set_b_sync_cannot_use))
        sync.place?.let { release(it) }
        sync.place = chosen
        if (sync.enabled) SettingsSync.syncNow(this)
        render()
    }

    private fun labelOf(kind: Place.Kind, uri: Uri): String {
        if (kind == Place.Kind.FOLDER) {
            return try {
                DocumentsContract.getTreeDocumentId(uri)
            } catch (e: Exception) {
                uri.lastPathSegment ?: ""
            }
        }
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        } catch (e: Exception) {
            // The name is only for show.
        }
        return uri.lastPathSegment ?: ""
    }

    private fun forget(place: Place) {
        release(place)
        sync.place = null
        render()
    }

    private fun release(place: Place) {
        try {
            contentResolver.releasePersistableUriPermission(
                Uri.parse(place.uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (e: Exception) {
            // It may already be gone.
        }
    }

    // ------------------------------------------------------------------ small helpers

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun confirm(title: String, message: String, yes: String, run: () -> Unit) {
        AppTheme.dialogBuilder(this)
            .setTitle(title)
            .setMessage(this.ui(message))
            .setPositiveButton(yes) { _, _ -> run() }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private companion object {
        const val REQ_FOLDER = 1
        const val REQ_NEW = 2
        const val REQ_EXISTING = 3
    }
}
