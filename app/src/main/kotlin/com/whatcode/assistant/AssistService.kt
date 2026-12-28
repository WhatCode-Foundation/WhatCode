package com.whatcode.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.settings.ExperimentalActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.ui
import java.io.IOException

/** What the system runs while WhatCode is the phone's assistant. */
class AssistService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        running = this
    }

    override fun onShutdown() {
        running = null
        super.onShutdown()
    }

    /** Opens the bubble, with the text of the screen under it. */
    fun summon() = showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST)

    companion object {
        var running: AssistService? = null
            private set
    }
}

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistSession(this)
}

/** Android asks an assistant to name a speech service. WhatCode has none, so this one only says so. */
class NoRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, listener: Callback?) {
        runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    }

    override fun onCancel(listener: Callback?) {}

    override fun onStopListening(listener: Callback?) {}
}

/** The phone's speech service, passing over [NoRecognitionService] when the system has made it the default. */
object Recognizers {
    fun create(context: Context): SpeechRecognizer {
        val ours = VoiceInteractionService.isActiveService(context, ComponentName(context, AssistService::class.java))
        val other = if (!ours) null else context.packageManager
            .queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .map { it.serviceInfo }
            .filter { it.packageName != context.packageName }
            .sortedByDescending { it.packageName.startsWith("com.google.") }
            .firstOrNull()
        return if (other == null) SpeechRecognizer.createSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context, ComponentName(other.packageName, other.name))
    }
}

/**
 * The bubble outside WhatCode (Beta): circle something to ask about it, ask about the screen, or open an app. It gets
 * the screen's text from the system when the person calls the assistant. Password fields are left out.
 */
@SuppressLint("ClickableViewAccessibility")
class AssistSession(context: Context) : VoiceInteractionSession(context) {

    /** A piece of text on the screen and where it is. */
    private class Seen(val bounds: Rect, val info: PhoneNode)

    private class App(val name: String, val packageName: String)

    private var recognizer: SpeechRecognizer? = null
    private val ui = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var seen: List<Seen> = emptyList()
    private var http: HttpsHostHttp? = null

    /** Grows when a request is stopped, so that a late answer is dropped. */
    private var run = 0

    private val palette get() = AppTheme.palette(context)
    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    override fun onCreateContentView(): View = FrameLayout(context).also {
        it.setOnClickListener { stop() }
        root = it
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        window?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val settings = assistantSettings(context)
        if (settings.enabled && settings.phone) {
            ask()
        } else {
            Toast.makeText(context, R.string.asst_phone_setup, Toast.LENGTH_LONG).show()
            startAssistantActivity(Intent(context, ExperimentalActivity::class.java))
            hide()
        }
    }

    override fun onHide() {
        run++
        http?.cancel()
        close()
        seen = emptyList()
        super.onHide()
    }

