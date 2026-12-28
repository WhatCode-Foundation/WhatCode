package com.whatcode.assistant

import java.io.File

/** The short words shown for each action of the agent, and the searches it can make. No Android here (unit tested). */
object Transcript {

    private val NAMES = mapOf(
        "read_file" to "Read", "write_file" to "Write", "edit_file" to "Edit", "list_files" to "List",
        "search" to "Grep", "glob" to "Glob", "run_command" to "Bash", "run_code" to "JavaScript",
        "create_folder" to "Mkdir", "delete_file" to "Delete", "propose_edit" to "Propose", "read_help" to "Help",
        "make_plan" to "Plan", "check_code" to "Check", "web_search" to "Search", "web_fetch" to "Fetch", "job_output" to "Output", "job_stop" to "Kill", "remember" to "Remember", SubAgent.TOOL to "Task",
    )

    /** Such as `Read(index.html)`. */
    fun label(call: ToolCall): String {
        val name = NAMES[call.tool] ?: call.tool.removePrefix("web_").replaceFirstChar { it.uppercase() }
        val key = listOf("command", "pattern", "query", "path", "url", "description", "task", "summary", "note", "name", "element")
            .firstOrNull { call.arg(it).isNotBlank() }
        val arg = key?.let { call.arg(it).trim().lineSequence().first() }.orEmpty()
        return "$name(${if (arg.length > 60) arg.take(59) + "…" else arg})"
    }

    /** One line about what came back. */
    fun summary(call: ToolCall, result: String, ok: Boolean): String {
        val first = result.trim().lineSequence().firstOrNull().orEmpty().take(120)
        val lines = result.trimEnd().lines().size
        if (!ok) return first
        return when (call.tool) {
            "read_file" -> "Read $lines lines"
            "list_files" -> "Listed $lines entries"
            "search", "glob" -> if (result.startsWith(NOTHING)) NOTHING else "$lines matches"
            "run_command" -> result.trim().lines().takeLast(3).joinToString("\n") { it.take(120) }.ifEmpty { "No output" }
            "web_read", "web_console", "web_stats" -> "$lines lines"
            else -> first.ifEmpty { "Done" }
        }
    }

    /** Full inspectable record of what [call] was given and what came back. */
    fun detail(call: ToolCall, result: String, ok: Boolean): String = buildString {
        val args = call.args.filterValues { it.isNotEmpty() }
        if (args.isNotEmpty()) {
            append("Input:\n")
            if (call.tool == "edit_file") {
                val path = args["path"].orEmpty()
                if (path.isNotEmpty()) append("path: ").append(path).append('\n')
                val old = args["old"].orEmpty()
                val new = args["new"].orEmpty()
                if (old.isNotEmpty()) old.lineSequence().forEachIndexed { idx, line -> append("- ${idx + 1} | ").append(line).append('\n') }
                if (new.isNotEmpty()) new.lineSequence().forEachIndexed { idx, line -> append("+ ${idx + 1} | ").append(line).append('\n') }
                if (args["all"] == "true") append("all: true\n")
            } else {
                for ((k, v) in args) {
                    if ('\n' in v) {
                        append(k).append(":\n").append(v.take(MAX_ARG_DETAIL)).append('\n')
                    } else {
                        append(k).append(": ").append(v.take(MAX_ARG_DETAIL)).append('\n')
                    }
                }
            }
            append('\n')
        }
        append(if (ok) "Output:\n" else "Error:\n")
        val body = result.trimEnd()
        append(if (body.isEmpty()) "(no output)" else body.take(MAX_RESULT_DETAIL))
        if (body.length > MAX_RESULT_DETAIL) append("\n… (${body.length - MAX_RESULT_DETAIL} more characters)")
    }.trimEnd()

    /**
     * For a model that got the indentation or line ends wrong: replaces the one run of lines that equals [old] apart
     * from the space around each line. Null when there is none, or more than one.
     */
    private fun editLoosely(text: String, old: String, new: String): String? {
        val lines = text.split('\n')
        val wanted = old.trim('\n', '\r').split('\n').map { it.trim() }
        if (wanted.all { it.isEmpty() }) return null
        val at = (0..lines.size - wanted.size).filter { i -> wanted.indices.all { lines[i + it].trim() == wanted[it] } }
            .singleOrNull() ?: return null
        val replacement = new.trimEnd('\n').split('\n')
        return (lines.take(at) + replacement + lines.drop(at + wanted.size)).joinToString("\n")
    }

    /** The lines of [text] from line [offset] (1 is the first), at most [limit] of them; all of it when neither is given. */
    fun lines(text: String, offset: String, limit: String): String {
        val from = offset.toIntOrNull()
        val count = limit.toIntOrNull()
        if (from == null && count == null) return text
        return text.split('\n').drop(((from ?: 1) - 1).coerceAtLeast(0)).take((count ?: Int.MAX_VALUE).coerceAtLeast(0)).joinToString("\n")
    }

