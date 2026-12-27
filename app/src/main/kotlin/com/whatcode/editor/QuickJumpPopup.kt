package com.whatcode.editor

import android.app.Activity
import android.view.View
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** Shows [QuickJump] as a pop-up list over the status bar. */
internal object QuickJumpPopup {
    fun show(
        activity: Activity,
        anchor: View,
        editor: CodeEditText,
        lang: Lang,
        tabs: List<String>,
        active: Int,
        openTab: (Int) -> Unit,
    ) {
        // A long text is not read here: its symbols are behind the Go to symbol entry, which reads off the main thread.
        val long = editor.text.length >= Outline.SYNC_BELOW
        val symbols = if (long) emptyList() else Outline.find(editor.text, lang)
        val rows = ArrayList(QuickJump.rows(tabs, active, symbols))
        if (long) rows.add(QuickJump.Row.More(activity.getString(R.string.ed_go_to_symbol_ellipsis)))
        val popup = AppTheme.popup(activity, anchor)
        rows.forEachIndexed { i, row ->
            val item = popup.menu.add(0, i, i, row.title)
            if (row is QuickJump.Row.Header) item.isEnabled = false
            if (row is QuickJump.Row.Tab) item.setCheckable(true).isChecked = row.active
        }
        popup.setOnMenuItemClickListener { item ->
            when (val row = rows[item.itemId]) {
                is QuickJump.Row.Tab -> openTab(row.index)
                is QuickJump.Row.Symbol -> {
                    editor.jumpTo(row.offset.coerceIn(0, editor.text.length))
                    editor.requestFocus()
                }
                is QuickJump.Row.More -> SymbolDialog.show(activity, editor, lang)
                is QuickJump.Row.Header -> {}
            }
            true
        }
        popup.show()
    }
}
