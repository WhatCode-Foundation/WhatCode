package com.whatcode.settings.explorer

import android.text.InputType
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.explorer.logic.ExplorerPaths
import com.whatcode.settings.ApkSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/** Settings > Tools > File explorer > Archives and APKs: extracting archives, and what happens with APK files. */
class ExplorerArchivesActivity : SettingsPage("Archives and APKs") {

    private val settings by lazy { ApkSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_b_ex_arch_section_extract)))
        val extractValue = settings.extractFolder.ifBlank { getString(R.string.set_b_ex_arch_same_folder) }
        content.addView(
            wide(getString(R.string.set_b_ex_arch_extract_row, extractValue)) { askExtractFolder() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
        content.addView(muted(getString(R.string.set_b_ex_arch_extract_note)))
        numberRow(
            getString(R.string.set_b_ex_arch_size_limit), settings.zipBombMaxMb, ApkSettings.BOMB_MB_PRESETS,
            ApkSettings.MIN_BOMB_MB, ApkSettings.MAX_BOMB_MB,
            show = { if (it == 0) getString(R.string.set_b_ex_arch_no_limit) else getString(R.string.set_b_ex_arch_mb, it) },
            note = getString(R.string.set_b_ex_arch_size_note),
        ) { settings.zipBombMaxMb = it }
        numberRow(
            getString(R.string.set_b_ex_arch_entry_limit), settings.zipBombMaxEntries, ApkSettings.BOMB_ENTRY_PRESETS,
            ApkSettings.MIN_BOMB_ENTRIES, ApkSettings.MAX_BOMB_ENTRIES,
            show = { if (it == 0) getString(R.string.set_b_ex_arch_no_limit) else it.toString() },
            note = getString(R.string.set_b_ex_arch_entry_note),
        ) { settings.zipBombMaxEntries = it }

        content.addView(sectionTitle(getString(R.string.set_b_ex_arch_section_tap)))
        choices(ApkSettings.TapAction.values().toList(), settings.tapAction, { it.label }) {
            settings.tapAction = it
        }
        content.addView(muted(getString(R.string.set_b_ex_arch_tap_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_arch_section_install)))
        switchRow(
            getString(R.string.set_b_ex_arch_confirm_install), settings.confirmInstall,
            note = getString(R.string.set_b_ex_arch_confirm_install_note),
        ) { settings.confirmInstall = it }
        content.addView(muted(getString(R.string.set_b_ex_arch_after_install)))
        choices(ApkSettings.AfterInstall.values().toList(), settings.afterInstall, { it.label }) {
            settings.afterInstall = it
        }
        switchRow(
            getString(R.string.set_b_ex_arch_warn_downgrade), settings.warnDowngrade,
            note = getString(R.string.set_b_ex_arch_warn_downgrade_note),
        ) { settings.warnDowngrade = it }
        switchRow(
            getString(R.string.set_b_ex_arch_warn_sig), settings.warnSignature,
            note = getString(R.string.set_b_ex_arch_warn_sig_note),
        ) { settings.warnSignature = it }

        content.addView(sectionTitle(getString(R.string.set_b_ex_arch_section_info)))
        switchRow(getString(R.string.set_b_ex_arch_sha256), settings.showSha256) { settings.showSha256 = it }
        switchRow(getString(R.string.set_b_ex_arch_md5), settings.showMd5) { settings.showMd5 = it }

        content.addView(sectionTitle(getString(R.string.set_b_ex_arch_section_rows)))
        switchRow(
            getString(R.string.set_b_ex_arch_row_app_info), settings.showRowAppInfo,
            note = getString(R.string.set_b_ex_arch_row_app_info_note),
        ) {
            settings.showRowAppInfo = it
            render()
        }
        numberRow(
            getString(R.string.set_b_ex_arch_cache_limit), settings.iconCacheMb, ApkSettings.CACHE_PRESETS,
            ApkSettings.MIN_CACHE_MB, ApkSettings.MAX_CACHE_MB,
            show = { getString(R.string.set_b_ex_arch_mb, it) },
            enabled = settings.showRowAppInfo, why = getString(R.string.set_b_ex_arch_cache_why),
        ) { settings.iconCacheMb = it }

        content.addView(sectionTitle(getString(R.string.set_b_ex_arch_section_build)))
        switchRow(
            getString(R.string.set_b_ex_arch_latest_build), settings.latestBuildShortcut,
            note = getString(R.string.set_b_ex_arch_latest_build_note),
        ) { settings.latestBuildShortcut = it }

        defaultsSection(
            question = getString(R.string.set_b_ex_arch_reset_question),
            done = getString(R.string.set_b_ex_arch_reset_done),
        ) { settings.resetToDefault() }
    }

    private fun askExtractFolder() {
        val input = EditText(this).apply {
            setText(settings.extractFolder)
            hint = getString(R.string.set_b_ex_arch_extract_hint)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = LinearLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.set_b_ex_arch_extract_title))
            .setView(box)
            .setPositiveButton(getString(R.string.common_save), null)
            .setNeutralButton(getString(R.string.set_b_ex_arch_reset_default)) { _, _ ->
                settings.extractFolder = ""
                render()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, this)
        // A path that is no good is explained and the dialog stays, so the click is set after show().
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val raw = input.text.toString().trim()
            val problem = ApkSettings.extractFolderProblem(raw)
            if (problem != null) {
                input.error = problem
            } else {
                settings.extractFolder = ExplorerPaths.normalize(raw)
                dialog.dismiss()
                render()
            }
        }
    }
}
