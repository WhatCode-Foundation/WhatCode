package com.whatcode.settings

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.remote.RemoteConnection
import com.whatcode.remote.RemoteConnectionDialog
import com.whatcode.remote.RemoteTester
import com.whatcode.remote.remoteStore
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The "Remote connections" page, opened from Settings > Tools: the saved FTP, FTPS, SFTP and SSH connections, each with
 * Edit, Test and Delete, and Add connection. Adding and editing happen in [RemoteConnectionDialog], which also holds the
 * SSH keys. Passwords and private keys are kept encrypted and are never part of a settings backup.
 */
class RemoteActivity : SettingsPage("Remote connections"), RemoteConnectionDialog.Host {

    private val store by lazy { remoteStore(this) }
    private val testers = ArrayList<RemoteTester>()
    private var pendingKey: ((ByteArray, String) -> Unit)? = null

    override fun onDestroy() {
        super.onDestroy()
        testers.forEach { it.stop() }
    }

    override fun render() {
        testers.forEach { it.stop() }
        testers.clear()
        content.removeAllViews()
        content.addView(
            muted(getString(R.string.set_b_remote_intro)),
        )
        content.addView(
            muted(getString(R.string.set_b_remote_security_note)).apply { setPadding(0, dp(8), 0, 0) },
        )

        content.addView(sectionTitle(getString(R.string.set_b_remote_section_connections)))
        val all = store.connections()
        if (all.isEmpty()) content.addView(muted(getString(R.string.set_b_remote_empty)))
        for (c in all) content.addView(card(c))
        content.addView(
            button(getString(R.string.set_b_remote_add), true) { RemoteConnectionDialog(this, store, this, null) { rebuild() }.show() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(12) },
        )
        content.addView(
            button(getString(R.string.set_b_remote_servers_button)) { startActivity(Intent(this, RemoteServersActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(8) },
        )
    }

    private fun card(c: RemoteConnection): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        card.addView(TextView(this).apply {
            text = c.name
            setTextColor(colorText)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
        })
        card.addView(muted(RemoteConnection.summary(c)))
        RemoteConnection.plainWarning(c)?.let {
            card.addView(TextView(this).apply { text = getString(R.string.set_b_remote_not_encrypted); setTextColor(colorAccent); textSize = 12f })
        }
        val status = muted("").apply { setPadding(0, dp(4), 0, dp(4)) }
        val test = button(getString(R.string.set_b_remote_test)) {}
        val tester = RemoteTester(this, store, status) { busy -> test.text = if (busy) getString(R.string.common_cancel) else getString(R.string.set_b_remote_test) }
        testers.add(tester)
        test.setOnClickListener { if (tester.running) tester.cancel() else tester.start(c) }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button(getString(R.string.set_b_remote_edit)) { RemoteConnectionDialog(this, store, this, c) { rebuild() }.show() }, rowParams())
        row.addView(test, rowParams())
        row.addView(button(getString(R.string.common_delete)) { askDelete(c) }, rowParams())
        card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(6) })
        card.addView(status)
        return card
    }

    private fun rowParams() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) }

    private fun askDelete(c: RemoteConnection) {
        val dialog = AppTheme.dialogBuilder(this).setTitle(getString(R.string.set_b_remote_delete_title, c.name))
            .setMessage(getString(R.string.set_b_remote_delete_message))
            .setPositiveButton(getString(R.string.common_delete)) { _, _ ->
                store.delete(c.id)
                rebuild()
            }
            .setNegativeButton(getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, this)
    }

    // ---------------------------------------------------------------- picking a key file

    override fun pickKeyFile(onPicked: (data: ByteArray, name: String) -> Unit) {
        pendingKey = onPicked
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, REQ_KEY)
        } catch (e: Exception) {
            pendingKey = null
            Toast.makeText(this, getString(R.string.set_b_remote_no_open_app), Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        val then = pendingKey
        pendingKey = null
        if (requestCode != REQ_KEY || resultCode != RESULT_OK || uri == null || then == null) return
        try {
            // A key is small: read one byte more than the most a key can be, so that a big file is refused with words.
            val bytes = contentResolver.openInputStream(uri)?.use { it.readNBytes(KEY_READ_LIMIT) } ?: throw java.io.IOException()
            var name = "key"
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
            then(bytes, name)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.set_b_remote_file_unreadable), Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val REQ_KEY = 7
        const val KEY_READ_LIMIT = 64 * 1024 + 1
    }
}
