package com.whatcode.keys

import com.whatcode.ui.ui
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.editor.Highlighter
import com.whatcode.editor.Lang
import com.whatcode.settings.EditorSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The "Key Editor" page, opened from Settings > Tools > Code editor. It lists the keys of both rows above the
 * keyboard in order. Each key has buttons to move it up or down (long-press to jump to the start or end)
 * and to remove it; "Add key" opens a panel under the row with every built-in key and a field for a key that
 * types any text. Every change is saved at once, and the editor screen picks it up when you go back to it.
 * The menu's "Edit keys" shortcut ([KeyEditor]) edits the same saved layout.
 *
 * With "Change keys by language" on, the page can also edit the keys of one language at a time: pick it under
 * "Editing keys for", and the rows below are the ones that language shows (see [KeyLayout.rowsFor]).
 */
class KeyEditorActivity : SettingsPage("Key Editor") {

    private val prefs by lazy { getSharedPreferences(KeyLayout.PREFS, MODE_PRIVATE) }
    private val settings by lazy { EditorSettings(this) }
    private lateinit var rows: List<MutableList<String>>

    /** The language whose keys are being edited, or null for the layout used by every language. */
    private var target: Lang? = null

    /** The row whose add panel is open, or -1. */
    private var adding = -1
    private var pendingText = ""

    /** The row whose "Return to default" is waiting for a second tap, or -1. */
    private var confirmRow = -1

    override fun onPrepare() {
        loadRows()
    }

    private fun toast(msg: String) = Toast.makeText(this, this.ui(msg), Toast.LENGTH_SHORT).show()

    /** Reads the rows of the language being edited (or the layout for all languages) from the saved settings. */
    private fun loadRows() {
        val t = target
        rows = KeyLayout.rowsFor(prefs, t, t != null)
    }

    /** What "return to default" gives for a row: the default keys, or the built-in keys of the language. */
    private fun defaultRow(i: Int): List<String> {
        val t = target ?: return if (i == 0) KeyLayout.DEFAULT_ROW1 else KeyLayout.DEFAULT_ROW2
        return KeyLayout.baseRows(prefs, t)[i]
    }

    /** Saves the layout. Any pending "return to default" question is dropped, since something else was done. */
    private fun persist() {
        val t = target
        if (t == null) KeyLayout.save(prefs, rows) else KeyLayout.saveFor(prefs, t, rows)
        confirmRow = -1
        cancelReset()
    }

    // ------------------------------------------------------------------ drawing the page

    /** Redraws the whole page from [rows], keeping the scroll position. */
    override fun render() {
        val y = scroll.scrollY
        content.removeAllViews()

        renderLanguageSection()

        content.addView(
            muted(getString(R.string.keys_editor_intro))
        )

        for (i in 0..1) renderRow(i)

        defaultsSection(
            question = getString(R.string.keys_reset_message),
            done = getString(R.string.keys_keys_returned_default),
            label = getString(R.string.keys_return_both_default),
            onAsk = { confirmRow = -1 },
        ) {
            val t = target
            if (t == null) {
                rows[0].clear()
                rows[0].addAll(KeyLayout.DEFAULT_ROW1)
                rows[1].clear()
                rows[1].addAll(KeyLayout.DEFAULT_ROW2)
                persist()
            } else {
                // Forget what was saved for this language; it goes back to its built-in keys.
                KeyLayout.clearFor(prefs, t)
                loadRows()
            }
            adding = -1
        }

        scroll.post { scroll.scrollTo(0, y) }
    }

