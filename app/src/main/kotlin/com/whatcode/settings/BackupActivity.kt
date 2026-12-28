package com.whatcode.settings

import com.whatcode.files.isSafeToOpen
import com.whatcode.ui.ui
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.R
import com.whatcode.plugins.PluginHub
import com.whatcode.settings.sync.SafTarget
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The "Import and export" page, opened from Settings. It saves every setting and what the plugins saved to a zip file,
 * or the app's settings alone to the clipboard as text, and reads either back after asking. The rules for what a backup
 * holds and how it is checked are in [SettingsBackup] and [BackupZip]; [SettingsBackupStore] reads and writes it.
 */
class BackupActivity : SettingsPage("Import and export") {

    /** What the last export or import did, shown on the page. */
    private var result: String? = null

    override fun render() {
        content.removeAllViews()

        content.addView(muted(getString(R.string.set_a_bak_intro)))

        content.addView(sectionTitle(getString(R.string.set_a_bak_section_export)))
        content.addView(wide(getString(R.string.set_a_bak_save_file)) { saveFile() }, row())
        content.addView(wide(getString(R.string.set_a_bak_copy_clipboard)) { copyToClipboard() }, row())

        content.addView(sectionTitle(getString(R.string.set_a_bak_section_import)))
        content.addView(muted(getString(R.string.set_a_bak_import_note)))
        content.addView(wide(getString(R.string.set_a_bak_open_file)) { openFile() }, row())
        content.addView(wide(getString(R.string.set_a_bak_paste_clipboard)) { pasteFromClipboard() }, row())

        result?.let {
            content.addView(sectionTitle(getString(R.string.set_a_bak_section_result)))
            content.addView(muted(it))
        }
    }

    private fun row() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) }

    private fun toast(msg: String) = Toast.makeText(this, this.ui(msg), Toast.LENGTH_SHORT).show()

    private fun json(): String = SettingsBackupStore.exportText(this, appVersion())

    /** The version of the app, written into the backup so a file can be traced to the build that made it. */
    private fun appVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    // ------------------------------------------------------------------ export

    private fun saveFile() {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = SafTarget.MIME
            putExtra(Intent.EXTRA_TITLE, SafTarget.FILE_NAME)
        }
        try {
            startActivityForResult(i, REQ_SAVE)
        } catch (e: Exception) {
            toast(getString(R.string.set_a_no_app_save_file))
        }
    }

    private fun copyToClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            toast(getString(R.string.set_a_bak_clipboard_unavailable))
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.set_a_bak_clip_label), json()))
        result = getString(R.string.set_a_bak_copied_result)
        render()
        toast(getString(R.string.common_copied))
    }

    private fun writeFile(uri: Uri) {
        try {
            if (!isSafeToOpen(uri, packageName)) throw java.io.IOException(getString(R.string.set_a_file_not_opened))
            val out = contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException(getString(R.string.set_a_file_not_opened))
            out.use { it.write(SettingsBackupStore.export(this, appVersion())) }
            result = getString(R.string.set_a_bak_saved_result)
            toast(getString(R.string.set_a_bak_saved_toast))
        } catch (e: Exception) {
            result = getString(R.string.set_a_bak_save_error, e.message ?: e.javaClass.simpleName)
            toast(getString(R.string.set_a_bak_save_failed))
        }
        render()
    }

    // ------------------------------------------------------------------ import

    private fun openFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, REQ_OPEN)
        } catch (e: Exception) {
            toast(getString(R.string.set_a_no_app_open_file))
        }
    }

    private fun pasteFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (text.isNullOrBlank()) {
            result = getString(R.string.set_a_bak_clipboard_empty)
            render()
            return
        }
        confirm(SettingsBackup.parse(text))
    }

    private fun readFile(uri: Uri) {
        val parsed = try {
            if (!isSafeToOpen(uri, packageName)) throw java.io.IOException(getString(R.string.set_a_file_not_opened))
            val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(getString(R.string.set_a_file_not_opened))
            input.use { BackupZip.read(it) }
        } catch (e: Exception) {
            result = getString(R.string.set_a_bak_open_error, e.message ?: e.javaClass.simpleName)
            render()
            return
        }
        confirm(parsed)
    }

    /** If [parsed] is a backup, asks before it replaces the settings. */
    private fun confirm(parsed: SettingsBackup.Parsed) {
        val backup = parsed.backup
        if (backup == null) {
            result = parsed.error ?: getString(R.string.set_a_bak_not_backup)
            render()
            return
        }
        val skipped = if (backup.skipped == 0) "" else getString(R.string.set_a_bak_skipped_note, backup.skipped)
        val installed = PluginHub.store(this).list().map { it.manifest.id }.toSet()
        val replaced = backup.plugins.keys.count { it in installed }
        val waiting = backup.plugins.count { (id, saved) -> id !in installed && !saved.isEmpty }
        val plugins =
            (if (replaced == 0) "" else getString(R.string.set_a_bak_plugins_replaced, replaced)) +
                (if (waiting == 0) "" else getString(R.string.set_a_bak_plugins_waiting, waiting))
        AppTheme.dialogBuilder(this)
            .setTitle(R.string.set_a_bak_import_title)
            .setMessage(getString(R.string.set_a_bak_import_message, backup.count, plugins, skipped))
            .setPositiveButton(R.string.set_a_bak_import_action) { _, _ ->
                SettingsBackupStore.import(this, backup)
                result = getString(R.string.set_a_bak_imported_result, backup.count) +
                    if (backup.skipped == 0) "" else getString(R.string.set_a_bak_imported_skipped, backup.skipped)
                toast(getString(R.string.set_a_bak_imported_toast))
                // The theme or the accent may have changed, so this page is drawn again with them.
                rebuild()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_SAVE -> writeFile(uri)
            REQ_OPEN -> readFile(uri)
        }
    }

    private companion object {
        const val REQ_SAVE = 1
        const val REQ_OPEN = 2
    }
}
