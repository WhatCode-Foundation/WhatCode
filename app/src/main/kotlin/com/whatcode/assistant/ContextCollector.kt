package com.whatcode.assistant

import com.whatcode.editor.Lang
import com.whatcode.editor.Outline
import com.whatcode.lsp.HierarchyTree
import com.whatcode.lsp.ProblemMark
import com.whatcode.lsp.Problems
import com.whatcode.lsp.WorkspaceSymbols

/**
 * What the editor knows about the code at the cursor, as one short block for the assistant: the file's problems, the
 * symbols that hold the cursor and, when one is given, a call or type hierarchy. All of it comes from files and
 * language servers, so it is only ever given out marked as information. No Android here (unit tested).
 */
object ContextCollector {

    const val LABEL = "Code context"

    private const val MAX_PROBLEMS = 20
    private const val MAX_NODES = 100
    private const val MAX_LINE = 200

    /** What is on screen. [scope] is the language server's path to the cursor, or null to find it in [text]. */
    class Source(
        val file: String,
        val text: CharSequence,
        val lang: Lang,
        val cursor: Int,
        val problems: List<ProblemMark> = emptyList(),
        val scope: List<String>? = null,
        val hierarchy: HierarchyTree? = null,
        val workspace: String? = null,
    )

    /** The block, marked as information and at most [max] characters long; empty when there is nothing to tell or no room. */
    fun collect(source: Source, max: Int): String {
        val sections = listOfNotNull(scope(source), problems(source), hierarchy(source))
        if (sections.isEmpty()) return ""
        val lines = listOf("File: " + source.file.take(MAX_LINE)) + sections.flatten()
        var kept = lines.size
        while (kept > 1) {
            val cut = if (kept < lines.size) "\n(cut: ${lines.size - kept} more lines)" else ""
            val block = Protocol.data(LABEL, lines.take(kept).joinToString("\n") + cut)
            if (block.length <= max) return block
            kept--
        }
        return ""
    }

    private fun scope(source: Source): List<String>? {
        // A very long file is not read through on the screen's thread just to name the scope.
        val names = source.scope ?: if (source.text.length >= Outline.SYNC_BELOW) emptyList() else {
            Outline.scopeAt(Outline.find(source.text, source.lang), source.text, source.cursor).map { it.name }
        }
        if (names.isEmpty()) return null
        return listOf("Cursor is in: " + names.joinToString(Outline.SCOPE_JOIN).take(MAX_LINE))
    }

    /** The worst first, and among equals the nearest to the cursor. */
    private fun problems(source: Source): List<String>? {
        val length = source.text.length
        val inside = source.problems.filter { it.start <= length }
        if (inside.isEmpty()) return null
        val shown = inside.sortedWith(compareBy({ it.severity }, { kotlin.math.abs(it.start - source.cursor) })).take(MAX_PROBLEMS)
        val places = Problems.positions(source.text, shown)
        val out = arrayListOf("Problems:")
        shown.forEachIndexed { i, p ->
            val from = p.origin.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""
            out.add("- line ${places[i].first + 1}: ${Problems.name(p.severity)}: ${Problems.oneLine(p.message, MAX_LINE)}$from")
        }
        if (inside.size > shown.size) out.add("(${inside.size - shown.size} more problems)")
        return out
    }

    private fun hierarchy(source: Source): List<String>? {
        val tree = source.hierarchy ?: return null
        val rows = tree.rows().filter { it.more == 0 }
        val out = arrayListOf("Hierarchy (${tree.way.label.lowercase()} of the first entry):")
        for (row in rows.take(MAX_NODES)) {
            val item = row.node.item
            val at = WorkspaceSymbols.relativePath(item.uri, source.workspace) + ":" + (item.line + 1)
            out.add(("  ".repeat(row.node.depth) + "- " + item.name + " " + at).take(MAX_LINE))
        }
        if (rows.size > MAX_NODES) out.add("(${rows.size - MAX_NODES} more entries)")
        return out
    }
}
