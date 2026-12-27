package com.whatcode.assistant

import org.eclipse.jgit.api.Git
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.whatcode.ErrorLog
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.plugins.runtime.NativeJsEngine
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The agent's state, which outlives its screen: the session, the task that runs, the question being asked and what
 * can be undone. Everything here is read and changed on the main thread.
 */
object AgentRun {

    private val ui = Handler(Looper.getMainLooper())

    /** The screen, told to draw again after any change. */
    var changed: () -> Unit = {}

    var session = AgentSession(System.currentTimeMillis())
        private set
    var working: String? = null
        private set
    var pending: Pending? = null
        private set
    var asking: Asking? = null
        private set

    private var folder: String? = null

    /** The folder the agent works on, or null when none it can use is open. */
    val project: String? get() = folder

    /** The last few actions of the helper that is running. */
    val live = ArrayList<String>()

    private val declined = HashSet<String>()

    /** The open folder, when it is in no Git repository and the person has not said no to making one. */
    fun needsGit(): String? = folder?.takeIf { path -> path !in declined && generateSequence(File(path)) { it.parentFile }.none { File(it, ".git").exists() } }

    fun initGit(context: Context, path: String, yes: Boolean) {
        if (!yes) {
            declined.add(path)
            return
        }
        val done = runCatching { Git.init().setDirectory(File(path)).call().close() }
        add(context, "step", if (done.isSuccess) "Initialized a Git repository." else "Git could not be set up: ${done.exceptionOrNull()?.message}")
    }
    private var opened = false
    private var engine: Engine? = null
    private var sandbox: Sandbox? = null
    private var http: HttpsHostHttp? = null
    private var run = 0
    @Volatile private var rest = false

    const val REVIEW = "Review "

    /** Accepts this file and the others the plan names, for the task that runs. */
    fun acceptRest() {
        rest = true
        answer(Decision.ACCEPT)
    }

    /** Each file as it was before the agent first wrote or deleted it in this task; null when it did not exist. */
    private val before = LinkedHashMap<File, ByteArray?>()
    val undoable: Int get() = before.size

    private fun home(context: Context): File {
        val name = MessageDigest.getInstance("SHA-256").digest(folder.orEmpty().toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "agent/$name").apply { mkdirs() }
    }

    private fun memoryFile(context: Context) = File(home(context), "memory.md")

    /** Shows the latest session of the folder that is open, unless a task is running. */
    fun open(context: Context) {
        if (working != null) return
        val now = Assistant.app()?.assistantFolder()
        if (opened && now == folder) return
        opened = true
        folder = now
        before.clear()
        session = sessions(context).firstOrNull() ?: AgentSession(System.currentTimeMillis())
        changed()
    }

    fun sessions(context: Context): List<AgentSession> = home(context).listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        .mapNotNull { AgentSession.read(it.readText()) }.sortedByDescending { it.id }

    fun show(chosen: AgentSession) {
        if (working != null) return
        session = chosen
        before.clear()
        changed()
    }

    fun memory(context: Context): String = memoryFile(context).let { if (it.isFile) it.readText() else "" }

    fun setMemory(context: Context, text: String) = memoryFile(context).writeText(text.take(MAX_MEMORY))