    const val NOTHING = "Nothing found"
    private const val MAX_FOUND = 100
    private const val MAX_SEARCHED = 2_000_000L
    private const val MAX_ARG_DETAIL = 6_000
    private const val MAX_RESULT_DETAIL = 16_000
    private val SKIPPED = setOf(".git", "node_modules", "build", ".gradle")

    private fun files(root: File) = root.walkTopDown()
        .onEnter { it == root || (it.name !in SKIPPED && it.canonicalFile.startsWith(root.canonicalFile)) }
        .filter { it.isFile && it.canonicalFile.startsWith(root.canonicalFile) }

    /**
     * Lines of the files below [root] that fit [pattern], a regular expression or plain text, whatever its case. With
     * [only], a glob, just those files are searched: by their name, or by their path when it holds a `/`.
     */
    fun search(root: File, pattern: String, only: String = ""): String {
        if (pattern.isEmpty()) throw ToolError("Give the text to look for.")
        val regex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
        val wanted = if (only.isBlank()) null else globRegex(only.trim())
        val found = ArrayList<String>()
        var skipped = 0
        for (file in files(root)) {
            if (found.size >= MAX_FOUND) break
            val relative = file.relativeTo(root).path
            if (wanted != null && !wanted.matches(if ('/' in only) relative else file.name)) continue
            if (file.length() > MAX_SEARCHED) {
                skipped++
                continue
            }
            val text = runCatching { file.readText() }.getOrNull() ?: continue
            if ('\u0000' in text) continue
            var number = 0
            for (line in text.lineSequence()) {
                number++
                if (!line.contains(pattern, ignoreCase = true) && regex?.containsMatchIn(line) != true) continue
                found.add("$relative:$number: ${line.trim().take(160)}")
                if (found.size >= MAX_FOUND) break
            }
        }
        var out = found.joinToString("\n").ifEmpty { NOTHING }
        if (found.size >= MAX_FOUND) out += "\n(stopped at $MAX_FOUND matches: narrow the pattern or give a glob)"
        if (skipped > 0) out += "\n($skipped very large files were not searched)"
        return out
    }

    /** The pattern of a glob, where `*` is part of a name and `**` any folders. */
    fun globRegex(pattern: String): Regex {
        val regex = StringBuilder()
        var i = 0
        while (i < pattern.length) {
            when {
                pattern.startsWith("**/", i) -> { regex.append("(.*/)?"); i += 2 }
                pattern.startsWith("**", i) -> { regex.append(".*"); i += 1 }
                pattern[i] == '*' -> regex.append("[^/]*")
                pattern[i] == '?' -> regex.append("[^/]")
                else -> regex.append(Regex.escape(pattern[i].toString()))
            }
            i++
        }
        return Regex(regex.toString())
    }

    /** [text] with each line's number and a tab before it, the first being [from]. */
    fun numbered(text: String, from: Int = 1): String =
        text.split('\n').mapIndexed { i, line -> "${from + i}\t$line" }.joinToString("\n")

    private val NUMBER = Regex("^\\s*\\d+\t")

    /** [text] without the line numbers of [numbered], or null when some line has none. */
    private fun unnumbered(text: String): String? {
        val lines = text.trimEnd('\n').split('\n')
        if (!lines.all { NUMBER.containsMatchIn(it) }) return null
        return lines.joinToString("\n") { it.replaceFirst(NUMBER, "") }
    }

    /** Files below [root] whose path fits [pattern], where `*` is part of a name and `**` any folders. */
    fun glob(root: File, pattern: String): String {
        if (pattern.isEmpty()) throw ToolError("Give a pattern such as **/*.js.")
        val match = globRegex(pattern)
        return files(root).map { it.relativeTo(root).path }.filter { match.matches(it) }.take(MAX_FOUND)
            .joinToString("\n").ifEmpty { NOTHING }
    }

    /** [text] with [old] replaced by [new]; [old] has to be there once unless [all]. */
    fun edit(text: String, old: String, new: String, all: Boolean): String {
        if (old.isEmpty()) throw ToolError("old is empty. Use write_file for a new file.")
        val count = text.split(old).size - 1
        if (count == 0) {
            editLoosely(text, old, new)?.let { return it }
            // Line numbers from a read, copied along by mistake.
            val bare = unnumbered(old) ?: throw ToolError("old is not in the file. Read it again.")
            return edit(text, bare, unnumbered(new) ?: new, all)
        }
        if (count > 1 && !all) throw ToolError("old is there $count times. Give more of it, or set all to true.")
        return text.replace(old, new)
    }
}
