package com.whatcode.assistant

import com.whatcode.files.isSafeToOpen
import com.whatcode.ui.ui
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import com.whatcode.R
import com.whatcode.actions.ActionFormat
import com.whatcode.actions.ActionAlarms
import com.whatcode.actions.Actions
import com.whatcode.ui.AppTheme
import org.json.JSONArray
import org.json.JSONObject

/** Picks the file, asks for the password, and writes or reads the Assistant section's data. */
class PersonalTransferActivity : Activity() {

    private val importing get() = intent.getBooleanExtra(EXTRA_IMPORT, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val pick = if (importing) {
            Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
        } else {
            Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, "whatcode-assistant.wcdata")
        }
        startActivityForResult(pick.addCategory(Intent.CATEGORY_OPENABLE), 1)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return finish()
        if (!isSafeToOpen(uri, packageName)) return done(getString(R.string.personal_bad_file))
        if (!importing) {
            ask(R.string.personal_password_optional) { password ->
                run {
                    val plain = write().toString().toByteArray()
                    val bytes = if (password.isEmpty()) plain else PersonalBackup.seal(plain, password)
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("No stream")
                    getString(R.string.personal_exported)
                }
            }
            return
        }
        val bytes = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: return done(getString(R.string.personal_bad_file))
        fun read(password: String) = run {
            val plain = if (PersonalBackup.isSealed(bytes)) PersonalBackup.open(bytes, password) else bytes
            getString(R.string.personal_imported, merge(JSONObject(String(plain))))
        }
        if (PersonalBackup.isSealed(bytes)) ask(R.string.personal_password) { read(it) } else done(runCatching { read("") }.getOrElse { getString(R.string.personal_bad_file) })
    }

    /** Asks for a password and then does [work], which gives back what to say. */
    private fun ask(title: Int, work: (String) -> String) {
        val field = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(title)
            .setView(field)
            .setNegativeButton(R.string.common_cancel) { _, _ -> finish() }
            .setPositiveButton(R.string.common_save) { _, _ ->
                val password = field.text.toString()
                done(runCatching { work(password) }.getOrElse { getString(R.string.personal_bad_file) })
            }
            .setOnCancelListener { finish() }
            .show()
        AppTheme.styleDialog(dialog, this)
    }

    private fun done(words: String) {
        Toast.makeText(this, this.ui(words), Toast.LENGTH_LONG).show()
        finish()
    }

    private fun write(): JSONObject {
        val store = PersonalStore.of(this)
        val out = JSONObject()
        out.put(
            "todos",
            JSONArray(store.todos().map { JSONObject().put("text", it.text).put("done", it.done).put("due", it.due ?: 0L).put("repeat", it.repeat) }),
        )
        for (kind in PersonalStore.Kind.values()) {
            out.put(kind.table, JSONArray(store.list(kind).map { JSONObject().put("name", it.name).put("value", it.value) }))
        }
        out.put("actions", JSONArray(Actions.of(this).all().map { ActionFormat.write(it) }))
        return out
    }

    /** Adds what the file holds and is not saved yet; gives back how many items were added. */
    private fun merge(data: JSONObject): Int {
        val store = PersonalStore.of(this)
        // Before anything is added, so that routines from this file are never taken as ones already approved.
        val actions = Actions.of(this)
        var added = 0
        fun each(name: String, use: (JSONObject) -> Unit) {
            val array = data.optJSONArray(name) ?: return
            for (i in 0 until array.length()) use(array.getJSONObject(i))
        }
        each("todos") { item ->
            val text = item.getString("text")
            val due = item.optLong("due").takeIf { it > 0 }
            if (store.todos().none { it.text == text && it.due == due }) {
                val id = store.addTodo(text, due, Personal.repeat(item.optString("repeat")))
                if (item.optBoolean("done")) store.setDone(id, true)
                added++
            }
        }
        for (kind in PersonalStore.Kind.values()) {
            each(kind.table) { item ->
                val name = item.getString("name")
                var value = item.getString("value")
                if (kind == PersonalStore.Kind.SITES) value = Personal.target(value)
                if (store.list(kind).none { it.name == name && it.value == value }) {
                    store.add(kind, name, value)
                    added++
                }
            }
        }
        data.optJSONArray("actions")?.let { array ->
            for (i in 0 until array.length()) {
                val action = runCatching { ActionFormat.parse(array.getString(i)) }.getOrNull() ?: continue
                if (actions.get(action.name) == null) {
                    actions.save(action, approve = false)
                    added++
                }
            }
        }
        ActionAlarms.sync(this)
        Reminders.sync(this)
        return added
    }

    companion object {
        private const val EXTRA_IMPORT = "import"

        fun open(context: Context, importing: Boolean) =
            context.startActivity(Intent(context, PersonalTransferActivity::class.java).putExtra(EXTRA_IMPORT, importing))
    }
}
