package com.whatcode.editor

/** What the status bar says about a selection. No Android here (unit tested). */
object SelectionCount {

    class Count(val chars: Int, val lines: Int)

    /** The size of the selection between [a] and [b], given in either order; null when nothing is selected. */
    fun of(text: CharSequence, a: Int, b: Int): Count? {
        val from = minOf(a, b).coerceIn(0, text.length)
        val to = maxOf(a, b).coerceIn(0, text.length)
        if (from == to) return null
        // A line break at the very end of the selection does not reach into the next line.
        var lines = 1
        for (i in from until to - 1) if (text[i] == '\n') lines++
        return Count(to - from, lines)
    }
}
