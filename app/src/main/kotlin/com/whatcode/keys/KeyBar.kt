package com.whatcode.keys

import com.whatcode.ui.ui
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditOps
import com.whatcode.editor.Family
import com.whatcode.editor.Lang
import com.whatcode.editor.SymbolDialog
import com.whatcode.editor.TagWrap
import com.whatcode.editor.TextTool
import com.whatcode.editor.TextToolRunner
import com.whatcode.editor.snippets.SnippetRunner
import com.whatcode.palette.Command
import com.whatcode.plugins.ui.PluginKey
import com.whatcode.plugins.ui.Surface
import com.whatcode.settings.EditorSettings
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.terminal.terminalSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.KeyView

/** What the key rows need from the screen they sit on. */
interface KeyActions {
    fun save()
    /** Opens the find bar; with [replace], its replace row too. */
    fun openFind(replace: Boolean = false)

    /** Opens the dictation bar and starts listening. */
    fun dictate()

    /** Closes the find bar if it is open and returns true; returns false if there was nothing to close. */
    fun closeFind(): Boolean

    /** The comment markers of the open file's language: (start, end), with an empty end for line comments. */
    fun commentSyntax(): Pair<String, String>?

    /** Closes the open tab (asking first if it has unsaved changes). */
    fun closeTab()

    /** Moves to the next tab (1) or the previous one (-1), wrapping round. */
    fun switchTab(step: Int)

    /** Shows or hides the indent guides, and saves the choice. */
    fun toggleIndentGuides()

    /** Shows or hides the column ruler, and saves the choice. */
    fun toggleRuler()

    /** Opens Markdown/HTML preview for the active tab. */
    fun previewFile()

    /** Runs the open file: preview, web view or a command in the terminal. */
    fun runFile()

    /** Toggles read-only lock on the active tab. */
    fun toggleReadOnly()

    /** Compares the active tab buffer against the saved file on disk. */
    fun compareWithSaved()

    /** Opens the command palette (Ctrl+Shift+P). */
    fun openCommandPalette()
}

/**
 * Two rows of extra keys above the keyboard. Each row scrolls sideways on its own, and what is in them
 * (and in which order) can be changed from the menu (Edit keys) or from Settings > Tools > Code editor > Key Editor.
 *
 * SHFT, CTRL and ALT are sticky: tap once for the next key only, tap again to lock, a third time to release.
 * Keys act when tapped, so a row can be scrolled by dragging. Arrow and line-move keys repeat while held.
 */
