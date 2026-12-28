package com.whatcode.settings

import com.whatcode.ui.ui
import android.content.Intent
import android.net.Uri
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.R
import com.whatcode.editor.snippets.AbbreviationCursor
import com.whatcode.editor.snippets.Snippet
import com.whatcode.editor.snippets.SnippetFile
import com.whatcode.editor.snippets.UserSnippets
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The "Snippets" page, opened from Settings > Tools > Code editor: whether snippets can be put in, whether Tab does it after
 * the prefix of one, whether the snippets that come with the editor are on offer, and the person's own snippets, which
 * can be added, changed, deleted, and written to or read from a file. Each choice is saved at once.
 */
class SnippetsActivity : SettingsPage("Snippets") {

    private val settings by lazy { EditorSettings(this) }
    private var mine: List<Snippet> = emptyList()

    override fun onPrepare() {
        mine = UserSnippets.load(this)
    }

    override fun render() {
        content.removeAllViews()

        switchRow(
            getString(R.string.set_b_snip_title), settings.snippets,
            note = getString(R.string.set_b_snip_note),
        ) {
            settings.snippets = it
            render()
        }

        val on = settings.snippets
        content.addView(sectionTitle(getString(R.string.set_b_snip_section_which)))
        switchRow(
            getString(R.string.set_b_snip_builtin_title), settings.snippetsBuiltIn,
            note = getString(R.string.set_b_snip_builtin_note),
            enabled = on, why = getString(R.string.set_b_snip_why_enable),
        ) { settings.snippetsBuiltIn = it }

        content.addView(sectionTitle(getString(R.string.set_b_snip_section_putting)))
        switchRow(
            getString(R.string.set_b_snip_tab_title), settings.snippetsTab,
            note = getString(R.string.set_b_snip_tab_note),
            enabled = on, why = getString(R.string.set_b_snip_why_enable),
        ) { settings.snippetsTab = it }

        content.addView(sectionTitle(getString(R.string.set_b_snip_section_html_css)))
        switchRow(
            getString(R.string.set_b_snip_abbr_title), settings.abbreviations,
            note = getString(R.string.set_b_snip_abbr_note),
        ) {
            settings.abbreviations = it
            render()
        }
        content.addView(muted(getString(R.string.set_b_snip_abbr_cursor_label)))
        choices(AbbreviationCursor.entries.toList(), settings.abbreviationCursor, { it.label }, enabled = settings.abbreviations, why = getString(R.string.set_b_snip_abbr_why_enable)) {
            settings.abbreviationCursor = it
        }
        content.addView(muted(getString(R.string.set_b_snip_abbr_cursor_note)))

        yourSnippets()

        defaultsSection(
            getString(R.string.set_b_snip_reset_question),
            getString(R.string.set_b_snip_reset_done),
        ) { settings.resetSnippets() }
    }

    // ------------------------------------------------------------------ the person's own snippets

