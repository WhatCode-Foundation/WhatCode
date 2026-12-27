package com.whatcode.assistant

import com.whatcode.editor.LineDiff
import com.whatcode.plugins.api.TextSpan

/** One run of changed lines: [removed] lines of the original, from line [start] (from 0), give way to [added]. */
class Hunk(val start: Int, val removed: List<String>, val added: List<String>) {
    var state = State.PENDING

    enum class State { PENDING, ACCEPTED, REJECTED }
}

/**
 * The proposed change of one file. [original] is the text the proposal was made for, or null for a file that does not
 * exist yet. Nothing is changed here: each answer is the edit to make to the text the file has now, and it is refused
 * when that text is no longer the original with the accepted hunks in it. Lines that are not changed keep their own
 * line endings. No Android here (unit tested).
 */
class PendingFile(val path: String, val original: String?, proposed: String) {

    private val base: List<Line> = split(original.orEmpty())
    private val ending: String = base.groupingBy { it.end }.eachCount().filterKeys { it.isNotEmpty() }
        .maxByOrNull { it.value }?.key ?: "\n"

    val hunks: List<Hunk>

    init {
        var text = proposed
        // A reply often drops the last line break of a file; that alone is not a change the person asked for.
        if (base.size > 1 && base.last().body.isEmpty() && text.isNotEmpty() && !text.endsWith('\n') && !text.endsWith('\r')) {
            text += ending
        }
        hunks = hunksOf(original.orEmpty(), text)
    }

    val pending: Boolean get() = hunks.any { it.state == Hunk.State.PENDING }
    val accepted: Boolean get() = hunks.any { it.state == Hunk.State.ACCEPTED }

    /** What the file should hold now: the original with the accepted hunks. */
    fun expected(): String = build { it.state == Hunk.State.ACCEPTED }

    fun unchanged(current: String): Boolean = current == expected()

    /** Accepts [hunk] and gives the edit of [current] that makes it, or null when the file changed. */
    fun accept(hunk: Hunk, current: String): TextSpan? {
        if (hunk.state != Hunk.State.PENDING || !unchanged(current)) return null
        hunk.state = Hunk.State.ACCEPTED
        return span(current, expected())
    }

    /** Accepts every hunk still waiting, as one edit of [current]; null when the file changed or nothing waits. */
    fun acceptAll(current: String): TextSpan? {
        if (!pending || !unchanged(current)) return null
        hunks.filter { it.state == Hunk.State.PENDING }.forEach { it.state = Hunk.State.ACCEPTED }
        return span(current, expected())
    }

    fun reject(hunk: Hunk) {
        if (hunk.state == Hunk.State.PENDING) hunk.state = Hunk.State.REJECTED
    }

    /** Takes the accepted hunks out again; null when the file changed or none was accepted. */
    fun revert(current: String): TextSpan? {
        if (!accepted || !unchanged(current)) return null
        hunks.forEach { it.state = Hunk.State.PENDING }
        return span(current, original.orEmpty())
    }

    /** Where [hunk] is in [expected]: the offsets of its old lines while it waits (equal for a pure insertion). */
    fun range(hunk: Hunk): IntRange {
        var line = 0
        var offset = 0
        var i = 0
        for (h in hunks) {
            while (i < h.start) offset += base[i++].length
            if (h === hunk) break
            val accepted = h.state == Hunk.State.ACCEPTED
            if (accepted) offset += replacement(h).sumOf { it.length }
            else for (k in h.start until h.start + h.removed.size) offset += base[k].length
            i = h.start + h.removed.size
            line++
        }
        var end = offset
        for (k in hunk.start until hunk.start + hunk.removed.size) end += base[k].length
        return offset until end
    }

    private class Line(val body: String, val end: String) {
        val length: Int get() = body.length + end.length
    }

    /** The lines [hunk] puts in, each with the ending of the line it takes the place of, else the file's usual one. */
    private fun replacement(hunk: Hunk): List<Line> {
        val toEnd = hunk.start + hunk.removed.size == base.size
        return hunk.added.mapIndexed { i, body ->
            val old = base.getOrNull(hunk.start + i)?.takeIf { i < hunk.removed.size }?.end
            val end = if (toEnd && i == hunk.added.lastIndex) "" else old?.ifEmpty { null } ?: ending
            Line(body, end)
        }
    }

    private fun build(take: (Hunk) -> Boolean): String {
        val lines = ArrayList<Line>()
        var i = 0
        for (h in hunks) {
            if (!take(h)) continue
            while (i < h.start) lines.add(base[i++])
            lines.addAll(replacement(h))
            i += h.removed.size
        }
        while (i < base.size) lines.add(base[i++])
        val out = StringBuilder()
        lines.forEachIndexed { n, line ->
            out.append(line.body)
            // A line that was last has no ending, and needs one once lines follow it.
            if (n < lines.lastIndex) out.append(line.end.ifEmpty { ending })
        }
        return out.toString()
    }

    private companion object {

        /** The lines of [text] as [LineDiff] counts them, each keeping its ending. */
        fun split(text: String): List<Line> {
            if (text.isEmpty()) return emptyList()
            val out = ArrayList<Line>()
            var from = 0
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\n' || c == '\r') {
                    val n = if (c == '\r' && text.getOrNull(i + 1) == '\n') 2 else 1
                    out.add(Line(text.substring(from, i), text.substring(i, i + n)))
                    i += n
                    from = i
                } else {
                    i++
                }
            }
            out.add(Line(text.substring(from), ""))
            return out
        }

        fun hunksOf(old: String, new: String): List<Hunk> {
            val out = ArrayList<Hunk>()
            var removed = ArrayList<String>()
            var added = ArrayList<String>()
            var at = 0
            var start = 0
            fun close() {
                if (removed.isEmpty() && added.isEmpty()) return
                out.add(Hunk(start, removed, added))
                removed = ArrayList()
                added = ArrayList()
            }
            for (line in LineDiff.diff(old, new).lines) {
                if (line.kind == LineDiff.Kind.SAME) {
                    close()
                    at++
                    continue
                }
                if (removed.isEmpty() && added.isEmpty()) start = at
                if (line.kind == LineDiff.Kind.REMOVED) {
                    removed.add(line.text)
                    at++
                } else {
                    added.add(line.text)
                }
            }
            close()
            return out
        }

        /** The smallest single edit that turns [from] into [to]. */
        fun span(from: String, to: String): TextSpan {
            val most = minOf(from.length, to.length)
            var head = 0
            while (head < most && from[head] == to[head]) head++
            var tail = 0
            while (tail < most - head && from[from.length - 1 - tail] == to[to.length - 1 - tail]) tail++
            return TextSpan(head, from.length - tail, to.substring(head, to.length - tail))
        }
    }
}

/** The files of one proposal. A file proposed again takes the place of its earlier proposal. */
class PendingChangeSet {
    private val byPath = LinkedHashMap<String, PendingFile>()

    val files: List<PendingFile> get() = byPath.values.toList()
    val pending: Boolean get() = byPath.values.any { it.pending }

    fun file(path: String): PendingFile? = byPath[path]

    /** Adds the proposal for [path]; false when it would change nothing, or one is partly accepted already. */
    fun propose(path: String, original: String?, proposed: String): Boolean {
        if (byPath[path]?.let { it.accepted && it.pending } == true) return false
        val file = PendingFile(path, original, proposed)
        if (file.hunks.isEmpty()) return false
        byPath[path] = file
        return true
    }

    fun clear() = byPath.clear()
}
