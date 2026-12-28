package com.whatcode.assistant

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.settings.AssistantActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.ui
import java.io.IOException

/** What the system runs while WhatCode is the phone's assistant. */
class AssistService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        running = this
        Wake.sync(this)
    }

    override fun onShutdown() {
        running = null
        Wake.stop()
        super.onShutdown()
    }

    /** Opens the bubble, with the text of the screen under it. */
    fun summon() = showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST)

    /** Opens the bubble after the wake phrase. The screen is read only where the person agreed to that. */
    fun wake() = showSession(
        Bundle().apply { putBoolean(WOKEN, true) },
        if (assistantSettings(this).phone) VoiceInteractionSession.SHOW_WITH_ASSIST else 0,
    )

    companion object {
        const val WOKEN = "woken"

        var running: AssistService? = null
            private set

        /** Set when the microphone was refused, so that the bubble opens instead of asking again at once. */
        var micRefused = false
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
    /** The other speech services, best first. Empty while the system's default can be used as it is. */
    fun others(context: Context): List<ComponentName> {
        if (!VoiceInteractionService.isActiveService(context, ComponentName(context, AssistService::class.java))) return emptyList()
        return context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .map { it.serviceInfo }
            .filter { it.packageName != context.packageName }
            .sortedBy {
                when (it.packageName) {
                    "com.google.android.googlequicksearchbox" -> 0
                    "com.google.android.tts" -> 1
                    // Only hears on the device, and turns many apps away.
                    "com.google.android.as" -> 3
                    else -> 2
                }
            }
            .map { ComponentName(it.packageName, it.name) }
    }

    fun create(context: Context, service: ComponentName? = others(context).firstOrNull()): SpeechRecognizer =
        if (service == null) SpeechRecognizer.createSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context, service)
}

class AssistSession(context: Context) : VoiceInteractionSession(context), AssistPanel.Host {
    private val panel = AssistPanel(context, this)

    /** Whether the wake phrase called this session. */
    override var woken = false
        private set

    override fun onCreateContentView(): View = panel.view()

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        woken = args?.getBoolean(AssistService.WOKEN) == true
        window?.window?.let {
            it.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) it.setDecorFitsSystemWindows(false)
        }
        panel.shown()
    }

    override fun onHide() {
        panel.hidden()
        super.onHide()
    }

    override fun onDestroy() {
        panel.destroy()
        super.onDestroy()
    }

    @Deprecated("The newer callback calls this one.")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) = panel.assist(structure)

    override fun dismiss() = hide()

    override fun open(intent: Intent) = startAssistantActivity(intent)
}

/**
 * The bubble outside WhatCode (Beta): circle something to ask about it, ask about the screen, or open an app. It gets
 * the screen's text from the system when the person calls the assistant. Password fields are left out.
 */
@SuppressLint("ClickableViewAccessibility")
class AssistPanel(private val context: Context, private val host: Host) {

    /** What holds the panel on the screen: the phone's voice session, or [WakeActivity]. */
    interface Host {
        val woken: Boolean
        fun dismiss()
        fun open(intent: Intent)
    }

    private fun hide() = host.dismiss()

    private fun startAssistantActivity(intent: Intent) = host.open(intent)

    /** A piece of text on the screen and where it is. */
    private class Seen(val bounds: Rect, val info: PhoneNode)

    private class App(val name: String, val packageName: String)

    private var recognizer: SpeechRecognizer? = null
    private val ui = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var seen: List<Seen> = emptyList()

    /** The request being answered, shown above the answer. */
    private var asked: String? = null

    /** The chat of this wake-up, and what was said in it before the present request. */
    private var chat: Long? = null
    private var before: List<ChatLog.Turn> = emptyList()
    private var http: HttpsHostHttp? = null

    /** Grows when a request is stopped, so that a late answer is dropped. */
    private var run = 0

    /** Whether the present request was spoken. Only then are answers read aloud and follow-ups heard. */
    private var spoken = false
    private var speech: TextToSpeech? = null
    private var speechReady: Boolean? = null
    private var toSay: (() -> Unit)? = null
    private var afterSpeech: (() -> Unit)? = null
    private var utterance = 0
    private var silence: Runnable? = null

