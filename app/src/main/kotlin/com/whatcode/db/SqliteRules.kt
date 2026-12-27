package com.whatcode.db

/** The rules of the database viewer that need no Android (unit tested). */
object SqliteRules {
    const val PAGE = 100
    const val MAX_COLUMNS = 50
    const val PREVIEW = 500
    private const val BLOB_PREVIEW = 32
    private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    fun isName(name: String): Boolean = listOf(".db", ".sqlite", ".sqlite3").any { name.endsWith(it, ignoreCase = true) }

    enum class Header { NOT_SQLITE, ROLLBACK, WAL }

    /** What the first bytes of a file say it is. */
    fun header(bytes: ByteArray): Header = when {
        bytes.size < 100 || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) -> Header.NOT_SQLITE
        bytes[18].toInt() == 2 || bytes[19].toInt() == 2 -> Header.WAL
        else -> Header.ROLLBACK
    }

    fun name(identifier: String): String = "\"" + identifier.replace("\"", "\"\"") + "\""

    /**
     * The statements of [sql], split at the semicolons that are not inside quotes or comments, with the comments
     * taken out.
     */
    fun statements(sql: String): List<String> {
        val out = ArrayList<String>()
        val one = StringBuilder()
        var i = 0
        fun end() {
            if (one.isNotBlank()) out.add(one.toString().trim())
            one.setLength(0)
        }
        while (i < sql.length) {
            val c = sql[i]
            when {
                c == '\'' || c == '"' || c == '`' || c == '[' -> {
                    val close = if (c == '[') ']' else c
                    val at = sql.indexOf(close, i + 1).let { if (it < 0) sql.length - 1 else it }
                    one.append(sql, i, at + 1)
                    i = at
                }
                sql.startsWith("--", i) -> {
                    val at = sql.indexOf('\n', i)
                    i = if (at < 0) sql.length else at
                    one.append(' ')
                }
                sql.startsWith("/*", i) -> {
                    val at = sql.indexOf("*/", i + 2)
                    i = if (at < 0) sql.length else at + 1
                    one.append(' ')
                }
                c == ';' -> end()
                else -> one.append(c)
            }
            i++
        }
        end()
        return out
    }

    private fun firstWord(statement: String) = statement.takeWhile { it.isLetter() }.uppercase()

    private val PRAGMAS_WITH_AN_ARGUMENT =
        setOf("table_info", "table_xinfo", "index_list", "index_info", "index_xinfo", "foreign_key_list", "integrity_check", "quick_check")
    private val PRAGMA = Regex("(?is)PRAGMA\\s+(?:\\w+\\.)?(\\w+)\\s*(\\(.*\\))?")

    /** True when [statement] (one of [statements]) can only read. Anything not known to be a read counts as a write. */
    fun isRead(statement: String): Boolean = when (firstWord(statement)) {
        "SELECT", "VALUES", "EXPLAIN" -> true
        "WITH" -> !Regex("(?i)\\b(INSERT|UPDATE|DELETE|REPLACE)\\b").containsMatchIn(statement)
        "PRAGMA" -> PRAGMA.matchEntire(statement)?.let {
            it.groupValues[2].isEmpty() || it.groupValues[1].lowercase() in PRAGMAS_WITH_AN_ARGUMENT
        } == true
        else -> false
    }

    fun changesRows(statement: String): Boolean = firstWord(statement) in setOf("INSERT", "UPDATE", "DELETE", "REPLACE")

    /**
     * One page of [table]. Every column is asked for as its type, its length and a short start of its value, so that
     * a huge value never has to fit into Android's cursor.
     */
    fun pageQuery(table: String, columns: List<String>, offset: Int): String {
        val parts = columns.take(MAX_COLUMNS).joinToString(", ") {
            val c = name(it)
            "typeof($c), length($c), CASE typeof($c) WHEN 'blob' THEN hex(substr($c, 1, $BLOB_PREVIEW)) " +
                "ELSE substr($c, 1, $PREVIEW) END"
        }
        return "SELECT $parts FROM ${name(table)} LIMIT ${PAGE + 1} OFFSET $offset"
    }

    /** What a cell of [pageQuery] shows. */
    fun cell(type: String, length: Long, start: String?): String = when (type) {
        "null" -> "NULL"
        "blob" -> "BLOB, $length bytes" + if (start.isNullOrEmpty()) "" else ": $start" + if (length > BLOB_PREVIEW) "\u2026" else ""
        "text" -> (start.orEmpty()) + if (length > PREVIEW) "\u2026 ($length characters)" else ""
        else -> start.orEmpty()
    }
}
