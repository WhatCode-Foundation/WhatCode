package com.whatcode.run

import com.whatcode.ui.ui
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.editor.Highlighter
import com.whatcode.editor.SyntaxScheme
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/** The panel under the editor with the answer to a request. */
internal class HttpPanel(private val context: Context, private val scheme: () -> SyntaxScheme) {
    private val palette = AppTheme.palette(context)
    var onCancel: () -> Unit = {}
    var onEnvironment: (View) -> Unit = {}

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private val title = TextView(context).apply {
        setTextColor(palette.text)
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 2
        setPadding(dp(12), 0, dp(8), 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val environment = word("") { onEnvironment(it) }
    private val cancel = word(context.getString(R.string.common_cancel)) { onCancel() }
    private val copy = word(context.getString(R.string.common_copy)) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("response", shownBody))
    }
    private var shownBody = ""

    private val text = TextView(context).apply {
        setTextColor(palette.text)
        textSize = 13f
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        setPadding(dp(12), dp(4), dp(12), dp(12))
    }
    private val scroll = ScrollView(context).apply { addView(text) }

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.editor)
        visibility = View.GONE
        addView(View(context).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        for (v in listOf(environment, cancel, copy)) bar.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        bar.addView(Icons.button(context, Icon.CLOSE, context.getString(R.string.run_http_close_response), palette.muted) { close() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        addView(bar)
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(220)))
    }

    private fun word(words: String, tap: (View) -> Unit) = TextView(context).apply {
        text = context.ui(words)
        setTextColor(palette.accent)
        textSize = 14f
        gravity = Gravity.CENTER
        minWidth = dp(48)
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { tap(it) }
    }

    fun close() {
        onCancel()
        view.visibility = View.GONE
        text.text = ""
        shownBody = ""
    }

    fun setEnvironment(name: String?) {
        environment.visibility = if (name == null) View.GONE else View.VISIBLE
        environment.text = name.orEmpty()
        environment.contentDescription = context.getString(R.string.run_http_env_desc, name.orEmpty())
    }

    fun sending(what: String) = show(context.getString(R.string.run_http_sending, what), "", running = true)

    fun failed(why: String) = show(why, "", running = false)

    fun answered(result: HttpResult) {
        val body = HttpShown.body(result)
        val head = result.headers.joinToString("\n") { "${it.first}: ${it.second}" }
        val all = SpannableStringBuilder(head).append("\n\n")
        val colored = SpannableStringBuilder(body.text)
        if (body.language != null && body.text.length <= MAX_COLORED) {
            Highlighter.paint(colored, Highlighter.tokenize(body.text, Highlighter.languageFor(body.language)), scheme())
        }
        all.append(colored)
        show(HttpShown.summary(result), body.text, running = false)
        text.text = all
    }

    private fun show(heading: String, body: String, running: Boolean) {
        view.visibility = View.VISIBLE
        title.text = title.context.ui(heading)
        shownBody = body
        text.text = ""
        cancel.visibility = if (running) View.VISIBLE else View.GONE
        copy.visibility = if (body.isEmpty()) View.GONE else View.VISIBLE
        scroll.scrollTo(0, 0)
    }

    private companion object {
        const val MAX_COLORED = 100_000
    }
}
