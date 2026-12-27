package com.whatcode.assistant

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ErrorLog
import com.whatcode.git.GitUi
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.hosting.savedValues
import com.whatcode.plugins.runtime.NativeJsEngine
import com.whatcode.remote.KeystoreLock
import com.whatcode.remote.RemoteStore
import com.whatcode.settings.AssistantActivity
import com.whatcode.ui.AppTheme
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch

/** The saved choices, with the key in the file that is left out of every backup and locked in the Android Keystore. */
fun assistantSettings(context: Context): AssistantSettings =
    AssistantSettings(savedValues(context, AssistantSettings.FILE), savedValues(context, RemoteStore.PRIVATE_FILE), KeystoreLock())

/** The pages of the app's help, from the assets. */
private fun helpPages(context: Context): HelpPages = assistantHelp(context)

fun assistantHelp(context: Context): HelpPages {
    val names by lazy {
        val assets = context.assets
        assets.list(HelpPages.FOLDER).orEmpty().flatMap { folder ->
            assets.list("${HelpPages.FOLDER}/$folder").orEmpty().map { "$folder/$it" }
        }
    }
    return HelpPages({ names }) { name ->
        runCatching { context.assets.open("${HelpPages.FOLDER}/$name").bufferedReader().use { it.readText() } }.getOrNull()
    }
}

fun assistantPermissions(context: Context) = Permissions(savedValues(context, Permissions.FILE))

/** A question waiting for the person's answer. */
class Pending(val step: Step) {
    var decision = Decision.DENY
    val answered = CountDownLatch(1)
}

/**
 * The assistant of the whole app. It holds what outlives a screen (whether the orb is open, the task that runs, the
 * words being said, the question being asked); each screen's [Overlay] only shows it. Everything here is read and
 * changed on the main thread.
 */
object Assistant {

    private val ui = Handler(Looper.getMainLooper())
    private var current = WeakReference<Activity>(null)
    private var main = WeakReference<Activity>(null)
    private var overlay: Overlay? = null

    var active = false
        private set
    val talk = Talk()

    /** Changes proposed to files, waiting for the person on the editor screen. */
    val changes = PendingChangeSet()

    /** What the task is doing now, or null when none runs. */
    var working: String? = null
        private set
    var pending: Pending? = null
        private set

    /** The assistant's own questions, while the person answers them. */
    var asking: Asking? = null
        private set

    /** A button under the words: its label and what it does. */
    var offer: Pair<String, () -> Unit>? = null
        private set

    /** A call or type hierarchy the next typed request is about. */
    var attached: com.whatcode.lsp.HierarchyTree? = null

    private var engine: Engine? = null
    private var sandbox: Sandbox? = null
    private var http: HttpsHostHttp? = null

    /** Grows with every task, so that a stopped one cannot speak or ask afterwards. */
    private var run = 0

