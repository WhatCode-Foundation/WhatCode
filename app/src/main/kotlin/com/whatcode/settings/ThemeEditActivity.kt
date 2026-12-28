package com.whatcode.settings

import com.whatcode.ui.ui
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.R
import com.whatcode.editor.SyntaxRole
import com.whatcode.plugins.PluginTheme
import com.whatcode.plugins.toAccent
import com.whatcode.ui.AccentRegistry
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Hex
import com.whatcode.ui.SettingsPage
import com.whatcode.ui.ThemeColor
import com.whatcode.ui.ThemeFile
import com.whatcode.ui.ThemeMode
import com.whatcode.ui.ThemeSyntax

/**
 * The visual editor of one theme: its name, and for the light and the dark theme the accent, the colours of the
 * screens and the colours of code, with a picture of the editor. The same theme can be edited as JSON. Nothing is
 * saved until **Save theme** is tapped.
 */
class ThemeEditActivity : SettingsPage("Edit theme") {

    private val settings by lazy { AppearanceSettings(this) }
    private var id: String? = null
    private lateinit var draft: PluginTheme
    private var saved = ""
    private var editingLight: Boolean? = null

    /** The key of the row whose colour editor is open. */
    private var open: String? = null

    override fun onPrepare() {
        val wanted = intent.getStringExtra(EXTRA_ID)
        val existing = UserThemes.load(this).firstOrNull { it.id == wanted }
        id = existing?.id
        draft = existing ?: PluginTheme("new", getString(R.string.set_b_tedit_default_name), null, null, emptyMap(), emptyMap())
        saved = ThemeFile.writeOne(draft)
    }

    override fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        val light = editingLight ?: AppTheme.resolvedLight(this).also { editingLight = it }
        val accent = draft.toAccent("draft")
        val palette = AppTheme.buildPalette(light, accent, settings.pureBlack)

        content.addView(
            EditorPreviewView(this, if (light) ThemeMode.LIGHT else ThemeMode.DARK, settings, accent, ThemeSyntax(draft.syntaxLight, draft.syntaxDark)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        content.addView(sectionTitle(getString(R.string.set_b_tedit_section_name)))
        content.addView(nameField())

        content.addView(sectionTitle(getString(R.string.set_b_syntax_section_theme)))
        val sides = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, forLight) in listOf(getString(R.string.set_b_syntax_light) to true, getString(R.string.set_b_syntax_dark) to false)) {
            sides.addView(button(label, light == forLight) {
                editingLight = forLight
                open = null
                render()
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(0, 0, dp(8), 0) })
        }
        content.addView(sides)

        val own = if (light) draft.accentLight else draft.accentDark
        content.addView(sectionTitle(getString(R.string.set_b_tedit_section_accent)))
        colorRow("accent", getString(R.string.set_b_tedit_accent), own, palette.accent, palette.editor) { set(light, accent = true, color = it) }

        content.addView(sectionTitle(getString(R.string.set_b_tedit_section_screen)))
        content.addView(muted(getString(R.string.set_b_tedit_screen_note)))
        val colors = if (light) draft.colorsLight else draft.colorsDark
        for (role in ThemeColor.values()) {
            colorRow(role.key, role.label, colors[role], shown(palette, role), palette.editor) { set(light, screen = role, color = it) }
        }

        content.addView(sectionTitle(getString(R.string.set_b_tedit_section_syntax)))
        val code = if (light) draft.syntaxLight else draft.syntaxDark
        for (role in SyntaxRole.values()) {
            colorRow("code.${role.key}", role.label, code[role], code[role] ?: role.defaultColor(light), palette.editor) { set(light, syntax = role, color = it) }
        }