    @Deprecated("The newer callback calls this one.")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) {
        seen = structure?.let { read(it) }.orEmpty()
    }

    private fun read(structure: AssistStructure): List<Seen> {
        val out = ArrayList<Seen>()
        fun walk(node: AssistStructure.ViewNode, left: Int, top: Int, depth: Int) {
            if (out.size >= MAX_NODES || depth > MAX_DEPTH || node.visibility != View.VISIBLE) return
            val x = left + node.left
            val y = top + node.top
            val text = if (secret(node)) "" else (node.text?.takeIf { it.isNotEmpty() } ?: node.contentDescription ?: node.hint ?: "").toString()
            if (text.isNotBlank()) {
                val role = node.className?.substringAfterLast('.').orEmpty()
                out.add(Seen(Rect(x, y, x + node.width, y + node.height), PhoneNode(out.size + 1, role, text)))
            }
            for (i in 0 until node.childCount) walk(node.getChildAt(i), x - node.scrollX, y - node.scrollY, depth + 1)
        }
        for (i in 0 until structure.windowNodeCount) {
            val w = structure.getWindowNodeAt(i)
            walk(w.rootViewNode, w.left, w.top, 0)
        }
        return out
    }

    private fun secret(node: AssistStructure.ViewNode): Boolean {
        val type = node.inputType
        val variation = type and InputType.TYPE_MASK_VARIATION
        val html = node.htmlInfo?.attributes?.any { it.first == "type" && it.second.equals("password", true) } == true
        return html || when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun close() {
        deaf()
        root?.removeAllViews()
    }

    private fun stop() = hide()

    private fun tell(words: String) {
        show(words, null, R.string.common_close to { stop() })
    }

    /** The box to type a request in. */
    private fun ask(intro: String = context.getString(R.string.asst_phone_intro)) {
        val field = EditText(context).apply {
            hint = context.getString(R.string.asst_phone_hint)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
        }
        val send: Pair<Int, () -> Unit> = R.string.asst_phone_ask to {
            val request = field.text.toString().trim()
            if (request.isNotEmpty()) handle(request)
        }
        show(
            intro, field,
            R.string.asst_phone_circle to { circle() }, R.string.asst_phone_speak to { listen() }, send,
            R.string.common_close to { stop() },
        )
    }

    private fun deaf() {
        recognizer?.destroy()
        recognizer = null
    }

    /** Hears one request with the phone's speech service and handles it. */
    private fun listen() {
        run++
        http?.cancel()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            close()
            startAssistantActivity(Intent(context, MicPermissionActivity::class.java))
            hide()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return ask(context.getString(R.string.asst_voice_no_service))
        val shown = show(
            context.getString(R.string.asst_phone_listening), null,
            R.string.asst_phone_keyboard to { ask() }, R.string.common_close to { stop() },
        )
        val made = Recognizers.create(context)
        recognizer = made
        fun heard(results: Bundle?) =
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
        made.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                if (recognizer === made) heard(partialResults)?.let { shown.text = it }
            }

            override fun onResults(results: Bundle?) {
                if (recognizer !== made) return
                val words = heard(results) ?: return ask(context.getString(R.string.asst_dict_nothing_heard))
                deaf()
                handle(words)
            }

            override fun onError(error: Int) {
                if (recognizer === made) ask(context.getString(R.string.asst_dict_nothing_heard))
            }
        })
        made.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true),
        )
    }

    /** What needs no model is done here; anything else goes to it. */
    private fun handle(request: String) {
        when (val own = Personal.read(request)) {
            Personal.Ask.Todos -> checklist()
            Personal.Ask.Summary -> tell(PersonalTools.summary(context))
            is Personal.Ask.Add -> {
                PersonalStore.of(context).addTodo(own.text, null)
                checklist()
            }
            null -> openOrAsk(request)
        }
    }

    private fun checklist() {
        card(
            context.getString(R.string.personal_todos), null, emptyList(), listOf(R.string.common_close to { stop() }),
            TodoViews.list(context, palette),
        )
    }

    /** A tool of the Assistant section that the model asked for. */
    /** A tool of the Assistant section that the model asked for. */
    private fun personal(request: String, done: MutableList<String>, call: ToolCall) {
        if (done.size >= PhoneActions.MAX_STEPS) return tell(context.getString(R.string.asst_phone_too_many))
        val step = try {
            PersonalTools.step(context, call)
        } catch (e: ToolError) {
            done.add("${call.tool} was not done: ${e.message}")
            return next(request, done)
        }
        val go: () -> Unit = {
            val result = runCatching { step.run() }.getOrElse { "Not done: ${it.message}" }
            done.add(step.title + "\n" + Protocol.data("Result", result))
            if (call.tool == "todo_list") checklist() else next(request, done)
        }
        if (step.free) {
            go()
        } else {
            show(step.title + "\n\n" + step.detail, null, R.string.asst_phone_allow to go, R.string.asst_phone_stop to { stop() })
        }
    }

    private fun openOrAsk(request: String) {
        val name = PhoneActions.openRequest(request)
        val saved = name?.let { PersonalTools.saved(context, it) }
        // A saved trigger goes first: it names its own app, or none when it is a website.
        val wanted = if (saved != null) PersonalTools.appName(context, saved) else name
        val found = wanted?.let { apps(it) }.orEmpty()
        val sites = if (found.isNotEmpty()) emptyList() else saved?.let { listOf(it) } ?: name?.let { PersonalTools.sites(context, it) }.orEmpty()
        val routine = PersonalTools.routine(context, request)
        when {
            sites.size == 1 -> {
                val site = sites[0]
                if (assistantSettings(context).phoneAuto) browse(site) else {
                    confirm(context.getString(R.string.asst_phone_open, site.name)) { browse(site) }
                }
            }
            found.isEmpty() && routine != null -> next(PersonalTools.routineRequest(routine), mutableListOf())
            found.isEmpty() -> next(request, mutableListOf())
            found.size > 1 -> choose(found) { go(it) }
            assistantSettings(context).phoneAuto -> go(found[0])
            else -> confirm(context.getString(R.string.asst_phone_open, found[0].name)) { go(found[0]) }
        }
    }

    private fun browse(site: PersonalStore.Entry) {
        close()
        if (runCatching { PersonalTools.open(context, site) }.isSuccess) hide() else tell(context.getString(R.string.asst_phone_cant_open, site.name))
    }

    private fun go(app: App) {
        close()
        if (launch(app)) hide() else tell(context.getString(R.string.asst_phone_cant_open, app.name))
    }

    private fun choose(found: List<App>, pick: (App) -> Unit) {
        card(
            context.getString(R.string.asst_phone_which), null,
            found.take(MAX_CHOICES).map { app -> app.name to { pick(app) } },
            listOf(R.string.common_close to { stop() }),
        )
    }

    /** Sends [messages] on another thread and gives the answer back, unless the request was stopped meanwhile. */
    private fun send(messages: List<ChatMessage>, done: (String) -> Unit) {
        val settings = assistantSettings(context)
        settings.missing()?.let { return tell(it) }
        val id = ++run
        val wire = HttpsHostHttp(120_000, loopbackHttp = true)
        http = wire
        show(context.getString(R.string.asst_thinking), null, R.string.asst_phone_stop to { stop() })
        Thread {
            val answer = try {
                Result.success(AssistantClient(settings, wire).ask(Prepared("Phone", messages)).text)
            } catch (e: Exception) {
                ErrorLog.log(context.applicationContext, "Asking about the phone screen", e)
                Result.failure(e)
            }
            ui.post {
                if (id != run) return@post
                answer.onSuccess(done).onFailure {
                    tell((it as? IOException)?.message?.ifBlank { null } ?: context.getString(R.string.asst_failed_log))
                }
            }
        }.start()
    }

    private fun explain(request: String, about: String) {
        val body = request + "\n\n" + Protocol.data("What the person circled", about)
        send(listOf(ChatMessage("system", PhoneActions.EXPLAIN), ChatMessage("user", body))) { tell(Protocol.parse(it).say.ifBlank { it }) }
    }

    /** The apps with a launcher icon that [name] may mean. */
    private fun apps(name: String): List<App> {
        val all = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { App(it.loadLabel(context.packageManager).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
        return PhoneActions.matchApps(name, all.map { it.name }).map { all[it] }
    }

    private fun launch(app: App): Boolean {
        val start = context.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        return runCatching { startAssistantActivity(start) }.isSuccess
    }

    private fun button(label: String, primary: Boolean, click: () -> Unit) = Button(context).apply {
        text = context.ui(label)
        AppTheme.button(context, this, palette, primary)
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { click() }
    }

    private fun show(words: String, field: EditText?, vararg buttons: Pair<Int, () -> Unit>): TextView =
        card(words, field, emptyList(), buttons.toList())

    /**
     * The panel: the words, any choices, an optional box to type in, and its buttons. It is a bottom sheet or a
     * floating card beside the bubble, as chosen in the assistant settings. Gives back the view of the words.
     */
    private fun card(
        words: String, field: EditText?, picks: List<Pair<String, () -> Unit>>, buttons: List<Pair<Int, () -> Unit>>,
        extra: View? = null,
    ): TextView {
        close()
        val asSheet = assistantSettings(context).bubbleSheet
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = if (asSheet) {
                GradientDrawable().apply {
                    val r = dp(24).toFloat()
                    cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                    setColor(palette.surface)
                    setStroke(dp(1), palette.outline)
                }
            } else {
                AppTheme.card(context, palette, 20f)
            }
        }
        if (asSheet) {
            val title = TextView(context).apply {
                setText(R.string.asst_bubble_group)
                textSize = 12f
                setTextColor(palette.muted)
                setPadding(0, 0, 0, dp(8))
            }
            card.addView(title)
        }
        val text = TextView(context).apply {
            this.text = context.ui(words)
            textSize = 16f
            setTextColor(palette.text)
        }
        val inside = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text)
            if (extra != null) addView(extra)
            for ((name, click) in picks) addView(button(name, false, click), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        val limit = context.resources.displayMetrics.heightPixels / (if (extra != null) 2 else 3)
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) =
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST))
        }
        scroll.addView(inside)
        card.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        if (field != null) {
            field.background = AppTheme.rounded(context, palette.key, 12f, palette.outline)
            field.setPadding(dp(12), dp(10), dp(12), dp(10))
            card.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        val row = LinearLayout(context)
        for ((label, click) in buttons) {
            val primary = label == R.string.asst_phone_ask || label == R.string.asst_phone_allow
            row.addView(button(context.getString(label), primary, click), LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(6) })
        }
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        card.isClickable = true
        root?.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        return text
    }

    private fun confirm(words: String, go: () -> Unit) {
        show(words, null, R.string.asst_phone_allow to go, R.string.asst_phone_stop to { stop() })
    }

    /** Sends the request with the screen's text; the answer is words, an app to open or a tool of the Assistant. */
    private fun next(request: String, done: MutableList<String>) {
        val screen = PhoneActions.describe(seen.map { it.info }, assistantSettings(context).maxChars)
        var body = "The request: $request\n\n" + Protocol.data("The screen", screen)
        if (done.isNotEmpty()) body += "\n\nSteps done so far:\n" + done.joinToString("\n")
        send(listOf(ChatMessage("system", PhoneActions.SYSTEM + PersonalTools.prompt(context)), ChatMessage("user", body))) { answer ->
            val reply = Protocol.parse(answer)
            val call = reply.calls.firstOrNull()
            val app = PhoneActions.appToOpen(reply)
            when {
                call != null && call.tool in PersonalTools.NAMES -> personal(request, done, call)
                app != null -> {
                    val found = apps(app)
                    when {
                        found.isEmpty() -> tell(context.getString(R.string.asst_phone_cant_open, app))
                        found.size > 1 -> choose(found) { go(it) }
                        assistantSettings(context).phoneAuto -> go(found[0])
                        else -> confirm(context.getString(R.string.asst_phone_open, found[0].name)) { go(found[0]) }
                    }
                }
                else -> tell(reply.say.ifBlank { context.getString(R.string.asst_phone_no_step) })
            }
        }
    }

    /** A layer to draw a circle on; what lies inside it is what the question is about. */
    private fun circle() {
        close()
        if (seen.isEmpty()) return tell(context.getString(R.string.asst_overlay_cant_read))
        val ink = InkView(context).apply { colors(palette) }
        val layer = FrameLayout(context).apply {
            setBackgroundColor(0x22000000)
            addView(ink, -1, -1)
            contentDescription = context.getString(R.string.asst_phone_circle)
        }
        var gesture: Gesture? = null
        val raw = ArrayList<Point>()
        layer.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    raw.clear()
                    raw.add(Point(event.rawX, event.rawY))
                    gesture = Gesture(event.x, event.y, ViewConfiguration.get(context).scaledTouchSlop * 1.5f)
                }
                MotionEvent.ACTION_MOVE -> gesture?.let {
                    it.move(event.x, event.y)
                    raw.add(Point(event.rawX, event.rawY))
                    if (it.dragging) ink.draw(it.points)
                }
                MotionEvent.ACTION_UP -> {
                    val round = gesture?.isCircle(dp(24).toFloat()) == true
                    gesture = null
                    close()
                    if (!round) stop() else {
                        val inside = seen.filter {
                            val b = it.bounds
                            it.info.text.isNotBlank() && Region.covers(raw, Box(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()))
                        }
                        if (inside.isEmpty()) tell(context.getString(R.string.asst_overlay_cant_read))
                        else explain(context.getString(R.string.asst_phone_explain), PhoneActions.describe(inside.map { it.info }, assistantSettings(context).maxChars))
                    }
                }
                MotionEvent.ACTION_CANCEL -> stop()
            }
            true
        }
        root?.addView(layer, FrameLayout.LayoutParams(-1, -1))
    }

    private companion object {
        const val MAX_CHOICES = 8
        const val MAX_NODES = 250
        const val MAX_DEPTH = 40
    }
}
