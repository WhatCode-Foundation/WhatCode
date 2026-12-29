package com.whatcode.assistant

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** What the Assistant section keeps, in an SQLite file on this phone that is left out of backups. */
class PersonalStore private constructor(context: Context) : SQLiteOpenHelper(context, "assistant_personal.db", null, 1) {

    /** [repeat] is "", "daily" or "weekly"; [snooze] is when a snoozed reminder comes back. */
    class Todo(val id: Long, val text: String, val done: Boolean, val due: Long?, val notified: Boolean, val repeat: String, val snooze: Long?)
    class Entry(val id: Long, val name: String, val value: String)

    /** The kinds of named entries, each a table of its own. */
    enum class Kind(val table: String) { NOTES("notes"), SITES("sites"), ROUTINES("routines"), FACTS("facts") }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE todos (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, done INTEGER NOT NULL DEFAULT 0, due INTEGER, notified INTEGER NOT NULL DEFAULT 0, repeat TEXT NOT NULL DEFAULT '', snooze INTEGER)")
        for (kind in Kind.values()) {
            db.execSQL("CREATE TABLE ${kind.table} (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, value TEXT NOT NULL)")
        }
        for ((name, url) in SITES) db.insert(Kind.SITES.table, null, row(name, url))
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private val app = context.applicationContext

    private fun row(name: String, value: String) = ContentValues().apply {
        put("name", name)
        put("value", value)
    }

    fun todos(): List<Todo> = readableDatabase.rawQuery("SELECT id, text, done, due, notified, repeat, snooze FROM todos ORDER BY done, due IS NULL, due, id", null).use { c ->
        buildList {
            while (c.moveToNext()) add(Todo(c.getLong(0), c.getString(1), c.getInt(2) == 1, if (c.isNull(3)) null else c.getLong(3), c.getInt(4) == 1, c.getString(5), if (c.isNull(6)) null else c.getLong(6)))
        }
    }

    fun todo(id: Long): Todo? = todos().firstOrNull { it.id == id }

    /** The open to-do that already says [text], for the same time and as often, or null. */
    fun openTodo(text: String, due: Long?, repeat: String = ""): Todo? = todos().firstOrNull {
        !it.done && Personal.sameTask(it.text, text.take(MAX_TEXT)) &&
            it.due?.let(Personal::format) == due?.let(Personal::format) && it.repeat == if (due == null) "" else repeat
    }

    fun addTodo(text: String, due: Long?, repeat: String = ""): Long = writableDatabase.insert(
        "todos", null,
        ContentValues().apply {
            put("text", text.take(MAX_TEXT))
            if (due != null) put("due", due)
            if (due != null) put("repeat", repeat)
        },
    ).also { TodoWidget.refresh(app) }

    /** Moves a repeating reminder to its next time, or notes that a single one was shown. */
    fun shown(id: Long, next: Long?) {
        val values = ContentValues().apply { if (next != null) put("due", next) else put("notified", 1) }
        writableDatabase.update("todos", values, "id = ?", arrayOf(id.toString()))
        TodoWidget.refresh(app)
    }

    fun snooze(id: Long, until: Long?) {
        val values = ContentValues().apply { if (until != null) put("snooze", until) else putNull("snooze") }
        writableDatabase.update("todos", values, "id = ?", arrayOf(id.toString()))
    }

    fun renameTodo(id: Long, text: String) {
        writableDatabase.update("todos", ContentValues().apply { put("text", text.take(MAX_TEXT)) }, "id = ?", arrayOf(id.toString()))
        TodoWidget.refresh(app)
    }

    fun setDone(id: Long, done: Boolean) {
        if (done) snooze(id, null)
        flag(id, "done", done)
    }

    private fun flag(id: Long, column: String, on: Boolean) {
        writableDatabase.update("todos", ContentValues().apply { put(column, if (on) 1 else 0) }, "id = ?", arrayOf(id.toString()))
        TodoWidget.refresh(app)
    }

    fun deleteTodo(id: Long) {
        writableDatabase.delete("todos", "id = ?", arrayOf(id.toString()))
        TodoWidget.refresh(app)
    }

    fun list(kind: Kind): List<Entry> = readableDatabase.rawQuery("SELECT id, name, value FROM ${kind.table} ORDER BY name COLLATE NOCASE", null).use { c ->
        buildList { while (c.moveToNext()) add(Entry(c.getLong(0), c.getString(1), c.getString(2))) }
    }

    fun add(kind: Kind, name: String, value: String): Long =
        writableDatabase.insert(kind.table, null, row(name.take(MAX_TEXT), value.take(MAX_TEXT)))

    fun update(kind: Kind, id: Long, name: String, value: String) {
        writableDatabase.update(kind.table, row(name.take(MAX_TEXT), value.take(MAX_TEXT)), "id = ?", arrayOf(id.toString()))
    }

    fun delete(kind: Kind, id: Long) {
        writableDatabase.delete(kind.table, "id = ?", arrayOf(id.toString()))
    }

    companion object {
        private const val MAX_TEXT = 2_000

        private val SITES = listOf(
            "Google" to "https://www.google.com", "YouTube, yt" to "https://www.youtube.com", "GitHub" to "https://github.com",
            "Stack Overflow" to "https://stackoverflow.com", "Wikipedia" to "https://www.wikipedia.org", "Gmail" to "https://mail.google.com",
            "Google Maps, maps" to "https://maps.google.com", "Reddit" to "https://www.reddit.com", "X" to "https://x.com",
            "Instagram, insta" to "https://www.instagram.com", "Facebook" to "https://www.facebook.com", "LinkedIn" to "https://www.linkedin.com",
            "WhatsApp Web" to "https://web.whatsapp.com", "Amazon" to "https://www.amazon.in", "Flipkart" to "https://www.flipkart.com",
            "Netflix" to "https://www.netflix.com", "Spotify" to "https://open.spotify.com", "MDN" to "https://developer.mozilla.org",
            "npm" to "https://www.npmjs.com", "Google Drive" to "https://drive.google.com",
        )

        private var instance: PersonalStore? = null

        @Synchronized
        fun of(context: Context): PersonalStore = instance ?: PersonalStore(context.applicationContext).also { instance = it }
    }
}
