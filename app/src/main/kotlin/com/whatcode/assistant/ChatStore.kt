package com.whatcode.assistant

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** The Assistant's past chats, in an SQLite file on this phone that is left out of backups. */
class ChatStore private constructor(context: Context) : SQLiteOpenHelper(context, "assistant_chats.db", null, 1) {

    class Past(val id: Long, val title: String, val updated: Long)

    private val app = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE chats (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, updated INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE turns (id INTEGER PRIMARY KEY AUTOINCREMENT, chat INTEGER NOT NULL, mine INTEGER NOT NULL, text TEXT NOT NULL, at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Adds a turn to [chat], or to a new chat when it is null or was deleted. Gives back the chat's id. */
    fun add(chat: Long?, mine: Boolean, text: String): Long {
        purge()
        val now = System.currentTimeMillis()
        val db = writableDatabase
        val touched = ContentValues().apply { put("updated", now) }
        val id = chat?.takeIf { db.update("chats", touched, "id = ?", arrayOf(it.toString())) > 0 }
            ?: db.insert("chats", null, ContentValues(touched).apply { put("title", ChatLog.title(text)) })
        db.insert(
            "turns", null,
            ContentValues().apply {
                put("chat", id)
                put("mine", if (mine) 1 else 0)
                put("text", text.take(MAX_TEXT))
                put("at", now)
            },
        )
        return id
    }

    fun chats(): List<Past> {
        purge()
        return readableDatabase.rawQuery("SELECT id, title, updated FROM chats ORDER BY updated DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(Past(c.getLong(0), c.getString(1), c.getLong(2))) }
        }
    }

    fun turns(chat: Long?): List<ChatLog.Turn> {
        if (chat == null) return emptyList()
        return readableDatabase.rawQuery("SELECT mine, text, at FROM turns WHERE chat = ? ORDER BY id", arrayOf(chat.toString())).use { c ->
            buildList { while (c.moveToNext()) add(ChatLog.Turn(c.getInt(0) == 1, c.getString(1), c.getLong(2))) }
        }
    }

    fun delete(chat: Long) {
        writableDatabase.delete("turns", "chat = ?", arrayOf(chat.toString()))
        writableDatabase.delete("chats", "id = ?", arrayOf(chat.toString()))
    }

    private fun purge() {
        val old = arrayOf(ChatLog.cutoff(System.currentTimeMillis(), assistantSettings(app).chatDays).toString())
        writableDatabase.delete("turns", "chat IN (SELECT id FROM chats WHERE updated < ?)", old)
        writableDatabase.delete("chats", "updated < ?", old)
    }

    companion object {
        private const val MAX_TEXT = 8_000

        private var instance: ChatStore? = null

        @Synchronized
        fun of(context: Context): ChatStore = instance ?: ChatStore(context.applicationContext).also { instance = it }
    }
}
