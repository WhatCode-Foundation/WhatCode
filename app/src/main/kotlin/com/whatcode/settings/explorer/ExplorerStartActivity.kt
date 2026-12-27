package com.whatcode.settings.explorer

import android.os.Environment
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.explorer.logic.ExplorerPaths
import com.whatcode.ui.SettingsPage
import java.io.File

/** Settings > Tools > File explorer > Start and navigation: the start folder, typing a path, pull to refresh and Back. */
class ExplorerStartActivity : SettingsPage("Start and navigation") {

    private val settings by lazy { ExplorerSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_b_ex_start_section_in)))
        choices(ExplorerSettings.Start.values().toList(), settings.start, { it.label }) { settings.start = it }
        if (settings.start == ExplorerSettings.Start.FOLDER) folderBox()
        content.addView(muted(getString(R.string.set_b_ex_start_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_start_section_moving)))
        switchRow(
            getString(R.string.set_b_ex_start_path_box), settings.pathBox,
            note = getString(R.string.set_b_ex_start_path_box_note),
        ) { settings.pathBox = it }
        switchRow(getString(R.string.set_b_ex_start_ptr), settings.pullToRefresh, note = getString(R.string.set_b_ex_start_ptr_note)) {
            settings.pullToRefresh = it
        }
        switchRow(
            getString(R.string.set_b_ex_start_back), settings.backGoesUp,
            note = getString(R.string.set_b_ex_start_back_note),
        ) { settings.backGoesUp = it }

        defaultsSection(
            question = getString(R.string.set_b_ex_start_reset_question),
            done = getString(R.string.set_b_ex_start_reset_done),
        ) { settings.resetNavigation() }
    }

    /** The box to type the start folder in, with the folder in use, if any, already in it. */
    private fun folderBox() {
        val input = EditText(this).apply {
            setText(settings.startFolder.ifEmpty { Environment.getExternalStorageDirectory().path })
            hint = "/storage/emulated/0/Projects"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_DONE
            setTextColor(colorText)
            setHintTextColor(colorMuted)
            textSize = 14f
        }
        content.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val use = {
            val path = ExplorerPaths.normalize(input.text.toString().trim())
            if (!path.startsWith("/") || path.length > ExplorerSettings.MAX_PATH || !File(path).isDirectory) {
                input.error = getString(R.string.set_b_ex_start_folder_error)
            } else {
                settings.startFolder = path
                render()
            }
        }
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) use()
            action == EditorInfo.IME_ACTION_DONE
        }
        content.addView(
            wide(getString(R.string.set_b_ex_start_use_folder)) { use() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, dp(6), 0, dp(4)) }
        )
        val last = settings.lastFolder
        if (last.isNotEmpty() && last != settings.startFolder) {
            content.addView(
                wide(getString(R.string.set_b_ex_start_use_last, File(last).name.ifEmpty { last })) {
                    settings.startFolder = last
                    render()
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, 0, 0, dp(4)) }
            )
        }
        content.addView(muted(if (settings.startFolder.isEmpty()) getString(R.string.set_b_ex_start_no_folder) else getString(R.string.set_b_ex_start_in_use, settings.startFolder)))
    }
}
