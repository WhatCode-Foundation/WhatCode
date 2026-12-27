package com.whatcode.plugins.api

/** Something a plugin lets the assistant do. [args] names each argument and says what it is. */
data class PluginTool(val name: String, val description: String, val args: Map<String, String>)

/** Guidance a plugin gives the assistant, opened only when a request needs it. */
data class PluginSkill(val name: String, val description: String, val text: String)

/** Reads what `whatcode.assistant` was given. No Android here (unit tested). */
object AssistantCalls {

    const val PERMISSION = "assistant.extend"
    const val MAX_EACH = 10
    const val MAX_ARGS = 8
    const val MAX_DESCRIPTION = 200
    const val MAX_SKILL = 8_000

    private val NAME = Regex("[a-z0-9_]{1,30}")

    class Invalid(message: String) : Exception(message)

    private fun name(value: Any?): String =
        (value as? String)?.takeIf { NAME.matches(it) } ?: throw Invalid("\"name\" is 1 to 30 of a to z, 0 to 9 and _.")

    private fun line(value: Any?, what: String): String {
        val text = (value as? String)?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_DESCRIPTION || text.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }) {
            throw Invalid("\"$what\" is 1 to $MAX_DESCRIPTION characters on one line.")
        }
        return text
    }

    fun tool(args: Any?): PluginTool {
        val map = args as? Map<*, *> ?: throw Invalid("addTool needs an object.")
        val declared = map["args"] ?: emptyMap<Any, Any>()
        if (declared !is Map<*, *> || declared.size > MAX_ARGS) throw Invalid("\"args\" is an object of at most $MAX_ARGS arguments.")
        val read = declared.entries.associate { (k, v) -> name(k) to line(v, "args") }
        return PluginTool(name(map["name"]), line(map["description"], "description"), read)
    }

    fun skill(args: Any?): PluginSkill {
        val map = args as? Map<*, *> ?: throw Invalid("addSkill needs an object.")
        val text = (map["text"] as? String)?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_SKILL) throw Invalid("\"text\" is 1 to $MAX_SKILL characters.")
        return PluginSkill(name(map["name"]), line(map["description"], "description"), text)
    }
}
