package com.whatcode.actions

/** Which things the Assistant asks about before doing them inside a run. No Android here (unit tested). */
object ActionRisk {

    private val WORDS = Regex(
        "\\b(pay|buy|purchase|order|send|post|publish|delete|remove|erase|uninstall|install|allow|confirm|transfer|submit|accept|call|subscribe|reset)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** [read] is whether this request has already seen text that someone else wrote. */
    fun asks(tool: String, args: Map<String, String>, read: Boolean): Boolean = when (tool) {
        "termux" -> true
        "tap" -> read || WORDS.containsMatchIn(args["text"].orEmpty())
        "type", "open_url", "web_fetch", "web_search" -> read
        else -> false
    }
}
