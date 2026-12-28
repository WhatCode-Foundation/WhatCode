package com.whatcode.remote

import com.whatcode.ui.ui
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.ui.AppTheme
import java.util.UUID

/**
 * The pop-up that adds or edits one saved connection: where it is, how to log in (password, key, or ask each time), the
 * start folder, a Test button, and the Keys section for making, importing, picking and copying SSH keys. A saved
 * password is never shown again; leaving the box empty keeps it. [host] picks the key file.
 */
class RemoteConnectionDialog(
    private val activity: Activity,
    private val store: RemoteStore,
    private val host: Host,
    private val editing: RemoteConnection?,
    private val onChanged: () -> Unit,
) {
    interface Host {
        /** Lets the person pick a file and hands over its bytes (up to a little over the size of a key) and its name. */
        fun pickKeyFile(onPicked: (data: ByteArray, name: String) -> Unit)
    }

    private val palette = AppTheme.palette(activity)
    private val id = editing?.id ?: UUID.randomUUID().toString()
    private var protocol = editing?.protocol ?: RemoteConnection.Protocol.SFTP
    private var implicitTls = editing?.implicitTls ?: false
    private var auth = editing?.auth ?: RemoteConnection.Auth.PASSWORD
    private var keyId = editing?.keyId ?: ""
    private var saved = editing != null

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    private fun label(text: String) = TextView(activity).apply {
        this.text = context.ui(text)
        setTextColor(palette.muted)
        textSize = 12f
        setPadding(0, dp(12), 0, dp(2))
    }

    private fun field(hint: String, text: String = "", type: Int = InputType.TYPE_CLASS_TEXT) = EditText(activity).apply {
        this.hint = context.ui(hint)
        setText(text)
        setSingleLine()
        inputType = type
    }

    private fun chip(label: String, selected: Boolean, onClick: () -> Unit) = Button(activity).apply {
        text = context.ui(label)
        isAllCaps = false
        textSize = 13f
        setTextColor(palette.text)
        AppTheme.button(activity, this, palette, selected)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { onClick() }
    }

    private fun fill(parent: LinearLayout, views: List<Button>) {
        parent.removeAllViews()
        for (v in views) parent.addView(v, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
    }

    private fun toast(text: String) = Toast.makeText(activity, activity.ui(text), Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- the fields

    private val nameField = field(activity.getString(R.string.remote_hint_name), editing?.name ?: "")
    private val hostField = field(activity.getString(R.string.remote_hint_host), editing?.host ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
    private val portField = field("22", (editing?.port ?: RemoteConnection.defaultPort(protocol, implicitTls)).toString(), InputType.TYPE_CLASS_NUMBER)
    private val userField = field(activity.getString(R.string.remote_hint_user), editing?.user ?: "")
    private val passwordField = field(
        if (editing != null && store.hasPassword(id)) activity.getString(R.string.remote_hint_password_saved) else activity.getString(R.string.remote_password),
        "",
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
    )
    private val folderField = field("/", editing?.startFolder ?: "/")

    private val protocolRow = LinearLayout(activity)
    private val tlsRow = LinearLayout(activity)
    private val tlsBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val authRow = LinearLayout(activity)
    private val passwordBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val keyBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val keyLine = TextView(activity).apply { setTextColor(palette.text); textSize = 13f; setPadding(0, dp(4), 0, dp(6)) }
    private val keyRowOne = LinearLayout(activity)
    private val keyRowTwo = LinearLayout(activity)
    private val plainWarning = TextView(activity).apply {
        setTextColor(palette.accent)
        textSize = 12f
        setPadding(0, dp(10), 0, 0)
        text = activity.getString(R.string.remote_plain_ftp_warning)
    }
    private val status = TextView(activity).apply { setTextColor(palette.muted); textSize = 13f; setPadding(0, dp(6), 0, 0) }
    private lateinit var testButton: Button
    private lateinit var tester: RemoteTester

    private fun refresh() {
        fill(protocolRow, RemoteConnection.Protocol.values().map { p -> chip(p.label, p == protocol) { setProtocol(p) } })
        fill(tlsRow, listOf(chip(activity.getString(R.string.remote_tls_explicit), !implicitTls) { setImplicit(false) }, chip(activity.getString(R.string.remote_tls_implicit), implicitTls) { setImplicit(true) }))
        tlsBox.visibility = if (protocol == RemoteConnection.Protocol.FTPS) View.VISIBLE else View.GONE

        val choices = arrayListOf(chip(activity.getString(R.string.remote_password), auth == RemoteConnection.Auth.PASSWORD) { setAuth(RemoteConnection.Auth.PASSWORD) })
        if (protocol.usesSsh) choices.add(chip(activity.getString(R.string.remote_auth_key), auth == RemoteConnection.Auth.KEY) { setAuth(RemoteConnection.Auth.KEY) })
        choices.add(chip(activity.getString(R.string.remote_auth_ask), auth == RemoteConnection.Auth.ASK_EACH_TIME) { setAuth(RemoteConnection.Auth.ASK_EACH_TIME) })
        fill(authRow, choices)
        passwordBox.visibility = if (auth == RemoteConnection.Auth.PASSWORD) View.VISIBLE else View.GONE
        keyBox.visibility = if (auth == RemoteConnection.Auth.KEY) View.VISIBLE else View.GONE
        plainWarning.visibility = if (protocol == RemoteConnection.Protocol.FTP) View.VISIBLE else View.GONE
        refreshKey()
    }

    private fun setProtocol(p: RemoteConnection.Protocol) {
        val usual = portField.text.isBlank() || portField.text.toString().toIntOrNull()?.let { RemoteConnection.isUsualPort(it) } == true
        protocol = p
        if (p != RemoteConnection.Protocol.FTPS) implicitTls = false
        if (!p.usesSsh && auth == RemoteConnection.Auth.KEY) auth = RemoteConnection.Auth.PASSWORD
        if (usual) portField.setText(RemoteConnection.defaultPort(p, implicitTls).toString())
        refresh()
    }

    private fun setImplicit(on: Boolean) {
        val usual = portField.text.isBlank() || portField.text.toString().toIntOrNull()?.let { RemoteConnection.isUsualPort(it) } == true
        implicitTls = on
        if (usual) portField.setText(RemoteConnection.defaultPort(protocol, on).toString())
        refresh()
    }

    private fun setAuth(a: RemoteConnection.Auth) {
        auth = a
        refresh()
    }

    // ---------------------------------------------------------------- keys

    private fun refreshKey() {
        val key = store.keys().firstOrNull { it.id == keyId }
        if (key == null) keyId = ""
        keyLine.text = if (key == null) activity.getString(R.string.remote_no_key_picked) else "${key.name}   ${SshKeys.fingerprint(key.publicLine)}" +
            if (store.hasPrivateKey(key.id)) "" else activity.getString(R.string.remote_key_missing_private)
        fill(
            keyRowOne,
            listOf(chip(activity.getString(R.string.remote_choose), false) { chooseKey() }, chip(activity.getString(R.string.common_create), false) { askCreate() }, chip(activity.getString(R.string.remote_import), false) { importKey() }),
        )
        val copy = chip(activity.getString(R.string.remote_copy_public_key), false) { copyPublic() }
        val delete = chip(activity.getString(R.string.remote_delete_key), false) { deleteKey() }
        copy.isEnabled = key != null
        delete.isEnabled = key != null
        fill(keyRowTwo, listOf(copy, delete))
    }

    private fun chooseKey() {
        val keys = store.keys()
        if (keys.isEmpty()) {
            toast(activity.getString(R.string.remote_no_keys_yet))
            return
        }
        val dialog = AppTheme.dialogBuilder(activity).setTitle(activity.getString(R.string.remote_choose_key_title))
            .setItems(keys.map { it.name }.toTypedArray()) { _, which ->
                keyId = keys[which].id
                refreshKey()
            }
            .setNegativeButton(activity.getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, activity)
    }

    private fun copyPublic() {
        val key = store.keys().firstOrNull { it.id == keyId } ?: return
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(activity.getString(com.whatcode.R.string.sc_clip_ssh), key.publicLine))
        toast(activity.getString(R.string.remote_public_key_copied))
    }

    private fun deleteKey() {
        val key = store.keys().firstOrNull { it.id == keyId } ?: return
        val users = store.usersOfKey(key.id).filter { it.id != id }
        val also = if (users.isEmpty()) "" else activity.getString(R.string.remote_key_also_used, users.joinToString { it.name })
        confirm(activity.getString(R.string.remote_delete_key_title, key.name), activity.getString(R.string.remote_delete_key_message, also), activity.getString(R.string.common_delete)) {
            store.deleteKey(key.id)
            keyId = ""
            refreshKey()
            onChanged()
        }
    }

    private fun askCreate() {
        var type = SshKeys.Type.ED25519
        val name = field(activity.getString(R.string.remote_key_name_hint), "whatcode")
        val typeRow = LinearLayout(activity)
        // Each kind is a chip; picking one draws the row again so the chosen one shows.
        var drawTypes: () -> Unit = {}
        drawTypes = {
            val chips: List<Button> = SshKeys.Type.values().map { t ->
                chip(t.label, t == type) {
                    type = t
                    drawTypes()
                }
            }
            fill(typeRow, chips)
        }
        drawTypes()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(name)
            addView(label(activity.getString(R.string.remote_key_type_label)))
            addView(typeRow)
        }
        val dialog = AppTheme.dialogBuilder(activity).setTitle(activity.getString(R.string.remote_create_key_title)).setView(box)
            .setPositiveButton(activity.getString(R.string.common_create), null).setNegativeButton(activity.getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, activity)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val keyName = name.text.toString().trim()
            if (keyName.isEmpty()) {
                name.error = activity.getString(R.string.remote_give_key_name)
                return@setOnClickListener
            }
            dialog.dismiss()
            generate(keyName, type)
        }
    }

    private fun generate(name: String, type: SshKeys.Type) {
        val wait = AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.remote_making_key_title))
            .setMessage(if (type == SshKeys.Type.RSA) activity.getString(R.string.remote_making_key_rsa) else activity.getString(R.string.remote_making_key_wait))
            .setCancelable(false).show()
        AppTheme.styleDialog(wait, activity)
        Thread {
            val made = try { SshKeys.generate(type, name) } catch (e: Exception) { null }
            activity.runOnUiThread {
                if (wait.isShowing) wait.dismiss()
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (made == null) {
                    toast(activity.getString(R.string.remote_key_make_failed))
                } else {
                    val newId = UUID.randomUUID().toString()
                    store.addKey(newId, name, made)
                    keyId = newId
                    refreshKey()
                    onChanged()
                    toast(activity.getString(R.string.remote_key_made))
                }
            }
        }.start()
    }

    private fun importKey() {
        host.pickKeyFile { data, fileName -> askImport(data, fileName.substringBeforeLast('.').ifBlank { activity.getString(R.string.remote_imported_key) }, null) }
    }

    private fun askImport(data: ByteArray, suggested: String, problem: String?) {
        val name = field(activity.getString(R.string.remote_key_name_hint), suggested)
        val pass = field(activity.getString(R.string.remote_passphrase_hint), "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        if (problem != null) pass.error = problem
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(name)
            addView(pass)
        }
        val dialog = AppTheme.dialogBuilder(activity).setTitle(activity.getString(R.string.remote_import_key_title)).setView(box)
            .setPositiveButton(activity.getString(R.string.remote_import), null).setNegativeButton(activity.getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, activity)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val keyName = name.text.toString().trim()
            if (keyName.isEmpty()) {
                name.error = activity.getString(R.string.remote_give_key_name)
                return@setOnClickListener
            }
            val passphrase = pass.text.toString().ifEmpty { null }
            dialog.dismiss()
            Thread {
                val result = try { Result.success(SshKeys.import(data, passphrase, keyName)) } catch (e: RemoteException) { Result.failure(e) }
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    val key = result.getOrNull()
                    if (key != null) {
                        val newId = UUID.randomUUID().toString()
                        store.addKey(newId, keyName, key)
                        keyId = newId
                        refreshKey()
                        onChanged()
                        toast(activity.getString(R.string.remote_key_imported))
                    } else {
                        askImport(data, keyName, result.exceptionOrNull()?.message ?: activity.getString(R.string.remote_key_unreadable))
                    }
                }
            }.start()
        }
    }

    // ---------------------------------------------------------------- the pop-up

    private fun confirm(title: String, message: String, yes: String, then: () -> Unit) {
        val dialog = AppTheme.dialogBuilder(activity).setTitle(title).setMessage(activity.ui(message))
            .setPositiveButton(yes) { _, _ -> then() }.setNegativeButton(activity.getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(dialog, activity)
    }

    private fun build() = RemoteConnection(
        id = id,
        name = nameField.text.toString().trim(),
        protocol = protocol,
        host = hostField.text.toString().trim(),
        port = portField.text.toString().trim().toIntOrNull() ?: 0,
        user = userField.text.toString().trim(),
        auth = auth,
        keyId = if (auth == RemoteConnection.Auth.KEY) keyId else "",
        startFolder = folderField.text.toString().trim().ifEmpty { "/" },
        implicitTls = implicitTls && protocol == RemoteConnection.Protocol.FTPS,
    )

    /** Marks what is wrong; true when nothing is. */
    private fun valid(c: RemoteConnection): Boolean {
        val problems = c.problems()
        for (p in problems) {
            when (p.field) {
                RemoteConnection.Field.NAME -> nameField.error = p.message
                RemoteConnection.Field.HOST -> hostField.error = p.message
                RemoteConnection.Field.PORT -> portField.error = p.message
                RemoteConnection.Field.USER -> userField.error = p.message
                RemoteConnection.Field.START_FOLDER -> folderField.error = p.message
                RemoteConnection.Field.KEY, RemoteConnection.Field.AUTH -> {
                    status.setTextColor(palette.accent)
                    status.text = status.context.ui(p.message)
                }
            }
        }
        return problems.isEmpty()
    }

    fun show() {
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }
        val scroll = ScrollView(activity).apply { addView(col) }

        col.addView(label(activity.getString(R.string.remote_label_name))); col.addView(nameField)
        col.addView(label(activity.getString(R.string.remote_label_protocol))); col.addView(protocolRow)
        tlsBox.addView(label(activity.getString(R.string.remote_label_ftps_mode))); tlsBox.addView(tlsRow)
        col.addView(tlsBox)
        col.addView(plainWarning)
        col.addView(label(activity.getString(R.string.remote_label_server))); col.addView(hostField)
        col.addView(label(activity.getString(R.string.remote_label_port))); col.addView(portField)
        col.addView(label(activity.getString(R.string.remote_label_user))); col.addView(userField)
        col.addView(label(activity.getString(R.string.remote_label_login_with))); col.addView(authRow)
        passwordBox.addView(passwordField)
        col.addView(passwordBox)
        keyBox.addView(label(activity.getString(R.string.remote_label_keys)))
        keyBox.addView(keyLine)
        keyBox.addView(keyRowOne)
        keyBox.addView(keyRowTwo)
        col.addView(keyBox)
        col.addView(label(activity.getString(R.string.remote_label_start_folder))); col.addView(folderField)

        testButton = chip(activity.getString(R.string.remote_test_connection), false) {
            if (tester.running) {
                tester.cancel()
            } else {
                val c = build()
                if (valid(c)) tester.start(c, passwordField.text.toString().ifEmpty { null })
            }
        }
        tester = RemoteTester(activity, store, status) { busy -> testButton.text = if (busy) activity.getString(R.string.common_cancel) else activity.getString(R.string.remote_test_connection) }
        col.addView(testButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(14) })
        col.addView(status)
        refresh()

        val builder = AppTheme.dialogBuilder(activity).setTitle(if (editing == null) activity.getString(R.string.remote_new_connection) else activity.getString(R.string.remote_edit_connection))
            .setView(scroll).setPositiveButton(activity.getString(R.string.common_save), null).setNegativeButton(activity.getString(R.string.common_cancel), null)
        if (editing != null) builder.setNeutralButton(activity.getString(R.string.common_delete), null)
        val dialog = builder.show()
        AppTheme.styleDialog(dialog, activity)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val c = build()
            if (!valid(c)) return@setOnClickListener
            val warning = RemoteConnection.plainWarning(c)
            if (warning != null) confirm(activity.getString(R.string.remote_not_encrypted_title), warning, activity.getString(R.string.remote_save_anyway)) { commit(c, dialog) } else commit(c, dialog)
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            confirm(activity.getString(R.string.remote_delete_connection_title, editing?.name), activity.getString(R.string.remote_delete_connection_message), activity.getString(R.string.common_delete)) {
                store.delete(id)
                dialog.dismiss()
                onChanged()
            }
        }
        dialog.setOnDismissListener {
            tester.stop()
            // A server trusted during a test of a connection that was never saved is forgotten again.
            if (!saved) store.trust(id, null)
        }
    }

    private fun commit(c: RemoteConnection, dialog: AlertDialog) {
        store.save(c)
        saved = true
        val typed = passwordField.text.toString()
        if (c.auth == RemoteConnection.Auth.PASSWORD && typed.isNotEmpty()) store.setPassword(c.id, typed)
        dialog.dismiss()
        onChanged()
    }
}
