package com.whatcode.assistant

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.EditText
import android.widget.ListAdapter
import com.whatcode.editor.CodeEditText
import com.whatcode.explorer.projectsHome
import com.whatcode.files.Projects
import com.whatcode.files.StorageAccess
import com.whatcode.lsp.Diagnostic
import com.whatcode.palette.Command
import com.whatcode.palette.SettingsPages
import com.whatcode.plugins.PluginHub
import com.whatcode.plugins.runtime.HookReply
import com.whatcode.plugins.runtime.NativeJsEngine
import com.whatcode.settings.AppearanceSettings
import com.whatcode.settings.AssistantActivity
import com.whatcode.settings.SettingsActivity
import com.whatcode.settings.UserThemes
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.ui.AccentRegistry
import com.whatcode.ui.ThemeFile
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** What the assistant needs from the main screen. */
interface AssistantApp {
    fun assistantCommands(): List<Command>

    /** The open folder when it is one of this phone, else null. */
    fun assistantFolder(): String?
    fun assistantFileName(): String
    fun assistantEditor(): CodeEditText
    fun assistantShowEditor()
    fun assistantOpenFile(path: String, line: Int): Boolean

    /** The text of the open file at [path], unsaved changes and all, or null when it is not open. */
    fun assistantBuffer(path: String): String?

    /** True when the file at [path] is open with changes that are not saved. */
    fun assistantUnsaved(path: String): Boolean

    /** See [ContextCollector]; empty when no file is on screen. */
    fun assistantCodeContext(max: Int, tree: com.whatcode.lsp.HierarchyTree?): String

    /** Opens the folder at [path] in the editor. */
    fun assistantOpenFolder(path: String)

    /** Files or folders were made or removed: the file list is read again. */
    fun assistantFilesChanged()

    /** Shows the proposed changes for review. */
    fun assistantReview()

    /** Shows the agent's screen with [task] in its box, not yet sent. */
    fun assistantShowAgent(task: String)

    /** Lets the person choose a folder of this phone. */
    fun assistantPickFolder()

    /** Asks for a name, makes a project and opens it. */
    fun assistantNewProject()

    /** Gives the file at [path], holding [text], to its language server; false when none handles it. */
    fun assistantCheckCode(path: String, text: String): Boolean = false

    /** When the server last spoke about the file at [path] and what it said, or null while it has not. */
    fun assistantProblems(path: String): Pair<Long, List<Diagnostic>>? = null
}

/** Runs [block] on the main thread and waits for its result. */
internal fun <T> onMain(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    val result = AtomicReference<Result<T>>()
    val done = CountDownLatch(1)
    Handler(Looper.getMainLooper()).post {
        result.set(runCatching(block))
        done.countDown()
    }
    if (!done.await(10, TimeUnit.SECONDS)) throw ToolError("The app did not answer in time.")
    return result.get().getOrThrow()
}

