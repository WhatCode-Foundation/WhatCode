package com.whatcode.assistant

import com.whatcode.ui.Glyph
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.ui.ui
import android.app.Activity
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.editor.CodeEditText
import com.whatcode.git.GitUi
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.ui.AppTheme

/**
 * Suggested code at the cursor, asked of the small model when typing pauses and offered in a bar under the editor.
 * **Accept** or Tab puts it in. Nothing is sent unless the person has turned it on.
 */
class InlineSuggest(private val activity: Activity, private val editor: CodeEditText, private val fileName: () -> String) {

    private val ui = Handler(Looper.getMainLooper())
    private val settings by lazy { agentSettings(activity) }
    private var wire: HttpsHostHttp? = null
    private var turn = 0
    private var offered = ""
    private var at = -1
    private var told = false
    private val words: TextView
    val view: LinearLayout

    init {
        val palette = AppTheme.palette(activity)
        fun dp(v: Int) = GitUi.dp(activity, v)
        words = TextView(activity).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.muted)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        fun button(label: String, run: () -> Unit) = TextView(activity).apply {
            text = Glyph.of(context.ui(label))
            textSize = 14f
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(10), 0, dp(10), 0)
            setTextColor(palette.text)
            setOnClickListener { run() }
        }
        view = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.key)
            setPadding(dp(10), 0, 0, 0)
            visibility = View.GONE
            addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button(activity.getString(R.string.common_accept)) { accept() })
            addView(button("\u2715") { dismiss() }.apply { contentDescription = activity.getString(R.string.asst_inline_dismiss_desc) })
        }
    }

    private val send = Runnable { request() }

    /** The text was typed in: ask again once it pauses. */
    fun textChanged() {
        dismiss()
        if (settings.enabled && settings.inline && Tools.on(Tool.AGENT)) ui.postDelayed(send, PAUSE_MS)
    }

    fun cursorMoved() {
        if (at >= 0 && editor.selectionStart != at) dismiss()
    }

    fun dismiss() {
        ui.removeCallbacks(send)
        turn++
        wire?.cancel()
        wire = null
        offered = ""
        at = -1
        view.visibility = View.GONE
    }

    /** Puts the suggestion in; false when there is none, so that Tab does what it always did. */
    fun accept(): Boolean {
        val text = offered
        val to = at
        if (text.isEmpty() || to != editor.selectionStart || to != editor.selectionEnd || editor.readOnly) return false
        dismiss()
        editor.text.insert(to, text)
        editor.setSelection(to + text.length)
        return true
    }

    private fun request() {
        val cursor = editor.selectionStart
        if (cursor < 0 || cursor != editor.selectionEnd || editor.readOnly || !editor.hasFocus()) return
        val name = fileName()
        if (!InlineCompletion.allowed(name)) return
        val all = editor.text
        val before = all.subSequence(maxOf(0, cursor - 2_000), cursor).toString()
        val after = all.subSequence(cursor, minOf(all.length, cursor + 600)).toString()
        if (!InlineCompletion.wanted(before, after)) return
        val id = ++turn
        val http = HttpsHostHttp(READ_MS, loopbackHttp = true)
        wire = http
        Thread {
            val answer = runCatching {
                AssistantClient(settings, http).ask(
                    Prepared("", InlineCompletion.messages(name, before, after)), small = true, maxTokens = InlineCompletion.MAX_TOKENS,
                )
            }
            ui.post {
                if (id != turn || cursor != editor.selectionStart) return@post
                answer.onSuccess { show(InlineCompletion.clean(it.text, before), cursor) }
                    .onFailure {
                        ErrorLog.log(activity.applicationContext, "Suggesting code", it as? Exception ?: Exception(it))
                        if (!told) GitUi.toast(activity, activity.getString(R.string.asst_inline_failed, it.message ?: activity.getString(R.string.asst_inline_request_failed)))
                        told = true
                    }
            }
        }.start()
    }

    private fun show(text: String, cursor: Int) {
        if (text.isEmpty()) return
        offered = text
        at = cursor
        words.text = words.context.ui(text)
        view.visibility = View.VISIBLE
    }

    private companion object {
        const val PAUSE_MS = 700L
        const val READ_MS = 30_000
    }
}
