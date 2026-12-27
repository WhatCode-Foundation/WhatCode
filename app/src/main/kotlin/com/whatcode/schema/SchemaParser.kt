package com.whatcode.schema

/** Reads the tables out of a SQL script or dump. What it does not understand is counted, not guessed. */
object SchemaParser {

    class Read(val schema: Schema, val skipped: Int)

    private class Token(val text: String, val start: Int, val end: Int, val quoted: Boolean = false) {
        fun isWord(w: String) = !quoted && text.equals(w, true)
    }

    private val TOKEN = Regex(
        "(?s)(\\s+|--[^\\n]*|#[^\\n]*|/\\*.*?\\*/)|('(?:''|\\\\.|[^'\\\\])*')|(\\$([A-Za-z_]*)\\$.*?\\$\\4\\$)" +
            "|(\"(?:\"\"|[^\"])*\"|`(?:``|[^`])*`|\\[[^\\]]*\\])|([A-Za-z_0-9\\u0080-\\uffff$.]+|::|.)",
    )

    private fun tokens(sql: String): List<Token> = TOKEN.findAll(sql).mapNotNull { m ->
        val v = m.value
        when {
            m.groups[1] != null -> null
            m.groups[5] != null -> {
                val inner = v.substring(1, v.length - 1).replace("\"\"", "\"").replace("``", "`")
                Token(inner, m.range.first, m.range.last + 1, true)
            }
            else -> Token(v, m.range.first, m.range.last + 1)
        }
    }.toList()

    private val AFTER_TYPE = setOf("NOT", "NULL", "PRIMARY", "UNIQUE", "DEFAULT", "REFERENCES", "CHECK", "COLLATE",
        "CONSTRAINT", "AUTO_INCREMENT", "AUTOINCREMENT", "GENERATED", "COMMENT", "ON", "AS")

    private class Cursor(val t: List<Token>, val source: String) {
        var i = 0
        val done get() = i >= t.size
        fun peek() = t.getOrNull(i)
        fun next() = t[i++]
        fun take(vararg words: String): Boolean {
            if (words.indices.any { t.getOrNull(i + it)?.isWord(words[it]) != true }) return false
            i += words.size
            return true
        }
        /** A name, without the schema written before it. */
        fun name(): String {
            var n = next()
            // "public"."users" and public."users"
            while (!done && (peek()!!.text == "." || n.text.endsWith(".") || (peek()!!.text.startsWith(".") && !peek()!!.quoted))) {
                if (peek()!!.text == ".") i++
                n = next()
            }
            return if (n.quoted) n.text else n.text.substringAfterLast('.')
        }
        /** Steps over a bracketed group and returns what is inside. */
        fun group(): List<Token> {
            require(peek()?.text == "(")
            val from = ++i
            var depth = 1
            while (depth > 0) {
                val x = next().text
                if (x == "(") depth++ else if (x == ")") depth--
            }
            return t.subList(from, i - 1)
        }
        fun names(): List<String> = split(group()).map { Cursor(it, source).name() }
        fun text(from: Int) = if (i > from) source.substring(t[from].start, t[i - 1].end) else ""
    }

    private fun split(t: List<Token>, at: String = ","): List<List<Token>> {
        val out = ArrayList<List<Token>>()
        var depth = 0
        var from = 0
        t.forEachIndexed { i, x ->
            if (!x.quoted && x.text == "(") depth++
            if (!x.quoted && x.text == ")") depth--
            if (depth == 0 && !x.quoted && x.text == at) {
                out.add(t.subList(from, i))
                from = i + 1
            }
        }
        out.add(t.subList(from, t.size))
        return out.filter { it.isNotEmpty() }
    }

    fun parse(sql: String): Read {
        val tables = LinkedHashMap<String, Table>()
        var skipped = 0
        for (statement in split(tokens(sql), ";")) {
            val c = Cursor(statement, sql)
            val ok = runCatching {
                when {
                    c.take("CREATE", "TABLE") -> {
                        c.take("IF", "NOT", "EXISTS")
                        val name = c.name()
                        var table = Table(name)
                        for (item in split(c.group())) table = item(table, Cursor(item, sql))
                        tables[name.lowercase()] = table
                        true
                    }
                    c.take("ALTER", "TABLE") -> {
                        c.take("ONLY")
                        val name = c.name().lowercase()
                        val table = tables.getValue(name)
                        if (!c.take("ADD")) false else {
                            val rest = statement.subList(c.i, statement.size)
                            val after = item(table, Cursor(rest, sql))
                            tables[name] = after
                            after.columns.size == table.columns.size
                        }
                    }
                    else -> false
                }
            }.getOrDefault(false)
            if (!ok) skipped++
        }
        return Read(Schema(tables.values.toList()), skipped)
    }