        content.addView(sectionTitle(getString(R.string.set_b_tedit_section_file)))
        content.addView(wide(getString(R.string.set_b_tedit_edit_json)) { editJson() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        content.addView(
            button(getString(R.string.set_b_tedit_save), true) { save() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(12), 0, 0) }
        )
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun shown(p: AppTheme.Palette, role: ThemeColor): Int = when (role) {
        ThemeColor.BACKGROUND -> p.background
        ThemeColor.SURFACE -> p.surface
        ThemeColor.RAISED -> p.raised
        ThemeColor.RAIL -> p.rail
        ThemeColor.EDITOR -> p.editor
        ThemeColor.CODE -> p.code
        ThemeColor.KEY -> p.key
        ThemeColor.KEY_PRESSED -> p.keyPressed
        ThemeColor.OUTLINE -> p.outline
        ThemeColor.TEXT -> p.text
        ThemeColor.MUTED -> p.muted
        ThemeColor.STATUS -> p.status
    }

    private fun nameField(): View = EditText(this).apply {
        setText(draft.name)
        setTextColor(colorText)
        textSize = 16f
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(40))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = AppTheme.rounded(this@ThemeEditActivity, palette.surface, 12f, palette.outline)
        contentDescription = getString(R.string.set_b_tedit_name_desc)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                draft = ThemeFile.copy(draft, name = s?.toString().orEmpty())
            }
        })
    }

    /** One colour: its name, what it is now, and under it the colour editor when it is open. */
    private fun colorRow(key: String, label: String, chosen: Int?, now: Int, back: Int, save: (Int?) -> Unit) {
        val row = wide("●  $label   ·   ${chosen?.let { Hex.format(it) } ?: getString(R.string.set_b_syntax_default)}") {
            open = if (open == key) null else key
            render()
        }
        val words = android.text.SpannableString(row.text)
        words.setSpan(android.text.style.ForegroundColorSpan(now), 0, 1, 0)
        row.text = row.context.ui(words)
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, 0, 0, dp(4)) })
        if (open != key) return
        content.addView(colorEditor(
            label, chosen ?: now, label, Typeface.MONOSPACE, back,
            judge = { it to Hex.format(it) },
            onUse = { save(it); open = null; render() },
            onDefault = { save(null); open = null; render() },
            onCancel = { open = null; render() },
        ))
    }

    private fun <K> Map<K, Int>.with(key: K, color: Int?): Map<K, Int> = if (color == null) this - key else this + (key to color)

    private fun set(light: Boolean, color: Int?, accent: Boolean = false, screen: ThemeColor? = null, syntax: SyntaxRole? = null) {
        val d = draft
        draft = PluginTheme(
            d.id, d.name,
            if (accent && light) color else d.accentLight,
            if (accent && !light) color else d.accentDark,
            if (syntax != null && light) d.syntaxLight.with(syntax, color) else d.syntaxLight,
            if (syntax != null && !light) d.syntaxDark.with(syntax, color) else d.syntaxDark,
            if (screen != null && light) d.colorsLight.with(screen, color) else d.colorsLight,
            if (screen != null && !light) d.colorsDark.with(screen, color) else d.colorsDark,
        )
    }

    private fun editJson() {
        val input = EditText(this).apply {
            setText(ThemeFile.writeOne(draft))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = Typeface.MONOSPACE
            textSize = 13f
            gravity = Gravity.TOP
            maxLines = 16
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle(getString(R.string.set_b_tedit_json_title)).setView(input)
            .setPositiveButton(getString(R.string.set_b_tedit_apply), null).setNegativeButton(getString(R.string.common_cancel), null).create()
        dialog.show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val read = ThemeFile.read(input.text.toString())
            val theme = read.themes.singleOrNull()
            if (theme == null) input.error = read.error ?: getString(R.string.set_b_tedit_json_one_error) else {
                // The id stays, so a theme in use stays in use.
                draft = ThemeFile.copy(theme, id = draft.id)
                open = null
                dialog.dismiss()
                render()
            }
        }
    }

    private fun save() {
        val mine = UserThemes.load(this)
        if (id == null && mine.size >= ThemeFile.MAX_THEMES) return toast(getString(R.string.set_b_tedit_limit_reached, ThemeFile.MAX_THEMES))
        val name = draft.name.trim()
        val theme = ThemeFile.copy(draft, id ?: ThemeFile.freeId(name, mine.map { it.id }), name)
        val check = ThemeFile.read(ThemeFile.writeOne(theme))
        if (check.error != null) {
            return toast(if (name.isEmpty()) getString(R.string.set_b_tedit_need_name) else getString(R.string.set_b_tedit_need_color))
        }
        UserThemes.save(this, ThemeFile.merge(mine, check.themes).list)
        // A theme in use shows its new colours at once.
        val key = ThemeFile.keyOf(theme.id)
        if (settings.accent.key == key) settings.accent = AccentRegistry.from(key)
        saved = ThemeFile.writeOne(draft)
        toast(getString(R.string.set_b_tedit_saved, name))
        finish()
    }

    private fun toast(message: String) = Toast.makeText(this, this.ui(message), Toast.LENGTH_SHORT).show()

    /** Leaving with changes that are not saved asks first. */
    override fun finish() {
        if (!::draft.isInitialized || ThemeFile.writeOne(draft) == saved) return super.finish()
        AppTheme.dialogBuilder(this).setTitle(getString(R.string.set_b_tedit_discard_title))
            .setPositiveButton(getString(R.string.set_b_tedit_discard)) { _, _ ->
                saved = ThemeFile.writeOne(draft)
                finish()
            }
            .setNegativeButton(getString(R.string.set_b_tedit_keep_editing), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    companion object {
        const val EXTRA_ID = "theme_id"
    }
}
