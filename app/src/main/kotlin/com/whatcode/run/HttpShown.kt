package com.whatcode.run

import com.whatcode.editor.JsonFormat

/** How an answer is written in the response panel. No Android here (unit tested). */
object HttpShown {
    /** The most characters of a body that are put on screen. */
    const val MAX_SHOWN = 200_000

    /** [language] is a file name that says how to color [text], or null. */
    class Body(val text: String, val language: String?)

    fun summary(r: HttpResult): String {
        val size = if (r.body.size < 1024) "${r.body.size} B" else "%.1f KB".format(java.util.Locale.US, r.body.size / 1024.0)
        val cut = if (r.truncated) " (cut there)" else ""
        return "${r.status} ${r.message}".trim() + " \u00B7 ${r.millis} ms \u00B7 $size$cut"
    }

    fun body(r: HttpResult): Body {
        if (r.body.isEmpty()) return Body("", null)
        if (r.body.take(4096).any { it == 0.toByte() }) return Body("Binary data, not shown", null)
        val type = r.headers.firstOrNull { it.first.equals("Content-Type", ignoreCase = true) }?.second.orEmpty().lowercase()
        val charset = Regex("charset=\"?([A-Za-z0-9_\\-]+)").find(type)?.groupValues?.get(1)
            ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
        var text = String(r.body, charset)
        val language = when {
            "json" in type -> "body.json"
            "html" in type -> "body.html"
            "xml" in type -> "body.xml"
            "css" in type -> "body.css"
            "javascript" in type -> "body.js"
            else -> null
        }
        if (language == "body.json" && !r.truncated && text.length <= MAX_SHOWN) {
            val pretty = JsonFormat.run(text, 0, text.length, "  ", "\n")
            pretty.text?.let { text = it }
        }
        if (text.length > MAX_SHOWN) text = text.substring(0, MAX_SHOWN) + "\n\u2026 (not all is shown)"
        return Body(text, language)
    }
}
