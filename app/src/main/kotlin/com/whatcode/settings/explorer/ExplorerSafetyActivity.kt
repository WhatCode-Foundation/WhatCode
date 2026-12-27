package com.whatcode.settings.explorer

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.explorer.TrashRoots
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.explorer.logic.ExplorerTrash
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import java.io.File

/** Settings > Tools > File explorer > Safety: Trash, deleting prompts, and paste clash choices. */
class ExplorerSafetyActivity : SettingsPage("Safety") {

    private val settings by lazy { ExplorerSettings(this) }

    private fun trashRoots(): List<File> = TrashRoots.all(this)

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_b_ex_safe_section_delete)))
        content.addView(muted(getString(R.string.set_b_ex_safe_delete_note)))
        switchRow(
            getString(R.string.set_b_ex_safe_confirm_delete), settings.confirmDelete,
            note = getString(R.string.set_b_ex_safe_confirm_delete_note),
        ) { settings.confirmDelete = it }
        val trashed = ExplorerTrash.listAll(trashRoots())
        val totalBytes = trashed.sumOf { it.size }
        val trashNote = if (trashed.isEmpty()) getString(R.string.set_b_ex_safe_trash_empty) else getString(R.string.set_b_ex_safe_trash_items, trashed.size, ExplorerSort.sizeLabel(totalBytes, decimal = false))
        content.addView(
            wide(getString(R.string.set_b_ex_safe_empty_trash_row, trashNote)) {
                if (trashed.isEmpty()) return@wide
                AppTheme.dialogBuilder(this)
                    .setTitle(getString(R.string.set_b_ex_safe_empty_trash_title))
                    .setMessage(getString(R.string.set_b_ex_safe_empty_trash_msg, trashed.size))
                    .setPositiveButton(getString(R.string.set_b_ex_safe_empty_button)) { _, _ ->
                        val removed = ExplorerTrash.emptyAll(trashRoots())
                        Toast.makeText(this, getString(R.string.set_b_ex_safe_removed, removed), Toast.LENGTH_SHORT).show()
                        render()
                    }
                    .setNegativeButton(getString(R.string.common_cancel), null)
                    .show().also { AppTheme.styleDialog(it, this) }
            }.apply { if (trashed.isEmpty()) disableRow(this, getString(R.string.set_b_ex_safe_trash_already_empty)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )

        content.addView(sectionTitle(getString(R.string.set_b_ex_safe_section_cleanup)))
        content.addView(muted(getString(R.string.set_b_ex_safe_cleanup_note)))
        tweakRows(Tweaks.Group.TRASH)

        content.addView(sectionTitle(getString(R.string.set_b_ex_safe_section_clash)))
        choices(ExplorerSettings.Clash.values().toList(), settings.clash, { it.label }) { settings.clash = it }
        content.addView(muted(getString(R.string.set_b_ex_safe_clash_note)))

        defaultsSection(
            question = getString(R.string.set_b_ex_safe_reset_question),
            done = getString(R.string.set_b_ex_safe_reset_done),
        ) {
            settings.resetSafety()
            TweakSettings(this).reset(Tweaks.Group.TRASH)
        }
    }
}
