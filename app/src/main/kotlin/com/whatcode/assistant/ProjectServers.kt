package com.whatcode.assistant

import android.content.Context
import com.whatcode.editor.Highlighter
import com.whatcode.lsp.InstallState
import com.whatcode.lsp.LspCatalog
import com.whatcode.lsp.LspInstalls
import com.whatcode.lsp.ServerDef
import com.whatcode.lsp.lspSettings
import com.whatcode.terminal.TerminalHub
import java.io.File

/** Which language servers a project could use and does not have yet. */
object ProjectServers {

    private const val MAX_FILES = 3000
    private const val MAX_DEPTH = 6
    private const val MAX_OFFERED = 3
    private val SKIPPED = setOf("node_modules", "build", "target", "vendor", "dist", "venv")

    /** The languages of the files in [root], the one with the most files first. Reads folders, so not for the main thread. */
    fun languages(root: File): List<String> = root.walkTopDown()
        .maxDepth(MAX_DEPTH)
        .onEnter { it == root || (!it.name.startsWith(".") && it.name !in SKIPPED) }
        .filter { it.isFile }
        .take(MAX_FILES)
        .groupingBy { Highlighter.languageFor(it.name).name }
        .eachCount()
        .entries.sortedByDescending { it.value }
        .map { it.key }

    /**
     * The best server to install for each of [languages]. A language is left out when one of its servers is already
     * installed, or when the person connects to a server of their own for it.
     */
    fun missing(context: Context, languages: List<String>): List<ServerDef> {
        val backend = TerminalHub.settings.backend
        val own = lspSettings(context)
        return languages.mapNotNull { language ->
            if (own.server(language) != null) return@mapNotNull null
            val servers = LspCatalog.forLanguage(language).filter { !it.external && it.sourcesFor(backend).isNotEmpty() }
            if (servers.any { LspInstalls.state(context, it.id) != InstallState.State.NOT_INSTALLED }) return@mapNotNull null
            servers.firstOrNull { it.defaultEnabled }
        }.distinctBy { it.id }.take(MAX_OFFERED)
    }
}
