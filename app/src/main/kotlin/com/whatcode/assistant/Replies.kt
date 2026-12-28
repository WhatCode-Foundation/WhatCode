package com.whatcode.assistant

import com.whatcode.lsp.Json

/**
 * Models do not all write an action the way they are asked to. This reads the usual other shapes, so that a path or a
 * command is not lost on the way, and shows a reply that is still arriving as words. No Android here (unit tested).
 */
object Replies {

    private val ARG_HOLDERS = listOf("args", "arguments", "parameters", "params", "input")
    private val TOOL_NAMES = listOf("tool", "name", "tool_name", "function")

    private val PATH = listOf("file_path", "filepath", "filename", "file", "target_file")
    private val PATH_TOOLS = setOf(
        "read_file", "write_file", "edit_file", "delete_file", "propose_edit", "open_file", "create_folder", "list_files",
    )

    /** The name of the tool that [action] asks for, or null when it asks for none. */
    fun tool(action: Map<*, *>): String? =
        TOOL_NAMES.firstNotNullOfOrNull { (action[it] as? String)?.takeIf(String::isNotBlank) }

    /** The arguments of [action]: under any of the usual keys, as JSON text, or beside the tool's name. */
    fun args(action: Map<*, *>): Map<*, *> {
        for (key in ARG_HOLDERS) {
            val held = action[key] ?: continue
            if (held is Map<*, *>) return held
            val read = (held as? String)?.let { runCatching { Json.parse(it) }.getOrNull() } as? Map<*, *>
            if (read != null) return read
        }
        return action.filterKeys { it !in TOOL_NAMES && it !in ARG_HOLDERS }
    }

    /**
     * A task list as one task per line, each starting with [ ], [~] or [x]. Models send it as that text, or as a list
     * of objects with the words and a status.
     */
    fun tasks(value: Any?): String {
        val read = if (value is String && value.trimStart().startsWith("[{")) {
            runCatching { Json.parse(value) }.getOrNull() ?: value
        } else value
        return when (read) {
            null -> ""
            is List<*> -> read.joinToString("\n") { task(it) }
            is Map<*, *> -> task(read)
            else -> read.toString()
        }
    }

    private fun task(item: Any?): String {
        if (item !is Map<*, *>) return item?.toString().orEmpty()
        val words = listOf("content", "task", "title", "text", "description", "name")
            .firstNotNullOfOrNull { (item[it] as? String)?.takeIf(String::isNotBlank) }
            ?: return Json.write(item)
        val status = item["status"]?.toString().orEmpty().trim().lowercase().removeSurrounding("[", "]")
        val mark = when {
            item["done"] == true || status in setOf("x", "done", "completed", "complete") -> "[x]"
            status in setOf("~", "doing", "in_progress", "in-progress", "in progress", "active") -> "[~]"
            else -> "[ ]"
        }
        // One line for each task, whatever the words hold.
        return "$mark ${words.trim().replace('\n', ' ')}"
    }

    /** [args] with the names [tool] knows filled in from the other names models use for them. */
    fun named(tool: String, args: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap(args)
        fun fill(name: String, others: List<String>) {
            if (!out[name].isNullOrEmpty()) return
            others.firstNotNullOfOrNull { out[it]?.takeIf(String::isNotEmpty) }?.let { out[name] = it }
        }
        if (tool in PATH_TOOLS) {
            fill("path", PATH)
            // The composer writes files as @name.
            out["path"]?.let { if (it.startsWith("@")) out["path"] = it.drop(1) }
        }
        when (tool) {
            "run_command" -> fill("command", listOf("cmd", "script", "shell"))
            "run_code" -> fill("code", listOf("source", "script"))
            "write_file", "propose_edit" -> fill("content", listOf("contents", "text", "code"))
            "edit_file" -> {
                fill("old", listOf("old_string", "old_str", "old_text", "search"))
                fill("new", listOf("new_string", "new_str", "new_text", "replace"))
            }
            "search", "glob" -> fill("pattern", listOf("query", "regex", "text"))
        }
        return out
    }

    /** [text] with the line breaks and tabs inside its strings written as JSON wants them. */
    fun repair(text: String): String {
        val out = StringBuilder(text.length)
        var quoted = false
        var escaped = false
        for (c in text) {
            when {
                escaped -> {
                    escaped = false
                    out.append(c)
                }
                quoted && c == '\\' -> {
                    escaped = true
                    out.append(c)
                }
                c == '"' -> {
                    quoted = !quoted
                    out.append(c)
                }
                quoted && c < ' ' -> out.append(
                    when (c) {
                        '\n' -> "\\n"
                        '\r' -> "\\r"
                        '\t' -> "\\t"
                        else -> "\\u%04x".format(c.code)
                    },
                )
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    private val THOUGHT_END = Regex("</(think|thought|reasoning)>")
    private val ACTION_KEY = Regex("\"(say|actions|tool|tool_calls)\"\\s*:")
    private val CALL_TAG = Regex("<(tool_call|function)\\b")

    /**
     * The words of a reply that is still arriving: its "say", or the text itself when it is not the JSON asked for.
     * Words a model puts before the JSON are kept, and the actions themselves are never shown.
     */
    fun preview(partial: String): String {
        var text = partial.trimStart()
        // Some models send only the closing tag of their thinking.
        val thought = THOUGHT_END.findAll(text).lastOrNull { ACTION_KEY.find(text.substring(0, it.range.first)) == null }
        if (thought != null) {
            text = text.substring(thought.range.last + 1).trimStart()
        } else if (text.startsWith("<think") || text.startsWith("<thought") || text.startsWith("<reasoning")) {
            return ""
        }
        if (!text.startsWith("{") && !text.startsWith("```json")) {
            // A call written as a tag is an action too. Inside the JSON, such a tag is part of a file.
            val tag = CALL_TAG.find(text)
            if (tag != null) return preview(text.substring(0, tag.range.first))
            val key = ACTION_KEY.find(text) ?: return text
            val brace = text.lastIndexOf('{', key.range.first)
            if (brace < 0) return text
            val before = text.substring(0, brace).trimEnd().removeSuffix("```json").removeSuffix("```").trimEnd()
            val said = preview(text.substring(brace))
            return listOf(before, said).filter { it.isNotEmpty() }.joinToString("\n\n")
        }
        val start = Regex("\"say\"\\s*:\\s*\"").find(text) ?: return ""
        val out = StringBuilder()
        var i = start.range.last + 1
        while (i < text.length && text[i] != '"') {
            if (text[i] != '\\') {
                out.append(text[i++])
                continue
            }
            val next = text.getOrNull(i + 1) ?: break
            if (next == 'u') {
                val code = text.drop(i + 2).take(4).takeIf { it.length == 4 }?.toIntOrNull(16) ?: break
                out.append(code.toChar())
                i += 6
            } else {
                out.append(
                    when (next) {
                        'n' -> '\n'
                        't' -> '\t'
                        'r' -> ' '
                        else -> next
                    },
                )
                i += 2
            }
        }
        return out.toString()
    }

    /** The action being written now, such as `Write(style.css)`, or empty when there is none yet. */
    fun writing(partial: String): String {
        val tool = Regex("\"tool\"\\s*:\\s*\"([^\"]+)\"").findAll(partial).lastOrNull() ?: return ""
        val path = Regex("\"(?:path|file_path)\"\\s*:\\s*\"([^\"]+)\"").find(partial, tool.range.last)?.groupValues?.get(1)
        return Transcript.label(ToolCall(tool.groupValues[1], if (path == null) emptyMap() else mapOf("path" to path)))
    }
}
