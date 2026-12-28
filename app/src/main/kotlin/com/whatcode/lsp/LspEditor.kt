package com.whatcode.lsp

import com.whatcode.ui.ui
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.widget.EditText
import android.widget.Toast
import com.whatcode.R
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditorDecorations
import com.whatcode.editor.EditorHooks
import com.whatcode.editor.SelectionExpander
import com.whatcode.editor.TextEdit
import com.whatcode.editor.completion.RemoteWords
import com.whatcode.remote.remoteServerSet
import com.whatcode.settings.LspActivity
import com.whatcode.settings.LspServerActivity
import com.whatcode.settings.ProcessesActivity
import com.whatcode.settings.TerminalActivity
import com.whatcode.terminal.TerminalHub
import com.whatcode.tasks.TaskProblemList
import com.whatcode.ui.AppTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Joins the editor to the language servers (see [LspManager]): the file on screen is told to its server, what the server
 * finds wrong is drawn as wavy lines (and in words at the end of the line), a tap on a problem opens a card with the
 * reason and the fixes, a double tap on a name opens what the server knows about it, the signature of the call being
 * typed floats above the line, suggestions go into the completion list, and the ⋮ menu gets go to definition, references,
 * quick fixes, rename, format, the outline and the list of problems. What of this is on is chosen in [LspUiSettings].
 * One of these lives as long as the editor screen.
 */