/** The only things the assistant can do. Each becomes a [Step] that says what will happen before it does. */
class AppTools(
    private val sandbox: Sandbox,
    private val help: HelpPages,
    private val commandTimeoutMs: Long = 60_000,
    private val keepEnd: Boolean = false,
    /** Whether read_file puts the number of each line before it. */
    private val numbered: Boolean = false,
    /** Takes a picture that read_file opened, as a data URL; null when the model cannot see pictures. */
    private val onImage: ((String) -> Unit)? = null,
    /** Where commands left running are kept; null when there are none. */
    private val jobs: Jobs? = null,
    /** Set for the bubble, which gets the tools of the Assistant section and runs no commands; null for the agent. */
    val personal: android.content.Context? = null,
    /** The agent's own folder; null to work in the code editor's. */
    private val root: (() -> String?)? = null,
) {

    private var seen: List<Element> = emptyList()

    fun screens(): List<Pair<String, String>> =
        listOf("editor" to "Code editor", "settings" to "Settings") +
            SettingsPages.ALL.filter { it.first !in OWN_PAGES }

    fun commands(): List<Pair<String, String>> = onMain {
        Assistant.app()?.assistantCommands().orEmpty().filter { allowedCommand(it.id) }.map { it.id to it.title }
    }

    /** The pages that hold the assistant's own switches. */
    private fun ownPage(screen: Any?) = screen is AssistantActivity

    private fun allowedCommand(id: String) = !id.startsWith("assistant.") && !id.endsWith("AssistantActivity") && !id.endsWith("AgentSettingsActivity")

    fun helpIndex(): String = help.index()

    private fun offers() = onMain { PluginHub.runner(activity().applicationContext).offers() }

    /** The skills and tools of plugins, as the system message lists them. */
    fun pluginIndex(): String = buildString {
        for (from in offers()) {
            for (s in from.skills) append("skill ${from.plugin}/${s.name}: ${s.description}\n")
            for (t in from.tools) {
                append("$PLUGIN_PREFIX${from.plugin}/${t.name} {${t.args.entries.joinToString { "${it.key}: ${it.value}" }}}: ${t.description}\n")
            }
        }
    }

    private fun skill(name: String): Step {
        val skill = offers().firstNotNullOfOrNull { from ->
            from.skills.firstOrNull { "${from.plugin}/${it.name}" == name }
        } ?: throw ToolError("There is no such skill.")
        return Step(ActionKind.READ_FILES, "Use a plugin's skill", name) { skill.text }.apply { free = true }
    }

    private fun pluginTool(call: ToolCall): Step {
        val id = call.tool.removePrefix(PLUGIN_PREFIX)
        val (from, tool) = offers().firstNotNullOfOrNull { from ->
            from.tools.firstOrNull { "${from.plugin}/${it.name}" == id }?.let { from to it }
        } ?: throw ToolError("There is no such tool now.")
        val args = tool.args.keys.associateWith { call.arg(it) }
        val detail = "From the plugin ${from.pluginName}.\n" + args.entries.joinToString("\n") { "${it.key}: ${it.value}" }
        // What a plugin's function does cannot be known, so it is asked about every time.
        return Step(ActionKind.SENSITIVE, "Run ${from.pluginName}: ${tool.name}", detail) {
            val done = CountDownLatch(1)
            val answer = AtomicReference<HookReply?>()
            act {
                PluginHub.runner(activity().applicationContext).runTool(from.plugin, tool.name, args) {
                    answer.set(it)
                    done.countDown()
                }
            }
            var waited = 0
            while (!done.await(200, TimeUnit.MILLISECONDS)) {
                if (sandbox.stopped) throw ToolError("Stopped.")
                if (++waited >= TOOL_WAITS) throw ToolError("The plugin did not answer in 30 seconds.")
            }
            val reply = answer.get()
            if (reply == null || reply.failed) throw ToolError("The plugin's tool failed.")
            reply.answer?.toString() ?: "Done."
        }
    }

    private fun readHelp(page: String, part: Int): Step {
        val text = help.read(page, part)
        return Step(ActionKind.READ_FILES, "Read the help", page) { text }.apply { free = true }
    }

    /** Says which argument is missing, so that the model can send it, and not that a file is missing. */
    private fun required(call: ToolCall) {
        val name = REQUIRED[call.tool] ?: return
        if (call.arg(name).isBlank()) {
            val got = call.args.keys.joinToString().ifEmpty { "none" }
            throw ToolError("${call.tool} needs \"$name\" inside \"args\". Arguments received: $got.")
        }
    }

    fun plan(call: ToolCall): Step {
        if (personal != null && call.tool in COMMAND_TOOLS) throw ToolError("Commands are the agent's work: use hand_to_agent.")
        required(call)
        return build(call)
    }

    private fun build(call: ToolCall): Step = when (call.tool) {
        Engine.HELP_TOOL -> readHelp(call.arg("page"), call.arg("part").toIntOrNull() ?: 1)
        "open_screen" -> openScreen(call.arg("name"))
        "app_command" -> command(call.arg("id"))
        "read_screen" -> readScreen()
        "tap" -> tap(element(call.arg("element")))
        "long_press" -> tap(element(call.arg("element")), long = true)
        "scroll" -> scroll(call.arg("element"), call.arg("direction"))
        "add_theme" -> addTheme(call.arg("theme"), call.arg("use") == "true")
        "type_text" -> type(element(call.arg("element")), call.arg("text"))
        "insert_code" -> insert(call.arg("text"))
        "open_file" -> openFile(call.arg("path"), call.arg("line").toIntOrNull() ?: 0)
        "list_files" -> call.arg("path").let { path ->
            val files = files()
            Step(ActionKind.READ_FILES, "List a folder", files.resolve(path).path) { files.list(path) }
        }
        "read_file" -> readFile(call.arg("path"), call.arg("offset"), call.arg("limit"))
        "search", "glob" -> {
            val root = files().resolve("")
            val pattern = call.arg("pattern")
            val only = call.arg("glob")
            val grep = call.tool == "search"
            val detail = if (grep && only.isNotBlank()) "$pattern\nIn $only" else pattern
            Step(ActionKind.READ_FILES, if (grep) "Search the files" else "Find files", detail) {
                if (grep) Transcript.search(root, pattern, only) else Transcript.glob(root, pattern)
            }
        }
        "check_code" -> checkCode(call.arg("path"))
        "web_search" -> call.arg("query").let { query ->
            Step(ActionKind.WEB, "Search the web", query) { Web.search(query) { sandbox.stopped } }
        }
        "web_fetch" -> Web.address(call.arg("url")).toString().let { url ->
            Step(ActionKind.WEB, "Open a web page", url) { Web.fetch(url) { sandbox.stopped } }
        }
        "write_file" -> changing(saved(call.arg("path")).write(call.arg("path"), call.arg("content")))
        "create_folder" -> changing(files().createFolder(call.arg("path")))
        "create_project" -> project(call.arg("name"))
        "propose_edit" -> propose(call.arg("path"), call.arg("content"))
        "delete_file" -> changing(saved(call.arg("path")).delete(call.arg("path")))
        "run_command" -> shell(call.arg("command"), call.arg("background") == "true")
        "job_output" -> call.arg("id").let { id ->
            val wait = call.arg("wait").toIntOrNull() ?: 0
            Step(ActionKind.READ_FILES, "Read a background command", "Command $id") { jobs().output(id, wait) { sandbox.stopped } }
                .apply { free = true }
        }
        "job_stop" -> call.arg("id").let { id ->
            Step(ActionKind.READ_FILES, "Stop a background command", "Command $id") { jobs().stop(id) }.apply { free = true }
        }
        "run_code" -> code(call.arg("code"))
        "hand_to_agent" -> handOff(call.arg("task").trim())
        SKILL_TOOL -> skill(call.arg("name"))
        in PersonalTools.NAMES -> PersonalTools.step(personal ?: throw ToolError("There is no tool called ${call.tool}."), call)
        else ->
            if (call.tool.startsWith(PLUGIN_PREFIX)) pluginTool(call) else throw ToolError("There is no tool called ${call.tool}.")
    }

    private fun readFile(path: String, offset: String, limit: String): Step {
        val files = files()
        val file = files.resolve(path)
        if (file.extension.lowercase() in PICTURES && file.isFile) return readPicture(file)
        val most = if (offset.isBlank() && limit.isBlank()) ProjectFiles.MAX_BYTES else ProjectFiles.MAX_PART
        val text = onMain { Assistant.app()?.assistantBuffer(file.path) }?.take(ReviewController.MAX_BYTES.toInt())
            ?: files.read(path, most)
        var part = Transcript.lines(text, offset, limit)
        if (numbered) part = Transcript.numbered(part, offset.toIntOrNull()?.coerceAtLeast(1) ?: 1)
        return Step(ActionKind.READ_FILES, "Read " + file.name, "${file.path}\n\n$part") { part }
    }

    private fun checkCode(path: String): Step {
        val file = files().resolve(path)
        if (!file.isFile) throw ToolError("There is no such file.")
        return Step(ActionKind.READ_FILES, "Check " + file.name, file.path) {
            checked(file) ?: throw ToolError("No language server answered for ${file.name}.")
        }
    }

    /** What the language server says about [file] as it is on the disk; null when none could be asked. */
    fun checked(file: File): String? {
        if (!file.isFile || file.length() > ProjectFiles.MAX_BYTES) return null
        val text = file.readText()
        val found = CodeCheck.await(
            send = { onMain { Assistant.app()?.assistantCheckCode(file.path, text) == true } },
            read = { onMain { Assistant.app()?.assistantProblems(file.path) } },
            stopped = { sandbox.stopped },
        ) ?: return null
        return CodeCheck.report(file.name, found).ifEmpty { "The language server reports no errors in ${file.name}." }
    }

    private fun readPicture(file: File): Step {
        val take = onImage ?: throw ToolError("Pictures can only be read when the setting for models that see pictures is on.")
        if (file.length() > MAX_PICTURE) throw ToolError("That picture is too large to send.")
        val type = file.extension.lowercase().let { if (it == "jpg") "jpeg" else it }
        return Step(ActionKind.READ_FILES, "Look at " + file.name, file.path) {
            take("data:image/$type;base64," + Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
            "The picture ${file.name} is attached to the next message."
        }
    }

    /** [block] on the main thread, unless Stop was pressed while it waited its turn. */
    private fun <T> act(block: () -> T): T = onMain {
        if (sandbox.stopped) throw ToolError("Stopped.")
        block()
    }

    private fun activity(): Activity = Assistant.activity() ?: throw ToolError("The app is not on screen.")

    private fun app(): AssistantApp = Assistant.app() ?: throw ToolError("The code editor is not open.")

    private fun files() = ProjectFiles(File(onMain { root.let { if (it == null) app().assistantFolder() else it() } } ?: throw ToolError("No folder is open. Use create_project, or ask the person to open a folder of this phone.")))

    /** The folder's files, once [path] is known not to hold unsaved changes that writing to the disk would lose. */
    private fun saved(path: String): ProjectFiles {
        val files = files()
        val full = files.resolve(path).path
        if (onMain { app().assistantUnsaved(full) }) throw ToolError("That file has unsaved changes. Use propose_edit.")
        return files
    }

    private fun propose(path: String, content: String): Step {
        val file = files().resolve(path)
        if (file.isDirectory) throw ToolError("That is a folder.")
        val open = onMain { app().assistantBuffer(file.path) }
        val original = when {
            open != null -> open
            !file.exists() -> null
            else -> ReviewController.onDisk(file.path)?.first
                ?: throw ToolError("That file is too large or cannot be edited without changing its bytes.")
        }
        return Step(ActionKind.PROPOSE, "Propose changes to ${file.name}", "${file.path}\n\n$content") {
            val app = main()
            act {
                if (!Assistant.changes.propose(file.path, original, content)) {
                    throw ToolError("Nothing would change, or this file is still being reviewed.")
                }
                app.assistantReview()
            }
            "Shown to the person for review. Nothing has changed yet."
        }
    }

    private fun handOff(task: String): Step {
        if (task.isEmpty()) throw ToolError("Say what the task is.")
        return Step(ActionKind.NAVIGATE, "Open the agent with this task", task) {
            val app = main()
            act { app.assistantShowAgent(task) }
            "The task is in the agent's box. It starts when the person taps Send."
        }
    }

    /** [step], after which the file list is read again. */
    private fun changing(step: Step) = Step(step.kind, step.title, step.detail) {
        val result = step.run()
        onMain { Assistant.app()?.assistantFilesChanged() }
        result
    }

    private fun project(name: String): Step {
        if (name.isBlank()) throw ToolError("Give the project a name.")
        if (!StorageAccess.granted(activity())) {
            throw ToolError("WhatCode needs access to all files first. Turn it on in the system settings, then ask again.")
        }
        val home = projectsHome()
        return Step(ActionKind.CREATE_FILE, "Create project $name", "Makes ${File(home, name.trim()).path} and opens it.") {
            val folder = Projects.create(home, name)
            val app = main()
            act { app.assistantOpenFolder(folder.absolutePath) }
            settle()
            "Created and opened ${folder.path}. Paths are now relative to it."
        }
    }

    private fun openScreen(name: String): Step {
        if (name == "back") {
            return Step(ActionKind.NAVIGATE, "Go back", "Press Back on the screen you are on.") {
                @Suppress("DEPRECATION")
                act { activity().onBackPressed() }
                settle()
                "Went back."
            }
        }
        val title = screens().firstOrNull { it.first == name }?.second ?: throw ToolError("There is no such screen.")
        return Step(ActionKind.NAVIGATE, "Open $title", "The app will show the $title screen.") {
            act {
                val from = activity()
                when (name) {
                    "editor" -> {
                        toMain(from)
                        Assistant.app()?.assistantShowEditor()
                    }
                    "settings" -> from.startActivity(Intent(from, SettingsActivity::class.java))
                    else -> from.startActivity(Intent().setClassName(from, "com.whatcode$name"))
                }
            }
            settle()
            "Opened $title."
        }
    }

    private fun toMain(from: Activity) {
        if (from is AssistantApp) return
        from.startActivity(
            Intent().setClassName(from, "com.whatcode.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    /** Brings the main screen to the front and waits until it is there. */
    private fun main(): AssistantApp {
        act { toMain(activity()) }
        repeat(30) {
            if (sandbox.stopped) throw ToolError("Stopped.")
            val there = onMain { Assistant.activity() as? AssistantApp }
            if (there != null) return there
            Thread.sleep(100)
        }
        throw ToolError("The code editor did not come to the front.")
    }

    private fun command(id: String): Step {
        if (!allowedCommand(id)) throw ToolError("The assistant cannot change its own settings.")
        val found = onMain { app().assistantCommands().firstOrNull { it.id == id } } ?: throw ToolError("There is no such command now.")
        return Step(Risk.appCommand(id), found.title, "Run the app command “${found.title}” ($id).") {
            val app = main()
            act {
                val now = app.assistantCommands().firstOrNull { it.id == id } ?: throw ToolError("That command is no longer there.")
                if (now.needsEditor) app.assistantShowEditor()
                now.run()
            }
            settle()
            "Ran ${found.title}."
        }
    }

    private fun readScreen(): Step {
        val elements = onMain { Screen.read(activity(), Assistant.layer()?.root) }
        val text = elements.joinToString("\n") { it.line() }.ifEmpty { "(nothing readable)" }
        return Step(ActionKind.READ_SCREEN, "Read the screen", text) {
            seen = elements
            text
        }
    }

    private fun element(number: String): Element =
        seen.firstOrNull { it.number == number.toIntOrNull() } ?: throw ToolError("Read the screen first, then use one of its numbers.")

    private fun here(element: Element): View {
        if (ownPage(activity())) throw ToolError("The assistant cannot change its own settings.")
        val view = element.view
        var above: Any? = view
        while (above is View) {
            if (above.tag == AgentScreen.TAG) throw ToolError("Only the person answers on the agent's screen.")
            if (above.tag == ReviewBar.TAG) throw ToolError("Only the person decides about proposed changes.")
            above = above.parent
        }
        if (view == null || !view.isAttachedToWindow || !view.isShown) throw ToolError("That is no longer on screen. Read the screen again.")
        return view
    }

    /** True when [view] still says what it said when it was read, so a reused row is not acted on by mistake. */
    private fun unchanged(element: Element, view: View) =
        Screen.read(activity(), Assistant.layer()?.root).any { it.view === view && it.label == element.label }

    private fun tap(element: Element, long: Boolean = false): Step {
        onMain { here(element) }
        val verb = if (long) "Long-press" else "Tap"
        return Step(ActionKind.CONTROL, "$verb “${element.label.take(40)}”", "$verb the ${element.role} “${element.label}”.", element.box, {
            act {
                val view = here(element)
                if (!unchanged(element, view)) throw ToolError("The screen changed. Read it again.")
                if (!press(view, long)) throw ToolError(if (long) "That cannot be long-pressed." else "That cannot be tapped.")
            }
            settle()
            if (long) "Long-pressed." else "Tapped."
        })
    }

    /**
     * Presses [start] or what holds it. A row of a list, as in menus and dialogs of choices, has no click of its own:
     * the list is told which row was pressed.
     */
    private fun press(start: View, long: Boolean): Boolean {
        var view = start
        while (true) {
            val parent = view.parent
            if (parent is AdapterView<*>) {
                val at = parent.getPositionForView(view)
                if (at == AdapterView.INVALID_POSITION || !view.isEnabled || (parent.adapter as? ListAdapter)?.isEnabled(at) == false) return false
                if (!long) return parent.performItemClick(view, at, parent.getItemIdAtPosition(at))
                return parent.onItemLongClickListener?.onItemLongClick(parent, view, at, parent.getItemIdAtPosition(at))
                    ?: view.performLongClick()
            }
            if (if (long) view.isLongClickable else view.isClickable) {
                return view.isEnabled && if (long) view.performLongClick() else view.performClick()
            }
            view = parent as? View ?: return false
        }
    }

    private fun scroll(number: String, direction: String): Step {
        val forward = when (direction) {
            "down", "right", "" -> true
            "up", "left" -> false
            else -> throw ToolError("The direction is up, down, left or right.")
        }
        val sideways = direction == "left" || direction == "right"
        val target = if (number.isBlank()) null else element(number)
        return Step(ActionKind.NAVIGATE, "Scroll ${direction.ifEmpty { "down" }}", "Scroll the screen to show more.") {
            act {
                val view = if (target != null) {
                    var v: View? = here(target)
                    while (v != null && !scrolls(v, sideways, forward)) v = v.parent as? View
                    v
                } else {
                    if (ownPage(activity())) throw ToolError("The assistant cannot change its own settings.")
                    findScrolling(Screen.windows(activity(), Assistant.layer()?.root).last(), sideways, forward)
                } ?: throw ToolError("Nothing there scrolls further that way.")
                val by = (if (sideways) view.width else view.height) * 3 / 4 * if (forward) 1 else -1
                when {
                    view is AbsListView && !sideways -> view.scrollListBy(by)
                    sideways -> view.scrollBy(by, 0)
                    else -> view.scrollBy(0, by)
                }
            }
            settle()
            "Scrolled. Read the screen again to see what is there."
        }
    }

    private fun scrolls(view: View, sideways: Boolean, forward: Boolean): Boolean {
        val step = if (forward) 1 else -1
        return if (sideways) view.canScrollHorizontally(step) else view.canScrollVertically(step)
    }

    private fun findScrolling(view: View, sideways: Boolean, forward: Boolean): View? {
        if (!view.isShown || view === Assistant.layer()?.root) return null
        if (view !is EditText && scrolls(view, sideways, forward)) return view
        val group = view as? ViewGroup ?: return null
        return (0 until group.childCount).firstNotNullOfOrNull { findScrolling(group.getChildAt(it), sideways, forward) }
    }

    /** Adds one of the person's themes, checked by the same reader as a theme typed or imported by hand. */
    private fun addTheme(json: String, use: Boolean): Step {
        val read = ThemeFile.read(json)
        read.error?.let { throw ToolError(it) }
        val theme = read.themes.singleOrNull() ?: throw ToolError("Add one theme at a time.")
        val context = activity().applicationContext
        val merged = ThemeFile.merge(UserThemes.load(context), read.themes)
        if (merged.dropped > 0) throw ToolError("There is no room for another theme. The person has to delete one first.")
        val replaces = merged.replaced > 0
        // Replacing a theme the person made cannot be undone, so it is always asked about.
        val kind = if (replaces) ActionKind.CHANGE_FILE else ActionKind.APP_ACTION
        val title = (if (replaces) "Replace the theme " else "Add the theme ") + theme.name
        return Step(kind, title, ThemeFile.writeOne(theme)) {
            act {
                val now = ThemeFile.merge(UserThemes.load(context), read.themes)
                if (now.dropped > 0 || (now.replaced > 0) != replaces) throw ToolError("The themes changed meanwhile. Try again.")
                UserThemes.save(context, now.list)
                if (use) {
                    AppearanceSettings(context).accent = AccentRegistry.from(ThemeFile.keyOf(theme.id))
                    // The main screen reads the theme when it is built; other screens do so when they are next opened.
                    (Assistant.activity() as? AssistantApp as? Activity)?.recreate()
                }
            }
            settle()
            if (use) "Added and chosen." else "Added. It is under Settings, Appearance, Your themes."
        }
    }

    private fun type(element: Element, text: String): Step {
        onMain {
            val view = here(element)
            if (view is CodeEditText) throw ToolError("Use insert_code for the editor.")
            if (view !is EditText || Screen.secret(view)) throw ToolError("Text cannot be typed there.")
        }
        return Step(ActionKind.EDIT_TEXT, "Type into a field", "Replace the text of “${element.label}” with:\n\n$text", element.box, {
            act {
                val field = here(element) as EditText
                field.setText(text)
                field.setSelection(field.length())
            }
            "Typed."
        })
    }

    private fun insert(text: String): Step {
        if (text.isEmpty()) throw ToolError("There is nothing to insert.")
        val name = onMain { app().assistantFileName() }
        return Step(ActionKind.EDIT_TEXT, "Insert code into $name", "At the cursor, or over the selection:\n\n$text") {
            val app = main()
            act {
                if (app.assistantFileName() != name) throw ToolError("Another file is on screen now.")
                app.assistantShowEditor()
                val editor = app.assistantEditor()
                if (!editor.isEnabled || editor.keyListener == null) throw ToolError("The file is read-only.")
                val a = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
                val b = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
                editor.text.replace(a, b, text)
            }
            "Inserted. It can be undone."
        }
    }

    private fun openFile(path: String, line: Int): Step {
        val file = files().resolve(path)
        if (!file.isFile) throw ToolError("There is no such file.")
        return Step(ActionKind.NAVIGATE, "Open ${file.name}", file.path + if (line > 0) " at line $line" else "") {
            val app = main()
            if (!act { app.assistantOpenFile(file.path, line) }) throw ToolError("The file could not be opened.")
            settle()
            "Opened."
        }
    }

    /** Runs a hook of the person in the built-in Linux, with FILE set to [file]. True with its words when it passed. */
    fun hook(command: String, file: File? = null): Pair<Boolean, String> {
        val context = activity().applicationContext
        if (!BuiltinEnv.isInstalled(context)) return false to "Hooks need the built-in terminal."
        val folder = files().resolve("").path
        val named = file?.let { "FILE='" + it.path.replace("'", "'\\''") + "'; export FILE; " }.orEmpty()
        val launch = BuiltinEnv.proot(context).launch(
            listOf("/bin/sh", "-c", named + command), cwd = folder, hostEnv = BuiltinEnv.hostEnv(), binds = listOf(folder),
        )
        val out = sandbox.process(launch.argv, launch.env, HOOK_MS, keepEnd = true)
        return out.endsWith("Exit code 0.") to out.removeSuffix("Exit code 0.").trim()
    }

    private fun jobs(): Jobs = jobs ?: throw ToolError("Commands cannot be left running here.")

    private fun shell(command: String, background: Boolean = false): Step {
        if (command.isBlank()) throw ToolError("The command is empty.")
        if (!com.whatcode.tools.Tools.on(com.whatcode.tools.Tool.TERMINAL)) {
            throw ToolError("Commands are off because the Terminal tool was removed in Settings > Tools.")
        }
        val context = (Assistant.window() ?: throw ToolError("The app is not on screen.")).applicationContext
        if (!BuiltinEnv.isInstalled(context)) throw ToolError("Commands need the built-in terminal. Set it up in the terminal first.")
        val folder = files().resolve("").path
        val detail = "$command\n\nRuns in the built-in Linux, in $folder. It can change files there and use the network."
        val files = files()
        val leaves = command.split(Regex("[ \t]+")).drop(1).any { word -> runCatching { files.resolve(word) }.isFailure }
        val kind = if (leaves) ActionKind.COMMAND else Risk.command(command)
        val jobs = if (background) jobs() else null
        return Step(kind, if (background) "Run a command in the background" else "Run a command", detail) {
            val launch = BuiltinEnv.proot(context).launch(
                listOf("/bin/sh", "-c", command), cwd = folder, hostEnv = BuiltinEnv.hostEnv(), binds = listOf(folder),
            )
            if (jobs == null) {
                sandbox.process(launch.argv, launch.env, commandTimeoutMs, keepEnd)
            } else {
                val id = jobs.start(command, launch.argv, launch.env)
                "Started as background command $id. Read it with job_output."
            }
        }
    }

    private fun code(source: String): Step {
        if (source.isBlank()) throw ToolError("The code is empty.")
        if (!NativeJsEngine.available) throw ToolError("Running code is not possible on this phone.")
        return Step(ActionKind.RUN_CODE, "Run JavaScript", "$source\n\nRuns with no files and no network, for at most 5 seconds.") {
            sandbox.code(source)
        }
    }

    /** Gives a new screen time to arrive before the next step looks at it. */
    private fun settle() = Thread.sleep(SETTLE_MS)

    companion object {
        const val SKILL_TOOL = "use_skill"
        const val PLUGIN_PREFIX = "plugin:"
        private val REQUIRED = mapOf(
            "read_file" to "path", "write_file" to "path", "delete_file" to "path", "propose_edit" to "path",
            "open_file" to "path", "create_folder" to "path", "check_code" to "path", "web_search" to "query", "web_fetch" to "url", "job_output" to "id", "job_stop" to "id", "run_command" to "command", "run_code" to "code",
        )
        private val COMMAND_TOOLS = setOf("run_command", "run_code", "job_output", "job_stop")
        private const val TOOL_WAITS = 150
        private const val HOOK_MS = 120_000L
        private val PICTURES = setOf("png", "jpg", "jpeg", "gif", "webp")
        private const val MAX_PICTURE = 4_000_000L
        private val OWN_PAGES = setOf(".settings.AssistantActivity", ".settings.AgentSettingsActivity")
        private const val SETTLE_MS = 450L
    }
}
