package com.whatcode.assistant

/**
 * The app's own documentation (docs/ at the top of the repository), shipped in the assets so that it matches the
 * installed version. A request carries only the list of pages; the text of a page is read when it is asked for. No
 * Android here (unit tested).
 */
class HelpPages(private val names: () -> List<String>, private val open: (String) -> String?) {

    /** One line for each page: its name and its title. */
    fun index(): String = names().sorted().joinToString("\n") { name ->
        val title = open(name)?.lineSequence()?.firstOrNull { it.startsWith("# ") }?.removePrefix("# ")?.trim()
        if (title == null) name else "$name: $title"
    }

    /** Part [part] (from 1) of the page [name]. A long page says where each of its sections is. */
    fun read(name: String, part: Int): String {
        // Only a name from the list is opened, so no other file can be asked for.
        if (name !in names()) throw ToolError("There is no such help page.")
        val parts = split(open(name) ?: throw ToolError("That page could not be read."))
        if (parts.size == 1) return parts[0]
        val n = part.coerceIn(1, parts.size)
        val sections = parts.flatMapIndexed { i, text ->
            text.lineSequence().filter { it.startsWith("## ") }.map { "${it.removePrefix("## ")} (part ${i + 1})" }.toList()
        }
        return "Part $n of ${parts.size}. Sections: ${sections.joinToString("; ")}\n\n${parts[n - 1]}"
    }

    private fun split(text: String): List<String> {
        val parts = ArrayList<String>()
        val part = StringBuilder()
        for (line in text.lineSequence().flatMap { it.chunked(PART).ifEmpty { listOf("") } }) {
            if (part.isNotEmpty() && part.length + line.length > PART) {
                parts.add(part.toString())
                part.setLength(0)
            }
            part.append(line).append('\n')
        }
        parts.add(part.toString())
        return parts
    }

    companion object {
        /** Leaves room for the list of sections within [Engine.MAX_RESULT]. */
        const val PART = 6_000
        const val FOLDER = "help"
    }
}