internal class LspEditor(
    private val context: Context,
    private val editor: CodeEditText,
    private val handler: Handler,
    private val host: Host,
) : LspManager.Listener, RemoteWords, EditorHooks {

    /**
     * A file as the servers know it: the address that names it and the language of the editor it is in. [connection] is
     * the saved connection of the server the file is on, or null for a file of this phone.
     */
    class Ident(val uri: String, val language: String, val connection: String? = null)

    /** What the editor screen does for this class. */
    interface Host {
        /** The file on screen, or null when it has no name or place yet. */
        fun showing(): Ident?

        /** The addresses of every open file, the one on screen too. */
        fun openFiles(): Set<String>

        /** Brings the file [uri] to the screen with the cursor at [line] and [character] (both from 0); false when it cannot be opened. */
        fun open(uri: String, line: Int, character: Int): Boolean

        /** Makes [edits] in the open file [uri] that is not on screen; false when no open file has that address. */
        fun editTab(uri: String, edits: List<RangeEdit>): Boolean

        fun readOnly(): Boolean

        /** The path of the folder open in the editor, or null when there is none. */
        fun workspacePath(): String?

        /** The path of the folder open on a server over SSH, or null when the open folder is not on one. */
        fun remoteWorkspace(): String? = null

        /** The size of one indent and whether it is made of spaces, for formatting. */
        fun indent(): Pair<Int, Boolean>

        /** What the status bar says about the servers changed (see [LspEditor.statusText]). */
        fun statusChanged() {}

        /** The path to the cursor that a server gave may be different (see [LspEditor.scopeNames]): the status bar is drawn again. */
        fun scopeChanged() {}
    }

    /** One line of the ⋮ menu. */
    class Entry(val title: String, val run: () -> Unit)

    /** What answers a question about a problem, when the person turned that on; set by the screen. */
    var assist: ProblemAssist? = null

    private val ui = LspUiSettings(lspStore(context))
    private val manager = LspManager({ lspSettings(context) }, { r -> handler.post(r) })
    private val managed = RoutedServers(
        managedServers(context, { host.workspacePath() }, { r -> handler.post(r) }),
        { id -> remoteServerSet(context, id, { host.remoteWorkspace() }) { r -> handler.post(r) } },
    )
    private val popup = LspPopup(editor, handler, { ui })
    private val signaturePopup = LspPopup(editor, handler, { ui }, above = true)
    private val tickTask = object : Runnable {
        override fun run() {
            managed.tick()
            handler.postDelayed(this, LspTuning.current.tickMs)
        }
    }

    /** A language with a server at an address uses that one; every other language uses the servers the app starts. */
    private fun remote(language: String) = lspSettings(context).server(language) != null

    private fun stateOf(file: Ident): LspManager.State =
        if (remote(file.language)) manager.state(file.language) else managed.state(file.uri)

    private fun <T> ask(
        file: Ident,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> T,
        done: (T?, String?) -> Unit,
        firstOnly: Boolean = false,
        combine: (List<T>) -> T? = { LspMerge.firstNonEmpty(it) ?: it.firstOrNull() },
    ) {
        if (remote(file.language)) manager.ask(file.language, work, done)
        else managed.ask(file.uri, feature, supports, firstOnly, work, combine, done)
    }

    private var current: Ident? = null

    /** The search of the whole project, while its dialog is open. */
    private var projectSymbols: ProjectSymbols? = null

    /** The tree of a call or type hierarchy, while its dialog is open. */
    private var hierarchyView: HierarchyView? = null

    // Whether the language of the file on screen has a server switched on, so a keystroke in a file without one costs nothing.
    private var watching = false
    private var pending = false
    private var reloaded = false
    private var open: Set<String> = emptySet()
    private var lastFailure: String? = null
    private val problems = HashMap<String, List<Diagnostic>>()
    private val sendTask = Runnable { flush() }

    // Files the agent asked about, which need not be open: what was sent of each, and when its server last spoke.
    private val borrowed = HashMap<String, String>()
    private val heard = HashMap<String, Long>()

    /** Tells the server of [language] what a file now holds, so that [agentProblems] can be asked about it. */
    fun agentCheck(uri: String, language: String, text: String): Boolean {
        val far = remote(language)
        if (text.length > LspTuning.current.maxChars || (!far && !managed.handles(language, null))) return false
        // A server says nothing again about a text it already has.
        if (borrowed.put(uri, text) != text) heard.remove(uri)
        manager.fileShown(uri, language, text)
        if (far) {
            manager.saved(uri, text)
        } else {
            managed.fileShown(uri, language, text, null)
            managed.saved(uri, text)
        }
        return true
    }

    /** When the server last spoke about [uri] and what it said, or null while it has not. */
    fun agentProblems(uri: String): Pair<Long, List<Diagnostic>>? = heard[uri]?.let { it to problems[uri].orEmpty() }

    // Changes whenever a popup is asked for, so an answer that comes late is told from one that is wanted.
    private var popupToken = 0
    private var signatureToken = 0
    private var signatureActive = false
    private var signatureTask: Runnable? = null
    private var hoverTask: Runnable? = null
    private var usesToken = 0
    private var usesTask: Runnable? = null
    private var textVersion = 0

    /** What the small controllers that draw over the text (see [LspLink]) use of this class. */
    private val link = object : LspLink {
        override fun file(): Ident? = current?.takeIf { watching }

        override fun ready(): LspClient.Capabilities? {
            val cur = current ?: return null
            if (!watching) return null
            return stateOf(cur).takeIf { it.phase == LspManager.Phase.READY }?.capabilities
        }

        override fun flush() = this@LspEditor.flush()

        override fun version(): Int = textVersion

        override fun <T> ask(
            feature: LspServerSettings.Feature, supports: (LspClient.Capabilities) -> Boolean,
            work: (LspClient) -> T, done: (T?, String?) -> Unit,
        ) {
            val cur = current
            if (cur == null) done(null, context.getString(R.string.lsp_no_file)) else this@LspEditor.ask(cur, feature, supports, work, done, firstOnly = true)
        }

        override fun <T> askAll(
            feature: LspServerSettings.Feature, supports: (LspClient.Capabilities) -> Boolean,
            work: (LspClient) -> List<T>, done: (List<T>?, String?) -> Unit,
        ) {
            val cur = current
            // Every server's list is kept: the default would take only the first one that has something.
            if (cur == null) done(null, context.getString(R.string.lsp_no_file)) else this@LspEditor.ask(cur, feature, supports, work, done, combine = { it.flatten() })
        }
    }

    private val semantic = LspSemantic(editor, handler, ui, link)
    private val inlay = LspInlay(editor, handler, ui, link)
    private val lens = LspLens(editor, handler, ui, link)
    private val selection = LspSelection(editor, handler, ui, link)
    private val folding = LspFolding(editor, handler, ui, link)
    private val breadcrumbs = LspBreadcrumbs(editor, handler, ui, link) { host.scopeChanged() }
    private val docLinks = LspDocumentLinks(editor, handler, ui, link)

    init {
        manager.listener = this
        managed.listener = this
        manager.applyEdit = ::applyFromServer
        managed.applyEdit = ::applyFromServer
        editor.hooks = this
        applySettings()
        handler.postDelayed(tickTask, LspTuning.current.tickMs)
    }

    private fun usable(): Boolean = editor.text.length <= LspTuning.current.maxChars

    /** Gives the editor the choices that it draws by (the words at the end of lines, the marks at the edge). */
    private fun applySettings() {
        editor.problemWordsWorst = ui.inline.worst
        editor.problemEdgeMarks = ui.edgeMarks
        editor.fadeUnused = ui.fadeUnused
        editor.strikeDeprecated = ui.strikeDeprecated
        if (!ui.highlightUses) editor.nameUses = emptyList()
        semantic.settingsChanged()
        inlay.settingsChanged()
        lens.settingsChanged()
        selection.settingsChanged()
        folding.settingsChanged()
        breadcrumbs.settingsChanged()
        docLinks.settingsChanged()
    }

    /** Draws what the server said about the text on screen: the underlines, and the unused and deprecated stretches. */
    private fun mark(list: List<Diagnostic>) {
        editor.problemMarks = Problems.marks(editor.text, list, ui.shown.worst)
        // Servers send these as hints, which the choice of underlines may leave out, so they are kept apart.
        editor.taggedMarks = Problems.marks(editor.text, list.filter { it.tags.isNotEmpty() })
    }

    // ------------------------------------------------------------------ keeping the server told

    /**
     * The file on screen, or the open files, may be different: tells the servers. Cheap when nothing changed. [force]
     * looks again even then (the settings may have been changed).
     */
    fun refresh(force: Boolean = false) {
        val redo = force || reloaded
        reloaded = false
        if (force) applySettings()
        val now = host.showing()?.takeIf { usable() }
        val before = current
        open = host.openFiles()
        if (before != null && now != null && before.uri == now.uri && before.language == now.language && before.connection == now.connection && !redo) {
            manager.retain(open + borrowed.keys)
            managed.retain(open + borrowed.keys)
            return
        }
        handler.removeCallbacks(sendTask)
        pending = false
        if (before?.uri != now?.uri) dismissAll()
        current = now
        if (redo) managed.settingsChanged()
        watching = now != null && (remote(now.language) || managed.handles(now.language, now.connection))
        if (before?.uri != now?.uri || (redo && !force)) {
            semantic.fileChanged()
            inlay.fileChanged()
            lens.fileChanged()
            selection.fileChanged()
            folding.fileChanged()
            breadcrumbs.fileChanged()
            docLinks.fileChanged()
        }
        problems.keys.retainAll(open + borrowed.keys)
        editor.nameUses = emptyList()
        mark(if (now == null || !watching) emptyList() else problems[now.uri].orEmpty())
        if (now != null) {
            val text = editor.text.toString()
            manager.fileShown(now.uri, now.language, text)
            if (remote(now.language)) managed.fileClosed(now.uri) else managed.fileShown(now.uri, now.language, text, now.connection)
        }
        val keep = open + listOfNotNull(now?.uri) + borrowed.keys
        manager.retain(keep)
        managed.retain(keep)
        host.statusChanged()
        offerSetup()
    }

    /**
     * A file of a language that has servers, with none installed, is the moment a person has no idea any of this exists:
     * a card says what a server gives and goes to the page that installs one. Once for each language each time the
     * app starts, and not at all when the choice is off.
     */
    private fun offerSetup() {
        val cur = current ?: return
        if (!ui.offerSetup || !offered.add(cur.language)) return
        val h = health()
        val id = h.serverId
        if (h.kind != LspHealth.Kind.SETUP || id == null) {
            offered.remove(cur.language)
            return
        }
        handler.postDelayed({
            val screen = context as? android.app.Activity
            if (screen != null && (screen.isFinishing || screen.isDestroyed)) return@postDelayed
            if (current?.language != cur.language || !ui.offerSetup) return@postDelayed
            AppTheme.dialogBuilder(context)
                .setTitle(context.getString(R.string.lsp_setup_title, cur.language))
                .setMessage(h.detail)
                .setPositiveButton(context.getString(R.string.lsp_setup_now)) { _, _ -> openServer(id) }
                .setNegativeButton(context.getString(R.string.lsp_setup_later), null)
                .setNeutralButton(context.getString(R.string.lsp_setup_never)) { _, _ ->
                    ui.offerSetup = false
                    toast(context.getString(R.string.lsp_setup_reenable))
                }
                .show().also { AppTheme.styleDialog(it, context) }
        }, OFFER_DELAY_MS)
    }

    /** The text was changed by the person typing: the server is told after a short pause. */
    fun textChanged() {
        textVersion++
        usesToken++
        popup.dismiss()
        if (current == null) {
            if (usable() && host.showing() != null) refresh(force = true)
            return
        }
        if (!usable()) {
            refresh(force = true)
            return
        }
        if (!watching) return
        semantic.textChanged()
        inlay.textChanged()
        lens.textChanged()
        selection.textChanged()
        folding.textChanged()
        breadcrumbs.textChanged()
        docLinks.textChanged()
        pending = true
        handler.removeCallbacks(sendTask)
        handler.postDelayed(sendTask, LspTuning.current.sendMs)
    }

    /** The whole text was put in again (a file was opened or read again): the next [refresh] sends it. */
    fun textReplaced() {
        reloaded = true
    }

    /** Sends what was typed to the server now. */
    private fun flush() {
        handler.removeCallbacks(sendTask)
        if (!pending) return
        pending = false
        val cur = current ?: return
        val text = editor.text.toString()
        manager.changed(cur.uri, text)
        managed.changed(cur.uri, text)
    }

    /** The file on screen was saved. */
    fun saved() {
        val cur = current ?: return
        if (!watching) return
        flush()
        val text = editor.text.toString()
        manager.saved(cur.uri, text)
        managed.saved(cur.uri, text)
    }

    /** A file that is not on screen was saved with [text] (changed by the save when [trimmed]). */
    fun savedOther(uri: String, text: String, trimmed: Boolean) {
        if (trimmed) {
            manager.changed(uri, text)
            managed.changed(uri, text)
        }
        manager.saved(uri, text)
        managed.saved(uri, text)
    }

    fun shutdown() {
        dismissAll()
        usesTask?.let { handler.removeCallbacks(it) }
        handler.removeCallbacks(sendTask)
        handler.removeCallbacks(tickTask)
        semantic.stop()
        inlay.stop()
        lens.stop()
        selection.stop()
        folding.stop()
        breadcrumbs.stop()
        docLinks.stop()
        editor.hooks = null
        manager.shutdown()
        managed.shutdown()
    }

    /** Closes the popups, for when the screen is left. */
    fun dismissPopups() = dismissAll()

    private fun dismissAll() {
        popupToken++
        signatureToken++
        signatureActive = false
        signatureTask?.let { handler.removeCallbacks(it) }
        hoverTask?.let { handler.removeCallbacks(it) }
        popup.dismiss()
        signaturePopup.dismiss()
        projectSymbols?.dismiss()
        projectSymbols = null
        hierarchyView?.dismiss()
        hierarchyView = null
    }

    // ------------------------------------------------------------------ what the servers say

    override fun diagnostics(uri: String, list: List<Diagnostic>) {
        val cur = current
        if (uri != cur?.uri && uri !in open && uri !in borrowed) return
        heard[uri] = System.currentTimeMillis()
        if (list.isEmpty()) problems.remove(uri) else problems[uri] = list
        if (cur != null && uri == cur.uri && watching) mark(list)
        host.statusChanged()
    }

    override fun refresh(kind: String) {
        when (kind) {
            "semanticTokens" -> semantic.serverRefresh()
            "inlayHint" -> inlay.serverRefresh()
            "codeLens" -> lens.serverRefresh()
            "foldingRange" -> folding.serverRefresh()
        }
    }

    override fun stateChanged() {
        host.statusChanged()
        val cur = current ?: return
        if (!watching) return
        val s = stateOf(cur)
        val busy = (if (remote(cur.language)) manager.busy(cur.language) else managed.busy(cur.uri)) != null
        semantic.serverState(s.phase == LspManager.Phase.READY, busy)
        inlay.serverState(s.phase == LspManager.Phase.READY, busy)
        lens.serverState(s.phase == LspManager.Phase.READY, busy)
        folding.serverState(s.phase == LspManager.Phase.READY, busy)
        breadcrumbs.serverState(s.phase == LspManager.Phase.READY, busy)
        docLinks.serverState(s.phase == LspManager.Phase.READY, busy)
        if (s.phase == LspManager.Phase.READY) selection.cursorMoved()
        when (s.phase) {
            LspManager.Phase.FAILED -> {
                val key = "${s.address}|${s.message}"
                if (key != lastFailure) {
                    lastFailure = key
                    toast(context.getString(R.string.lsp_server_failed_toast, s.address ?: "", s.message ?: context.getString(R.string.lsp_could_not_connect)))
                }
            }
            LspManager.Phase.READY -> lastFailure = null
            else -> {}
        }
    }

    /** Where the language servers of the file on screen stand, and why when there is nothing from them. */
    private fun health(): LspHealth {
        val cur = current ?: return LspHealth.NOTHING
        val address = lspSettings(context).server(cur.language)
        val choices = LspServerSettings(lspStore(context))
        val servers = LspCatalog.forLanguage(cur.language).map { d ->
            LspHealth.Server(
                d.id, d.spec.name, managed.isInstalled(d.id), choices.enabled(d.id, d.defaultEnabled),
                d.spec.rootMarkers, d.defaultEnabled,
            )
        }
        val state = if (watching) stateOf(cur) else null
        val stage = when (state?.phase) {
            LspManager.Phase.CONNECTING -> LspHealth.Stage.STARTING
            LspManager.Phase.READY -> LspHealth.Stage.READY
            LspManager.Phase.FAILED -> LspHealth.Stage.FAILED
            else -> LspHealth.Stage.IDLE
        }
        val tally = Problems.tally(editor.problemMarks)
        val ready = stage == LspHealth.Stage.READY
        return LspHealth.diagnose(
            LspHealth.Input(
                cur.language, address?.toString(), TerminalHub.settings.enabled, servers, stage, state?.message,
                tally.errors, tally.warnings,
                busy = if (!ready) null else if (address != null) manager.busy(cur.language) else managed.busy(cur.uri),
                serverNames = if (address != null) null else state?.address,
                hasPath = ManagedServers.realPath(cur.uri) != null,
            ),
        )
    }

    /** A few words for the status bar (see [LspHealth]); empty when there is nothing to say or the choice is off. */
    fun statusText(): String {
        if (!ui.statusChip) return ""
        val h = health()
        val works = h.kind == LspHealth.Kind.READY || h.kind == LspHealth.Kind.STARTING || h.kind == LspHealth.Kind.FAILED
        return if (works || ui.chipHints) h.label else ""
    }

    /** The card behind the words in the status bar: what is going on, and the button that helps. */
    fun showStatus() {
        val cur = current ?: return
        val h = health()
        if (h.kind == LspHealth.Kind.NONE) return
        val dialog = AppTheme.dialogBuilder(context)
            .setTitle(context.getString(R.string.lsp_server_title))
            .setMessage(h.detail)
            .setNegativeButton(context.getString(R.string.common_close), null)
            .setNeutralButton(context.getString(if (h.kind == LspHealth.Kind.FAILED) R.string.lsp_log else R.string.lsp_settings)) { _, _ ->
                // What a server that does not start printed is on the Processes page, which lists everything the app runs.
                open(if (h.kind == LspHealth.Kind.FAILED) ProcessesActivity::class.java else LspActivity::class.java)
            }
        val id = h.serverId
        when (h.kind) {
            LspHealth.Kind.SETUP -> if (id != null) dialog.setPositiveButton(context.getString(R.string.lsp_install)) { _, _ -> openServer(id) }
            LspHealth.Kind.OFF -> if (id != null) dialog.setPositiveButton(context.getString(R.string.lsp_switch_on)) { _, _ ->
                LspServerSettings(lspStore(context)).setEnabled(id, true)
                refresh(force = true)
            }
            LspHealth.Kind.TERMINAL -> dialog.setPositiveButton(context.getString(R.string.lsp_terminal_settings)) { _, _ -> open(TerminalActivity::class.java) }
            LspHealth.Kind.FAILED -> dialog.setPositiveButton(context.getString(R.string.lsp_try_again)) { _, _ ->
                lastFailure = null
                if (remote(cur.language)) manager.retry(cur.language) else managed.retry(cur.uri)
            }
            LspHealth.Kind.READY -> if (editor.problemMarks.isNotEmpty()) dialog.setPositiveButton(context.getString(R.string.lsp_problems)) { _, _ -> showProblemList() }
            else -> {}
        }
        dialog.show().also { AppTheme.styleDialog(it, context) }
    }

    private fun open(screen: Class<*>) = context.startActivity(Intent(context, screen))

    private fun openServer(id: String) =
        context.startActivity(Intent(context, LspServerActivity::class.java).putExtra(LspServerActivity.EXTRA_ID, id))

    // ------------------------------------------------------------------ changes the server asks for

    /** Changes the server asks for while it runs a command; called on a reading thread, which waits for the main thread. */
    private fun applyFromServer(changes: Map<String, List<RangeEdit>>): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        handler.post {
            ok = try {
                val cur = current
                if (cur == null) false else applyChanges(cur, editor.text.toString(), changes).let { it.skipped == 0 && it.places + it.otherPlaces > 0 }
            } catch (_: Exception) {
                false
            }
            latch.countDown()
        }
        return latch.await(5, TimeUnit.SECONDS) && ok
    }

    /** How many places were changed in the file on screen and in other open files, and how many files could not be reached. */
    private class Applied(val places: Int, val otherPlaces: Int, val otherFiles: Int, val skipped: Int)

    /** Makes [changes] (by file) in the file on screen, whose text is [before], and in the other open files. */
    private fun applyChanges(cur: Ident, before: String, changes: Map<String, List<RangeEdit>>): Applied {
        var places = 0
        var otherPlaces = 0
        var otherFiles = 0
        var skipped = 0
        for ((uri, edits) in changes) {
            if (uri == cur.uri) {
                replaceText(Lsp.applyEdits(before, edits))
                places += edits.size
            } else if (host.editTab(uri, edits)) {
                otherPlaces += edits.size
                otherFiles++
            } else {
                skipped++
            }
        }
        return Applied(places, otherPlaces, otherFiles, skipped)
    }

    // ------------------------------------------------------------------ suggestions

    override val available: Boolean
        get() {
            val cur = current ?: return false
            if (!watching) return false
            val s = stateOf(cur)
            return s.phase == LspManager.Phase.READY && s.capabilities?.completion == true
        }

    override val triggers: Set<Char>
        get() {
            val cur = current ?: return emptySet()
            return stateOf(cur).capabilities?.triggers ?: emptySet()
        }

    override val options: RemoteWords.Options
        get() = RemoteWords.Options(
            ui.completionFuzzy, ui.completionMax, ui.completionDetails, ui.completionKinds, ui.completionRows, ui.completionImports,
        )

    override fun suggest(cursor: Int, trigger: Char?, done: (List<CompletionEntry>?) -> Unit) {
        val cur = current
        if (cur == null) {
            done(null)
            return
        }
        flush()
        val (line, character) = Lsp.position(editor.text, cursor)
        ask(
            cur, LspServerSettings.Feature.COMPLETION, { it.completion }, { c -> c.completion(cur.uri, line, character, trigger) },
            { found, _ -> done(found) }, combine = { lists -> LspMerge.union(lists) { it.label to it.insert } },
        )
    }

    override fun extras(entry: CompletionEntry, done: (List<RangeEdit>) -> Unit) {
        val cur = current
        val owner = entry.owner
        if (entry.additional.isNotEmpty() || cur == null || owner == null) {
            done(entry.additional)
            return
        }
        ask(cur, LspServerSettings.Feature.COMPLETION, { it.completion }, { _ -> owner.completionExtras(entry) }, { edits, _ -> done(edits.orEmpty()) }, firstOnly = true)
    }

    // ------------------------------------------------------------------ taps, a resting mouse, typing

    override fun tapped(offset: Int, again: Boolean) {
        if (current == null || !watching || offset < 0) {
            popup.dismiss()
            return
        }
        val under = if (ui.tap == LspUiSettings.Tap.OFF) emptyList() else problemsAt(offset)
        // A problem on the same text comes first. A link does not depend on what opens the popup for names.
        val onLink = if (under.isEmpty() && ui.documentLinks) DocumentLinks.at(editor.docLinks, offset) else null
        if (onLink != null) {
            showLink(offset, onLink)
            return
        }
        if (ui.tap == LspUiSettings.Tap.OFF) {
            popup.dismiss()
            return
        }
        val words = wordBounds(editor.text, offset)
        val onName = words.first < words.second
        when {
            under.isNotEmpty() -> showProblems(offset, under)
            onName && (ui.tap == LspUiSettings.Tap.EVERY || (again && ui.tap == LspUiSettings.Tap.NAMES)) -> showInfo(offset)
            popup.showing && !popup.covers(offset) -> popup.dismiss()
        }
    }

    /** The problems at a place that was tapped; with easy taps a finger just beside a short one counts. */
    private fun problemsAt(offset: Int): List<ProblemMark> =
        if (ui.easyTaps) Problems.near(editor.problemMarks, offset) else Problems.under(editor.problemMarks, offset)

    override fun tappedProblem(mark: ProblemMark) {
        if (current == null || !watching || ui.tap == LspUiSettings.Tap.OFF) return
        showProblems(mark.start, listOf(mark))
    }

    /** A tap on a hint: what it says in full, where it leads, and a way to write it into the text. A `+3` chip lists the hints it stands for. */
    override fun tappedHint(chip: InlayChip) {
        if (current == null || !watching) return
        if (chip.rest.isNotEmpty()) {
            val shown = chip.rest.take(LspTuning.current.listed)
            val text = editor.text
            choose(context.getString(R.string.lsp_hints_on_line), shown.map { InlayHints.chipText(text, it.offset, it.hint) }) { showHint(shown[it]) }
            return
        }
        showHint(chip.placed)
    }

    private fun showHint(placed: PlacedHint) {
        val cur = current ?: return
        val token = ++popupToken
        val hint = placed.hint
        presentHint(placed, hint)
        val owner = hint.owner
        val caps = stateOf(cur).capabilities
        // Some servers send the explanation and the place a hint leads to only when asked again for the one tapped.
        if (owner != null && caps?.inlayHintResolve == true && hint.tooltip == null && hint.place == null && hint.raw != null) {
            ask(cur, LspServerSettings.Feature.INLAY_HINTS, { it.inlayHintResolve }, { _ -> owner.resolveInlayHint(hint) }, { resolved, _ ->
                if (token == popupToken && resolved != null && resolved !== hint) presentHint(placed, resolved)
            }, firstOnly = true)
        }
    }

    private fun presentHint(placed: PlacedHint, hint: InlayHint) {
        val p = AppTheme.palette(context)
        val words = SpannableStringBuilder(hint.label.trim())
        words.setSpan(TypefaceSpan("monospace"), 0, words.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        val extra = hint.tooltip?.let { LspPopup.styled(Markdown.parse(it), editor) }
        val actions = ArrayList<LspPopup.Action>()
        hint.place?.let { place ->
            actions.add(LspPopup.Action(context.getString(if (hint.kind == InlayHints.TYPE) R.string.lsp_go_to_type else R.string.lsp_go_to), primary = true) {
                popup.dismiss()
                openPlace(place)
            })
        }
        if (hint.edits.isNotEmpty() && !host.readOnly()) actions.add(LspPopup.Action(context.getString(R.string.lsp_write_into_text)) { insertHint(hint) })
        actions.add(LspPopup.Action(context.getString(R.string.common_copy)) { copy(hint.label.trim()) })
        // The tap put the cursor at the end of the line, so the popup counts that whole line as where it belongs.
        val text = editor.text
        popup.show(
            placed.offset, InlayHints.lineStart(text, placed.offset), InlayHints.lineEnd(text, placed.offset),
            listOf(LspPopup.Card(p.accent, InlayHints.heading(hint), words, extra)), actions,
        )
    }

    /** Makes the changes that write [hint] into the text (`: string` after a name), when the text is as the server saw it. */
    private fun insertHint(hint: InlayHint) {
        val cur = current ?: return
        popup.dismiss()
        if (!inlay.current()) {
            toast(context.getString(R.string.lsp_text_changed_retry))
            return
        }
        applyChanges(cur, editor.text.toString(), mapOf(cur.uri to hint.edits))
        toast(context.getString(R.string.lsp_written_into_text))
    }

    /**
     * A tap on a link a server found: a card with where it leads and a button that follows it. A server that says where a
     * link leads only when asked for the one tapped is asked now, and the card is filled in when it answers. A plain
     * address that the editor itself opens with a second tap (see Clickable links) is left to it.
     */
    private fun showLink(offset: Int, placed: PlacedLink) {
        val cur = current ?: return
        if (editor.clickableLinks && EditorDecorations.urlAt(editor.text, offset) != null) {
            popup.dismiss()
            return
        }
        val token = ++popupToken
        val link = placed.link
        presentLink(placed, link)
        val owner = link.owner
        if (owner != null && link.target == null && link.raw != null && stateOf(cur).capabilities?.documentLinkResolve == true) {
            ask(cur, LspServerSettings.Feature.LINKS, { it.documentLinkResolve }, { _ -> owner.resolveDocumentLink(link) }, { resolved, _ ->
                if (token == popupToken && resolved != null && resolved !== link) presentLink(placed, resolved)
            }, firstOnly = true)
        }
    }

    private fun presentLink(placed: PlacedLink, link: DocLink) {
        val p = AppTheme.palette(context)
        val text = editor.text
        val words = text.subSequence(placed.start.coerceIn(0, text.length), placed.end.coerceIn(0, text.length)).toString()
        val target = DocumentLinks.targetOf(link)
        val body = SpannableStringBuilder(DocumentLinks.shown(target, words))
        body.setSpan(TypefaceSpan("monospace"), 0, body.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        val extra = link.tooltip?.takeIf { it != words }?.let { LspPopup.styled(Markdown.parse(it), editor) }
        val actions = ArrayList<LspPopup.Action>()
        if (DocumentLinks.opens(target)) actions.add(LspPopup.Action(context.getString(R.string.common_open), primary = true) { followLink(target) })
        actions.add(LspPopup.Action(context.getString(R.string.common_copy)) { copy(DocumentLinks.copied(target).ifEmpty { words }) })
        popup.show(placed.start, placed.start, placed.end, listOf(LspPopup.Card(p.accent, DocumentLinks.heading(target), body, extra)), actions)
    }

    /** Goes where a link leads: a file opens in the editor (at its line when the address has one), a page in the browser. */
    private fun followLink(target: DocumentLinks.Target) {
        popup.dismiss()
        when (target) {
            is DocumentLinks.Target.File -> if (!host.open(target.uri, target.line, target.character)) toast(context.getString(R.string.lsp_cannot_open, label(target.uri)))
            is DocumentLinks.Target.Web -> browse(target.url)
            else -> {}
        }
    }

    /** A tap on a code lens: a list of places opens as a list, anything else is run by the server that sent the lens. A `+2` chip lists the lenses it stands for. */
    override fun tappedLens(chip: LensChip) {
        if (current == null || !watching) return
        if (chip.rest.isNotEmpty()) {
            val shown = chip.rest.take(LspTuning.current.listed)
            choose(context.getString(R.string.lsp_code_lens_on_line), shown.map { CodeLenses.title(it.lens) }) { runLens(shown[it].lens) }
            return
        }
        runLens(chip.placed.lens)
    }

    private fun runLens(lens: CodeLens) {
        val command = lens.command ?: return
        when (val action = CodeLenses.actionOf(command)) {
            is CodeLenses.Action.ShowReferences -> when (action.places.size) {
                0 -> toast(context.getString(R.string.lsp_nothing_to_show))
                1 -> openPlace(action.places[0])
                else -> choosePlace(CodeLenses.title(lens).ifEmpty { context.getString(R.string.lsp_places) }, action.places)
            }
            is CodeLenses.Action.Run -> runLensCommand(lens, action.command)
            CodeLenses.Action.None -> {}
        }
    }

    /** Has the server that sent [lens] run [command], such as `Run test`, and says how it went. What it changes it asks for itself (see `onApplyEdit`). */
    private fun runLensCommand(lens: CodeLens, command: LspCommand) {
        val cur = current ?: return
        flush()
        val words = CodeLenses.title(lens).ifEmpty { command.command }
        toast(context.getString(R.string.lsp_running_cmd, words).take(80))
        ask(cur, LspServerSettings.Feature.CODE_LENS, { it.codeLens }, { c -> (lens.owner ?: c).executeCommand(command) }, { _, problem ->
            toast(problem ?: context.getString(R.string.lsp_done_cmd, words).take(80))
            // A command may change what the lenses say (a test that ran, a count).
            this.lens.serverRefresh()
        }, firstOnly = true)
    }

    override fun hovered(offset: Int) {
        hoverTask?.let { handler.removeCallbacks(it) }
        if (current == null || !watching || offset < 0 || ui.tap == LspUiSettings.Tap.OFF) return
        val delay = ui.hoverDelay
        if (delay <= 0 || popup.covers(offset)) return
        val task = Runnable {
            val under = problemsAt(offset)
            if (under.isNotEmpty()) showProblems(offset, under) else showInfo(offset)
        }
        hoverTask = task
        handler.postDelayed(task, delay.toLong())
    }

    override fun scrolled() {
        // The tap that opens a card also brings up the keyboard, which scrolls the line into view: the card goes along.
        if (popup.showing && popup.age() < SETTLE_MS) handler.post { popup.reposition() } else popup.dismiss()
        signaturePopup.dismiss()
        semantic.scrolled()
        inlay.scrolled()
        lens.scrolled()
    }

    override fun cursorMoved() {
        if (popup.showing && popup.age() > 250 && !popup.covers(editor.selectionStart)) popup.dismiss()
        if (signatureActive && ui.signatureFollows) askSignature(null, true)
        scheduleUses()
        if (watching) selection.cursorMoved()
    }

    override fun selectionRanges(): List<SelectionExpander.Range> = if (watching) selection.ranges() else emptyList()

    /** A moment after the cursor comes to rest on a name, the other places that use it are marked. */
    private fun scheduleUses() {
        usesTask?.let { handler.removeCallbacks(it) }
        val token = ++usesToken
        val cur = current
        val at = editor.selectionStart
        if (cur == null || !watching || !ui.highlightUses || at < 0 || at != editor.selectionEnd) {
            editor.nameUses = emptyList()
            return
        }
        val words = wordBounds(editor.text, at)
        if (words.first == words.second) {
            editor.nameUses = emptyList()
            return
        }
        if (editor.nameUses.any { at >= it.first && at <= it.second }) return
        editor.nameUses = emptyList()
        val task = Runnable {
            if (token != usesToken || stateOf(cur).capabilities?.documentHighlight != true) return@Runnable
            flush()
            val version = textVersion
            val (line, character) = Lsp.position(editor.text, at)
            ask(cur, LspServerSettings.Feature.NAVIGATION, { it.documentHighlight }, { c -> c.documentHighlights(cur.uri, line, character) }, { spans, _ ->
                if (token == usesToken && version == textVersion && current?.uri == cur.uri) {
                    editor.nameUses = spans.orEmpty().map {
                        Lsp.offset(editor.text, it.startLine, it.startChar) to Lsp.offset(editor.text, it.endLine, it.endChar)
                    }
                }
            }, firstOnly = true)
        }
        usesTask = task
        handler.postDelayed(task, LspTuning.current.usesMs)
    }

    override fun typed(typed: Char) {
        val cur = current ?: return
        if (!watching || !ui.signature) return
        val caps = stateOf(cur).capabilities ?: return
        if (!caps.signatureHelp) return
        when {
            typed == ')' -> {
                signatureToken++
                signatureActive = false
                signaturePopup.dismiss()
            }
            typed in caps.signatureTriggers -> askSignature(typed, false)
            signatureActive && (typed == '\b' || typed in caps.signatureRetriggers) -> askSignature(null, true)
        }
    }

    // ------------------------------------------------------------------ the card for problems

    private fun problemCard(m: ProblemMark): LspPopup.Card {
        val d = m.diagnostic
        val heading = Problems.name(m.severity) + (m.origin.takeIf { it.isNotEmpty() }?.let { " \u00B7 $it" } ?: "")
        val more = StringBuilder()
        for (r in d?.related.orEmpty().take(8)) {
            more.append("- `${label(r.uri)}:${r.line + 1}`  ${r.message.trim()}\n")
        }
        d?.docUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { more.append("\n[Documentation]($it)") }
        val extra = more.toString().trim().takeIf { it.isNotEmpty() }?.let { LspPopup.styled(Markdown.parse(it), editor) }
        return LspPopup.Card(Problems.color(m.severity), heading, m.message.trim(), extra)
    }

    /** Opens the card with the words of [found], the problems at [offset], and asks the server for fixes to put under them. */
    private fun showProblems(offset: Int, found: List<ProblemMark>) {
        val token = ++popupToken
        val start = found.minOf { it.start }
        val end = found.maxOf { it.end }
        val base = problemActions(found)
        popup.show(offset, start, end, found.take(LspTuning.current.cards).map { problemCard(it) }, base)
        val cur = current ?: return
        val caps = stateOf(cur).capabilities
        if (!ui.fixesInPopup || caps?.codeAction != true) return
        flush()
        val (startLine, startChar) = Lsp.position(editor.text, start)
        val (endLine, endChar) = Lsp.position(editor.text, end)
        val sent = found.mapNotNull { it.diagnostic }
        ask(
            cur, LspServerSettings.Feature.CODE_ACTIONS, { it.codeAction },
            { c -> c.codeActions(cur.uri, startLine, startChar, endLine, endChar, sent, listOf("quickfix")) },
            { fixes, _ ->
                val usable = fixes.orEmpty().filter { it.disabled == null }.sortedByDescending { it.preferred }
                if (token == popupToken && popup.showing && usable.isNotEmpty()) popup.setActions(fixActions(usable) + base)
            },
            combine = { lists -> lists.flatten() },
        )
    }

    private fun problemActions(found: List<ProblemMark>): List<LspPopup.Action> {
        val out = ArrayList<LspPopup.Action>()
        out.add(LspPopup.Action(context.getString(R.string.common_copy)) { copy(found.joinToString("\n") { it.title }) })
        found.firstNotNullOfOrNull { it.diagnostic?.docUrl }?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { url ->
            out.add(LspPopup.Action(context.getString(R.string.lsp_docs)) { browse(url) })
        }
        if (editor.problemMarks.size > found.size) out.add(LspPopup.Action(context.getString(R.string.lsp_all_problems)) { showProblemList() })
        val helper = assist?.takeIf { it.ready }
        val uri = current?.uri
        if (helper != null && uri != null) {
            val m = found[0]
            val (line, character) = Lsp.position(editor.text, m.start)
            val asked = Problems.Listed(uri, line, character, m.severity, m.message, m.origin)
            out.add(LspPopup.Action(context.getString(R.string.lsp_ask_assistant)) {
                popup.dismiss()
                helper.fix(asked, true)
            })
        }
        return out
    }

    private fun fixActions(fixes: List<CodeAction>): List<LspPopup.Action> {
        val out = ArrayList<LspPopup.Action>()
        out.add(LspPopup.Action(fixes[0].title, primary = true) { applyAction(fixes[0]) })
        if (fixes.size > 1) out.add(LspPopup.Action(context.getString(R.string.lsp_more_fixes, fixes.size - 1)) { chooseAction(context.getString(R.string.lsp_fixes), fixes) })
        return out
    }

    // ------------------------------------------------------------------ the card for a name

    /** Opens what the server says about the name at [offset] in a card. */
    private fun showInfo(offset: Int) {
        val cur = current ?: return
        val caps = stateOf(cur).capabilities
        if (caps?.hover != true) return
        val token = ++popupToken
        flush()
        val (line, character) = Lsp.position(editor.text, offset)
        ask(cur, LspServerSettings.Feature.HOVER, { it.hover }, { c -> c.hoverMarkdown(cur.uri, line, character) }, { markdown, _ ->
            if (token == popupToken && !markdown.isNullOrBlank()) presentInfo(offset, markdown, caps)
        })
    }

    private fun presentInfo(offset: Int, markdown: String, caps: LspClient.Capabilities) {
        val doc = Markdown.parse(markdown)
        val body: CharSequence = if (ui.markdown) LspPopup.styled(doc, editor) else doc.text
        val words = wordBounds(editor.text, offset)
        val actions = ArrayList<LspPopup.Action>()
        if (caps.definition) actions.add(LspPopup.Action(context.getString(R.string.lsp_definition), primary = true) { popup.dismiss(); goToDefinition(offset) })
        if (caps.references) actions.add(LspPopup.Action(context.getString(R.string.lsp_references)) { popup.dismiss(); findReferences(offset) })
        actions.add(LspPopup.Action(context.getString(R.string.common_copy)) { copy(doc.text) })
        popup.show(offset, words.first, words.second, listOf(LspPopup.Card(AppTheme.palette(context).accent, null, body)), actions)
    }

    // ------------------------------------------------------------------ signature help

    private fun askSignature(trigger: Char?, retrigger: Boolean) {
        val token = ++signatureToken
        signatureTask?.let { handler.removeCallbacks(it) }
        // After the text was typed in, so that what the server is asked about is what is on the screen.
        val task = Runnable { runSignature(token, trigger, retrigger) }
        signatureTask = task
        handler.postDelayed(task, LspTuning.current.signatureMs)
    }

    private fun runSignature(token: Int, trigger: Char?, retrigger: Boolean) {
        val cur = current ?: return
        if (token != signatureToken) return
        flush()
        val (line, character) = Lsp.position(editor.text, editor.selectionStart)
        ask(cur, LspServerSettings.Feature.SIGNATURE, { it.signatureHelp }, { c -> c.signatureHelp(cur.uri, line, character, trigger, retrigger) }, { help, _ ->
            if (token == signatureToken) {
                if (help == null) {
                    signatureActive = false
                    signaturePopup.dismiss()
                } else {
                    signatureActive = true
                    presentSignature(help)
                }
            }
        })
    }

    private fun presentSignature(help: SignatureHelp) {
        val sig = help.signatures[help.activeSignature.coerceIn(0, help.signatures.size - 1)]
        val p = AppTheme.palette(context)
        val body = SpannableStringBuilder(sig.label)
        val flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        body.setSpan(TypefaceSpan("monospace"), 0, body.length, flags)
        val active = sig.activeParameter ?: help.activeParameter
        val range = sig.parameters.getOrNull(active)?.takeIf { !it.isEmpty() && it.last < body.length }
        if (range != null) {
            body.setSpan(StyleSpan(Typeface.BOLD), range.first, range.last + 1, flags)
            body.setSpan(ForegroundColorSpan(p.accent), range.first, range.last + 1, flags)
            body.setSpan(UnderlineSpan(), range.first, range.last + 1, flags)
        }
        val docs = listOfNotNull(sig.parameterDocs.getOrNull(active), sig.documentation).joinToString("\n\n").trim()
        val extra = docs.takeIf { it.isNotEmpty() }?.let { LspPopup.styled(Markdown.parse(it), editor) }
        val heading = if (help.signatures.size > 1) context.getString(R.string.lsp_sig_of, help.activeSignature + 1, help.signatures.size) else null
        val at = editor.selectionStart
        signaturePopup.show(at, at, at, listOf(LspPopup.Card(p.accent, heading, body, extra)), emptyList())
    }

    // ------------------------------------------------------------------ the menu

    /** What the file's server can do for the right-click menu. */
    class ContextSupport(val definition: Boolean, val rename: Boolean, val format: Boolean, val formatSelection: Boolean)

    fun contextSupport(): ContextSupport? {
        val cur = current ?: return null
        if (!watching) return null
        val state = stateOf(cur)
        val caps = state.capabilities.takeIf { state.phase == LspManager.Phase.READY } ?: return null
        val writes = !host.readOnly()
        return ContextSupport(caps.definition, caps.rename && writes, caps.formatting && writes, caps.rangeFormatting && writes)
    }

    fun contextDefinition() = goToDefinition(editor.selectionStart)

    fun contextRename() = rename()

    fun contextFormat(selectionOnly: Boolean) = if (selectionOnly) formatSelection() else format(quiet = false)

    /** What the ⋮ menu offers for the file on screen: nothing when its language has no server switched on. */
    fun menuEntries(): List<Entry> {
        val cur = current
        val out = ArrayList<Entry>()
        if (cur == null || !watching) return out.also { problemsEntry(it) }
        val state = stateOf(cur)
        when (state.phase) {
            LspManager.Phase.FAILED -> out.add(Entry(context.getString(R.string.lsp_reconnect_server)) {
                lastFailure = null
                if (remote(cur.language)) manager.retry(cur.language) else managed.retry(cur.uri)
                toast(context.getString(R.string.lsp_connecting_to, state.address ?: context.getString(R.string.lsp_the_language_server)))
            })
            LspManager.Phase.READY -> {
                val caps = state.capabilities
                val here = Problems.at(editor.problemMarks, editor.selectionStart)
                if (caps?.definition == true) out.add(Entry(context.getString(R.string.lsp_go_to_definition)) { goToDefinition(editor.selectionStart) })
                if (caps?.references == true) out.add(Entry(context.getString(R.string.lsp_find_references)) { findReferences(editor.selectionStart) })
                if (caps?.codeAction == true) out.add(Entry(context.getString(R.string.lsp_quick_fix_ellipsis)) { quickFix() })
                if (caps?.hover == true || here.isNotEmpty()) out.add(Entry(context.getString(R.string.lsp_show_info)) { showInformation() })
                if (caps?.rename == true && !host.readOnly()) out.add(Entry(context.getString(R.string.lsp_rename_symbol)) { rename() })
                if (caps?.formatting == true && !host.readOnly()) out.add(Entry(context.getString(R.string.lsp_format_document)) { format(quiet = false) })
                if (caps?.documentSymbol == true) out.add(Entry(context.getString(R.string.lsp_symbols_in_file)) { showSymbols() })
                if (caps?.documentSymbol == true && ui.breadcrumbs && !scopeNames(editor.selectionStart).isNullOrEmpty()) {
                    out.add(Entry(context.getString(R.string.lsp_breadcrumbs_ellipsis)) { showBreadcrumbs() })
                }
                if (caps?.workspaceSymbol == true) out.add(Entry(context.getString(R.string.lsp_symbols_in_project_ellipsis)) { showProjectSymbols() })
                if (caps != null) out.add(Entry(context.getString(R.string.lsp_more_actions_ellipsis)) { showMore(caps) })
            }
            else -> {}
        }
        if (editor.problemMarks.isNotEmpty()) out.add(Entry(context.getString(R.string.lsp_next_problem)) { gotoProblem(backwards = false) })
        problemsEntry(out)
        return out
    }

    /** The entry that opens the list of problems, when a server or a task reported any. */
    private fun problemsEntry(out: MutableList<Entry>) {
        val marks = editor.problemMarks
        val others = otherProblems() + TaskProblemList.shared.listed()
        if (marks.isEmpty() && others.isEmpty()) return
        val (here, there) = Problems.counts(marks)
        val errors = here + others.count { it.severity == Diagnostic.ERROR }
        val warnings = there + others.count { it.severity == Diagnostic.WARNING }
        val files = others.map { it.uri }.distinct().size + if (marks.isNotEmpty()) 1 else 0
        out.add(Entry(Problems.summary(errors, warnings, files)) { showProblemList() })
    }

    /** Opens the list of problems, for the screens that offer it outside the menu. */
    fun showAllProblems() = showProblemList()

    /** The same list, where a tap asks the assistant about the problem. */
    fun showProblemsForAssistant() = showProblemList(asking = true)

    /**
     * What holds [offset] according to the file's language server, the outermost first (a class, then its function), for
     * the status bar; null when no server gave an outline for this text, so the bar finds the scope itself.
     */
    fun scopeNames(offset: Int): List<String>? = if (watching) breadcrumbs.names(offset) else null

    /**
     * Lists what holds the cursor, outermost first, each in a row of its own. A tap on one lists the entries beside it (the
     * ones in the same class, say) with the one holding the cursor marked, and a tap on one of those goes to it. False when
     * there is no path to list.
     */
    fun showBreadcrumbs(): Boolean {
        val tree = editor.scopeTree?.takeIf { watching && ui.breadcrumbs && !it.isEmpty } ?: return false
        val chain = tree.chain(editor.selectionStart)
        if (chain.isEmpty()) return false
        // A path of one name has nothing to choose between but its neighbours.
        if (chain.size == 1) {
            showLevel(tree, chain, 0)
            return true
        }
        val labels = chain.mapIndexed { level, i -> crumbRow(tree.crumbs[i], "  ".repeat(minOf(level, 4))) }
        choose(context.getString(R.string.lsp_where_you_are), labels) { showLevel(tree, chain, it) }
        return true
    }

    /** The entries that share their parent with the [level]th of the [chain], the one in the chain marked. */
    private fun showLevel(tree: ScopeTree, chain: List<Int>, level: Int) {
        val here = chain[level]
        val parent = tree.parents[here]
        val ids = tree.children(parent)
        val labels = ids.map { crumbRow(tree.crumbs[it], if (it == here) "\u25B8 " else "") }
        val title = if (parent < 0) context.getString(R.string.lsp_top_of_file) else context.getString(R.string.lsp_in_parent, Breadcrumbs.shown(tree.crumbs[parent].name))
        choose(title, labels) { which ->
            editor.requestFocus()
            editor.jumpTo(tree.crumbs[ids[which]].nameAt)
        }
    }

    private fun crumbRow(c: Crumb, lead: String): String = lead + Breadcrumbs.shown(c.name) + (kindName(c.kind)?.let { "  \u00B7  $it" } ?: "")

    private fun showMore(caps: LspClient.Capabilities) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (caps.typeDefinition) items.add(context.getString(R.string.lsp_go_to_type_def) to { goToPlaces(context.getString(R.string.lsp_type_defs), NavKind.TYPE) })
        if (caps.implementation) items.add(context.getString(R.string.lsp_go_to_impl) to { goToPlaces(context.getString(R.string.lsp_impls), NavKind.IMPLEMENTATION) })
        if (caps.codeAction && !host.readOnly()) {
            items.add(context.getString(R.string.lsp_organize_imports) to { sourceAction("source.organizeImports", context.getString(R.string.lsp_nothing_to_organize)) })
            items.add(context.getString(R.string.lsp_fix_all_problems) to { sourceAction("source.fixAll", context.getString(R.string.lsp_nothing_to_fix)) })
        }
        if (caps.rangeFormatting && !host.readOnly() && editor.selectionStart != editor.selectionEnd) items.add(context.getString(R.string.lsp_format_selection) to { formatSelection() })
        if (ui.hierarchy) {
            if (caps.callHierarchy) items.add(context.getString(R.string.lsp_call_hierarchy) to { showHierarchy(types = false) })
            if (caps.typeHierarchy) items.add(context.getString(R.string.lsp_type_hierarchy) to { showHierarchy(types = true) })
        }
        if (caps.inlayHint) {
            items.add(context.getString(if (ui.inlayHints) R.string.lsp_hide_inlay_hints else R.string.lsp_show_inlay_hints) to {
                ui.inlayHints = !ui.inlayHints
                inlay.settingsChanged()
                toast(context.getString(if (ui.inlayHints) R.string.lsp_inlay_hints_on else R.string.lsp_inlay_hints_off))
            })
        }
        if (caps.codeLens) {
            items.add(context.getString(if (ui.codeLens) R.string.lsp_hide_code_lens else R.string.lsp_show_code_lens) to {
                ui.codeLens = !ui.codeLens
                lens.settingsChanged()
                toast(context.getString(if (ui.codeLens) R.string.lsp_code_lens_on else R.string.lsp_code_lens_off))
            })
        }
        if (editor.problemMarks.isNotEmpty()) items.add(context.getString(R.string.lsp_prev_problem) to { gotoProblem(backwards = true) })
        items.add(context.getString(R.string.lsp_servers_of_file) to { showServers() })
        items.add(context.getString(R.string.lsp_restart_server) to {
            val cur = current
            if (cur != null) {
                lastFailure = null
                if (remote(cur.language)) manager.retry(cur.language) else managed.retry(cur.uri)
                toast(context.getString(R.string.lsp_restarting_server))
            }
        })
        choose(context.getString(R.string.lsp_server_title), items.map { it.first }) { items[it].second() }
    }

    /**
     * A card that says which servers serve the file on screen and what each can do, with what is switched off on each
     * server's page (see [ServerOverview]). It only reads; a long one scrolls, and it never takes the keyboard.
     */
    private fun showServers() {
        val cur = current ?: return
        AppTheme.dialogBuilder(context)
            .setTitle(context.getString(R.string.lsp_servers_of_file))
            .setMessage(ServerOverview.text(serverEntries(cur)))
            .setNegativeButton(context.getString(R.string.common_close), null)
            .setNeutralButton(context.getString(R.string.lsp_settings)) { _, _ -> open(LspActivity::class.java) }
            .show().also { AppTheme.styleDialog(it, context) }
    }

    /** The servers of [file], one entry each: those the app runs, or the one remote server of its language. */
    private fun serverEntries(file: Ident): List<ServerOverview.Entry> {
        if (!remote(file.language)) return managed.overview(file.uri)
        val state = manager.state(file.language)
        val phase = when (state.phase) {
            LspManager.Phase.READY -> LspScheduler.Phase.RUNNING
            LspManager.Phase.CONNECTING -> LspScheduler.Phase.STARTING
            LspManager.Phase.FAILED -> LspScheduler.Phase.FAILED
            else -> return emptyList()
        }
        // A remote server has no switches of its own, so every ability it declared is on.
        val name = state.capabilities?.serverName ?: state.address ?: context.getString(R.string.lsp_remote_server)
        return listOf(ServerOverview.entry(name, phase, state.message, state.capabilities) { true })
    }

    // ------------------------------------------------------------------ places: definition, references, symbols

    private enum class NavKind { TYPE, IMPLEMENTATION }

    private fun goToDefinition(at: Int) {
        val cur = current ?: return
        flush()
        val (line, character) = Lsp.position(editor.text, at)
        ask(
            cur, null, { it.definition }, { c -> c.definition(cur.uri, line, character) },
            combine = { lists -> LspMerge.union(lists) { Triple(it.uri, it.line, it.character) } }, done = { places, why ->
            when {
                places == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                places.isEmpty() -> toast(context.getString(R.string.lsp_no_definition_found))
                places.size == 1 -> openPlace(places[0])
                else -> choosePlace(context.getString(R.string.lsp_definitions), places)
            }
        })
    }

    private fun goToPlaces(title: String, kind: NavKind) {
        val cur = current ?: return
        flush()
        val (line, character) = Lsp.position(editor.text, editor.selectionStart)
        ask(
            cur, LspServerSettings.Feature.NAVIGATION, { if (kind == NavKind.TYPE) it.typeDefinition else it.implementation },
            { c -> if (kind == NavKind.TYPE) c.typeDefinition(cur.uri, line, character) else c.implementation(cur.uri, line, character) },
            combine = { lists -> LspMerge.union(lists) { Triple(it.uri, it.line, it.character) } }, done = { places, why ->
            when {
                places == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                places.isEmpty() -> toast(context.getString(R.string.lsp_nothing_found))
                places.size == 1 -> openPlace(places[0])
                else -> choosePlace(title, places)
            }
        })
    }

    private fun findReferences(at: Int) {
        val cur = current ?: return
        flush()
        val (line, character) = Lsp.position(editor.text, at)
        toast(context.getString(R.string.lsp_looking_for_refs))
        ask(
            cur, LspServerSettings.Feature.NAVIGATION, { it.references }, { c -> c.references(cur.uri, line, character) },
            combine = { lists -> LspMerge.union(lists) { Triple(it.uri, it.line, it.character) } }, done = { places, why ->
            when {
                places == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                places.isEmpty() -> toast(context.getString(R.string.lsp_no_refs_found))
                else -> choosePlace(context.getString(R.string.lsp_refs_count, places.size), places)
            }
        })
    }

    private fun showSymbols() {
        val cur = current ?: return
        flush()
        ask(cur, LspServerSettings.Feature.NAVIGATION, { it.documentSymbol }, { c -> c.documentSymbols(cur.uri) }, { symbols, why ->
            when {
                symbols == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                symbols.isEmpty() -> toast(context.getString(R.string.lsp_no_symbols_found))
                else -> {
                    val shown = symbols.take(LspTuning.current.listed)
                    val labels = shown.map { s ->
                        "  ".repeat(minOf(s.depth, 4)) + s.name + (kindName(s.kind)?.let { "  \u00B7  $it" } ?: "")
                    }
                    choose(context.getString(R.string.lsp_symbols_count, symbols.size), labels) { i ->
                        editor.requestFocus()
                        editor.jumpTo(Lsp.offset(editor.text, shown[i].line, shown[i].character))
                    }
                }
            }
        })
    }

    /**
     * Opens the tree of what calls the function at the cursor and what it calls ([types] false), or of the parents and
     * children of the class there ([types] true). The server first says what is at the cursor (see [HierarchyItem]); with
     * more than one answer the person chooses, with none the cursor is not on a name that has a hierarchy. The tree then
     * asks the server itself, entry by entry, as it is opened (see [HierarchyView]).
     */
    private fun showHierarchy(types: Boolean) {
        val cur = current ?: return
        flush()
        val (line, character) = Lsp.position(editor.text, editor.selectionStart)
        ask(
            cur, LspServerSettings.Feature.HIERARCHY, { if (types) it.typeHierarchy else it.callHierarchy },
            { c -> if (types) c.prepareTypeHierarchy(cur.uri, line, character) else c.prepareCallHierarchy(cur.uri, line, character) },
            done = { items, why ->
                when {
                    items == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                    items.isEmpty() -> toast(Hierarchies.nothingHere(types))
                    items.size == 1 -> openHierarchy(items[0], types)
                    else -> choose(context.getString(if (types) R.string.lsp_type_hierarchy_of else R.string.lsp_call_hierarchy_of), items.map { Hierarchies.title(it) }) { openHierarchy(items[it], types) }
                }
            },
        )
    }

    private fun openHierarchy(item: HierarchyItem, types: Boolean) {
        hierarchyView?.dismiss()
        val helper = assist?.takeIf { it.ready }
        val view = HierarchyView(
            context, handler, ui, item, types, { host.workspacePath() },
            onOpen = { picked ->
                if (!host.open(picked.uri, maxOf(0, picked.line), picked.character)) toast(context.getString(R.string.lsp_cannot_open, label(picked.uri)))
            },
            onAsk = helper?.let { { tree -> it.askHierarchy(tree) } },
        )
        hierarchyView = view
        view.show()
    }

    /** Opens the search for a symbol anywhere in the project (see [ProjectSymbols]); the servers are asked as the words are typed. */
    private fun showProjectSymbols() {
        val cur = current ?: return
        flush()
        projectSymbols?.dismiss()
        val search = { query: String, done: (List<WorkspaceSymbol>?, String?) -> Unit ->
            if (remote(cur.language)) manager.ask(cur.language, { c -> c.workspaceSymbols(query) }, done)
            else managed.askProject(
                cur.uri, host.workspacePath(), LspServerSettings.Feature.NAVIGATION, { it.workspaceSymbol },
                { c -> c.workspaceSymbols(query) }, { WorkspaceSymbols.join(it) }, done,
            )
        }
        val dialog = ProjectSymbols(context, handler, ui, search, { host.workspacePath() }, { current?.uri }) { symbol ->
            if (!host.open(symbol.uri, maxOf(0, symbol.line), symbol.character)) toast(context.getString(R.string.lsp_cannot_open, label(symbol.uri)))
        }
        projectSymbols = dialog
        dialog.show()
    }

    private fun kindName(kind: Int): String? = when (kind) {
        2 -> context.getString(R.string.lsp_kind_module)
        5 -> context.getString(R.string.lsp_kind_class)
        6 -> context.getString(R.string.lsp_kind_method)
        8 -> context.getString(R.string.lsp_kind_field)
        9 -> context.getString(R.string.lsp_kind_constructor)
        10 -> context.getString(R.string.lsp_kind_enum)
        11 -> context.getString(R.string.lsp_kind_interface)
        12 -> context.getString(R.string.lsp_kind_function)
        13 -> context.getString(R.string.lsp_kind_variable)
        14 -> context.getString(R.string.lsp_kind_constant)
        22 -> context.getString(R.string.lsp_kind_enum_member)
        23 -> context.getString(R.string.lsp_kind_struct)
        else -> null
    }

    private fun openPlace(p: Location) {
        if (!host.open(p.uri, p.line, p.character)) toast(context.getString(R.string.lsp_cannot_open, label(p.uri)))
    }

    private fun choosePlace(title: String, places: List<Location>) {
        val shown = places.take(LspTuning.current.listed)
        val here = current?.uri
        val text = editor.text
        val labels = shown.map { p ->
            val line = if (p.uri == here) lineText(text, p.line) else null
            "${label(p.uri)}:${p.line + 1}\n" + (line ?: folder(p.uri))
        }
        choose(title, labels) { openPlace(shown[it]) }
    }

    /** The text of line [n] (from 0), trimmed and cut for a list. */
    private fun lineText(text: CharSequence, n: Int): String? {
        val start = Lsp.offset(text, n, 0)
        var end = start
        while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
        return text.subSequence(start, end).toString().trim().take(120).takeIf { it.isNotEmpty() }
    }

    private fun label(uri: String): String = (Lsp.pathOf(uri) ?: uri).substringAfterLast('/').ifEmpty { uri }

    private fun folder(uri: String): String = Lsp.pathOf(uri)?.substringBeforeLast('/', "") ?: uri

    // ------------------------------------------------------------------ information (the menu)

    private fun showInformation() {
        val at = editor.selectionStart
        val here = Problems.at(editor.problemMarks, at)
        if (here.isNotEmpty()) showProblems(at, here) else showInfo(at)
        if (here.isEmpty() && stateOf(current ?: return).capabilities?.hover != true) toast(context.getString(R.string.lsp_no_info_here))
    }

    // ------------------------------------------------------------------ problems

    private fun gotoProblem(backwards: Boolean) {
        val m = Problems.neighbour(editor.problemMarks, editor.selectionStart, backwards, Diagnostic.WARNING)
        if (m == null) {
            toast(context.getString(R.string.lsp_no_errors_warnings))
            return
        }
        editor.requestFocus()
        editor.jumpTo(m.start)
        handler.postDelayed({
            val marks = editor.problemMarks
            val found = Problems.under(marks, m.start)
            if (found.isNotEmpty() && ui.tap != LspUiSettings.Tap.OFF) showProblems(m.start, found)
        }, 120L)
    }

    /** The problems of the open files other than the one on screen, of the kinds that are underlined. */
    private fun otherProblems(): List<Problems.Listed> = Problems.otherFiles(problems, current?.uri, ui.shown.worst)

    /** One line of the list of problems: where it is and who says it, then the words. */
    private class Row(val uri: String, val line: Int, val character: Int, val severity: Int, val message: String, val origin: String)

    /**
     * Every problem of the open files in a list with a filter box; a tap goes to it, in another file too. With [asking]
     * a tap asks the assistant about the problem instead.
     */
    private fun showProblemList(asking: Boolean = false) {
        val marks = editor.problemMarks
        val rows = ArrayList<Row>()
        val here = current?.uri
        if (here != null && marks.isNotEmpty()) {
            val places = Problems.positions(editor.text, marks)
            for ((i, m) in marks.withIndex()) rows.add(Row(here, places[i].first, places[i].second, m.severity, m.message, m.origin))
        }
        for (o in otherProblems() + TaskProblemList.shared.listed()) rows.add(Row(o.uri, o.line, o.character, o.severity, o.message, o.origin))
        if (rows.isEmpty()) {
            toast(context.getString(R.string.lsp_no_problems))
            return
        }
        val shown = rows.take(LspTuning.current.listed)
        val files = shown.map { it.uri }.distinct().size
        val labels = shown.map { r ->
            val file = if (files > 1 || r.uri != current?.uri) "${label(r.uri)}  " else ""
            val from = r.origin.takeIf { it.isNotEmpty() }?.let { "  \u00B7  $it" } ?: ""
            "${Problems.glyph(r.severity)}  $file${r.line + 1}:${r.character + 1}$from\n${r.message.trim()}"
        }
        val title = when {
            asking -> context.getString(R.string.lsp_ask_assistant_about)
            rows.size > shown.size -> context.getString(R.string.lsp_problems_first_of, shown.size, rows.size)
            files > 1 -> context.getString(R.string.lsp_problems_in_files, files)
            else -> context.getString(R.string.lsp_problems)
        }
        choose(title, labels) { i ->
            val r = shown[i]
            if (asking) {
                assist?.fix(Problems.Listed(r.uri, r.line, r.character, r.severity, r.message, r.origin), r.uri == current?.uri)
                return@choose
            }
            if (r.uri == current?.uri) {
                // The marks moved with the typing, so the place is read from them while the text is the same.
                val m = editor.problemMarks.getOrNull(i)?.takeIf { rows.size == shown.size && it.message == r.message }
                editor.requestFocus()
                editor.jumpTo(m?.start ?: Lsp.offset(editor.text, r.line, r.character))
            } else {
                openPlace(Location(r.uri, r.line, r.character))
            }
        }
    }

    // ------------------------------------------------------------------ quick fixes and code actions

    /** The fixes and refactorings the server offers at the cursor (or the selection), in a list. */
    private fun quickFix() {
        val cur = current ?: return
        flush()
        val a = minOf(editor.selectionStart, editor.selectionEnd)
        val b = maxOf(editor.selectionStart, editor.selectionEnd)
        val (startLine, startChar) = Lsp.position(editor.text, a)
        val (endLine, endChar) = Lsp.position(editor.text, b)
        val sent = Problems.at(editor.problemMarks, a).mapNotNull { it.diagnostic }
        ask(
            cur, LspServerSettings.Feature.CODE_ACTIONS, { it.codeAction },
            { c -> c.codeActions(cur.uri, startLine, startChar, endLine, endChar, sent) },
            { actions, why ->
                val usable = actions.orEmpty().filter { it.disabled == null }
                    .sortedWith(compareByDescending<CodeAction> { it.isQuickFix }.thenByDescending { it.preferred })
                when {
                    actions == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                    usable.isEmpty() -> toast(context.getString(R.string.lsp_no_fixes_here))
                    else -> chooseAction(context.getString(R.string.lsp_quick_fix), usable)
                }
            },
            combine = { lists -> lists.flatten() },
        )
    }

    private fun chooseAction(title: String, actions: List<CodeAction>) {
        val shown = actions.take(LspTuning.current.listed)
        choose(title, shown.map { (if (it.preferred) "\u2605 " else "") + it.title }) { applyAction(shown[it]) }
    }

    /** Asks for the whole-file actions of [kind] (organizing imports, fixing everything that can be) and makes the first one. */
    private fun sourceAction(kind: String, nothing: String) {
        val cur = current ?: return
        flush()
        val end = Lsp.position(editor.text, editor.text.length)
        ask(
            cur, LspServerSettings.Feature.CODE_ACTIONS, { it.codeAction },
            { c -> c.codeActions(cur.uri, 0, 0, end.first, end.second, emptyList(), listOf(kind)) },
            { actions, why ->
                // Several servers offer the same kind (TypeScript and ESLint both fix all): the ones that already carry
                // their changes come first, and the next is tried when one turns out to change nothing.
                val usable = actions.orEmpty().filter { it.disabled == null }
                    .sortedBy { if (it.edit != null) 0 else if (it.command != null) 1 else 2 }
                when {
                    actions == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                    usable.isEmpty() -> toast(nothing)
                    else -> applyFirst(usable, 0, nothing)
                }
            },
            combine = { lists -> lists.flatten() },
        )
    }

    private fun applyFirst(list: List<CodeAction>, at: Int, nothing: String) {
        applyAction(list[at]) { if (at + 1 < list.size) applyFirst(list, at + 1, nothing) else toast(nothing) }
    }

    /**
     * Makes what [action] does: asks the server for its changes when it has none yet, makes them, and runs its command.
     * [ifNothing] is called, in place of the message, when the action turned out to change nothing.
     */
    private fun applyAction(action: CodeAction, ifNothing: (() -> Unit)? = null) {
        val cur = current ?: return
        popup.dismiss()
        if (action.disabled != null) {
            toast(action.disabled.ifBlank { context.getString(R.string.lsp_not_available_here) })
            return
        }
        flush()
        val before = editor.text.toString()
        ask(cur, LspServerSettings.Feature.CODE_ACTIONS, { it.codeAction }, { c -> (action.owner ?: c).resolveAction(action) }, { resolved, why ->
            when {
                resolved == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                current?.uri != cur.uri || editor.text.toString() != before ->
                    toast(context.getString(R.string.lsp_text_changed_while_working))
                else -> {
                    val edit = resolved.edit
                    val applied = if (edit != null) applyChanges(cur, before, edit) else null
                    val command = resolved.command
                    if (command != null) {
                        ask(cur, null, { true }, { c -> (resolved.owner ?: action.owner ?: c).executeCommand(command) }, { _, problem ->
                            if (problem != null) toast(problem)
                        }, firstOnly = true)
                    }
                    when {
                        applied != null && applied.skipped > 0 ->
                            toast(context.getString(if (applied.skipped == 1) R.string.lsp_done_skipped_one else R.string.lsp_done_skipped_many, applied.skipped))
                        applied != null || command != null -> toast(context.getString(R.string.lsp_done_cmd, action.title).take(80))
                        else -> ifNothing?.invoke() ?: toast(context.getString(R.string.lsp_nothing_to_change))
                    }
                }
            }
        }, firstOnly = true)
    }

    // ------------------------------------------------------------------ format and rename

    /** Replaces the text with [newText] as one undo step, changing only the stretch that differs, so folds and bookmarks stay. */
    private fun replaceText(newText: String): Boolean {
        val old = editor.text.toString()
        val splice = Lsp.splice(old, newText) ?: return false
        val cursor = splice.map(editor.selectionStart.coerceIn(0, old.length))
        editor.applyStep(TextEdit(splice.start, splice.end, splice.insert, cursor))
        return true
    }

    private fun format(quiet: Boolean) {
        val cur = current ?: return
        flush()
        val before = editor.text.toString()
        val (size, spaces) = host.indent()
        ask(cur, LspServerSettings.Feature.FORMATTING, { it.formatting }, { c -> c.formatting(cur.uri, size, spaces) }, firstOnly = true, done = { edits, why ->
            when {
                edits == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                current?.uri != cur.uri || editor.text.toString() != before ->
                    toast(context.getString(R.string.lsp_text_changed_while_working))
                edits.isEmpty() -> if (!quiet) toast(context.getString(R.string.lsp_nothing_to_format))
                else -> toast(context.getString(if (replaceText(Lsp.applyEdits(before, edits))) R.string.lsp_formatted else R.string.lsp_already_formatted))
            }
        })
    }

    private fun formatSelection() {
        val cur = current ?: return
        flush()
        val before = editor.text.toString()
        val a = minOf(editor.selectionStart, editor.selectionEnd)
        val b = maxOf(editor.selectionStart, editor.selectionEnd)
        val (startLine, startChar) = Lsp.position(before, a)
        val (endLine, endChar) = Lsp.position(before, b)
        val (size, spaces) = host.indent()
        ask(
            cur, LspServerSettings.Feature.FORMATTING, { it.rangeFormatting },
            { c -> c.rangeFormatting(cur.uri, startLine, startChar, endLine, endChar, size, spaces) }, firstOnly = true, done = { edits, why ->
            when {
                edits == null -> toast(why ?: context.getString(R.string.lsp_server_no_answer))
                current?.uri != cur.uri || editor.text.toString() != before ->
                    toast(context.getString(R.string.lsp_text_changed_while_working))
                edits.isEmpty() -> toast(context.getString(R.string.lsp_nothing_to_format))
                else -> toast(context.getString(if (replaceText(Lsp.applyEdits(before, edits))) R.string.lsp_formatted else R.string.lsp_already_formatted))
            }
        })
    }

    /** True when a save should format the file first: the choice is on and the file's server can format. */
    fun formatsOnSave(): Boolean {
        val cur = current ?: return false
        if (!watching || host.readOnly() || !ui.formatOnSave) return false
        val s = stateOf(cur)
        return s.phase == LspManager.Phase.READY && s.capabilities?.formatting == true
    }

    /** Formats the file, then calls [done] exactly once: also when the server is slow (it is given a few seconds) or has nothing to say. */
    fun formatThen(done: () -> Unit) {
        val cur = current
        if (cur == null) {
            done()
            return
        }
        var finished = false
        var giveUp: Runnable? = null
        val finish = {
            if (!finished) {
                finished = true
                giveUp?.let { handler.removeCallbacks(it) }
                done()
            }
        }
        giveUp = Runnable { finish() }
        handler.postDelayed(giveUp, LspTuning.current.formatMs)
        flush()
        val before = editor.text.toString()
        val (size, spaces) = host.indent()
        ask(cur, LspServerSettings.Feature.FORMATTING, { it.formatting }, { c -> c.formatting(cur.uri, size, spaces) }, firstOnly = true, done = { edits, _ ->
            if (!finished && !edits.isNullOrEmpty() && current?.uri == cur.uri && editor.text.toString() == before) {
                replaceText(Lsp.applyEdits(before, edits))
            }
            finish()
        })
    }

    private fun rename() {
        val cur = current ?: return
        val word = wordAt(editor.text, editor.selectionStart)
        if (word.isEmpty()) {
            toast(context.getString(R.string.lsp_cursor_on_name_first))
            return
        }
        val input = EditText(context).apply {
            setText(word)
            setSelection(0, word.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
        }
        AppTheme.dialogBuilder(context)
            .setTitle(context.getString(R.string.lsp_rename_title, word))
            .setView(input)
            .setPositiveButton(context.getString(R.string.common_rename)) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && name != word && name.none { it.isWhitespace() }) renameTo(cur, name)
            }
            .setNegativeButton(context.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, context) }
    }

    private fun renameTo(cur: Ident, name: String) {
        flush()
        val before = editor.text.toString()
        val (line, character) = Lsp.position(before, editor.selectionStart)
        ask(cur, null, { it.rename }, { c -> c.rename(cur.uri, line, character, name) }, firstOnly = true, done = ask@{ changes, why ->
            if (changes == null) {
                toast(why ?: context.getString(R.string.lsp_server_no_answer))
                return@ask
            }
            if (changes.isEmpty()) {
                toast(context.getString(R.string.lsp_renamed_nothing))
                return@ask
            }
            if (current?.uri != cur.uri || editor.text.toString() != before) {
                toast(context.getString(R.string.lsp_text_changed_no_rename))
                return@ask
            }
            val r = applyChanges(cur, before, changes)
            val said = StringBuilder("Renamed ${r.places} place${if (r.places == 1) "" else "s"} here")
            if (r.otherFiles > 0) said.append(" and ${r.otherPlaces} in ${r.otherFiles} other open file${if (r.otherFiles == 1) "" else "s"}")
            if (r.skipped > 0) said.append(". ${r.skipped} file${if (r.skipped == 1) " that is" else "s that are"} not open ${if (r.skipped == 1) "was" else "were"} not changed")
            toast(said.toString())
        })
    }

    /** The name the cursor is in or right after, or "". */
    private fun wordAt(text: CharSequence, at: Int): String {
        val (a, b) = wordBounds(text, at)
        return text.subSequence(a, b).toString()
    }

    /** Where the name at [at] begins and ends; both are [at] when it is not on a name. */
    private fun wordBounds(text: CharSequence, at: Int): Pair<Int, Int> {
        val i = at.coerceIn(0, text.length)
        var a = i
        var b = i
        while (a > 0 && isName(text[a - 1])) a--
        while (b < text.length && isName(text[b])) b++
        return a to b
    }

    private fun isName(c: Char) = c == '_' || c == '$' || c.isLetterOrDigit()

    // ------------------------------------------------------------------ small helpers

    /** A list in a dialog, with a filter box when it is long: [onPick] gets the place of the line tapped. */
    private fun choose(title: String, labels: List<String>, onPick: (Int) -> Unit) {
        if (labels.size > FilterList.FILTER_ABOVE) {
            FilterList.show(context, title, labels, onPick)
            return
        }
        AppTheme.dialogBuilder(context)
            .setTitle(title)
            .setItems(labels.toTypedArray()) { _, which -> onPick(which) }
            .setNegativeButton(context.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, context) }
    }

    private fun copy(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.lsp_server_title), text))
        toast(context.getString(R.string.common_copied))
    }

    private fun browse(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            toast(context.getString(R.string.lsp_no_app_open_link))
        }
    }

    private fun toast(message: String) = Toast.makeText(context, context.ui(message), Toast.LENGTH_SHORT).show()

    private companion object {
        /** The languages a server was offered for since the app started. */
        val offered = HashSet<String>()

        /** A moment for the file to show and the keyboard to settle before the card comes up. */
        const val OFFER_DELAY_MS = 1_200L

        /** A text longer than this is not sent to a server. */

        /** How long after a card opens a scroll still moves it instead of closing it. */
        const val SETTLE_MS = 1_200L
    }
}
