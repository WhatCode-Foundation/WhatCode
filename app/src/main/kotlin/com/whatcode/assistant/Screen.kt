package com.whatcode.assistant

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.Build
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.AdapterView
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import com.whatcode.editor.CodeEditText
import java.lang.ref.WeakReference

/** One thing on screen: what it is, what it says and where it is (in screen pixels). */
class Element(
    val number: Int,
    val role: String,
    val label: String,
    val box: Box,
    view: View,
) {
    private val ref = WeakReference(view)
    val view: View? get() = ref.get()
    fun line(): String = "$number. $role: $label"
}

/** Reads what the app's own views show. Passwords are never read, and the assistant's own layer is skipped. */
object Screen {

    /** The windows of [activity], bottom to top: its own, and any dialog or menu over it. */
    fun windows(activity: Activity, skip: View?): List<View> {
        val own = activity.window.decorView
        if (Build.VERSION.SDK_INT < 29) return listOf(own)
        val others = WindowInspector.getGlobalWindowViews().filter {
            it !== own && it !== skip && it.isShown && owner(it) === activity
        }
        return listOf(own) + others
    }

    private fun owner(root: View): Activity? {
        // A window's root has no activity context of its own; its content does.
        var view: View? = root
        while (view != null) {
            var c: Context? = view.context
            while (c is ContextWrapper) {
                if (c is Activity) return c
                c = c.baseContext
            }
            view = (view as? ViewGroup)?.getChildAt(0)
        }
        return null
    }

    /** What the top window shows. With [within], text of the editor is limited to the lines in that area. */
    fun read(activity: Activity, skip: View?, within: Box? = null): List<Element> {
        val out = ArrayList<Element>()
        walk(windows(activity, skip).last(), skip, within, out)
        return out
    }

    private fun walk(view: View, skip: View?, within: Box?, out: ArrayList<Element>) {
        if (view === skip || view.visibility != View.VISIBLE || view.alpha < 0.05f || out.size >= MAX_ELEMENTS) return
        val visible = Rect()
        if (!view.getGlobalVisibleRect(visible) || visible.isEmpty) return
        val at = IntArray(2)
        view.rootView.getLocationOnScreen(at)
        visible.offset(at[0], at[1])
        val box = Box(visible.left.toFloat(), visible.top.toFloat(), visible.right.toFloat(), visible.bottom.toFloat())
        val label = label(view, within)
        val group = view as? ViewGroup
        // A list is clickable to the system, but it is its rows that are pressed.
        val row = view.parent is AdapterView<*>
        val pressable = row || (view.isClickable && view !is AdapterView<*>)
        val text = when {
            label.isNotBlank() -> label
            view is EditText -> "(empty)"
            group != null && pressable -> texts(group).joinToString(" · ")
            view is AdapterView<*> -> ""
            view.isClickable -> "(no name)"
            else -> ""
        }
        if (text.isNotBlank()) {
            val role = when {
                view is CodeEditText -> "code editor"
                view is EditText -> "text field"
                view is CompoundButton -> if (view.isChecked) "switch, on" else "switch, off"
                row -> "list item"
                view.isClickable -> "button"
                else -> "text"
            }
            out.add(Element(out.size + 1, role, text.take(if (view is CodeEditText) MAX_CODE else MAX_LABEL), box, view))
        }
        if (group != null) for (i in 0 until group.childCount) walk(group.getChildAt(i), skip, within, out)
    }

    fun secret(view: View): Boolean {
        if (view !is EditText) return false
        val variation = view.inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)
        return view.transformationMethod is android.text.method.PasswordTransformationMethod ||
            variation == InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun label(view: View, within: Box?): String = when {
        secret(view) -> "(hidden)"
        view is CodeEditText -> visibleLines(view, within)
        view is TextView -> view.text?.toString().orEmpty().ifBlank { view.contentDescription?.toString() ?: view.hint?.toString().orEmpty() }
        !view.contentDescription.isNullOrBlank() -> view.contentDescription.toString()
        // Views that draw their own text, such as the terminal, tell a screen reader what they show.
        view !is ViewGroup -> view.createAccessibilityNodeInfo()?.text?.toString().orEmpty()
        else -> ""
    }.trim()

    /** The editor's lines that are showing, not the whole file. */
    private fun visibleLines(editor: CodeEditText, within: Box?): String {
        val layout = editor.layout ?: return ""
        val shown = Rect()
        if (!editor.getLocalVisibleRect(shown)) return ""
        var top = shown.top
        var bottom = shown.bottom
        if (within != null) {
            val at = IntArray(2)
            editor.getLocationOnScreen(at)
            top = maxOf(top, (within.top - at[1]).toInt() + editor.scrollY)
            bottom = minOf(bottom, (within.bottom - at[1]).toInt() + editor.scrollY)
        }
        if (bottom <= top) return ""
        val first = layout.getLineForVertical((top - editor.totalPaddingTop).coerceAtLeast(0))
        val last = layout.getLineForVertical((bottom - editor.totalPaddingTop).coerceAtLeast(0))
        val start = layout.getLineStart(first)
        val end = layout.getLineEnd(last).coerceAtMost(editor.length())
        return editor.text.subSequence(start, end.coerceAtLeast(start)).toString()
    }

    private fun texts(group: ViewGroup): List<String> {
        val out = ArrayList<String>()
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE || secret(child)) continue
            if (child is TextView) child.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            else if (child is ViewGroup) out.addAll(texts(child))
        }
        return out.take(4)
    }

    private const val MAX_ELEMENTS = 200
    private const val MAX_LABEL = 200
    private const val MAX_CODE = 4_000
}
