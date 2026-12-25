package com.whatcode.assistant

/** Cuts an answer into short sentences for the bubble and says how long each stays. No Android here (unit tested). */
object Speech {

    const val MAX = 110
    private val END = Regex("""(?<=[.!?…])["')\]]?\s+|\n+""")
    private val FENCE = Regex("""(?s)```.*?(```|$)""")
    private val ABBREVIATION = Regex("""(?i)\b(e\.g|i\.e|etc|vs)\.$""")

    /** The sentences of [text], none longer than [MAX]. Code blocks are not read out; they are in the full text. */
    fun sentences(text: String): List<String> {
        val plain = text.replace(FENCE, "\nThe code is in the full answer.\n").replace("**", "").replace("`", "")
        val whole = ArrayList<String>()
        for (part in plain.split(END)) {
            val s = part.trim().removePrefix("- ").removePrefix("# ").trim()
            if (s.isEmpty()) continue
            val last = whole.lastOrNull()
            if (last != null && ABBREVIATION.containsMatchIn(last)) whole[whole.size - 1] = "$last $s" else whole.add(s)
        }
        return whole.flatMap(::shorten)
    }

    private fun shorten(sentence: String): List<String> {
        val out = ArrayList<String>()
        var rest = sentence
        while (rest.length > MAX) {
            val head = rest.substring(0, MAX + 1)
            var cut = maxOf(head.lastIndexOf(", "), head.lastIndexOf("; "), head.lastIndexOf(": "))
            cut = if (cut >= MAX / 3) cut + 1 else head.lastIndexOf(' ')
            if (cut <= 0) cut = MAX
            out.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    /** Milliseconds to read [sentence]: a moment to notice it, then about 15 characters a second. */
    fun readingMillis(sentence: String): Long = (1_200L + sentence.length * 65L).coerceIn(2_200L, 9_000L)
}

/** What the bubble is saying: one sentence at a time. */
class Talk {
    private val lines = ArrayList<String>()
    private var index = 0

    val current: String? get() = lines.getOrNull(index)
    val hasNext: Boolean get() = index < lines.size - 1

    /** "2 of 5", or nothing for a single sentence. */
    val place: String get() = if (lines.size < 2) "" else "${index + 1} of ${lines.size}"

    /** Replaces what is being said with [text]. */
    fun say(text: String) {
        lines.clear()
        index = 0
        lines.addAll(Speech.sentences(text))
    }

    /** Adds [text] after what is still to be read. */
    fun add(text: String) {
        lines.addAll(Speech.sentences(text))
    }

    /** Goes to the next sentence; false when there is none. */
    fun advance(): Boolean {
        if (!hasNext) return false
        index++
        return true
    }

    fun clear() {
        lines.clear()
        index = 0
    }
}
