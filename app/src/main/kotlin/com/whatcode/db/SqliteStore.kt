package com.whatcode.db

import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import java.io.File

/** The rows of one answer: [more] is true when there are further ones than are here. */
class SqliteRows(val columns: List<String>, val rows: List<List<String>>, val more: Boolean)

class SqliteObject(val type: String, val name: String, val sql: String)

/**
 * One open database. While reading only, a private copy in [work] is opened, with the write-ahead log or journal
 * beside it, so nothing of the person's files can change. Turning writing on opens the file itself. Every call blocks
 * and is for a background thread.
 */
class SqliteStore(private val file: File, private val work: File) : AutoCloseable {
    private var database: SQLiteDatabase? = null
    var writable = false
        private set

    fun open(write: Boolean) {
        close()
        val head = file.inputStream().use { input ->
            val bytes = ByteArray(100)
            var n = 0
            while (n < bytes.size) {
                val got = input.read(bytes, n, bytes.size - n)
                if (got < 0) break
                n += got
            }
            bytes.copyOf(n)
        }
        val header = SqliteRules.header(head)
        require(header != SqliteRules.Header.NOT_SQLITE) { "This is not an SQLite database." }
        var target = file
        var flags = SQLiteDatabase.OPEN_READWRITE
        if (!write) {
            val beside = SIDE.map { File(file.path + it) }.filter { it.isFile }
            if (file.length() + beside.sumOf { it.length() } <= MAX_COPY) {
                work.deleteRecursively()
                check(work.mkdirs()) { "No room for a private copy." }
                target = File(work, "copy.db")
                file.copyTo(target)
                for (f in beside) f.copyTo(File(target.path + f.name.removePrefix(file.name)))
            } else {
                require(beside.none { it.name.endsWith("-wal") }) { "This database is too large to read with its write-ahead log." }
                flags = SQLiteDatabase.OPEN_READONLY
            }
        }
        flags = flags or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        // Without this flag Android would take a WAL database out of WAL mode.
        if (header == SqliteRules.Header.WAL) flags = flags or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        // Android's own handler deletes a database it finds damaged. This one leaves the file alone.
        val keep = DatabaseErrorHandler { }
        val db = SQLiteDatabase.openDatabase(target.path, null, flags, keep)
        database = db
        writable = write
        if (!write) db.rawQuery("PRAGMA query_only = ON", null).use { it.moveToFirst() }
    }

    private fun db() = checkNotNull(database) { "The database is not open." }

    fun objects(): List<SqliteObject> =
        db().rawQuery("SELECT type, name, substr(sql, 1, 20000) FROM sqlite_master ORDER BY type, name", null).use { c ->
            val out = ArrayList<SqliteObject>()
            while (c.moveToNext()) out.add(SqliteObject(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2).orEmpty()))
            out
        }

    fun page(table: String, offset: Int, signal: CancellationSignal): SqliteRows {
        val columns = db().rawQuery("SELECT * FROM ${SqliteRules.name(table)} LIMIT 0", null).use { it.columnNames.toList() }
        val shown = columns.take(SqliteRules.MAX_COLUMNS)
        return db().rawQuery(SqliteRules.pageQuery(table, columns, offset), null, signal).use { c ->
            val rows = ArrayList<List<String>>()
            while (rows.size < SqliteRules.PAGE && c.moveToNext()) {
                rows.add(shown.indices.map { i -> SqliteRules.cell(c.getString(i * 3), c.getLong(i * 3 + 1), c.getString(i * 3 + 2)) })
            }
            SqliteRows(shown, rows, c.moveToNext())
        }
    }

    /** Runs one statement; a read gives its rows, a write a line saying what happened. */
    fun run(sql: String, signal: CancellationSignal): Pair<SqliteRows?, String> {
        val all = SqliteRules.statements(sql)
        require(all.size == 1) { if (all.isEmpty()) "Write a statement first." else "Run one statement at a time." }
        val statement = all[0]
        if (SqliteRules.isRead(statement)) {
            return db().rawQuery(statement, null, signal).use { c ->
                val columns = c.columnNames.take(SqliteRules.MAX_COLUMNS)
                val rows = ArrayList<List<String>>()
                while (rows.size < SqliteRules.PAGE && c.moveToNext()) rows.add(columns.indices.map { value(c, it) })
                val more = c.moveToNext()
                SqliteRows(columns, rows, more) to "${rows.size} row${if (rows.size == 1) "" else "s"}" + if (more) " shown of more" else ""
            }
        }
        require(writable) { "The database is read-only. Turn writing on first." }
        if (SqliteRules.changesRows(statement)) {
            val n = db().compileStatement(statement).use { it.executeUpdateDelete() }
            return null to "$n row${if (n == 1) "" else "s"} changed"
        }
        db().execSQL(statement)
        return null to "Done"
    }

    private fun value(c: Cursor, i: Int): String = when (c.getType(i)) {
        Cursor.FIELD_TYPE_NULL -> "NULL"
        Cursor.FIELD_TYPE_BLOB -> "BLOB, ${c.getBlob(i).size} bytes"
        else -> c.getString(i).let { if (it.length > SqliteRules.PREVIEW) it.take(SqliteRules.PREVIEW) + "\u2026" else it }
    }

    override fun close() {
        runCatching { database?.close() }
        database = null
        writable = false
        work.deleteRecursively()
    }

    private companion object {
        val SIDE = listOf("-wal", "-journal")
        const val MAX_COPY = 200L * 1024 * 1024
    }
}
