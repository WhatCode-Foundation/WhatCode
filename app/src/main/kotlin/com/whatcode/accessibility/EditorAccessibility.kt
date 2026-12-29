package com.whatcode.accessibility

import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.whatcode.R
import com.whatcode.editor.BreakpointGutter
import com.whatcode.editor.CodeEditText
import com.whatcode.ui.ui

/**
 * Tells a screen reader where the cursor is, and offers what a tap in the gutter does as actions, since the line
 * numbers are drawn and cannot be focused on their own. The editor's own text is read as for any text box.
 */
internal object EditorAccessibility {

    fun install(editor: CodeEditText) {
        editor.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val line = line(editor)
                val ctx = host.context
                info.hintText = ctx.ui(AccessibilityText.editor(
                    "", line, line in editor.breakpoints.lines, line == editor.breakpoints.stopped,
                ))
                if (editor.breakpoints.onTap != null) add(info, R.id.accessibility_breakpoint, ctx.getString(R.string.al_set_or_remove_a_breakpoint_on_this_line))
                add(info, R.id.accessibility_bookmark, ctx.getString(R.string.al_set_or_remove_a_bookmark_on_this_line))
                add(info, R.id.accessibility_fold, ctx.getString(R.string.al_fold_or_unfold_this_block))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    R.id.accessibility_breakpoint -> {
                        val tap = editor.breakpoints.onTap ?: return false
                        val line = line(editor)
                        val had = line in editor.breakpoints.lines
                        tap(line)
                        host.announceForAccessibility(host.context.getString(if (had) R.string.al_breakpoint_removed else R.string.al_breakpoint_set))
                    }
                    R.id.accessibility_bookmark -> {
                        val added = editor.toggleBookmark() ?: return false
                        host.announceForAccessibility(host.context.getString(if (added) R.string.al_bookmark_set else R.string.al_bookmark_removed))
                    }
                    R.id.accessibility_fold -> return editor.toggleFoldAtCursor()
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return true
            }
        }
    }

    private fun line(editor: CodeEditText) = BreakpointGutter.lineAt(editor.text, editor.selectionEnd.coerceAtLeast(0))

    private fun add(info: AccessibilityNodeInfo, id: Int, label: String) =
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, label))
}
