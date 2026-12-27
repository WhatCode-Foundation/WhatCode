package com.whatcode.settings

import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.editor.IndentDefault
import com.whatcode.ui.SettingsPage

/**
 * The "Typing" page, opened from Settings > Tools > Code editor. It has the switches for closing brackets and quotes as
 * you type and for smart indentation, the choice of indentation for files that show no pattern of their own, the
 * switches for tags in HTML, XML and SVG (closing, splitting on Enter, renaming a pair, quoting attribute values), for highlighting matching
 * brackets and tags, and for the clipboard, the switch for wrapping long lines, the switch for trimming whitespace on save, the switch for the shortcuts of a hardware
 * keyboard, and it lists the keyboard shortcuts. Each choice is
 * saved at once; the editor screen reads them when it is shown again.
 */
class TypingActivity : SettingsPage("Typing") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(toggle(getString(R.string.set_b_type_auto_close_title), settings.autoClose) { settings.autoClose = it })
        content.addView(muted(getString(R.string.set_b_type_auto_close_note)))

        content.addView(toggle(getString(R.string.set_b_type_smart_indent_title), settings.smartIndent) {
            settings.smartIndent = it
            render()
        })
        content.addView(muted(getString(R.string.set_b_type_smart_indent_note)))

        content.addView(sectionTitle(getString(R.string.set_b_type_section_tags)))
        content.addView(toggle(getString(R.string.set_b_type_close_tags_title), settings.closeTags) { settings.closeTags = it })
        content.addView(muted(getString(R.string.set_b_type_close_tags_note)))
        content.addView(toggle(getString(R.string.set_b_type_split_tags_title), settings.splitTags, enabled = settings.smartIndent, why = getString(R.string.set_b_type_split_tags_why)) {
            settings.splitTags = it
        })
        content.addView(muted(getString(R.string.set_b_type_split_tags_note)))
        content.addView(toggle(getString(R.string.set_b_type_rename_tags_title), settings.renameTags) { settings.renameTags = it })
        content.addView(muted(getString(R.string.set_b_type_rename_tags_note)))

        content.addView(toggle(getString(R.string.set_b_type_quote_attrs_title), settings.quoteAttributes) { settings.quoteAttributes = it })
        content.addView(muted(getString(R.string.set_b_type_quote_attrs_note)))

        content.addView(sectionTitle(getString(R.string.set_b_type_section_matching)))
        content.addView(toggle(getString(R.string.set_b_type_match_title), settings.matchHighlight) { settings.matchHighlight = it })
        content.addView(muted(getString(R.string.set_b_type_match_note)))

        content.addView(sectionTitle(getString(R.string.set_b_type_section_clipboard)))
        content.addView(toggle(getString(R.string.set_b_type_whole_line_title), settings.wholeLineClipboard) { settings.wholeLineClipboard = it })
        content.addView(muted(getString(R.string.set_b_type_whole_line_note)))
        content.addView(toggle(getString(R.string.set_b_type_plain_paste_title), settings.plainPaste) { settings.plainPaste = it })
        content.addView(muted(getString(R.string.set_b_type_plain_paste_note)))

        content.addView(sectionTitle(getString(R.string.set_b_txt_section_indent)))
        content.addView(muted(getString(R.string.set_b_type_indent_note1)))
        for (option in IndentDefault.values()) {
            content.addView(
                choice(option.label, option == settings.indentDefault) { settings.indentDefault = option },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, dp(4), 0, 0) }
            )
        }
        content.addView(muted(getString(R.string.set_b_type_indent_note2)))

        content.addView(sectionTitle(getString(R.string.set_b_type_section_long_lines)))
        content.addView(toggle(getString(R.string.set_b_type_word_wrap_title), settings.wordWrap) { settings.wordWrap = it })
        content.addView(muted(getString(R.string.set_b_type_word_wrap_note)))

        content.addView(sectionTitle(getString(R.string.set_b_type_section_saving)))
        content.addView(toggle(getString(R.string.set_b_type_trim_title), settings.trimOnSave) { settings.trimOnSave = it })
        content.addView(muted(getString(R.string.set_b_type_trim_note)))

        content.addView(sectionTitle(getString(R.string.set_b_type_section_dictation)))
        content.addView(toggle(getString(R.string.set_b_type_dictation_title), settings.codeDictation) { settings.codeDictation = it })
        content.addView(muted(getString(R.string.set_b_type_dictation_note)))

        content.addView(sectionTitle(getString(R.string.set_b_type_section_hw_kb)))
        content.addView(toggle(getString(R.string.set_b_type_hw_kb_title), settings.hardwareShortcuts) { settings.hardwareShortcuts = it })
        content.addView(muted(getString(R.string.set_b_type_hw_kb_note)))
        content.addView(sectionTitle(getString(R.string.set_b_type_section_shortcuts)))
        content.addView(muted(getString(R.string.set_b_type_shortcuts_list)))

        defaultsSection(
            getString(R.string.set_b_type_reset_question),
            getString(R.string.set_b_type_reset_done)
        ) { settings.resetTyping() }
    }
}
