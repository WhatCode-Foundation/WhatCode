package com.whatcode.assistant

/**
 * Repairs the slips models make in long, deeply nested JSON: a bracket too many, too few or of the wrong kind, a comma
 * before a closing bracket, a quote or backslash not escaped. A reply that stops inside a string is never completed,
 * so half of a file is not written. No Android here (unit tested).
 */
object Mend {

    private val OUTER_NAME = Regex("\\s*\"(?:say|done)\"\\s*:")

    /** Possible repairs of [text], the likelier first. The caller takes the first that reads. */
    fun json(text: String): List<String> = listOfNotNull(walk(text, true), walk(text, false)).distinct()

    private fun next(text: String, from: Int): Char? {
        for (i in from until text.length) if (!text[i].isWhitespace()) return text[i]
        return null
    }

    /** With [closeInner] a closer of the wrong kind first closes what is open inside it; without, it is dropped. */
    private fun walk(text: String, closeInner: Boolean): String? {
        val out = StringBuilder(text.length + 16)
        val open = ArrayList<Char>()
        fun close() = out.append(open.removeAt(open.lastIndex))
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                when {
                    c == '\\' -> {
                        val e = text.getOrNull(i + 1) ?: return null
                        val hex = e == 'u' && text.drop(i + 2).take(4).let { it.length == 4 && it.toIntOrNull(16) != null }
                        when {
                            e in "\"\\/bfnrt" || hex -> {
                                out.append(c).append(e)
                                i++
                            }
                            e == '\'' -> {
                                out.append(e)
                                i++
                            }
                            else -> out.append("\\\\")
                        }
                    }
                    c == '"' -> {
                        // A quote ends a string only where JSON can go on after it.
                        val after = next(text, i + 1)
                        if (after == null || after in ",:}]") {
                            quoted = false
                            out.append(c)
                        } else {
                            out.append("\\\"")
                        }
                    }
                    c < ' ' -> out.append("\\u%04x".format(c.code))
                    else -> out.append(c)
                }
                i++
                continue
            }
            when (c) {
                '"' -> {
                    quoted = true
                    out.append(c)
                }
                '{', '[' -> {
                    open.add(if (c == '{') '}' else ']')
                    out.append(c)
                }
                '}', ']' -> {
                    val at = open.lastIndexOf(c)
                    // Dropped: nothing to close, or it would end the whole object with more still to come.
                    val early = at == 0 && text.substring(i + 1).any { it !in "}] \r\n\t`" }
                    if (at >= 0 && !early && (closeInner || at == open.lastIndex)) {
                        while (open.lastIndex > at) close()
                        close()
                    }
                }
                ',' -> {
                    val after = next(text, i + 1)
                    if (after != null && after !in "}]") {
                        // "say" or "done" inside a list means the list was never closed.
                        if (open.lastOrNull() == ']' && OUTER_NAME.matchesAt(text, i + 1)) {
                            while (open.size > 1) close()
                        }
                        out.append(c)
                    }
                }
                else -> out.append(c)
            }
            i++
        }
        if (quoted) return null
        if (open.isNotEmpty()) {
            val end = text.trimEnd()
            if (!(end.endsWith("}") || end.endsWith("]") || end.endsWith("true") || end.endsWith("false"))) return null
            while (open.isNotEmpty()) close()
        }
        return out.toString()
    }
}
