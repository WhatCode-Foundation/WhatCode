package com.whatcode.assistant

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.ui.ui
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.hosting.savedValues
import com.whatcode.plugins.runtime.NativeJsEngine
import com.whatcode.remote.KeystoreLock
import com.whatcode.remote.RemoteStore
import com.whatcode.settings.AgentSettingsActivity
import com.whatcode.settings.AssistantActivity
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.ui.AppTheme
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch

/** The saved choices, with the key in the file that is left out of every backup and locked in the Android Keystore. */
fun assistantSettings(context: Context): AssistantSettings =
    serviceSettings(context, agent = false).also { it.splitFrom(agentSettings(context)) }

fun agentSettings(context: Context): AssistantSettings = serviceSettings(context, agent = true)

private fun serviceSettings(context: Context, agent: Boolean) = AssistantSettings(
    savedValues(context, AssistantSettings.FILE), savedValues(context, RemoteStore.PRIVATE_FILE), KeystoreLock(), agent,
)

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

fun assistantPermissions(context: Context) = Permissions(savedValues(context, Permissions.BUBBLE_FILE))

fun agentPermissions(context: Context) = Permissions(savedValues(context, Permissions.FILE))

/** A question waiting for the person's answer. */
class Pending(val step: Step) {
    var decision = Decision.DENY

    /** The helper that asks, and its number; empty and 0 for the agent itself. */
    var from = ""
    var helper = 0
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
    private var last = WeakReference<Activity>(null)
    private var overlay: Overlay? = null

    var active = false
        private set
    val talk = Talk()

    /** The chat since the bubble was last opened. */
    private var chat: Long? = null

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

    /** The screen in front, or else the one that was last, for work that goes on while another app is in front. */
    fun window(): Activity? = current.get() ?: last.get()?.takeUnless { it.isFinishing || it.isDestroyed }

    fun app(): AssistantApp? = main.get() as? AssistantApp
    fun layer() = overlay
    fun enabled(context: Context) = assistantSettings(context).enabled && Tools.on(Tool.ASSISTANT)
    fun busy() = working != null

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                current = WeakReference(activity)
                last = WeakReference(activity)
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
        // With the Assistant off, the bubble only comes up to show an answer the Agent was asked for.
        val forAgent = agentSettings(activity).enabled && Tools.on(Tool.AGENT) && (active || busy() || talk.current != null || pending != null)
        if (!enabled(activity) && !forAgent) {
            if (busy()) stop()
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
        if (active) chat = null
        if (active) current.get()?.let { assistantSettings(it).orbHidden = false }
        if (!active) attached = null
        if (!active && !busy()) {
            talk.clear()
            offer = null
        }
        refresh()
    }

    /** Takes the floating circle off the screen, or brings it back. */
    fun hideOrb(hidden: Boolean) {
        val activity = current.get() ?: return
        assistantSettings(activity).orbHidden = hidden
        if (hidden && active) toggle() else refresh()
        if (hidden) Toast.makeText(activity, R.string.asst_orb_hidden, Toast.LENGTH_LONG).show()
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
        talk.say(current.get()?.getString(R.string.asst_stopped) ?: "Stopped.")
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
        var wording = request
        var earlier = ""
        // Questions about code are the Agent's and stay out of the Assistant's chats.
        if (tree == null && !busy()) current.get()?.let {
            val max = minOf(MAX_HISTORY, assistantSettings(it).maxChars / 4)
            earlier = ChatLog.history(ChatStore.of(it).turns(chat), max)
            record(it, true, request)
        }
        val front = current.get()
        if (front != null && context.isEmpty() && act && !busy()) {
            when (val own = Personal.read(request)) {
                Personal.Ask.Todos -> {
                    record(front, false, front.getString(R.string.personal_todos))
                    return TodoViews.dialog(front)
                }
                Personal.Ask.Summary -> return reply(front, PersonalTools.summary(front))
                is Personal.Ask.Add -> {
                    val store = PersonalStore.of(front)
                    val there = store.openTodo(own.text, null) != null
                    val added = if (there) null else store.addTodo(own.text, null)
                    record(front, false, front.getString(R.string.personal_todos))
                    if (added == null) return TodoViews.dialog(front)
                    Confirmations.post(Saved(null, added, own.text))
                    return
                }
                null -> Unit
            }
            val name = PhoneActions.openRequest(request)
            if (name != null && assistantPermissions(front).automatic(ActionKind.NAVIGATE)) {
                val opened = runCatching { PersonalTools.openNamed(front.applicationContext, name) }.getOrNull()
                if (opened != null) return reply(front, opened)
            }
            PersonalTools.calledAction(front, request, inApp = true)?.let { called ->
                called.say?.let { return reply(front, it) }
                called.request?.let { wording = it }
            }
        }
        // A question about code from the editor is the Agent's.
        start(small = !act, code = tree != null) { settings, stage, permissions, id ->
            val tools = stage.tools
            val system = Protocol.system(tools.commands(), tools.screens(), tools.helpIndex(), tools.pluginIndex()) +
                tools.personal?.let { PersonalTools.prompt(it) }.orEmpty()
            val where = onMain { describe() }
            var body = wording + "\n\n" + Protocol.data("Where the person is", where)
            if (context.isNotEmpty()) body += "\n\n" + Protocol.data("What the person pointed at", context.take(settings.maxChars))
            if (earlier.isNotEmpty()) body += "\n\n" + Protocol.data("Earlier in this chat", earlier)
            var kind = ActionKind.SEND
            // A typed request is about the code on screen; a circled one is about the app.
            if (context.isEmpty() && act) {
                val code = onMain { codeContext(settings.maxChars - request.length, tree) }
                if (code.isNotEmpty()) {
                    body += "\n\n" + code
                    kind = ActionKind.SEND_CONTEXT
                }
            }
            val engine = Engine(stage, permissions, chatRounds)
            onMain { if (id == run) this.engine = engine else engine.stop() }
            engine.run(system, body, "${stage.endpoint?.host} (${stage.model})", act, kind)
        }
    }