    fun activity(): Activity? = current.get()
    fun app(): AssistantApp? = main.get() as? AssistantApp
    fun layer() = overlay
    fun enabled(context: Context) = assistantSettings(context).enabled
    fun busy() = working != null

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                current = WeakReference(activity)
                if (activity is AssistantApp) main = WeakReference(activity)
                // After the screen has set up its own views, so that the orb lies over them.
                ui.post { if (current.get() === activity) refresh() }
            }

            override fun onActivityPaused(activity: Activity) {
                if (overlay?.activity === activity) {
                    overlay?.remove()
                    overlay = null
                }
                if (current.get() === activity) current = WeakReference(null)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** Puts the orb on the screen in front, or takes it away, and draws the present state. */
    fun refresh() {
        val activity = current.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        // The agent's screen has its own box to type in, and the orb must not press its buttons.
        if (!enabled(activity) || activity is AgentActivity) {
            if (busy() && activity !is AgentActivity) stop()
            active = false
            overlay?.remove()
            overlay = null
            return
        }
        if (overlay?.activity !== activity) {
            overlay?.remove()
            overlay = Overlay(activity)
        }
        overlay?.render()
    }

    fun toggle() {
        active = !active
        if (!active) attached = null
        if (!active && !busy()) {
            talk.clear()
            offer = null
        }
        refresh()
    }

    /** Back closes assistant mode, or stops the task that runs; false when there was nothing to close. */
    fun back(): Boolean {
        if (busy()) stop() else if (active) toggle() else return false
        return true
    }

    /** Says [words] of the app's own in the bubble. */
    fun tell(words: String) {
        talk.say(words)
        offer = null
        refresh()
    }

    fun dismissWords() {
        talk.clear()
        offer = null
        refresh()
    }

    fun answer(decision: Decision) {
        val asked = pending ?: return
        pending = null
        asked.decision = decision
        asked.answered.countDown()
        refresh()
    }

    fun reply(words: String) {
        val open = asking ?: return
        open.answer(words)
        if (open.finished) asking = null
        refresh()
    }

    fun previousQuestion() {
        asking?.back()
        refresh()
    }

    /** Ends the task at once: nothing more runs, the request is dropped and running code or commands are killed. */
    fun stop() {
        if (!busy()) return
        run++
        engine?.stop()
        sandbox?.stop()
        http?.cancel()
        asking?.cancel()
        asking = null
        answer(Decision.DENY)
        engine = null
        working = null
        talk.say("Stopped.")
        refresh()
    }

    /** Opens the box to type a request about [tree]. */
    fun askAbout(tree: com.whatcode.lsp.HierarchyTree) {
        if (!active) toggle()
        attached = tree
        overlay?.ask()
    }

    /** [request] in the person's words, with [context] (screen or file text) marked as information. */
    fun ask(request: String, context: String = "", act: Boolean = true) {
        val tree = attached
        attached = null
        start(small = !act) { settings, stage, permissions, id ->
            val tools = stage.tools
            val system = Protocol.system(tools.commands(), tools.screens(), tools.helpIndex(), tools.pluginIndex())
            val where = onMain { describe() }
            var body = request + "\n\n" + Protocol.data("Where the person is", where)
            if (context.isNotEmpty()) body += "\n\n" + Protocol.data("What the person pointed at", context.take(settings.maxChars))
            var kind = ActionKind.SEND
            // A typed request is about the code on screen; a circled one is about the app.
            if (context.isEmpty() && act) {
                val code = onMain { codeContext(settings.maxChars - request.length, tree) }
                if (code.isNotEmpty()) {
                    body += "\n\n" + code
                    kind = ActionKind.SEND_CONTEXT
                }
            }
            val engine = Engine(stage, permissions)
            onMain { if (id == run) this.engine = engine else engine.stop() }
            engine.run(system, body, "${stage.endpoint?.host} (${stage.model})", act, kind)
        }
    }

    /**
     * Sends one prepared question, after the person says yes to the exact text. With [use], the answer is handed to it
     * (such as into the commit message box) and also shown.
     */
    fun ask(prepared: Prepared, use: ((String) -> Unit)? = null) {
        start(small = true) { _, stage, permissions, id ->
            val endpoint = stage.endpoint ?: return@start
            val send = Step(prepared.kind, prepared.title, prepared.preview(endpoint, stage.model)) { "" }
            if (!permissions.automatic(send.kind)) {
                val decision = stage.ask(send)
                if (decision == Decision.DENY) return@start stage.say("Nothing was sent.")
                if (decision == Decision.ALWAYS) permissions.set(send.kind, true)
            }
            stage.working("Thinking")
            val answer = stage.model(prepared.messages)
            stage.say(answer.text, keepWhole = true)
            if (answer.cut) stage.say("The answer stopped early because the service ran out of room.")
            if (use != null) onMain { if (id == run) use(answer.text) }
        }
    }

    private fun start(small: Boolean = false, task: (AssistantSettings, AppStage, Permissions, Int) -> Unit) {
        val activity = current.get() ?: return
        val app = activity.applicationContext
        if (busy()) {
            talk.say("I'm still working. Stop that task first.")
            refresh()
            return
        }
        val settings = assistantSettings(activity)
        talk.clear()
        offer = null
        val missing = settings.missing()
        if (missing != null) {
            talk.say(missing)
            offer = "Open settings" to {
                current.get()?.let { it.startActivity(Intent(it, AssistantActivity::class.java)) }
                Unit
            }
            refresh()
            return
        }
        val id = ++run
        val box = Sandbox(NativeJsEngine)
        val local = (if (small) settings.smallEndpoint else settings.endpoint)?.local == true
        val wire = HttpsHostHttp(if (local) LOCAL_READ_MS else READ_MS, loopbackHttp = true)
        sandbox = box
        http = wire
        working = thinking("Thinking", local)
        refresh()
        val stage = AppStage(id, settings, AppTools(box, helpPages(app)), AssistantClient(settings, wire), small)
        val permissions = assistantPermissions(app)
        Thread {
            try {
                task(settings, stage, permissions, id)
            } catch (e: Exception) {
                ErrorLog.log(app, "Running the assistant", e)
                val words = (e as? IOException)?.message?.ifBlank { null } ?: "That did not work. The error log has the details."
                ui.post { if (id == run) talk.add(words) }
            }
            ui.post {
                if (id != run) return@post
                working = null
                engine = null
                refresh()
            }
        }.start()
    }

    /** See [ContextCollector]; empty when the editor is not on screen. */
    fun codeContext(max: Int, tree: com.whatcode.lsp.HierarchyTree? = null): String =
        (current.get() as? AssistantApp)?.assistantCodeContext(max, tree).orEmpty()

    private fun describe(): String {
        val activity = current.get() ?: return "The app is not on screen."
        val app = activity as? AssistantApp ?: return "Screen: ${activity.javaClass.simpleName.removeSuffix("Activity")}"
        return "Screen: main. File: ${app.assistantFileName()}. Folder: ${app.assistantFolder() ?: "none"}"
    }

    /** The whole of an answer, to read at leisure, select and copy. */
    private fun showWhole(text: String) {
        val activity = current.get() ?: return
        val palette = AppTheme.palette(activity)
        val pad = GitUi.dp(activity, 20)
        val words = TextView(activity).apply {
            this.text = text
            textSize = 14f
            setTextColor(palette.text)
            setTextIsSelectable(true)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Full answer")
            .setView(ScrollView(activity).apply { addView(words) })
            .setNegativeButton("Close", null)
            .setPositiveButton("Copy") { _, _ -> GitUi.copy(activity, "assistant", text) }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    private class AppStage(
        private val id: Int,
        val settings: AssistantSettings,
        val tools: AppTools,
        private val client: AssistantClient,
        private val small: Boolean,
    ) : Stage {
        val endpoint: Endpoint? get() = if (small) settings.smallEndpoint else settings.endpoint
        val model: String get() = if (small) settings.smallModel.ifEmpty { settings.model } else settings.model

        override fun plan(call: ToolCall): Step = tools.plan(call)

        override fun ask(step: Step): Decision {
            val asked = Pending(step)
            val shown = onMain {
                if (id == run) {
                    pending = asked
                    refresh()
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
                    refresh()
                }
                id == run
            }
            if (!shown) return null
            open.done.await()
            return if (open.finished) open.answers() else null
        }

        override fun model(messages: List<ChatMessage>): Answer = client.ask(Prepared("", messages), small)

        override fun say(text: String) = say(text, keepWhole = false)

        /** With [keepWhole], or when there is code, the bubble also offers the whole answer to read and copy. */
        fun say(text: String, keepWhole: Boolean) = onMain {
            if (id == run) {
                talk.add(text)
                if (text.contains("```") || (keepWhole && talk.place.isNotEmpty())) offer = "Full answer" to { showWhole(text) }
                refresh()
            }
        }

        override fun working(title: String) = onMain {
            if (id == run) {
                working = thinking(title, endpoint?.local == true)
                refresh()
            }
        }
    }

    private const val READ_MS = 120_000

    /** A model on the phone may first have to be read from storage, and then writes slowly. */
    private const val LOCAL_READ_MS = 600_000

    private fun thinking(title: String, local: Boolean) =
        if (local && title == "Thinking") "Thinking. A model on this phone can take minutes" else title
}
