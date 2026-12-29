package com.whatcode.actions

import android.content.Context
import android.os.PowerManager

/** "app", "notification" and "sms" triggers: looks every few seconds, with [ActionShell], for what is new. */
class ActionShellWatch(private val context: Context) {

    @Volatile private var wanted: Set<String> = emptySet()
    private var thread: Thread? = null

    private var front: String? = null
    private var seen: Set<List<String>>? = null
    private var lastSms: Long? = null

    @Synchronized
    fun watch(types: Set<String>) {
        wanted = types.intersect(TYPES)
        if (wanted.isEmpty()) return stop()
        if (thread != null) return
        thread = Thread {
            try {
                while (!Thread.currentThread().isInterrupted) {
                    // A failed look is tried again with the next one.
                    if (ActionShell.ready(context)) runCatching { look() }
                    Thread.sleep(EVERY)
                }
            } catch (_: InterruptedException) {
            }
        }.apply { start() }
    }

    @Synchronized
    fun stop() {
        thread?.interrupt()
        thread = null
        front = null
        seen = null
        lastSms = null
    }

    private fun label(name: String) = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(name, 0)).toString()
    }.getOrDefault(name)

    /** The first look only says where things stand. */
    private fun look() {
        val types = wanted
        if ("app" in types && context.getSystemService(PowerManager::class.java).isInteractive) app()
        if ("notification" in types) notifications()
        if ("sms" in types) messages()
    }

    private fun app() {
        val now = ActionShellText.front(ActionShell.run(context, "dumpsys", "activity", "activities")) ?: return
        val before = front
        if (now == before) return
        front = now
        if (before == null || now == context.packageName || context.packageManager.getLaunchIntentForPackage(now) == null) return
        ActionSignals.send(context, "app", mapOf("name" to label(now)))
    }

    private fun notifications() {
        val dump = ActionShell.run(
            context, "sh", "-c",
            "dumpsys notification --noredact | grep -E 'NotificationRecord\\(|android\\.title=|android\\.text=|^ *flags=' || true",
        )
        val notes = ActionShellText.notes(dump)
        val before = seen
        seen = notes.mapTo(HashSet()) { listOf(it.key, it.title, it.text) }
        if (before == null) return
        for (note in notes) {
            // Its own notifications would let an action start itself.
            if (note.ongoing || note.app == context.packageName || listOf(note.key, note.title, note.text) in before) continue
            ActionSignals.send(context, "notification", mapOf("app" to label(note.app), "title" to note.title, "text" to note.text))
        }
    }

    private fun messages() {
        val last = lastSms
        if (last == null) {
            val newest = ActionShell.run(context, "sh", "-c", "content query --uri content://sms/inbox --projection _id --sort '_id DESC' | head -n 1")
            lastSms = newest.substringAfter("_id=", "0").trim().toLongOrNull() ?: 0L
            return
        }
        val rows = ActionShell.run(
            context, "content", "query", "--uri", "content://sms/inbox", "--projection", "_id:address:body",
            "--where", "_id>$last", "--sort", "_id ASC",
        )
        for (sms in ActionShellText.sms(rows)) {
            lastSms = sms.id
            ActionSignals.send(context, "sms", mapOf("from" to sms.from, "text" to sms.text))
        }
    }

    private companion object {
        const val EVERY = 3_000L
        val TYPES = setOf("app", "notification", "sms")
    }
}