    /** Where the microphone of the card on screen sits. */
    private var micPlace: FrameLayout? = null

    private val palette get() = AppTheme.palette(context)
    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    fun view(): View = FrameLayout(context).also {
        it.setOnClickListener { stop() }
        // Keeps the panel above the keyboard and the navigation bar.
        it.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.ime() or WindowInsets.Type.systemBars()).bottom
            } else {
                insets.systemWindowInsetBottom
            }
            view.setPadding(0, 0, 0, bottom)
            insets
        }
        root = it
        val cards = Confirmations.layer(context)
        it.addView(cards, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        Confirmations.bubble = cards
    }

    fun shown() {
        Wake.busy(context, true)
        LockGate.clear(LockGate.Slot.APPROVAL)
        chat = null
        before = emptyList()
        Confirmations.bubble = root?.let { panel -> panel.findViewWithTag(Confirmations.TAG) }
        val settings = assistantSettings(context)
        if (settings.enabled && (settings.phone || host.woken)) {
            // Voice comes first; listen() asks for the microphone when it is not allowed yet.
            val allowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!allowed && AssistService.micRefused) voice(context.getString(R.string.asst_dict_mic_denied), OrbMood.IDLE) { listen() }
            else listen()
        } else {
            Toast.makeText(context, R.string.asst_phone_setup, Toast.LENGTH_LONG).show()
            startAssistantActivity(Intent(context, AssistantActivity::class.java))
            hide()
        }
    }

    fun hidden() {
        Wake.busy(context, false)
        run++
        http?.cancel()
        close()
        seen = emptyList()
        asked = null
        Confirmations.bubble?.removeAllViews()
        Confirmations.bubble = null
    }

    fun destroy() {
        deaf()
        hush()
        speech?.shutdown()
        speech = null
        speechReady = null
    }

    fun assist(structure: AssistStructure?) {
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
        hush()
        micPlace = null
        // The confirmation cards stay while the panel under them is redrawn.
        root?.let { panel ->
            for (i in panel.childCount - 1 downTo 0) if (panel.getChildAt(i) !== Confirmations.bubble) panel.removeViewAt(i)
        }
    }

    private fun stop() {
        LockGate.clear(LockGate.Slot.APPROVAL)
        hide()
    }

    private fun record(mine: Boolean, words: String) {
        chat = ChatStore.of(context).add(chat, mine, words)
    }

    /** Notes a new request in the chat, keeping what came before it. */
    private fun begin(request: String) {
        before = ChatStore.of(context).turns(chat)
        record(true, request)
    }

    private fun earlier(): String {
        val history = ChatLog.history(before, minOf(MAX_HISTORY, assistantSettings(context).maxChars / 4))
        return if (history.isEmpty()) "" else "\n\n" + Protocol.data("Earlier in this chat", history)
    }

    private fun history() {
        run++
        http?.cancel()
        asked = null
        spoken = false
        val chats = ChatStore.of(context).chats()
        card(
            context.getString(if (chats.isEmpty()) R.string.asst_chats_none else R.string.asst_chats),
            chats.map { past -> ChatViews.label(context, past) to { read(past) } },
            listOf(R.string.common_close to { ask() }),
        )
    }

    private fun read(past: ChatStore.Past) {
        val turns = ChatViews.transcript(context, palette, ChatStore.of(context).turns(past.id))
        card(past.title, emptyList(), listOf(R.string.asst_chats to { history() }), turns)
    }

    private fun tell(words: String) {
        record(false, words)
        show(words)
        if (spoken) say(words) { followUp() }
    }

    /** Reads [words] aloud and then runs [then], unless the panel changed meanwhile. */
    private fun say(words: String, then: () -> Unit) {
        val id = ++utterance
        val speak = {
            if (id == utterance) {
                afterSpeech = then
                val queued = speechReady == true &&
                    speech?.speak(words.take(MAX_SPOKEN), TextToSpeech.QUEUE_FLUSH, null, id.toString()) == TextToSpeech.SUCCESS
                if (!queued) saidAll(id)
            }
        }
        if (speechReady != null) return speak()
        toSay = speak
        if (speech != null) return
        speech = TextToSpeech(context) { status ->
            ui.post {
                speechReady = status == TextToSpeech.SUCCESS
                speech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) {
                        ui.post { saidAll(id?.toIntOrNull()) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        ui.post { saidAll(id?.toIntOrNull()) }
                    }
                })
                toSay?.invoke()
                toSay = null
            }
        }
    }

    private fun saidAll(id: Int?) {
        if (id != utterance) return
        val then = afterSpeech
        afterSpeech = null
        then?.invoke()
    }

    private fun hush() {
        utterance++
        toSay = null
        afterSpeech = null
        speech?.stop()
    }

    /** Waits for one more sentence until [until]; [done] gets null when nothing was said. */
    private fun hear(until: Long, orb: OrbView?, from: Int = 0, done: (String?) -> Unit) {
        deaf()
        val services: List<ComponentName?> = Recognizers.others(context).ifEmpty { listOf(null) }
        val made = runCatching { Recognizers.create(context, services.getOrNull(from)) }.getOrNull() ?: return done(null)
        recognizer = made
        var speaking = false
        fun finish(text: String?) {
            if (recognizer !== made) return
            deaf()
            done(text)
        }
        val timeout = Runnable { finish(null) }
        silence = timeout
        ui.postDelayed(timeout, (until - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        made.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {
                speaking = true
                ui.removeCallbacks(timeout)
            }
            override fun onRmsChanged(rmsdB: Float) {
                if (recognizer === made) orb?.level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {}

            override fun onResults(results: Bundle?) =
                finish(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() })

            override fun onError(error: Int) {
                if (recognizer !== made) return
                val quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                val timeLeft = until - SystemClock.elapsedRealtime() > 500
                when {
                    // The recognizer gave up before the person's time was over.
                    quiet && timeLeft -> ui.post { if (recognizer === made) hear(until, orb, from, done) }
                    !quiet && !speaking && from + 1 < services.size ->
                        ui.post { if (recognizer === made) hear(until, orb, from + 1, done) }
                    else -> finish(null)
                }
            }
        })
        made.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM),
        )
    }

    private fun waitUntil() = SystemClock.elapsedRealtime() + assistantSettings(context).followSeconds * 1000L

    /** After a spoken answer the microphone stays open for a few seconds, then closes by itself. */
    private fun followUp() {
        if (!assistantSettings(context).followUp) return
        val place = micPlace ?: return
        val mic = place.getChildAt(0) ?: return
        fun rest() {
            place.removeAllViews()
            place.addView(mic)
        }
        val orb = orb(OrbMood.LISTENING)
        orb.contentDescription = context.getString(R.string.asst_phone_stop)
        orb.setOnClickListener {
            deaf()
            rest()
        }
        place.removeAllViews()
        place.addView(orb, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        hear(waitUntil(), orb) { request ->
            if (request == null) rest() else handle(request)
        }
    }

    /** Asks before acting. A spoken request can be answered by voice; the buttons work either way. */
    private fun approve(question: String, go: () -> Unit) {
        val allow = { if (assistantSettings(context).requireUnlock && LockGate.locked(context)) afterUnlock(go) else go() }
        val text = show(question, R.string.asst_phone_allow to allow, R.string.asst_phone_stop to { stop() })
        if (!spoken) return
        val hint = context.getString(R.string.asst_voice_say_yes_no)
        text.text = context.ui(question + "\n\n" + hint)
        fun answer(tries: Int) {
            hear(waitUntil(), null) { said ->
                if (said == null) return@hear
                val res = context.resources
                when (
                    VoiceReply.read(
                        said,
                        res.getStringArray(R.array.asst_voice_yes).toList(),
                        res.getStringArray(R.array.asst_voice_no).toList(),
                        res.getStringArray(R.array.asst_voice_filler).toList(),
                    )
                ) {
                    true -> allow()
                    false -> stop()
                    null -> if (tries > 1) answer(tries - 1)
                }
            }
        }
        say(question + " " + hint) { answer(3) }
    }

    /** Keeps an allowed action until the phone is unlocked. */
    private fun afterUnlock(go: () -> Unit) {
        deaf()
        LockGate.run(context, LockGate.Slot.APPROVAL, go)
        tell(context.getString(R.string.asst_lock_needed))
    }

    /** The bar to type a request in; [note] says why it is shown instead of the microphone. */
    private fun ask(note: String? = null, keyboard: Boolean = false) {
        run++
        http?.cancel()
        asked = null
        spoken = false
        val field = EditText(context).apply {
            hint = context.getString(R.string.asst_phone_hint)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            textSize = 16f
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            setPadding(dp(4), dp(10), dp(4), dp(10))
        }
        fun submit() {
            val request = field.text.toString().trim()
            if (request.isEmpty()) return
            context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
            handle(request)
        }
        val action = icon(R.drawable.asst_ic_mic, R.string.asst_phone_speak) {
            if (field.text.isBlank()) listen() else submit()
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val empty = s.isNullOrBlank()
                action.setImageResource(if (empty) R.drawable.asst_ic_mic else R.drawable.asst_ic_send)
                action.contentDescription = context.getString(if (empty) R.string.asst_phone_speak else R.string.asst_phone_ask)
            }
        })
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = AppTheme.rounded(context, palette.key, 28f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(icon(R.drawable.asst_ic_circle, R.string.asst_phone_circle) { circle() })
            addView(icon(R.drawable.asst_ic_history, R.string.asst_chats) { history() })
            addView(field, LinearLayout.LayoutParams(0, -2, 1f))
            addView(action)
        }
        val box = column()
        if (note != null) box.addView(words(note, 13f, palette.muted))
        box.addView(bar)
        close()
        put(box)
        if (keyboard) {
            field.requestFocus()
            field.post { context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }
        }
    }

    private fun deaf() {
        silence?.let { ui.removeCallbacks(it) }
        silence = null
        recognizer?.destroy()
        recognizer = null
    }

    private fun orb(start: OrbMood): OrbView {
        val orb = OrbView(context)
        orb.colors(palette)
        orb.mood = start
        var last = System.nanoTime()
        orb.postOnAnimation(object : Runnable {
            override fun run() {
                if (!orb.isAttachedToWindow) return
                val now = System.nanoTime()
                val moving = orb.step((now - last) / 1e9f, ValueAnimator.areAnimatorsEnabled())
                last = now
                if (moving || orb.mood != OrbMood.IDLE) orb.postOnAnimation(this)
            }
        })
        return orb
    }

    private fun centred(child: View, size: Int) = FrameLayout(context).apply {
        addView(child, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
    }

    /** The bottom row: circle on the left, [middle] in the centre and the keyboard on the right. */
    private fun dock(middle: View) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(icon(R.drawable.asst_ic_circle, R.string.asst_phone_circle) { circle() })
        addView(icon(R.drawable.asst_ic_history, R.string.asst_chats) { history() })
        addView(middle, LinearLayout.LayoutParams(0, -2, 1f))
        addView(icon(R.drawable.asst_ic_keyboard, R.string.asst_phone_keyboard) { ask(keyboard = true) })
    }

    /** The voice panel: what is heard, above the orb. Gives back both so that they can be changed. */
    private fun voice(status: String, mood: OrbMood, tap: () -> Unit): Pair<TextView, OrbView> {
        close()
        asked = null
        val shown = words(status, 20f, palette.text).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(12))
        }
        val orb = orb(mood)
        orb.contentDescription = context.getString(R.string.asst_phone_speak)
        orb.setOnClickListener { tap() }
        put(column().apply {
            addView(shown)
            addView(dock(centred(orb, 96)))
        })
        return shown to orb
    }

    /** Hears one request and handles it, trying the next speech service when one fails before hearing anything. */
    private fun listen(from: Int = 0) {
        run++
        http?.cancel()
        deaf()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            close()
            startAssistantActivity(Intent(context, MicPermissionActivity::class.java))
            hide()
            return
        }
        val services: List<ComponentName?> = Recognizers.others(context).ifEmpty { listOf(null) }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            voice(context.getString(R.string.asst_voice_no_service), OrbMood.IDLE) { listen() }
            return
        }
        val (shown, orb) = voice(context.getString(R.string.asst_phone_listening), OrbMood.LISTENING) { recognizer?.stopListening() }
        orb.contentDescription = context.getString(R.string.asst_phone_stop)
        // Stays in voice mode after a failure: the orb starts again and the keyboard is one tap away.
        fun rest(message: String) {
            deaf()
            orb.level = 0f
            orb.mood = OrbMood.IDLE
            orb.contentDescription = context.getString(R.string.asst_phone_speak)
            orb.setOnClickListener { listen() }
            shown.text = context.getString(R.string.asst_phone_try_again, message)
        }
        val made = runCatching { Recognizers.create(context, services.getOrNull(from)) }.getOrNull()
            ?: return rest(context.getString(R.string.asst_voice_no_service))
        recognizer = made
        var speaking = false
        fun heard(results: Bundle?) =
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
        made.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {
                speaking = true
            }
            override fun onRmsChanged(rmsdB: Float) {
                if (recognizer === made) orb.level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                if (recognizer === made) heard(partialResults)?.let { shown.text = it }
            }

            override fun onResults(results: Bundle?) {
                if (recognizer !== made) return
                val request = heard(results) ?: return rest(context.getString(R.string.asst_phone_nothing_heard))
                deaf()
                spoken = true
                handle(request)
            }

            override fun onError(error: Int) {
                if (recognizer !== made) return
                val silence = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                when {
                    silence -> rest(context.getString(R.string.asst_phone_nothing_heard))
                    !speaking && from + 1 < services.size -> ui.post { if (recognizer === made) listen(from + 1) }
                    else -> rest(context.getString(R.string.asst_phone_voice_error, error))
                }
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
        begin(request)
        asked = request
        when (val own = Personal.read(request)) {
            Personal.Ask.Todos -> checklist()
            Personal.Ask.Summary -> tell(PersonalTools.summary(context))
            is Personal.Ask.Add -> {
                val added = PersonalStore.of(context).addTodo(own.text, null)
                checklist()
                Confirmations.post(Saved(null, added, own.text))
            }
            null -> openOrAsk(request)
        }
    }

    private fun checklist() {
        record(false, context.getString(R.string.personal_todos))
        card(
            context.getString(R.string.personal_todos), emptyList(), emptyList(),
            TodoViews.list(context, palette),
        )
        if (spoken) say(context.getString(R.string.personal_todos)) { followUp() }
    }

    /** A tool of the Assistant section that the model asked for. */
    private fun personal(request: String, done: MutableList<String>, call: ToolCall) {
        if (done.size >= PhoneActions.MAX_STEPS) return tell(context.getString(R.string.asst_phone_too_many))
        val step = try {
            PersonalTools.step(context, call)
        } catch (e: ToolError) {
            done.add("${call.tool} was not done: ${e.message}")
            return next(request, done)
        }
        if (call.tool == "open_content") {
            if (spoken && step.kind.automatable || assistantSettings(context).phoneAuto) openContent(step) else {
                approve(step.title) { openContent(step) }
            }
            return
        }
        val go: () -> Unit = {
            val result = runCatching { step.run() }.getOrElse { "Not done: ${it.message}" }
            done.add(step.title + "\n" + Protocol.data("Result", result))
            if (call.tool == "todo_list") checklist() else next(request, done)
        }
        // Hands-free asks only about what is risky.
        if (step.free || spoken && step.kind.automatable) {
            go()
        } else {
            approve(step.title + "\n\n" + step.detail, go)
        }
    }

    /** Looking the page up reads the web, so it runs aside; the panel closes once the page is open. */
    private fun openContent(step: Step) {
        val id = ++run
        card(
            context.getString(R.string.asst_thinking), emptyList(), listOf(R.string.asst_phone_stop to { stop() }),
            centred(orb(OrbMood.THINKING), 72),
        )
        Thread {
            val result = runCatching { step.run() }
            ui.post {
                if (id != run) return@post
                result.onSuccess {
                    if (LockGate.locked(context)) tell(it) else {
                        record(false, it)
                        hide()
                    }
                }.onFailure { tell(it.message?.ifBlank { null } ?: context.getString(R.string.asst_failed_log)) }
            }
        }.start()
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
                if (spoken || assistantSettings(context).phoneAuto) browse(site) else {
                    confirm(context.getString(R.string.asst_phone_open, site.name)) { browse(site) }
                }
            }
            found.isEmpty() && routine != null -> next(PersonalTools.routineRequest(routine), mutableListOf())
            found.isEmpty() -> next(request, mutableListOf())
            found.size > 1 -> choose(found) { go(it) }
            spoken || assistantSettings(context).phoneAuto -> go(found[0])
            else -> confirm(context.getString(R.string.asst_phone_open, found[0].name)) { go(found[0]) }
        }
    }

    private fun browse(site: PersonalStore.Entry) {
        close()
        val opened = runCatching { PersonalTools.open(context, site) }
        opened.onSuccess {
            if (LockGate.locked(context)) tell(it) else {
                record(false, it)
                hide()
            }
        }.onFailure { tell(context.getString(R.string.asst_phone_cant_open, site.name)) }
    }

    private fun go(app: App) {
        close()
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
        if (intent != null && LockGate.locked(context)) {
            val base = context.applicationContext
            LockGate.run(context, LockGate.Slot.LAUNCH) { base.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return tell(context.getString(R.string.personal_opens_on_unlock, app.name))
        }
        if (launch(app)) {
            record(false, context.getString(R.string.personal_opened, app.name))
            hide()
        } else tell(context.getString(R.string.asst_phone_cant_open, app.name))
    }

    private fun choose(found: List<App>, pick: (App) -> Unit) {
        card(
            context.getString(R.string.asst_phone_which),
            found.take(MAX_CHOICES).map { app -> app.name to { pick(app) } },
            emptyList(),
        )
    }

    /** Sends [messages] on another thread and gives the answer back, unless the request was stopped meanwhile. */
    private fun send(messages: List<ChatMessage>, done: (String) -> Unit) {
        val settings = assistantSettings(context)
        settings.missing()?.let { return tell(it) }
        val id = ++run
        val wire = HttpsHostHttp(120_000, loopbackHttp = true)
        http = wire
        card(
            context.getString(R.string.asst_thinking), emptyList(), listOf(R.string.asst_phone_stop to { stop() }),
            centred(orb(OrbMood.THINKING), 72),
        )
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
        begin(request)
        val body = request + "\n\n" + Protocol.data("What the person circled", about) + earlier()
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

    private fun icon(drawable: Int, label: Int, click: () -> Unit) = ImageButton(context).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(palette.text)
        background = AppTheme.rounded(context, palette.key, 24f)
        contentDescription = context.getString(label)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { click() }
    }

    private fun words(text: String, size: Float, color: Int) = TextView(context).apply {
        this.text = context.ui(text)
        textSize = size
        setTextColor(color)
        setPadding(dp(4), dp(4), dp(4), dp(8))
    }

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** Puts [content] in the panel: a bottom sheet or a floating card, as chosen in the assistant settings. */
    private fun put(content: LinearLayout) {
        val asSheet = assistantSettings(context).bubbleSheet
        content.setPadding(dp(12), dp(12), dp(12), dp(12))
        content.background = if (asSheet) {
            GradientDrawable().apply {
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(palette.surface)
                setStroke(dp(1), palette.outline)
            }
        } else {
            AppTheme.card(context, palette, 28f)
        }
        content.isClickable = true
        val margin = if (asSheet) 0 else dp(12)
        root?.addView(content, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(margin, margin, margin, margin) })
        root?.requestApplyInsets()
    }

    private fun show(words: String, vararg buttons: Pair<Int, () -> Unit>): TextView =
        card(words, emptyList(), buttons.toList())

    /** An answer or a question: the words, any choices and its buttons. Gives back the view of the words. */
    private fun card(
        words: String, picks: List<Pair<String, () -> Unit>>, buttons: List<Pair<Int, () -> Unit>>, extra: View? = null,
    ): TextView {
        close()
        val card = column()
        val text = words(words, 16f, palette.text)
        var current: View? = null
        val inside = column().apply {
            asked?.let { request ->
                if (before.isNotEmpty()) addView(ChatViews.transcript(context, palette, before))
                val bubble = words(request, 14f, palette.text).apply {
                    background = AppTheme.rounded(context, palette.accentSoft, 18f)
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                }
                current = bubble
                addView(bubble, LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = Gravity.END
                    marginStart = dp(48)
                    bottomMargin = dp(8)
                })
            }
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
        // Opens at the present request; the earlier turns are a scroll above it.
        current?.let { view -> scroll.post { scroll.scrollTo(0, view.top) } }
        card.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(context)
        for ((label, click) in buttons) {
            val primary = label == R.string.asst_phone_allow
            row.addView(button(context.getString(label), primary, click), LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(6) })
        }
        if (buttons.isEmpty()) {
            // An answer ends with the microphone, so the next request is one tap away.
            val mic = icon(R.drawable.asst_ic_mic, R.string.asst_phone_speak) { listen() }.apply {
                background = AppTheme.rounded(context, palette.accent, 28f)
                imageTintList = ColorStateList.valueOf(palette.onAccent)
            }
            val place = centred(mic, 56)
            micPlace = place
            card.addView(dock(place), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        } else {
            card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        put(card)
        return text
    }

    private fun confirm(words: String, go: () -> Unit) = approve(words, go)

    /** Sends the request with the screen's text; the answer is words, an app to open or a tool of the Assistant. */
    private fun next(request: String, done: MutableList<String>) {
        val screen = PhoneActions.describe(seen.map { it.info }, assistantSettings(context).maxChars)
        var body = "The request: $request\n\n" + Protocol.data("The screen", screen) + earlier()
        if (seen.isEmpty()) body += "\n\nThe screen could not be read. If the request is about what is on it, say: " + context.getString(noScreen())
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
                        spoken || assistantSettings(context).phoneAuto -> go(found[0])
                        else -> confirm(context.getString(R.string.asst_phone_open, found[0].name)) { go(found[0]) }
                    }
                }
                else -> tell(reply.say.ifBlank { context.getString(R.string.asst_phone_no_step) })
            }
        }
    }

    /** Why there is no text from the screen, as what the person can do about it. */
    private fun noScreen() = when {
        !assistantSettings(context).phone -> R.string.asst_screen_off
        host is WakeActivity -> R.string.asst_screen_not_assistant
        else -> R.string.asst_phone_no_screen_text
    }

    /** A layer to draw a circle on; what lies inside it is what the question is about. */
    private fun circle() {
        close()
        run++
        http?.cancel()
        asked = null
        spoken = false
        if (seen.isEmpty()) {
            // Shown and not saved to the chat, so trying again does not pile up the same message.
            show(context.getString(noScreen()))
            return
        }
        root?.windowToken?.let { context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it, 0) }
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
                    val drawn = gesture?.dragging == true
                    gesture = null
                    val inside = picked(raw, drawn)
                    if (inside.isEmpty()) tell(context.getString(R.string.asst_phone_nothing_there))
                    else explain(context.getString(R.string.asst_phone_explain), PhoneActions.describe(inside.map { it.info }, assistantSettings(context).maxChars))
                }
                // Removing this layer also sends a cancel, in the middle of the removal: no view may change here.
                MotionEvent.ACTION_CANCEL -> {
                    gesture = null
                    ink.clear()
                }
            }
            true
        }
        layer.addView(
            words(context.getString(R.string.asst_phone_circle_hint), 15f, palette.text).apply {
                background = AppTheme.card(context, palette, 20f)
                setPadding(dp(16), dp(10), dp(16), dp(10))
            },
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(56) },
        )
        root?.addView(layer, FrameLayout.LayoutParams(-1, -1))
    }

    /** The text a tap or a drawn line points at, in screen places. */
    private fun picked(line: List<Point>, drawn: Boolean): List<Seen> {
        if (line.isEmpty()) return emptyList()
        val box = Box.around(line)
        fun area(s: Seen) = s.bounds.width().toLong() * s.bounds.height()
        fun touches(s: Seen) = s.bounds.left <= box.right && s.bounds.right >= box.left &&
            s.bounds.top <= box.bottom && s.bounds.bottom >= box.top
        val surrounded = if (!drawn) emptyList() else seen.filter {
            val x = it.bounds.exactCenterX()
            val y = it.bounds.exactCenterY()
            x >= box.left && x <= box.right && y >= box.top && y <= box.bottom
        }
        return surrounded.ifEmpty { listOfNotNull(seen.filter(::touches).minByOrNull(::area)) }
    }

    private companion object {
        const val MAX_CHOICES = 8
        const val MAX_HISTORY = 4_000
        const val MAX_SPOKEN = 600
        const val MAX_NODES = 250
        const val MAX_DEPTH = 40
    }
}