class KeyBar(
    private val activity: Activity,
    private val editor: CodeEditText,
    private val colorBar: Int,
    private val colorKey: Int,
    private val colorText: Int,
    private val colorAccent: Int,
    private val actions: KeyActions,
) {
    private companion object {
        const val CTRL = 0
        const val ALT = 1
        const val SHIFT = 2
        const val LEFT = 0
        const val RIGHT = 1
        const val UP = 2
        const val DOWN = 3
    }

    private val palette by lazy { AppTheme.palette(activity) }
    private val colorLockedText: Int get() = palette.lockedText
    private val ui = Handler(Looper.getMainLooper())
    private val prefs = activity.getSharedPreferences("keys", Context.MODE_PRIVATE)
    private val settings = EditorSettings(activity)
    private val terminal = terminalSettings(activity)

    private val tweaks = TweakSettings(activity)

    /** The advanced choices the rows were last built with. */
    private var builtWith = look()

    private fun look(): List<Int> = Tweaks.of(Tweaks.Group.KEYS).map { tweaks[it] }

    /** The language of the open file; with "keys by language" on, it decides which rows are shown. */
    private var language: Lang? = null

    /** Per modifier: 0 = off, 1 = next key only, 2 = locked. */
    private val mods = IntArray(3)
    private val modViews = Array(3) { ArrayList<TextView>() }
    private val undoKeys = ArrayList<TextView>()
    private val redoKeys = ArrayList<TextView>()

    private val rows: List<MutableList<String>> = KeyLayout.rowsFor(prefs, null, false)
    private val rowLayouts = listOf(LinearLayout(activity), LinearLayout(activity))

    val view: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(colorBar)
        setPadding(dp(4), dp(3), dp(4), dp(3))
    }

    // Declared above init, which calls rebuild() and so reads them.
    private var pluginKeys: List<Surface<PluginKey>> = emptyList()
    var onPluginKey: (Surface<PluginKey>) -> Unit = {}

    init {
        for (i in 0..1) {
            val scroll = HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                // A faded edge says that there are more keys that way.
                isHorizontalFadingEdgeEnabled = true
                setFadingEdgeLength(dp(24))
                addView(rowLayouts[i])
            }
            view.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        }
        rebuild()
    }

    // ------------------------------------------------------------------ keys of plugins

    /** The buttons of plugins follow the person's own keys in the second row; the saved layout is not touched. */
    fun setPluginKeys(keys: List<Surface<PluginKey>>) {
        if (keys.map { it.item } == pluginKeys.map { it.item }) return
        pluginKeys = keys
        rebuild()
    }

    private fun pluginKey(s: Surface<PluginKey>): TextView {
        val k = s.item
        val icon = k.icon?.let { name -> Icon.values().firstOrNull { it.name.equals(name, ignoreCase = true) } }
        val label = if (icon == null) k.label else ""
        val view = key(label, "${k.description} (${s.plugin.name})") { onPluginKey(s) }
        if (icon != null) view.setIcon(icon, colorText) else if (label.length > 3) view.textSize = 12f
        return view
    }

    // ------------------------------------------------------------------ layout store

    /** Re-reads the saved layout, e.g. after it was changed from Settings, and redraws the rows if they changed. */
    fun reload() {
        val fresh = KeyLayout.rowsFor(prefs, language, settings.keysByLanguage)
        if (fresh[0] == rows[0] && fresh[1] == rows[1] && look() == builtWith) return
        if (look() != builtWith) mods.fill(0)
        rows[0].clear()
        rows[0].addAll(fresh[0])
        rows[1].clear()
        rows[1].addAll(fresh[1])
        rebuild()
    }

    /** The open file changed language: shows that language's keys when "keys by language" is on. */
    fun setLanguage(lang: Lang) {
        if (language?.name == lang.name) return
        language = lang
        reload()
    }

    private fun rebuild() {
        builtWith = look()
        for (i in 0 until view.childCount) {
            val row = view.getChildAt(i)
            row.layoutParams = row.layoutParams.also { it.height = dp(tweaks[Tweaks.KEY_HEIGHT]) }
        }
        for (l in modViews) l.clear()
        undoKeys.clear()
        redoKeys.clear()
        for (i in 0..1) {
            rowLayouts[i].removeAllViews()
            for (id in rows[i]) {
                val k = makeKey(id) ?: continue
                rowLayouts[i].addView(k, LinearLayout.LayoutParams(dp(tweaks[Tweaks.KEY_WIDTH]), ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        for (s in pluginKeys) rowLayouts[1].addView(pluginKey(s), LinearLayout.LayoutParams(dp(tweaks[Tweaks.KEY_WIDTH]), ViewGroup.LayoutParams.MATCH_PARENT))
        paintMods()
        refreshStates()
    }

    // ------------------------------------------------------------------ building keys

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun corner(): Float = tweaks[Tweaks.KEY_CORNER].toFloat()

    private fun toast(msg: String) = Toast.makeText(activity, activity.ui(msg), Toast.LENGTH_SHORT).show()

    private fun makeKey(id: String): TextView? {
        if (id.startsWith("t:")) {
            val s = id.substring(2)
            if (s.isEmpty()) return null
            return key(if (s.isBlank()) "␣" else s, activity.getString(R.string.keys_insert_desc, s)) { insertText(s) }
        }
        when (id) {
            "shift" -> return modKey(SHIFT, "SHFT")
            "ctrl" -> return modKey(CTRL, "CTRL")
            "alt" -> return modKey(ALT, "ALT")
        }
        val act = keyAction(id) ?: return null
        return when (id) {
            "tab" -> key(Icon.TAB, activity.getString(R.string.keys_tab_desc), action = act)
            "find" -> key(Icon.FIND, activity.getString(R.string.keys_find_desc), action = act)
            "undo" -> key(Icon.UNDO, activity.getString(R.string.keys_undo_desc), action = act).also { undoKeys.add(it) }
            "redo" -> key(Icon.REDO, activity.getString(R.string.keys_redo_desc), action = act).also { redoKeys.add(it) }
            "up" -> key(Icon.UP, activity.getString(R.string.keys_up_desc), repeat = true, action = act)
            "down" -> key(Icon.DOWN, activity.getString(R.string.keys_down_desc), repeat = true, action = act)
            "left" -> key(Icon.PREVIOUS, activity.getString(R.string.keys_left_desc), repeat = true, action = act)
            "right" -> key(Icon.NEXT, activity.getString(R.string.keys_right_desc), repeat = true, action = act)
            "save" -> key(Icon.SAVE, activity.getString(R.string.common_save), action = act)
            "esc" -> key("ESC", activity.getString(R.string.keys_esc_desc), releases = false, action = act)
            "movedown" -> key(Icon.MOVE_DOWN, activity.getString(R.string.keys_movedown_desc), repeat = true, action = act)
            "moveup" -> key(Icon.MOVE_UP, activity.getString(R.string.keys_moveup_desc), repeat = true, action = act)
            "copydown" -> key(Icon.COPY_DOWN, activity.getString(R.string.keys_copydown_desc), action = act)
            "comment" -> key("//", activity.getString(R.string.keys_comment_desc), action = act)
            "goto" -> key("Go", activity.getString(R.string.keys_goto_desc), action = act)
            "symbol" -> key("Fn", activity.getString(R.string.keys_symbol_desc), action = act)
            "bookmark" -> key(Icon.BOOKMARK, activity.getString(R.string.keys_bookmark_desc), action = act)
            "nextmark" -> key(Icon.BOOKMARK_NEXT, activity.getString(R.string.keys_nextmark_desc), action = act)
            "prevmark" -> key(Icon.BOOKMARK_PREVIOUS, activity.getString(R.string.keys_prevmark_desc), action = act)
            "back" -> key("<-", activity.getString(R.string.keys_back_desc), action = act)
            "forward" -> key("->", activity.getString(R.string.keys_forward_desc), action = act)
            "fold" -> key("Fld", activity.getString(R.string.keys_fold_desc), action = act)
            "foldall" -> key("Fld-", activity.getString(R.string.keys_foldall_desc), action = act)
            "unfoldall" -> key("Fld+", activity.getString(R.string.keys_unfoldall_desc), action = act)
            "delline" -> key(Icon.DELETE_LINE, activity.getString(R.string.keys_delline_desc), action = act)
            "match" -> key(Icon.MATCH, activity.getString(R.string.keys_match_desc), action = act)
            "expand" -> key(Icon.EXPAND, activity.getString(R.string.keys_expand_desc), action = act)
            "wrap" -> key(Icon.WRAP_TAG, activity.getString(R.string.keys_wrap_desc), action = act)
            "guides" -> key("Ind", activity.getString(R.string.keys_guides_desc), action = act)
            "ruler" -> key("Rul", activity.getString(R.string.keys_ruler_desc), action = act)
            "tools" -> key("Txt", activity.getString(R.string.keys_tools_desc), action = act)
            "snip" -> key("Snip", activity.getString(R.string.keys_snip_desc), action = act)
            "complete" -> key("Cmp", activity.getString(R.string.keys_complete_desc), action = act)
            "mnext" -> key("+Nx", activity.getString(R.string.keys_mnext_desc), action = act)
            "mall" -> key("+All", activity.getString(R.string.keys_mall_desc), action = act)
            "preview" -> key("Prv", activity.getString(R.string.keys_preview_desc), action = act)
            "run" -> key("Run", activity.getString(R.string.keys_run_desc), action = act)
            "readonly" -> key("R/O", activity.getString(R.string.keys_readonly_desc), action = act)
            "diff" -> key("Diff", activity.getString(R.string.keys_diff_desc), action = act)
            "dictate" -> key("Mic", activity.getString(R.string.keys_dictate_desc), action = act)
            else -> TextTool.fromKey(id)?.let { tool -> key(tool.keyLabel, tool.label, action = act) }
        }
    }

    /** What the built-in key [id] does, shared by the key and the command palette. */
    private fun keyAction(id: String): (() -> Unit)? = when (id) {
        "tab" -> { { editor.tab(outdent = mods[SHIFT] != 0) } }
        "find" -> { { actions.openFind() } }
        "undo" -> { { editor.undo() } }
        "redo" -> { { editor.redo() } }
        "up" -> { { arrow(UP) } }
        "down" -> { { arrow(DOWN) } }
        "left" -> { { arrow(LEFT) } }
        "right" -> { { arrow(RIGHT) } }
        "save" -> { { actions.save() } }
        "esc" -> { { escape() } }
        "movedown" -> { { EditOps.moveLines(editor, up = false) } }
        "moveup" -> { { EditOps.moveLines(editor, up = true) } }
        "copydown" -> { { EditOps.duplicateLines(editor) } }
        "comment" -> { { toggleComment() } }
        "goto" -> { { goToLine() } }
        "symbol" -> { { goToSymbol() } }
        "bookmark" -> { { toggleBookmark() } }
        "nextmark" -> { { gotoBookmark(next = true) } }
        "prevmark" -> { { gotoBookmark(next = false) } }
        "back" -> { { jumpBack(forward = false) } }
        "forward" -> { { jumpBack(forward = true) } }
        "fold" -> { { toggleFold() } }
        "foldall" -> { { foldAll() } }
        "unfoldall" -> { { unfoldAll() } }
        "delline" -> { { EditOps.deleteLines(editor) } }
        "match" -> { { jumpToMatch() } }
        "expand" -> { { expandSelection() } }
        "wrap" -> { { wrapOrRemoveTag() } }
        "guides" -> { { actions.toggleIndentGuides() } }
        "ruler" -> { { actions.toggleRuler() } }
        "tools" -> { { textToolsMenu() } }
        "snip" -> { { snippetsMenu() } }
        "complete" -> { { editor.showCompletion() } }
        "mnext" -> { { multiMessage(editor.multi.addNext()) } }
        "mall" -> { { multiMessage(editor.multi.addAll()) } }
        "preview" -> { { actions.previewFile() } }
        "run" -> { { actions.runFile() } }
        "readonly" -> { { actions.toggleReadOnly() } }
        "diff" -> { { actions.compareWithSaved() } }
        "dictate" -> { { actions.dictate() } }
        else -> TextTool.fromKey(id)?.let { tool -> { textTool(tool) } }
    }

    /** The editor's actions for the command palette: every built-in key that is a command, and the shortcuts with no key. */
    fun commands(): List<Command> = KeyLayout.BUILTIN
        .filter { it.first !in KeyCommands.NOT_COMMANDS }
        .mapNotNull { (id, title) ->
            keyAction(id)?.let { Command("editor.$id", title, KeyCommands.SHORTCUTS[id], needsEditor = true, run = it) }
        } +
        KeyCommands.EXTRA.map { e ->
            Command("editor.${e.id}", e.title, e.label, needsEditor = true) { shortcut(e.key, ctrl = true, alt = false, shift = e.shift) }
        }

    /**
     * One key. It is an ordinary clickable view, so dragging across keys scrolls the row instead of pressing them.
     * Keys marked [repeat] start repeating after a short hold. One-shot modifiers are used up by the key they apply to.
     */
    private fun key(
        label: CharSequence,
        description: String,
        repeat: Boolean = false,
        releases: Boolean = true,
        rest: () -> Int = { colorBar },
        action: () -> Unit,
    ): KeyView {
        val v = KeyView(activity)
        v.text = v.context.ui(label)
        v.gravity = Gravity.CENTER
        v.textSize = tweaks[Tweaks.KEY_TEXT].toFloat()
        v.setTextColor(colorText)
        v.background = AppTheme.pressable(activity, rest(), palette.ripple, corner(), palette.outline)
        v.contentDescription = v.context.ui(description)
        var fired = false
        v.setOnClickListener {
            // The click that ends a hold has already been acted on by the repeats.
            if (!fired) {
                tapHaptic(v)
                action()
                if (releases) releaseOneShot()
            }
            fired = false
        }
        if (repeat) repeatWhileHeld(v, action) { held ->
            fired = held
            if (held && releases) releaseOneShot()
        }
        return v
    }

    /**
     * Runs [action] again and again while [v] is held. [onEnd] is told, when the finger leaves, whether a click that
     * follows belongs to a hold that already acted.
     */
    private fun repeatWhileHeld(v: View, action: () -> Unit, onEnd: (Boolean) -> Unit) {
        var fired = false
        val repeater = object : Runnable {
            override fun run() {
                if (!fired) tapHaptic(v)
                fired = true
                action()
                ui.postDelayed(this, tweaks[Tweaks.REPEAT_EVERY].toLong())
            }
        }
        v.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fired = false
                    ui.postDelayed(repeater, tweaks[Tweaks.REPEAT_DELAY].toLong())
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ui.removeCallbacks(repeater)
                    onEnd(fired)
                    // No click follows a cancel, or a finger lifted after it slid off the key.
                    if (ev.actionMasked == MotionEvent.ACTION_CANCEL || !v.isPressed) onEnd(false)
                }
            }
            false
        }
    }

    private fun tapHaptic(v: View) {
        val on = when (tweaks[Tweaks.KEY_HAPTIC]) {
            Tweaks.HAPTIC_AS_TERMINAL -> terminal.haptic
            else -> tweaks[Tweaks.KEY_HAPTIC] == Tweaks.HAPTIC_ON
        }
        if (on) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** A key shown as a drawn icon (see Icons.kt) rather than as text. */
    private fun key(icon: Icon, description: String, repeat: Boolean = false, action: () -> Unit): KeyView =
        key("", description, repeat = repeat, action = action).also { it.setIcon(icon, colorText) }

    private fun modKey(i: Int, name: String): TextView {
        val v = key(name, name, releases = false, rest = { modBackground(i) }) {
            mods[i] = when (tweaks[Tweaks.MODIFIERS]) {
                Tweaks.MODIFIERS_TWO -> if (mods[i] == 0) 1 else 0
                // Holding is handled by the touch; a click without one (a screen reader) locks and unlocks.
                Tweaks.MODIFIERS_HOLD -> if (mods[i] == 0) 2 else 0
                else -> (mods[i] + 1) % 3
            }
            paintMods()
        }
        if (tweaks[Tweaks.MODIFIERS] == Tweaks.MODIFIERS_HOLD) holdModifier(v, i)
        modViews[i].add(v)
        return v
    }

    /** The modifier is on for as long as the finger is on its key. */
    private fun holdModifier(v: View, i: Int) {
        v.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Keeps the row from scrolling the hold away.
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    tapHaptic(v)
                    mods[i] = 2
                    paintMods()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mods[i] = 0
                    paintMods()
                }
            }
            true
        }
    }

    private fun modBackground(i: Int): Int = when (mods[i]) {
        0 -> colorBar
        1 -> colorKey
        else -> colorAccent
    }

    private fun paintMods() {
        for (i in 0..2) {
            for (v in modViews[i]) {
                // A bar under the name, and the words read out, tell the states apart without color.
                (v as? KeyView)?.locked = mods[i] == 2
                v.contentDescription = v.text.toString() + when (mods[i]) {
                    0 -> ""
                    1 -> activity.getString(R.string.keys_mod_next_key)
                    else -> activity.getString(R.string.keys_mod_locked)
                }
                v.background = AppTheme.pressable(activity, modBackground(i), palette.ripple, corner(), palette.outline)
                v.setTextColor(
                    when (mods[i]) {
                        0 -> colorText
                        1 -> colorAccent
                        else -> colorLockedText
                    }
                )
            }
        }
    }

    private fun releaseOneShot() {
        for (i in 0..2) if (mods[i] == 1) mods[i] = 0
        paintMods()
    }

    /** Dims undo and redo while there is nothing to undo or redo. */
    fun refreshStates() {
        for (v in undoKeys) v.alpha = if (editor.canUndo) 1f else 0.35f
        for (v in redoKeys) v.alpha = if (editor.canRedo) 1f else 0.35f
    }

    // ------------------------------------------------------------------- actions

    private fun insertText(s: String) = editor.insertTyped(s)

    /** Says why a cursor was not added, when that is what [message] is. */
    private fun multiMessage(message: String?) {
        if (message != null) toast(message)
    }

    private fun escape() {
        editor.endSnippet()
        if (editor.multi.active) {
            editor.multi.clear()
        } else if (!actions.closeFind()) {
            val e = editor.selectionEnd
            if (editor.selectionStart != e) editor.setSelection(e)
        }
        mods.fill(0)
        paintMods()
    }

    private fun moveTo(offset: Int, extend: Boolean) {
        val t = editor.text
        val o = offset.coerceIn(0, t.length)
        if (extend) Selection.extendSelection(t, o) else Selection.setSelection(t, o)
    }

    /**
     * Arrow keys. SHFT extends the selection. CTRL jumps by word (left/right) or to the start/end of the text (up/down).
     * ALT jumps to the start/end of the line (left/right); on an indented line the start key stops at the first character first.
     */
    private fun arrow(dir: Int) {
        val t = editor.text
        val shift = mods[SHIFT] != 0
        val ctrl = mods[CTRL] != 0
        val alt = mods[ALT] != 0
        val anchor = editor.selectionStart
        val ext = editor.selectionEnd
        if (editor.multi.active) {
            // Left and right move every cursor; anything else leaves the extra cursors behind.
            if (!shift && dir == LEFT) { editor.multi.left(word = ctrl, home = alt); return }
            if (!shift && dir == RIGHT) { editor.multi.right(word = ctrl, end = alt); return }
            editor.multi.clear()
        }
        when (dir) {
            LEFT -> moveTo(
                editor.adjustHorizontalTarget(
                    ext,
                    when {
                        alt -> EditOps.smartHome(t, ext)
                        ctrl -> EditOps.wordLeft(t, ext)
                        !shift && anchor != ext -> minOf(anchor, ext)
                        else -> EditOps.prevIndex(t, ext)
                    },
                ),
                shift
            )
            RIGHT -> moveTo(
                editor.adjustHorizontalTarget(
                    ext,
                    when {
                        alt -> EditOps.lineEnd(t, ext)
                        ctrl -> EditOps.wordRight(t, ext)
                        !shift && anchor != ext -> maxOf(anchor, ext)
                        else -> EditOps.nextIndex(t, ext)
                    },
                ),
                shift
            )
            UP -> if (ctrl) {
                moveTo(0, shift)
            } else if (!editor.moveVertically(-1, shift)) {
                val layout = editor.layout ?: return
                if (shift) Selection.extendUp(t, layout) else Selection.moveUp(t, layout)
            }
            else -> if (ctrl) {
                moveTo(t.length, shift)
            } else if (!editor.moveVertically(1, shift)) {
                val layout = editor.layout ?: return
                if (shift) Selection.extendDown(t, layout) else Selection.moveDown(t, layout)
            }
        }
        editor.bringPointIntoView(editor.selectionEnd)
    }

    private fun toggleComment() {
        val syntax = actions.commentSyntax()
        if (syntax == null) {
            toast(activity.getString(R.string.keys_no_comment_style))
            return
        }
        EditOps.toggleComment(editor, syntax.first, syntax.second)
    }

    /** Moves to the partner of the tag or bracket at the cursor. With SHFT lit the selection is stretched to there. */
    private fun jumpToMatch() {
        if (!editor.jumpToMatch(extend = mods[SHIFT] != 0)) toast(activity.getString(R.string.keys_no_match))
    }

    /** Grows the selection by one step. With SHFT lit it goes back through the steps instead. */
    private fun expandSelection(shrink: Boolean = mods[SHIFT] != 0) {
        if (!editor.expandSelection(shrink)) {
            toast(activity.getString(if (shrink) R.string.keys_no_earlier_sel else R.string.keys_all_selected))
        }
    }

    /** Asks for a tag to wrap the selection in. With SHFT lit it removes the tag pair around the cursor instead. */
    private fun wrapOrRemoveTag(remove: Boolean = mods[SHIFT] != 0) {
        if (editor.lang.family != Family.MARKUP) {
            toast(activity.getString(R.string.keys_tags_markup_only))
            return
        }
        if (remove) {
            if (!editor.removeSurroundingTag()) toast(activity.getString(R.string.keys_no_tag_pair))
            return
        }
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.keys_tag_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val box = LinearLayout(activity).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        fun apply() {
            val typed = input.text.toString()
            if (typed.isBlank()) return
            val tag = TagWrap.tag(typed, editor.lang)
            if (tag == null) toast(activity.getString(R.string.keys_tag_invalid)) else editor.wrapInTag(tag)
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.keys_wrap_desc))
            .setView(box)
            .setPositiveButton(activity.getString(R.string.keys_wrap_action)) { _, _ -> apply() }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .create()
        input.setOnEditorActionListener { _, _, event ->
            // A hardware Enter arrives twice, when it goes down and when it comes up; act once.
            if (event == null || event.action == KeyEvent.ACTION_DOWN) {
                dialog.dismiss()
                apply()
            }
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        input.requestFocus()
    }

    /** The list of the text tools (Ctrl+P). */
    private fun snippetsMenu() {
        if (!settings.snippets) {
            toast(activity.getString(R.string.keys_snippets_off))
            return
        }
        SnippetRunner.menu(activity, editor)
    }

    private fun textToolsMenu() {
        if (textToolsOff()) return
        TextToolRunner.menu(activity, editor, settings.textToolOptions())
    }

    /** One text tool, from its own key or shortcut. */
    private fun textTool(tool: TextTool) {
        if (textToolsOff()) return
        TextToolRunner.run(activity, editor, tool, settings.textToolOptions())
    }

    private fun textToolsOff(): Boolean {
        if (settings.textTools) return false
        toast(activity.getString(R.string.keys_text_tools_off))
        return true
    }

    /** Marks the cursor's line, or takes its mark away (Ctrl+B). */
    private fun toggleBookmark() {
        when (editor.toggleBookmark()) {
            null -> toast(activity.getString(R.string.keys_bookmarks_off))
            true -> toast(activity.getString(R.string.keys_bookmark_added))
            false -> toast(activity.getString(R.string.keys_bookmark_removed))
        }
    }

    /** Goes to the next or previous bookmarked line (Ctrl+N and Ctrl+Shift+N). */
    private fun gotoBookmark(next: Boolean) {
        if (!editor.gotoBookmark(next)) {
            toast(activity.getString(if (editor.bookmarksOn) R.string.keys_no_bookmarks else R.string.keys_bookmarks_off))
        }
    }

    /** Goes back to where the cursor jumped from, or forward again (Ctrl+- and Ctrl+Shift+-). */
    private fun jumpBack(forward: Boolean) {
        if (!editor.jumpBack(forward)) {
            toast(
                activity.getString(
                    when {
                        !editor.jumpHistoryOn -> R.string.keys_jump_history_off
                        forward -> R.string.keys_no_forward
                        else -> R.string.keys_no_back
                    },
                ),
            )
        }
    }

    private fun foldUnavailableMessage(): String? = when {
        !editor.codeFolding -> activity.getString(R.string.keys_folding_off)
        editor.longLines -> activity.getString(R.string.keys_folding_long_lines)
        else -> null
    }

    private fun toggleFold() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (!editor.toggleFoldAtCursor()) toast(activity.getString(R.string.keys_no_fold_here))
    }

    private fun foldCursor() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (!editor.foldAtCursor()) toast(activity.getString(R.string.keys_nothing_to_fold))
    }

    private fun unfoldCursor() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (!editor.unfoldAtCursor()) toast(activity.getString(R.string.keys_line_not_folded))
    }

    private fun foldAll() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (editor.foldAll() == 0 && editor.navigation.folds.count == 0) toast(activity.getString(R.string.keys_no_fold_here))
    }

    private fun unfoldAll() {
        if (editor.unfoldAll() == 0) toast(activity.getString(R.string.keys_nothing_folded))
    }

    /** Lists the functions, classes and headings of the open file and goes to the one that is picked (Ctrl+O). */
    private fun goToSymbol() {
        if (editor.lang.family == Family.PLAIN) {
            toast(activity.getString(R.string.keys_no_symbols_plain))
            return
        }
        SymbolDialog.show(activity, editor, editor.lang)
    }

    private fun goToLine() {
        val total = editor.text.count { it == '\n' } + 1
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.keys_goto_range_hint, total)
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
        }
        val box = LinearLayout(activity).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.keys_goto_desc))
            .setView(box)
            .setPositiveButton(activity.getString(R.string.keys_goto_action)) { _, _ ->
                val n = (input.text.toString().toIntOrNull() ?: 1).coerceIn(1, total)
                val t = editor.text
                var offset = 0
                var line = 1
                while (line < n && offset < t.length) {
                    if (t[offset] == '\n') line++
                    offset++
                }
                editor.jumpTo(offset)
            }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        input.requestFocus()
    }

    /** Shortcuts, shared by the on-screen CTRL key and a hardware keyboard. */
    fun shortcut(ch: Char, ctrl: Boolean, alt: Boolean, shift: Boolean): Boolean {
        if (!ctrl || alt) return false
        when (ch) {
            's' -> actions.save()
            'f', 'h' -> actions.openFind(replace = ch == 'h')
            'z' -> if (shift) editor.redo() else editor.undo()
            'y' -> if (shift) actions.previewFile() else editor.redo()
            'a' -> editor.selectAll()
            'c' -> editor.onTextContextMenuItem(android.R.id.copy)
            'x' -> editor.onTextContextMenuItem(android.R.id.cut)
            'v' -> editor.onTextContextMenuItem(android.R.id.paste)
            'd' -> if (shift) multiMessage(editor.multi.addNext()) else EditOps.duplicateLines(editor)
            'k' -> EditOps.deleteLines(editor)
            'l' -> if (shift) multiMessage(editor.multi.addAll()) else EditOps.selectLines(editor)
            'j' -> if (shift) textTool(TextTool.FORMAT_JSON) else EditOps.joinLines(editor)
            '\n' -> EditOps.insertLine(editor, above = shift)
            ']' -> if (shift) unfoldCursor() else EditOps.indent(editor, outdent = false)
            '[' -> if (shift) foldCursor() else EditOps.indent(editor, outdent = true)
            '}' -> unfoldCursor()
            '{' -> foldCursor()
            '9' -> foldAll()
            '0' -> unfoldAll()
            '/' -> toggleComment()
            'g' -> if (shift) actions.toggleIndentGuides() else goToLine()
            'q' -> actions.toggleRuler()
            'o' -> goToSymbol()
            'b' -> toggleBookmark()
            'n' -> gotoBookmark(next = !shift)
            '-' -> jumpBack(forward = shift)
            'm' -> jumpToMatch()
            'e' -> expandSelection(shift)
            't' -> wrapOrRemoveTag(shift)
            'p' -> if (shift) actions.openCommandPalette() else textToolsMenu()
            '.' -> snippetsMenu()
            ' ' -> editor.showCompletion()
            'u' -> textTool(if (shift) TextTool.LOWER else TextTool.UPPER)
            'r' -> textTool(if (shift) TextTool.SORT_DOWN else TextTool.SORT)
            'i' -> textTool(TextTool.SWAP)
            'w' -> actions.closeTab()
            '\t' -> actions.switchTab(if (shift) -1 else 1)
            else -> return false
        }
        return true
    }

    /**
     * A character typed on the soft keyboard. With CTRL or ALT armed it runs a shortcut; with only SHFT armed
     * it is typed as a capital. Returns true when the character was used up here.
     */
    fun onTypedChar(c: Char): Boolean {
        val ctrl = mods[CTRL] != 0
        val alt = mods[ALT] != 0
        val shift = mods[SHIFT] != 0
        if (!ctrl && !alt && !shift) return false
        if (ctrl || alt) {
            if (!shortcut(c.lowercaseChar(), ctrl, alt, shift)) {
                toast(activity.getString(R.string.keys_not_a_shortcut, if (ctrl) "Ctrl+" else "Alt+", c.uppercaseChar().toString()))
            }
        } else {
            insertText(c.uppercaseChar().toString())
        }
        releaseOneShot()
        return true
    }

    // --------------------------------------------------------------- editing the keys

    /**
     * Menu > Edit keys: the quick dialogs, for the open file's language when "keys by language" is on. The
     * fuller page is Settings > Tools > Code editor > Key Editor.
     */
    fun showEditor() {
        KeyEditor(activity, language.takeIf { settings.keysByLanguage }) { reload() }.show()
    }
}
