package com.whatcode.settings.explorer

import com.whatcode.R
import com.whatcode.explorer.ExplorerOptions
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.ui.SettingsPage

/** Settings > Tools > File explorer > Sorting: the order of the list, how names are compared, and hidden files. */
class ExplorerSortActivity : SettingsPage("Sorting") {

    private val options by lazy { ExplorerOptions(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_b_ex_sort_section_by)))
        choices(ExplorerSort.Key.values().toList(), options.sort, ::keyLabel) { options.setSort(it) }

        content.addView(sectionTitle(getString(R.string.set_b_ex_sort_section_dir)))
        choices(listOf(false, true), options.descending, {
            if (it) getString(R.string.set_b_ex_sort_desc) else getString(R.string.set_b_ex_sort_asc)
        }) { options.setDescending(it) }
        content.addView(muted(getString(R.string.set_b_ex_sort_menu_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_sort_section_names)))
        switchRow(getString(R.string.set_b_ex_sort_folders_first), options.foldersFirst, note = getString(R.string.set_b_ex_sort_folders_first_note)) { options.foldersFirst = it }
        switchRow(getString(R.string.set_b_ex_sort_natural), options.naturalOrder, note = getString(R.string.set_b_ex_sort_natural_note)) { options.naturalOrder = it }
        switchRow(getString(R.string.set_b_ex_sort_ignore_case), options.ignoreCase, note = getString(R.string.set_b_ex_sort_ignore_case_note)) {
            options.ignoreCase = it
        }

        content.addView(sectionTitle(getString(R.string.set_b_ex_sort_section_hidden)))
        switchRow(getString(R.string.set_b_ex_sort_show_hidden), options.showHidden, note = getString(R.string.set_b_ex_sort_show_hidden_note)) {
            options.setShowHidden(it)
        }

        content.addView(sectionTitle(getString(R.string.set_b_ex_sort_section_memory)))
        switchRow(
            getString(R.string.set_b_ex_sort_per_folder), options.perFolderSort,
            note = getString(R.string.set_b_ex_sort_per_folder_note),
        ) { options.perFolderSort = it }

        defaultsSection(
            question = getString(R.string.set_b_ex_sort_reset_question),
            done = getString(R.string.set_b_ex_sort_reset_done),
        ) { options.resetSort() }
    }

    private fun keyLabel(key: ExplorerSort.Key): String = when (key) {
        ExplorerSort.Key.NAME -> getString(R.string.set_b_ex_sort_key_name)
        ExplorerSort.Key.SIZE -> getString(R.string.set_b_ex_sort_key_size)
        ExplorerSort.Key.DATE -> getString(R.string.set_b_ex_sort_key_date)
        ExplorerSort.Key.TYPE -> getString(R.string.set_b_ex_sort_key_type)
    }
}
