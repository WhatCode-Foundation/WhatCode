package com.whatcode.assistant

import com.whatcode.lsp.Json

/** One entry of a helper's history. [who] is parent, step, fail, think or report. */
class HelperEvent(val who: String, val text: String, val detail: String = "")

/** One helper of a session: what it was asked, what it did and how it ended. No Android here. */
class HelperRecord(val id: Int, val title: String, val task: String, val started: Long) {
    var ended = 0L
    var status = RUNNING
    var tokens = 0
    var reason = ""
    /** The name of the model it runs on. */
    var model = ""

    /** What it does right now, and since when. Not saved. */
    var now = ""
    var since = started
    /** True while nothing has arrived from the model. Not saved. */
    var silent = false

    val events = ArrayList<HelperEvent>()
    val running: Boolean get() = status == RUNNING

    fun add(who: String, text: String, detail: String = "") {
        events.add(HelperEvent(who, text.take(MAX_TEXT), detail.take(MAX_DETAIL)))
        // The first entry is the parent's message, which is always kept.
        if (events.size > MAX_EVENTS) events.removeAt(1)
    }

    fun end(how: String, why: String = "") {
        if (!running) return
        status = how
        reason = why
        now = ""
        ended = System.currentTimeMillis()
    }

    /** Seconds it has worked, or worked in all. */
    fun seconds(): Long = (((if (ended > 0) ended else System.currentTimeMillis()) - started) / 1000).coerceAtLeast(0)

    companion object {
        const val RUNNING = "running"
        const val DONE = "done"
        const val FAILED = "failed"
        const val STOPPED = "stopped"
        const val MAX_KEPT = 40
        private const val MAX_EVENTS = 150
        private const val MAX_TEXT = 8_000
        private const val MAX_DETAIL = 6_000

        fun write(records: List<HelperRecord>): String = Json.write(
            records.takeLast(MAX_KEPT).map { r ->
                mapOf(
                    "id" to r.id, "title" to r.title, "task" to r.task, "started" to r.started, "ended" to r.ended,
                    "status" to r.status, "tokens" to r.tokens, "reason" to r.reason, "model" to r.model,
                    "events" to r.events.map { listOf(it.who, it.text, it.detail) },
                )
            },
        )

        /** A helper saved as running belongs to an app that was closed. */
        fun read(text: String): List<HelperRecord> {
            val list = runCatching { Json.parse(text) }.getOrNull() as? List<*> ?: return emptyList()
            return list.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                fun number(key: String) = (map[key] as? Number)?.toLong() ?: 0L
                fun words(key: String) = map[key] as? String ?: ""
                val r = HelperRecord(number("id").toInt(), words("title"), words("task"), number("started"))
                r.ended = number("ended")
                r.status = words("status")
                r.tokens = number("tokens").toInt()
                r.reason = words("reason")
                r.model = words("model")
                for (event in (map["events"] as? List<*>).orEmpty()) {
                    val parts = event as? List<*> ?: continue
                    r.add(parts.getOrNull(0) as? String ?: continue, parts.getOrNull(1) as? String ?: "", parts.getOrNull(2) as? String ?: "")
                }
                if (r.running) {
                    r.status = STOPPED
                    r.reason = "The app was closed."
                    r.ended = r.started
                }
                r
            }
        }
    }
}