    private fun action(c: Cursor): String =
        listOf("CASCADE", "RESTRICT", "SET NULL", "SET DEFAULT", "NO ACTION").firstOrNull { c.take(*it.split(' ').toTypedArray()) }.orEmpty()

    /** `REFERENCES t (c) ON DELETE x`, after the word REFERENCES. */
    private fun reference(c: Cursor, columns: List<String>, name: String?): ForeignKey {
        val table = c.name()
        val targets = if (c.peek()?.text == "(") c.names() else listOf("id")
        var onDelete = ""
        while (true) {
            if (c.take("ON", "DELETE")) onDelete = action(c)
            else if (c.take("ON", "UPDATE")) action(c)
            else break
        }
        return ForeignKey(columns, table, targets, onDelete, name)
    }

    private fun item(table: Table, c: Cursor): Table {
        val constraint = if (c.take("CONSTRAINT")) c.name() else null
        if (c.take("PRIMARY", "KEY")) {
            val names = c.names().map { it.lowercase() }
            return table.copy(pkName = constraint, columns = table.columns.map {
                if (it.name.lowercase() in names) it.copy(primary = true, notNull = true) else it
            })
        }
        if (c.take("FOREIGN", "KEY")) {
            if (c.peek()?.text != "(") c.name()
            val columns = c.names()
            require(c.take("REFERENCES"))
            return table.copy(keys = table.keys + reference(c, columns, constraint))
        }
        if (c.take("UNIQUE")) {
            if (!c.take("KEY")) c.take("INDEX")
            val index = if (c.peek()?.text == "(") constraint else c.name()
            val names = c.names()
            if (names.size != 1) return table.copy(lossy = true)
            return table.copy(columns = table.columns.map {
                if (it.name.equals(names[0], true)) it.copy(unique = true, uniqueName = index) else it
            })
        }
        if (listOf("CHECK", "KEY", "INDEX", "FULLTEXT", "SPATIAL", "EXCLUDE").any { c.peek()!!.isWord(it) }) return table.copy(lossy = true)

        var column = Column(c.name(), "")
        var lossy = table.lossy
        var keys = table.keys
        val typeFrom = c.i
        while (!c.done && AFTER_TYPE.none { c.peek()!!.isWord(it) }) {
            if (c.peek()!!.text == "(") c.group() else c.next()
        }
        column = column.copy(type = c.text(typeFrom))
        while (!c.done) {
            when {
                c.take("NOT", "NULL") -> column = column.copy(notNull = true)
                c.take("NULL") -> {}
                c.take("PRIMARY", "KEY") -> {
                    column = column.copy(primary = true, notNull = true)
                    if (!c.take("ASC")) c.take("DESC")
                }
                c.take("UNIQUE") -> column = column.copy(unique = true)
                c.take("AUTOINCREMENT") || c.take("AUTO_INCREMENT") -> column = column.copy(autoIncrement = true)
                c.take("GENERATED", "BY", "DEFAULT", "AS", "IDENTITY") || c.take("GENERATED", "ALWAYS", "AS", "IDENTITY") -> {
                    column = column.copy(autoIncrement = true)
                    if (c.peek()?.text == "(") c.group()
                }
                c.take("DEFAULT") -> {
                    val from = c.i
                    if (c.peek()!!.text == "-") c.next()
                    if (c.peek()!!.text == "(") c.group() else {
                        c.next()
                        if (c.peek()?.text == "(") c.group()
                    }
                    while (c.take("::")) while (!c.done && AFTER_TYPE.none { c.peek()!!.isWord(it) }) c.next()
                    column = column.copy(default = c.text(from))
                }
                c.take("REFERENCES") -> keys = keys + reference(c, listOf(column.name), constraint)
                c.take("CONSTRAINT") -> c.name()
                else -> {
                    lossy = true
                    if (c.peek()!!.text == "(") c.group() else c.next()
                }
            }
        }
        return table.copy(columns = table.columns + column, keys = keys, lossy = lossy)
    }
}
