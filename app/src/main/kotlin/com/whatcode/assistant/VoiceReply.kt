package com.whatcode.assistant

/** Reads a spoken answer to a question that asks before acting. No Android here (unit tested). */
object VoiceReply {

    private val GAPS = Regex("[^\\p{L}\\p{M}\\p{N}']+")

    private fun words(text: String) = text.lowercase().replace('\u2019', '\'').split(GAPS).filter { it.isNotEmpty() }

    /**
     * True for a yes, false for a no, null when it is neither. A no anywhere wins, and a yes counts only when nothing
     * but [yes] and [filler] words were said, so that another request is never taken as consent.
     */
    fun read(said: String, yes: List<String>, no: List<String>, filler: List<String>): Boolean? {
        val heard = words(said)
        val spaced = heard.joinToString(" ", " ", " ")
        if (no.any { " ${words(it).joinToString(" ")} " in spaced }) return false
        val agrees = yes.map(::words).filter { it.isNotEmpty() }
        val known = (agrees + filler.map(::words)).filter { it.isNotEmpty() }.sortedByDescending { it.size }
        var at = 0
        var agreed = false
        while (at < heard.size) {
            val match = known.firstOrNull { at + it.size <= heard.size && heard.subList(at, at + it.size) == it } ?: return null
            if (match in agrees) agreed = true
            at += match.size
        }
        return if (agreed) true else null
    }
}
