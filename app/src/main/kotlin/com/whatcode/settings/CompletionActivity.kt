package com.whatcode.settings

import android.content.Intent
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.ui.SettingsPage

/**
 * The "Completion" page, opened from Settings > Tools > Code editor: whether words from the open files are suggested while
 * you type, how many letters it waits for, how long it waits after the last one, whether the other open tabs are
 * read, and whether Enter takes a suggestion. Each choice is saved at once; the editor screen reads it when it is
 * shown again.
 */
class CompletionActivity : SettingsPage("Completion") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        switchRow(
            getString(R.string.set_a_cmp_suggest), settings.completion,
            note = getString(R.string.set_a_cmp_suggest_note),
        ) {
            settings.completion = it
            render()
        }

        val on = settings.completion
        content.addView(sectionTitle(getString(R.string.set_a_cmp_section_when)))
        numberRow(
            getString(R.string.set_a_cmp_min_letters), settings.completionMinLetters, listOf(1, 2, 3, 4), EditorSettings.MIN_COMPLETION_MIN,
            EditorSettings.MAX_COMPLETION_MIN,
            show = { if (it == 1) getString(R.string.set_a_cmp_one_letter) else getString(R.string.set_a_cmp_letters_fmt, it) },
            note = getString(R.string.set_a_cmp_min_letters_note),
            enabled = on, why = getString(R.string.set_a_cmp_turn_on_why),
        ) { settings.completionMinLetters = it }
        numberRow(
            getString(R.string.set_a_cmp_delay), settings.completionDelay, listOf(0, 150, 250, 500), 0, EditorSettings.MAX_COMPLETION_DELAY,
            show = { if (it == 0) getString(R.string.set_a_cmp_no_wait) else getString(R.string.set_a_fmt_ms, it) },
            note = getString(R.string.set_a_cmp_delay_note),
            enabled = on, why = getString(R.string.set_a_cmp_turn_on_why),
        ) { settings.completionDelay = it }

        content.addView(sectionTitle(getString(R.string.set_a_cmp_section_where)))
        switchRow(
            getString(R.string.set_a_cmp_other_files), settings.completionOtherFiles, enabled = on, why = getString(R.string.set_a_cmp_turn_on_why),
            note = getString(R.string.set_a_cmp_other_files_note),
        ) { settings.completionOtherFiles = it }

        content.addView(sectionTitle(getString(R.string.set_a_cmp_section_keys)))
        switchRow(
            getString(R.string.set_a_cmp_enter), settings.completionEnter, enabled = on, why = getString(R.string.set_a_cmp_turn_on_why),
            note = getString(R.string.set_a_cmp_enter_note),
        ) { settings.completionEnter = it }

        content.addView(sectionTitle(getString(R.string.set_a_cmp_section_lsp)))
        content.addView(muted(getString(R.string.set_a_cmp_lsp_note)))
        content.addView(
            wide(getString(R.string.set_a_cmp_lsp_link)) {
                startActivity(Intent(this, LspActivity::class.java).putExtra(LspActivity.EXTRA_PART, LspActivity.Part.SUGGEST.name))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )

        defaultsSection(getString(R.string.set_a_cmp_reset_question), getString(R.string.set_a_cmp_reset_done)) { settings.resetCompletion() }
    }
}
