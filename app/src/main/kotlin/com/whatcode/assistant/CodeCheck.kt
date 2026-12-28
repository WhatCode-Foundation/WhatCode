package com.whatcode.assistant

import com.whatcode.lsp.Diagnostic

/** What the language servers say about a file the agent wrote. No Android here (unit tested). */
object CodeCheck {

    private const val QUIET_MS = 1_500L
    private const val MOST_MS = 20_000L
    private const val STEP_MS = 200L
    private const val MOST = 20

    /**
     * Sends a file to its server with [send] and waits until [read], which gives the time the server last spoke and
     * what it said, has been quiet for a moment. Null when no server handles the file or none answered in time.
     */
    fun await(
        send: () -> Boolean,
        read: () -> Pair<Long, List<Diagnostic>>?,
        stopped: () -> Boolean,
        now: () -> Long = System::currentTimeMillis,
        sleep: (Long) -> Unit = { Thread.sleep(it) },
    ): List<Diagnostic>? {
        if (!send()) return null
        val start = now()
        while (!stopped()) {
            val heard = read()
            if (heard != null && now() - heard.first >= QUIET_MS) return heard.second
            if (now() - start >= MOST_MS) return heard?.second
            sleep(STEP_MS)
        }
        return null
    }

    /** The errors and warnings about [name], or an empty text when there are none. */
    fun report(name: String, problems: List<Diagnostic>): String {
        val worth = problems.filter { it.severity <= Diagnostic.WARNING }.sortedWith(compareBy({ it.severity }, { it.startLine }))
        if (worth.isEmpty()) return ""
        val lines = worth.take(MOST).joinToString("\n") {
            val kind = if (it.severity == Diagnostic.ERROR) "Error" else "Warning"
            "$kind at line ${it.startLine + 1}, column ${it.startChar + 1}: ${it.message.trim().replace('\n', ' ').take(300)}"
        }
        val more = if (worth.size > MOST) "\n(and ${worth.size - MOST} more)" else ""
        return "The language server reports in $name:\n$lines$more"
    }
}
