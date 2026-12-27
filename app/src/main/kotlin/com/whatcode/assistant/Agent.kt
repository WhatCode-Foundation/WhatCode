package com.whatcode.assistant

import com.whatcode.lsp.Json

/**
 * The plan the person approves once. Only the files it names may be written and only the commands it names may run
 * without another question, each exactly as written. No Android here (unit tested).
 */
class AgentPlan(val summary: String, val steps: List<String>, val files: List<String>, val commands: List<String>) {

    fun detail(): String = buildString {
        append(summary)
        fun part(title: String, lines: List<String>) {
            if (lines.isNotEmpty()) append("\n\n$title\n").append(lines.joinToString("\n") { "• $it" })
        }
        part("Steps", steps)
        part("Files it may write without asking again", files)
        part("Commands it may run without asking again", commands)
        append("\n\nDeleting, and anything not listed here, is still asked about.")
    }

    companion object {
        const val TOOL = "make_plan"
        private const val MOST = 40
        private val DESTRUCTIVE = Regex(
            "(^|[\\s;&|(/])(rm|rmdir|mv|dd|truncate|shred)($|\\s)|-delete\\b|git\\s+(reset|clean|checkout|restore|push)\\b|>",
        )

        /** Whether [command] can lose work, so that it is asked about even when the plan lists it. */
        fun destructive(command: String) = DESTRUCTIVE.containsMatchIn(command)

        private fun lines(text: String) = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

        fun from(call: ToolCall): AgentPlan {
            val summary = call.arg("summary").trim()
            if (summary.isEmpty()) throw ToolError("A plan needs a summary.")
            val files = lines(call.arg("files"))
            val commands = lines(call.arg("commands"))
            // Everything that will be allowed has to be on the card the person reads.
            if (files.size > MOST || commands.size > MOST) throw ToolError("List at most $MOST files and $MOST commands.")
            return AgentPlan(summary, lines(call.arg("steps")), files, commands)
        }
    }
}

/** One line of a session: [who] is "you", "agent", "think", "tool", "fail", "todo", "sub" or "step". */
class AgentLine(val who: String, val text: String, val detail: String = "")

/** A conversation with the agent about one project. No Android here (unit tested). */
class AgentSession(
    val id: Long,
    val lines: ArrayList<AgentLine> = ArrayList(),
    var promptTokens: Int = 0,
    var completionTokens: Int = 0,
) {

    val title: String get() = lines.firstOrNull { it.who == "you" }?.text?.lineSequence()?.first()?.take(60) ?: "New session"
    val totalTokens: Int get() = promptTokens + completionTokens

    fun add(who: String, text: String, detail: String = "") {
        lines.add(AgentLine(who, text.take(MAX_LINE), detail.take(MAX_DETAIL)))
        while (lines.size > MAX_LINES) lines.removeAt(0)
    }

    fun addUsage(usage: TokenUsage?) {
        if (usage == null) return
        promptTokens += usage.prompt
        completionTokens += usage.completion
    }

    /** The latest of the conversation, for the next request. */
    fun recent(max: Int): String = lines.filter { it.who != "think" }
        .joinToString("\n") { "${it.who}: ${it.text}" }.takeLast(max)

    fun write(): String = Json.write(
        buildMap {
            put("id", id)
            put("lines", lines.map { if (it.detail.isEmpty()) listOf(it.who, it.text) else listOf(it.who, it.text, it.detail) })
            if (promptTokens > 0 || completionTokens > 0) {
                put("usage", listOf(promptTokens, completionTokens))
            }
        },
    )

    companion object {
        private const val MAX_LINES = 200
        private const val MAX_LINE = 8_000
        private const val MAX_DETAIL = 24_000

        fun read(text: String): AgentSession? {
            val map = runCatching { Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
            val id = (map["id"] as? Number)?.toLong() ?: return null
            val usageList = map["usage"] as? List<*>
            val prompt = (usageList?.getOrNull(0) as? Number)?.toInt() ?: 0
            val completion = (usageList?.getOrNull(1) as? Number)?.toInt() ?: 0
            val session = AgentSession(id, promptTokens = prompt.coerceAtLeast(0), completionTokens = completion.coerceAtLeast(0))
            for (entry in (map["lines"] as? List<*>).orEmpty()) {
                val pair = entry as? List<*> ?: continue
                session.add(
                    pair.getOrNull(0) as? String ?: continue,
                    pair.getOrNull(1) as? String ?: continue,
                    pair.getOrNull(2) as? String ?: "",
                )
            }
            return session
        }
    }
}
