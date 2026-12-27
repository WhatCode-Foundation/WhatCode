package com.whatcode.assistant

/** The Markdown that chat models write, read into blocks and runs of text. No Android here (unit tested). */
object Markdown {

    sealed class Block {
        data class Paragraph(val text: String) : Block()
        data class Heading(val level: Int, val text: String) : Block()
        data class Item(val depth: Int, val mark: String, val text: String) : Block()
        data class Quote(val text: String) : Block()
        data class Code(val language: String, val code: String) : Block()
        data class Table(val rows: List<List<String>>) : Block()
        object Rule : Block()
    }

    enum class Style { BOLD, ITALIC, CODE, STRIKE, LINK }

    /** A style over [start] until [end] of the plain text; [url] is for links. */
    data class Span(val style: Style, val start: Int, val end: Int, val url: String = "")

    data class Rich(val text: String, val spans: List<Span>)

    private val HEADING = Regex("^(#{1,6})\\s+(.*?)\\s*#*$")
    private val BULLET = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val NUMBER = Regex("^(\\s*)(\\d{1,4})[.)]\\s+(.*)$")
    private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val DIVIDER = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

    fun blocks(source: String): List<Block> {
        val lines = source.replace("\r\n", "\n").split('\n')
        val out = ArrayList<Block>()
        val paragraph = ArrayList<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) out.add(Block.Paragraph(paragraph.joinToString("\n")))
            paragraph.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            val heading = HEADING.find(trimmed)
            val bullet = BULLET.find(line)
            val number = NUMBER.find(line)
            when {
                trimmed.startsWith("```") -> {
                    flush()
                    val indent = line.length - line.trimStart().length
                    val code = ArrayList<String>()
                    // A fence that is still open, as while the reply arrives, runs to the end.
                    while (++i < lines.size && lines[i].trim() != "```") code.add(lines[i].drop(minOf(indent, lines[i].takeWhile { it == ' ' }.length)))
                    out.add(Block.Code(trimmed.removePrefix("```").trim(), code.joinToString("\n")))
                }
                trimmed.isEmpty() -> flush()
                heading != null -> {
                    flush()
                    out.add(Block.Heading(heading.groupValues[1].length, heading.groupValues[2]))
                }
                RULE.matches(line) -> {
                    flush()
                    out.add(Block.Rule)
                }
                '|' in trimmed && i + 1 < lines.size && '|' in lines[i + 1] && DIVIDER.matches(lines[i + 1]) -> {
                    flush()
                    val rows = arrayListOf(cells(trimmed))
                    i += 2
                    while (i < lines.size && '|' in lines[i]) rows.add(cells(lines[i++].trim()))
                    out.add(Block.Table(rows))
                    continue
                }
                bullet != null -> {
                    flush()
                    val text = bullet.groupValues[2]
                    val task = when {
                        text.startsWith("[ ] ") -> "☐"
                        text.startsWith("[x] ", ignoreCase = true) -> "☒"
                        else -> null
                    }
                    out.add(Block.Item(bullet.groupValues[1].length / 2, task ?: "•", if (task == null) text else text.drop(4)))
                }
                number != null -> {
                    flush()
                    out.add(Block.Item(number.groupValues[1].length / 2, number.groupValues[2] + ".", number.groupValues[3]))
                }
                trimmed.startsWith(">") -> {
                    flush()
                    val quote = arrayListOf(trimmed.drop(1).trim())
                    while (i + 1 < lines.size && lines[i + 1].trim().startsWith(">")) quote.add(lines[++i].trim().drop(1).trim())
                    out.add(Block.Quote(quote.joinToString("\n")))
                }
                else -> paragraph.add(trimmed)
            }
            i++
        }
        flush()
        return out
    }

    private fun cells(row: String): List<String> = row.removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

    private val INLINE = Regex(
        "`([^`\n]+)`" +
            "|\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*" +
            "|__(?=\\S)(.+?)(?<=\\S)__(?![\\p{L}\\p{N}])" +
            "|~~(.+?)~~" +
            "|\\[([^\\]\n]+)]\\((https?://[^\\s)]+)\\)" +
            "|(?<![*\\p{L}\\p{N}])\\*(?=[^\\s*])([^*\n]+?)(?<=\\S)\\*(?![*\\p{L}\\p{N}])",
    )

    fun inline(source: String): Rich {
        val text = StringBuilder()
        val spans = ArrayList<Span>()
        fun add(part: String) {
            var last = 0
            for (m in INLINE.findAll(part)) {
                // Underscores inside a name, as in my__name__, are not marks.
                if (m.groups[3] != null && part.getOrNull(m.range.first - 1)?.isLetterOrDigit() == true) continue
                text.append(part, last, m.range.first)
                last = m.range.last + 1
                val start = text.length
                val g = m.groups
                when {
                    g[1] != null -> {
                        text.append(g[1]!!.value)
                        spans.add(Span(Style.CODE, start, text.length))
                    }
                    g[5] != null -> {
                        add(g[5]!!.value)
                        spans.add(Span(Style.LINK, start, text.length, g[6]!!.value))
                    }
                    else -> {
                        val (style, inner) = when {
                            g[2] != null -> Style.BOLD to g[2]!!.value
                            g[3] != null -> Style.BOLD to g[3]!!.value
                            g[4] != null -> Style.STRIKE to g[4]!!.value
                            else -> Style.ITALIC to g[7]!!.value
                        }
                        add(inner)
                        spans.add(Span(style, start, text.length))
                    }
                }
            }
            text.append(part, last, part.length)
        }
        add(source)
        return Rich(text.toString(), spans)
    }
}
