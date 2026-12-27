package com.whatcode.editor

import android.content.ClipboardManager
import android.content.Context
import com.whatcode.lsp.LspEditor
import com.whatcode.ui.AppTheme

/** The menu a right click opens in the editor, at the pointer. */
internal object EditorContextMenu {
    fun show(editor: CodeEditText, lsp: LspEditor?, x: Float, y: Float) {
        val context = editor.context
        val at = editor.getOffsetForPosition(x, y).coerceIn(0, editor.text.length)
        val from = minOf(editor.selectionStart, editor.selectionEnd)
        val to = maxOf(editor.selectionStart, editor.selectionEnd)
        // A click inside the selection keeps it; anywhere else puts the cursor there first.
        if (from == to || at < from || at > to) editor.setSelection(at)
        editor.requestFocus()
        lsp?.dismissPopups()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val support = lsp?.contextSupport()
        val text = editor.text
        fun nameAt(i: Int) = i in 0 until text.length && (text[i].isLetterOrDigit() || text[i] == '_')
        val actions = ContextActions.of(
            ContextActions.State(
                readOnly = editor.readOnly,
                empty = text.isEmpty(),
                selection = editor.selectionStart != editor.selectionEnd,
                wholeLine = editor.wholeLineClipboard,
                clipboard = clipboard?.hasPrimaryClip() == true,
                onName = nameAt(at) || nameAt(at - 1),
                definition = support?.definition == true,
                rename = support?.rename == true,
                format = support?.format == true,
                formatSelection = support?.formatSelection == true,
            ),
        )
        if (actions.isEmpty()) return
        val popup = AppTheme.popup(context, editor)
        actions.forEachIndexed { i, action -> popup.menu.add(0, action.ordinal, i, action.title) }
        popup.setOnMenuItemClickListener { item ->
            when (ContextActions.Action.values()[item.itemId]) {
                ContextActions.Action.CUT -> editor.onTextContextMenuItem(android.R.id.cut)
                ContextActions.Action.COPY -> editor.onTextContextMenuItem(android.R.id.copy)
                ContextActions.Action.PASTE -> editor.onTextContextMenuItem(android.R.id.paste)
                ContextActions.Action.DEFINITION -> lsp?.contextDefinition()
                ContextActions.Action.RENAME -> lsp?.contextRename()
                ContextActions.Action.FORMAT -> lsp?.contextFormat(selectionOnly = false)
                ContextActions.Action.FORMAT_SELECTION -> lsp?.contextFormat(selectionOnly = true)
            }
            true
        }
        popup.showAt(x.toInt(), y.toInt())
    }
}