    /** The switch for keys by language and, when it is on, the choice of which language's keys are shown below. */
    private fun renderLanguageSection() {
        content.addView(toggle(getString(R.string.keys_by_language), settings.keysByLanguage) { on ->
            settings.keysByLanguage = on
            if (!on && target != null) {
                target = null
                loadRows()
            }
            adding = -1
            confirmRow = -1
            pendingText = ""
            render()
        })
        content.addView(muted(getString(R.string.keys_by_language_help)))
        if (!settings.keysByLanguage) return

        content.addView(sectionTitle(getString(R.string.keys_editing_for_title)))
        content.addView(wideRow("${target?.name ?: getString(R.string.keys_all_languages)}  ▾") { pickTarget() })
        val t = target
        content.addView(
            muted(
                when {
                    t == null -> getString(R.string.keys_all_languages_desc)
                    KeyLayout.hasSaved(prefs, t) -> getString(R.string.keys_lang_changed, t.name)
                    KeyLayout.hasPreset(t) -> getString(R.string.keys_lang_preset, t.name)
                    else -> getString(R.string.keys_lang_same, t.name)
                }
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
    }

    private fun pickTarget() {
        val langs = Highlighter.languages
        val labels = arrayOf(getString(R.string.keys_all_languages)) + langs.map {
            it.name + when {
                KeyLayout.hasSaved(prefs, it) -> getString(R.string.keys_lang_suffix_changed)
                KeyLayout.hasPreset(it) -> getString(R.string.keys_lang_suffix_preset)
                else -> ""
            }
        }
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.keys_edit_keys_for))
            .setItems(labels) { _, which ->
                target = if (which == 0) null else langs[which - 1]
                loadRows()
                adding = -1
                confirmRow = -1
                cancelReset()
                pendingText = ""
                render()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    /** A full-width, left-aligned button. */
    private fun wideRow(label: String, onClick: () -> Unit): Button = button(label, onClick).apply {
        textSize = 15f
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(dp(16), 0, dp(16), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
    }

    private fun renderRow(i: Int) {
        val row = rows[i]
        content.addView(sectionTitle(getString(R.string.keys_row_header, i + 1, row.size, getString(if (row.size == 1) R.string.keys_key_upper else R.string.keys_keys_upper))))

        if (row.isEmpty()) content.addView(muted(getString(R.string.keys_row_empty)))

        row.forEachIndexed { pos, id ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = AppTheme.card(this@KeyEditorActivity, palette, 12f)
                setPadding(dp(6), 0, dp(6), 0)
            }
            line.addView(
                TextView(this).apply {
                    text = "${pos + 1}.  ${KeyLayout.nameOf(id)}"
                    setTextColor(colorText)
                    textSize = 14f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(12), 0, dp(4), 0)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            line.addView(
                small("↑", getString(R.string.keys_move_up), pos > 0,
                    { move(i, pos, pos - 1) }, { move(i, pos, 0) }),
                LinearLayout.LayoutParams(dp(44), dp(44))
            )
            line.addView(
                small("↓", getString(R.string.keys_move_down), pos < row.size - 1,
                    { move(i, pos, pos + 1) }, { move(i, pos, row.size - 1) }),
                LinearLayout.LayoutParams(dp(44), dp(44))
            )
            line.addView(
                small("×", getString(R.string.keys_remove), true, {
                    row.removeAt(pos)
                    persist()
                    render()
                }).apply { textSize = 22f },
                LinearLayout.LayoutParams(dp(44), dp(44))
            )
            content.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { setMargins(0, 0, 0, dp(4)) })
        }

        // Add key (opens a panel under the list) and Return to default for just this row.
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(
            half(getString(if (adding == i) R.string.keys_close_add_panel else R.string.keys_add_key)) {
                adding = if (adding == i) -1 else i
                pendingText = ""
                confirmRow = -1
                cancelReset()
                render()
            },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(0, 0, dp(8), 0) }
        )
        actions.addView(
            half(getString(if (confirmRow == i) R.string.keys_tap_again_confirm else R.string.keys_return_to_default)) {
                if (confirmRow == i) {
                    row.clear()
                    row.addAll(defaultRow(i))
                    adding = -1
                    persist()
                    toast(getString(R.string.keys_row_returned_default, i + 1))
                } else {
                    confirmRow = i
                    cancelReset()
                }
                render()
            }.apply { if (confirmRow == i) setTextColor(colorAccent) },
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )
        content.addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, 0) })

        if (adding == i) renderAddPanel(i)
    }

    /** A centred button for two side by side. */
    private fun half(label: String, onClick: () -> Unit): Button = button(label, onClick).apply {
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dp(8), 0, dp(8), 0)
    }

    /** A small square button used inside a key's line. Disabled buttons are dimmed and do nothing. */
    private fun small(
        label: String,
        description: String,
        enabled: Boolean,
        onClick: () -> Unit,
        onLong: (() -> Unit)? = null,
    ): Button = button(label) { if (enabled) onClick() }.apply {
        textSize = 17f
        contentDescription = context.ui(description)
        background = AppTheme.pressable(this@KeyEditorActivity, colorKeyHi, palette.ripple, 9f, palette.outline)
        setPadding(0, 0, 0, 0)
        alpha = if (enabled) 1f else 0.3f
        if (enabled && onLong != null) setOnLongClickListener { onLong(); true }
    }

    private fun move(i: Int, from: Int, to: Int) {
        val row = rows[i]
        val key = row.removeAt(from)
        row.add(to.coerceIn(0, row.size), key)
        persist()
        render()
    }

    private fun renderAddPanel(i: Int) {
        val row = rows[i]
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBar)
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        panel.addView(TextView(this).apply {
            text = getString(R.string.keys_add_to_row, i + 1)
            setTextColor(colorAccent)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(8))
        })

        // A key that types any text or symbol.
        val input = EditText(this).apply {
            hint = getString(R.string.keys_text_key_hint_short)
            setHintTextColor(colorMuted)
            setTextColor(colorText)
            textSize = 15f
            setSingleLine()
            setText(pendingText)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    pendingText = s?.toString() ?: ""
                }
            })
        }
        val textLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        textLine.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        textLine.addView(
            button(getString(R.string.keys_add)) {
                if (pendingText.isEmpty()) {
                    toast(getString(R.string.keys_type_key_text))
                } else if (row.size >= KeyLayout.MAX_KEYS) {
                    toast(getString(R.string.keys_row_max, KeyLayout.MAX_KEYS))
                } else {
                    row.add("t:$pendingText")
                    pendingText = ""
                    persist()
                    render()
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { setMargins(dp(8), 0, 0, 0) }
        )
        panel.addView(textLine)

        panel.addView(TextView(this).apply {
            text = getString(R.string.keys_pick_builtin)
            setTextColor(colorMuted)
            textSize = 13f
            setPadding(0, dp(12), 0, dp(6))
        })
        for ((id, name) in KeyLayout.BUILTIN) {
            panel.addView(
                wideRow(name) {
                    if (row.size >= KeyLayout.MAX_KEYS) {
                        toast(getString(R.string.keys_row_max, KeyLayout.MAX_KEYS))
                    } else {
                        row.add(id)
                        persist()
                        render()
                    }
                }.apply {
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply { setMargins(0, 0, 0, dp(4)) }
                }
            )
        }
        panel.addView(
            button(getString(R.string.keys_done)) {
                adding = -1
                pendingText = ""
                render()
            }.apply {
                setTextColor(colorAccent)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { setMargins(0, dp(8), 0, 0) }
        )

        content.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, 0) })
    }
}