    private fun yourSnippets() {
        content.addView(sectionTitle(getString(R.string.set_b_snip_section_yours)))
        content.addView(
            muted(
                if (mine.isEmpty()) getString(R.string.set_b_snip_empty)
                else getString(R.string.set_b_snip_count, mine.size, SnippetFile.MAX_SNIPPETS)
            )
        )
        for ((i, s) in mine.withIndex()) {
            val row = wide("${s.prefix}   ·   ${s.name.ifEmpty { getString(R.string.set_b_snip_no_name) }}   ·   ${s.lang ?: getString(R.string.set_b_snip_every_lang)}") {
                edit(i)
            }.apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            content.addView(row, rowParams())
        }
        val add = wide(getString(R.string.set_b_snip_add)) { edit(-1) }
        add.setTextColor(colorAccent)
        content.addView(add, rowParams())

        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(wide(getString(R.string.set_b_snip_export)) { saveFile() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(0, 0, dp(8), 0) })
        line.addView(wide(getString(R.string.set_b_snip_import)) { openFile() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        content.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(8), 0, 0)
        })
        content.addView(muted(getString(R.string.set_b_snip_file_note)).apply { setPadding(0, dp(8), 0, dp(4)) })
    }

    private fun rowParams() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, 0) }

    /** Writes a snippet ([at] -1), or changes or deletes the one at [at]. */
    private fun edit(at: Int) {
        if (at < 0 && mine.size >= SnippetFile.MAX_SNIPPETS) {
            toast(getString(R.string.set_b_snip_limit_reached, SnippetFile.MAX_SNIPPETS))
            return
        }
        val others = if (at < 0) mine else mine.filterIndexed { i, _ -> i != at }
        editSnippet(
            this, mine.getOrNull(at), others,
            onSave = { s ->
                store(if (at < 0) mine + s else mine.toMutableList().also { it[at] = s })
                toast(getString(R.string.set_b_snip_saved, s.prefix))
            },
            onDelete = if (at < 0) null else ({
                store(others)
                toast(getString(R.string.set_b_snip_deleted))
            }),
        )
    }

    private fun store(list: List<Snippet>) {
        mine = list
        UserSnippets.save(this, list)
        cancelReset()
        render()
    }

    // ------------------------------------------------------------------ files

    private fun saveFile() {
        if (mine.isEmpty()) {
            toast(getString(R.string.set_b_snip_none_to_export))
            return
        }
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "whatcode-snippets.json")
        }
        try {
            startActivityForResult(i, REQ_SAVE)
        } catch (_: Exception) {
            toast(getString(R.string.set_b_snip_no_save_app))
        }
    }

    private fun openFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, REQ_OPEN)
        } catch (_: Exception) {
            toast(getString(R.string.set_b_snip_no_open_app))
        }
    }

    /** Writes the file on another thread; the answer is shown when it is done. */
    private fun writeFile(uri: Uri) {
        val text = SnippetFile.export(mine)
        val count = mine.size
        Thread {
            val msg = try {
                val out = contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException(getString(R.string.set_b_snip_file_unopened))
                out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                getString(R.string.set_b_snip_exported, count)
            } catch (e: Exception) {
                getString(R.string.set_b_snip_save_failed, e.message ?: e.javaClass.simpleName)
            }
            runOnUiThread { if (!isFinishing) toast(msg) }
        }.start()
    }

    /** Reads the file on another thread, then asks before its snippets are added. */
    private fun readFile(uri: Uri) {
        Thread {
            val outcome = load(uri)
            runOnUiThread { if (!isFinishing) offer(outcome) }
        }.start()
    }

    /** The text of the file at [uri], or why it could not be read. */
    private fun load(uri: Uri): Pair<String?, String?> {
        val text = try {
            val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(getString(R.string.set_b_snip_file_unopened))
            input.use { stream ->
                // Stop as soon as the file is longer than a file of snippets can be, without reading the rest of it.
                val bytes = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = stream.read(chunk)
                    if (n < 0) break
                    if (bytes.size() + n > SnippetFile.MAX_BYTES) return@use null
                    bytes.write(chunk, 0, n)
                }
                String(bytes.toByteArray(), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            return null to getString(R.string.set_b_snip_open_failed, e.message ?: e.javaClass.simpleName)
        }
        return if (text == null) null to getString(R.string.set_b_snip_file_too_big) else text to null
    }

    private fun offer(outcome: Pair<String?, String?>) {
        val text = outcome.first
        if (text == null) {
            toast(outcome.second ?: getString(R.string.set_b_snip_could_not_open))
            return
        }
        val imported = SnippetFile.import(text)
        val read = imported.read
        if (read == null) {
            AppTheme.dialogBuilder(this)
                .setTitle(getString(R.string.set_b_snip_not_imported))
                .setMessage(this.ui(imported.error.orEmpty()))
                .setPositiveButton(getString(R.string.set_b_snip_ok), null)
                .show().also { AppTheme.styleDialog(it, this) }
            return
        }
        val merged = SnippetFile.merge(mine, read.snippets)
        val parts = ArrayList<String>()
        if (merged.added > 0) parts.add(getString(R.string.set_b_snip_import_added, merged.added))
        if (merged.replaced > 0) parts.add(getString(R.string.set_b_snip_import_replaced, merged.replaced))
        if (merged.dropped > 0) parts.add(getString(R.string.set_b_snip_import_dropped, merged.dropped))
        if (read.skipped > 0) parts.add(getString(R.string.set_b_snip_import_skipped, read.skipped))
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.set_b_snip_import_title, read.snippets.size))
            .setMessage(parts.joinToString(", ").replaceFirstChar { it.uppercase() } + ".")
            .setPositiveButton(getString(R.string.set_b_snip_import_button)) { _, _ ->
                store(merged.list)
                toast(getString(R.string.set_b_snip_imported))
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun toast(msg: String) = Toast.makeText(this, this.ui(msg), Toast.LENGTH_SHORT).show()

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
