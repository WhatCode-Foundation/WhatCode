package com.whatcode.api

import com.whatcode.lsp.Json

/** Indents JSON for reading by moving only its spaces, so no number or word changes. No Android here. */
object JsonText {
    fun indent(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return text
        if (runCatching { Json.parse(trimmed) }.isFailure) return text
        val out = StringBuilder()
        var depth = 0
        var inString = false
        var escaped = false
        fun line() {
            out.append('\n')
            repeat(depth) { out.append("  ") }
        }
        var i = 0
        while (i < trimmed.length) {
            val c = trimmed[i]
            if (inString) {
                out.append(c)
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false
            } else when (c) {
                '"' -> {
                    inString = true
                    out.append(c)
                }
                '{', '[' -> {
                    var next = i + 1
                    while (trimmed[next].isWhitespace()) next++
                    if (trimmed[next] == '}' || trimmed[next] == ']') {
                        out.append(c).append(trimmed[next])
                        i = next
                    } else {
                        out.append(c)
                        depth++
                        line()
                    }
                }
                '}', ']' -> {
                    depth--
                    line()
                    out.append(c)
                }
                ',' -> {
                    out.append(c)
                    line()
                }
                ':' -> out.append(": ")
                else -> if (!c.isWhitespace()) out.append(c)
            }
            i++
        }
        return out.toString()
    }
}