    private fun save(context: Context) {
        if (session.lines.isEmpty()) return
        runCatching {
            File(home(context), "${session.id}.json").writeText(session.write())
            home(context).listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }
                .drop(MAX_SESSIONS).forEach { it.delete() }
        }
    }

    private fun add(context: Context, who: String, text: String) {
        session.add(who, text)
        save(context)
        changed()
    }

    fun answer(decision: Decision) {
        val asked = pending ?: return
        pending = null
        asked.decision = decision
        asked.answered.countDown()
        changed()
    }

    fun reply(words: String) {
        val open = asking ?: return
        open.answer(words)
        if (open.finished) asking = null
        changed()
    }

    fun stop() {
        if (working == null) return
        run++
        engine?.stop()
        helper?.stop()
        sandbox?.stop()
        http?.cancel()
        asking?.cancel()
        asking = null
        answer(Decision.DENY)
        live.clear()
        engine = null
        working = null
        session.add("step", "Stopped.")
        changed()
    }

    /** Puts back what the last task wrote or deleted. Commands are not undone. */
    fun undo(context: Context) {
        if (working != null || before.isEmpty()) return
        var failed = 0
        for ((file, bytes) in before) {
            val done = runCatching {
                if (bytes == null) {
                    if (file.isFile && !file.delete()) throw IOException()
                } else {
                    file.parentFile?.mkdirs()
                    file.writeBytes(bytes)
                }
            }
            if (done.isFailure) failed++
        }
        val count = before.size
        before.clear()
        Assistant.app()?.assistantFilesChanged()
        add(context, "step", if (failed == 0) "Put $count files back." else "$failed of $count files could not be put back.")
    }

    /** The engine of the helper that is running, so that Stop reaches it. */
    @Volatile private var helper: Engine? = null

    fun ask(context: Context, request: String): String? {
        if (working != null) return "The agent is still working."
        val app = context.applicationContext
        val settings = assistantSettings(app)
        settings.missing()?.let { return it }
        open(app)
        if (folder == null) return "Open a project folder of this phone first."
        val history = session.recent(HISTORY)
        before.clear()
        rest = false
        add(app, "you", request)
        val id = ++run
        val box = Sandbox(NativeJsEngine)
        val local = settings.endpoint?.local == true
        val wire = HttpsHostHttp(if (local) 600_000 else 120_000, loopbackHttp = true)
        sandbox = box
        http = wire
        working = "Thinking"
        changed()
        val help = assistantHelp(app)
        val tools = AppTools(box, help, commandTimeoutMs = 600_000, keepEnd = true)
        val stage = AgentStage(app, id, tools, AssistantClient(settings, wire), settings)
        val notes = memory(app)
        val permissions = assistantPermissions(app)
        Thread {
            try {
                val system = Protocol.agent(tools.helpIndex(), tools.pluginIndex())
                var body = request
                if (notes.isNotBlank()) body += "\n\n" + Protocol.data("Notes kept about this project", notes)
                if (history.isNotBlank()) body += "\n\n" + Protocol.data("Earlier in this session", history)
                val engine = Engine(stage, permissions, ROUNDS)
                onMain { if (id == run) this.engine = engine else engine.stop() }
                engine.run(system, body, "${settings.endpoint?.host} (${settings.model})")
            } catch (e: Exception) {
                ErrorLog.log(app, "Running the agent", e)
                val words = (e as? IOException)?.message?.ifBlank { null } ?: "That did not work. The error log has the details."
                ui.post { if (id == run) add(app, "step", words) }
            }
            ui.post {
                if (id != run) return@post
                working = null
                engine = null
                changed()
            }
        }.start()
        return null
    }

    private class AgentStage(
        private val context: Context,
        private val id: Int,
        private val tools: AppTools,
        private val client: AssistantClient,
        private val settings: AssistantSettings,
    ) : Stage {
        private var helpers = 0

        override fun did(call: ToolCall, result: String, ok: Boolean) = onMain {
            // A todo list and a helper show themselves.
            if (id == run && call.tool != TODO && !(call.tool == SubAgent.TOOL && ok)) {
                add(context, if (ok) "tool" else "fail", Transcript.label(call) + "\n" + Transcript.summary(call, result, ok))
            }
        }

        private fun todo(list: String): Step = Step(ActionKind.MEMORY, "Update the task list", list) {
            onMain { if (id == run) add(context, "todo", list.trim()) }
            "Shown."
        }.also { it.free = true }

        private fun edit(call: ToolCall): Step {
            val file = ProjectFiles(project()).resolve(call.arg("path"))
            if (!file.isFile || file.length() > MAX_KEPT) throw ToolError("There is no such file that can be edited.")
            val text = Transcript.edit(file.readText(), call.arg("old"), call.arg("new"), call.arg("all") == "true")
            return plan(ToolCall("write_file", mapOf("path" to call.arg("path"), "content" to text)))
        }
        private var plan: AgentPlan? = null
        private var planFolder: String? = null
        private var planFiles = emptySet<String>()

        private fun project(): File = File(onMain { Assistant.app()?.assistantFolder() } ?: throw ToolError("No folder is open."))

        override fun plan(call: ToolCall): Step = when (call.tool) {
            AgentPlan.TOOL -> approval(AgentPlan.from(call))
            "remember" -> remember(call.arg("note"))
            TODO -> todo(call.arg("todos"))
            "edit_file" -> edit(call)
            SubAgent.TOOL -> delegate(SubAgent.from(call))
            else -> {
                if (call.tool !in TOOLS && !call.tool.startsWith(AppTools.PLUGIN_PREFIX)) {
                    throw ToolError("The agent has no tool called ${call.tool}. Moving around the app is the orb's work.")
                }
                covered(call, tools.plan(call))
            }
        }

        private fun delegate(sub: SubAgent): Step {
            if (helpers >= SubAgent.MAX_PER_TASK) throw ToolError("No more than ${SubAgent.MAX_PER_TASK} helpers for one task.")
            val model = if (sub.strong) settings.model else settings.smallModel.ifEmpty { settings.model }
            val host = (if (sub.strong) settings.endpoint else settings.smallEndpoint)?.host
            val destination = "$host ($model)"
            return Step(ActionKind.SUBAGENT, "Start a ${sub.title}", "To $destination\n\n${sub.task}") {
                helpers++
                val root = project()
                val web = if (sub.kind == SubAgent.Kind.WEB) {
                    WebTester(Assistant.activity() ?: throw ToolError("The app is not on screen."), root)
                } else {
                    null
                }
                val stage = HelperStage(sub, web)
                onMain { live.clear() }
                val engine = Engine(stage, assistantPermissions(context), SubAgent.ROUNDS)
                helper = engine
                try {
                    if (id != run) engine.stop()
                    // The request was approved with this step, so it is not asked about twice.
                    engine.run(sub.system(), sub.task, destination)
                } finally {
                    helper = null
                    web?.close()
                }
                val report = stage.report.ifEmpty { "The helper gave no report." }
                val shots = web?.shots?.map { it.path }.orEmpty()
                onMain {
                    live.clear()
                    if (id == run) {
                        val meta = "${sub.title} · ${stage.done.size} tool uses"
                        val head = "Task(${sub.task.lineSequence().first().take(60)})"
                        add(context, "sub", (listOf(head, meta) + stage.done + "" + report + shots.map { SHOT + it }).joinToString("\n"))
                    }
                }
                report
            }
        }

        /** The same questions and screen as the agent, with the tools of one kind of helper. */
        private inner class HelperStage(private val sub: SubAgent, private val web: WebTester?) : Stage {
            var report = ""
                private set
            val done = ArrayList<String>()

            override fun did(call: ToolCall, result: String, ok: Boolean) {
                val line = (if (ok) "· " else "✗ ") + Transcript.label(call)
                done.add(line)
                onMain {
                    live.add(line)
                    while (live.size > 3) live.removeAt(0)
                    if (id == run) changed()
                }
            }

            override fun plan(call: ToolCall): Step {
                if (call.tool !in sub.kind.tools) throw ToolError("This helper has no tool called ${call.tool}.")
                // File changes and commands go the agent's way, so they are reviewed and can be undone.
                return if (call.tool in WEB_TOOLS) web!!.plan(call) else this@AgentStage.plan(call)
            }

            override fun ask(step: Step): Decision =
                if (step.kind == ActionKind.SEND) Decision.ACCEPT else this@AgentStage.ask(step)

            override fun questions(questions: List<UserQuestion>): List<String>? = null

            override fun model(messages: List<ChatMessage>): Answer = client.ask(Prepared("", messages), small = !sub.strong)

            override fun say(text: String) {
                report = text
            }

            override fun working(title: String) = onMain {
                if (id == run) {
                    working = "${sub.kind.label}: $title"
                    changed()
                }
            }
        }

        private fun approval(asked: AgentPlan): Step {
            val root = project()
            val files = ProjectFiles(root)
            val full = asked.files.map { files.resolve(it).path }.toSet()
            return Step(ActionKind.PLAN, "Approve this plan", asked.detail()) {
                plan = asked
                planFolder = root.path
                planFiles = full
                "Approved. Go on without asking again."
            }
        }

        private fun covered(call: ToolCall, step: Step): Step {
            val writes = call.tool == "write_file" || call.tool == "delete_file"
            val file = if (writes) ProjectFiles(project()).resolve(call.arg("path")) else null
            val approved = plan != null && planFolder == project().path && when (call.tool) {
                "write_file" -> file?.path in planFiles
                "run_command" -> call.arg("command").trim().let { it in plan!!.commands && !AgentPlan.destructive(it) }
                else -> false
            }
            if (file == null) return step.also { if (approved) it.free = true }
            val write = call.tool == "write_file"
            val title = if (write) REVIEW + file.name else step.title
            val detail = if (write) changes(file, call.arg("content")) else step.detail
            return Step(ActionKind.REVIEW, title, detail) {
                keep(file)
                step.run()
            }.also { it.free = write && approved && rest }
        }

        /** What writing [content] to [file] changes, line by line. */
        private fun changes(file: File, content: String): String {
            if (file.isFile && file.length() > MAX_KEPT) return "${file.path}\n\nToo large to compare. New content:\n$content"
            val old = if (file.isFile) file.readText() else null
            val text = PendingFile(file.path, old, content).hunks.joinToString("\n\n") { hunk ->
                (listOf("Line ${hunk.start + 1}") + hunk.removed.map { "- $it" } + hunk.added.map { "+ $it" }).joinToString("\n")
            }
            val cut = if (text.length > MAX_SHOWN) "\n… ${text.length - MAX_SHOWN} more characters not shown" else ""
            return file.path + "\n\n" + text.take(MAX_SHOWN) + cut
        }

        /** Remembers what [file] held, so that the task can be undone. */
        private fun keep(file: File) {
            if (file.isDirectory || (file.isFile && file.length() > MAX_KEPT)) return
            val bytes = if (file.isFile) file.readBytes() else null
            onMain { if (id == run && file !in before) before[file] = bytes }
        }

        private fun remember(note: String): Step {
            val line = note.trim().replace('\n', ' ')
            if (line.isEmpty() || line.length > 500) throw ToolError("A note is 1 to 500 characters.")
            return Step(ActionKind.MEMORY, "Remember about this project", line) {
                onMain {
                    val old = memory(context)
                    if (old.length + line.length + 3 > MAX_MEMORY) throw ToolError("The notes are full. The person can shorten them.")
                    setMemory(context, old + "- " + line + "\n")
                }
                "Kept."
            }
        }

        override fun ask(step: Step): Decision {
            val asked = Pending(step)
            val shown = onMain {
                if (id == run) {
                    pending = asked
                    changed()
                }
                id == run
            }
            if (!shown) return Decision.DENY
            asked.answered.await()
            return asked.decision
        }

        override fun questions(questions: List<UserQuestion>): List<String>? {
            val open = Asking(questions)
            val shown = onMain {
                if (id == run) {
                    asking = open
                    changed()
                }
                id == run
            }
            if (!shown) return null
            open.done.await()
            return if (open.finished) open.answers() else null
        }

        override fun model(messages: List<ChatMessage>): Answer = client.ask(Prepared("", messages))

        override fun say(text: String) = onMain { if (id == run) add(context, "agent", text) }

        override fun working(title: String) = onMain {
            if (id == run) {
                working = title
                changed()
            }
        }
    }

    private val TOOLS = setOf(
        Engine.HELP_TOOL, AppTools.SKILL_TOOL, "list_files", "read_file", "write_file", "create_folder", "delete_file",
        "propose_edit", "run_command", "run_code", "search", "glob",
    )
    private const val TODO = "todo_write"
    const val SHOT = "screenshot: "
    private const val ROUNDS = 40
    private const val HISTORY = 6_000
    private const val MAX_MEMORY = 6_000
    private const val MAX_SESSIONS = 30
    private const val MAX_SHOWN = 30_000
    private const val MAX_KEPT = 2_000_000L
}