    /** The screen of the app that is in front, if one is. */
    fun frontScreen(): Activity? = current.get()

    private fun record(context: Context, mine: Boolean, words: String) {
        chat = ChatStore.of(context).add(chat, mine, words)
    }

    /** Words of the app's own that answer a request, so they belong to the chat. */
    private fun reply(context: Context, words: String) {
        record(context, false, words)
        tell(words)
    }

    /**
     * Sends one prepared question, after the person says yes to the exact text. With [use], the answer is handed to it
     * (such as into the commit message box) and also shown.
     */
    fun ask(prepared: Prepared, use: ((String) -> Unit)? = null) {
        start(small = true, code = true) { _, stage, permissions, id ->
            val endpoint = stage.endpoint ?: return@start
            val send = Step(prepared.kind, prepared.title, prepared.preview(endpoint, stage.model)) { "" }
            if (!permissions.automatic(send.kind)) {
                val decision = stage.ask(send)
                if (decision == Decision.DENY) return@start stage.say(current.get()?.getString(R.string.asst_nothing_sent) ?: "Nothing was sent.")
                if (decision == Decision.ALWAYS) permissions.set(send.kind, true)
            }
            stage.working(current.get()?.getString(R.string.asst_thinking) ?: "Thinking")
            val answer = stage.model(prepared.messages)
            stage.say(answer.text, keepWhole = true)
            if (answer.cut) stage.say(current.get()?.getString(R.string.asst_answer_cut) ?: "The answer stopped early because the service ran out of room.")
            if (use != null) onMain { if (id == run) use(answer.text) }
        }
    }

    private var chatRounds = Engine.MAX_ROUNDS

    private fun start(small: Boolean = false, code: Boolean = false, task: (AssistantSettings, AppStage, Permissions, Int) -> Unit) {
        val activity = current.get() ?: return
        val app = activity.applicationContext
        chatRounds = Tweaks.unlimited(TweakSettings(app)[Tweaks.CHAT_ROUNDS])
        if (busy()) {
            talk.say(app.getString(R.string.asst_still_working))
            refresh()
            return
        }
        val settings = if (code) agentSettings(activity) else assistantSettings(activity)
        talk.clear()
        offer = null
        val missing = settings.missing()
        if (missing != null) {
            talk.say(missing)
            offer = app.getString(R.string.asst_open_settings) to {
                val page = if (code) AgentSettingsActivity::class.java else AssistantActivity::class.java
                current.get()?.let { it.startActivity(Intent(it, page)) }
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
        working = thinking(app, app.getString(R.string.asst_thinking), local)
        refresh()
        val stage = AppStage(id, settings, AppTools(box, helpPages(app), personal = app), AssistantClient(settings, wire), small)
        val permissions = if (code) agentPermissions(app) else assistantPermissions(app)
        Thread {
            try {
                task(settings, stage, permissions, id)
            } catch (e: Exception) {
                ErrorLog.log(app, "Running the assistant", e)
                val words = (e as? IOException)?.message?.ifBlank { null } ?: app.getString(R.string.asst_failed_log)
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
            this.text = context.ui(text)
            textSize = 14f
            setTextColor(palette.text)
            setTextIsSelectable(true)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(R.string.asst_full_answer)
            .setView(ScrollView(activity).apply { addView(words) })
            .setNegativeButton(R.string.common_close, null)
            .setPositiveButton(R.string.common_copy) { _, _ -> GitUi.copy(activity, "assistant", text) }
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
                if (!settings.agent) current.get()?.let { record(it, false, text) }
                if (text.contains("```") || (keepWhole && talk.place.isNotEmpty())) {
                    offer = (current.get()?.getString(R.string.asst_full_answer) ?: "Full answer") to { showWhole(text) }
                }
                refresh()
            }
        }

        override fun working(title: String) = onMain {
            if (id == run) {
                working = current.get()?.let { thinking(it, title, endpoint?.local == true) } ?: title
                refresh()
            }
        }
    }

    private const val MAX_HISTORY = 4_000
    private const val READ_MS = 120_000

    /** A model on the phone may first have to be read from storage, and then writes slowly. */
    private const val LOCAL_READ_MS = 600_000

    private fun thinking(context: Context, title: String, local: Boolean) =
        if (local && title == context.getString(R.string.asst_thinking)) context.getString(R.string.asst_thinking_local) else title
}
