package com.whatcode.assistant

import com.whatcode.ui.ui
import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ErrorLog
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.hosting.savedValues
import com.whatcode.ui.AppTheme
import java.io.IOException
import kotlin.math.hypot

/**
 * The floating circle outside WhatCode (Beta): circle something to ask about it, or ask for help moving around the
 * phone. It reads another app's screen only after the person taps the circle. A step waits for Allow unless the person
 * chose "Always allow", and [PhoneActions.alwaysAsks] steps wait every time. Password fields are never read or typed into. Everything but the requests runs on the main thread.
 */
@SuppressLint("ClickableViewAccessibility")
class PhoneService : AccessibilityService() {

    /** A node as read, with what is needed to act on it. */
    private class Seen(val node: AccessibilityNodeInfo, val bounds: Rect, val info: PhoneNode)

    private class App(val name: String, val packageName: String)

    private var recognizer: SpeechRecognizer? = null

    private val ui = Handler(Looper.getMainLooper())
    private var orb: View? = null
    private var panel: View? = null
    private var sheet: View? = null
    private var http: HttpsHostHttp? = null

    /** Grows when a request is stopped, so that a late answer is dropped. */
    private var run = 0

    private val wm get() = getSystemService(WindowManager::class.java)
    private val palette get() = AppTheme.palette(this)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val update = Runnable {
        val settings = assistantSettings(this)
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val allowed = settings.enabled && settings.phone && !locked
        if (!allowed) {
            run++
            http?.cancel()
            close()
        }
        if (allowed && !settings.orbHidden && Assistant.activity() == null && panel == null && sheet == null) showOrb() else hideOrb()
    }

    override fun onServiceConnected() {
        running = this
        refresh()
    }

    override fun onDestroy() {
        running = null
        deaf()
        super.onDestroy()
    }

    /** Opened as the phone's assistant: listens once the screen has settled. */
    fun summon() {
        ui.postDelayed({
            val settings = assistantSettings(this)
            val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
            if (settings.enabled && settings.phone && !locked) listen()
        }, SETTLE_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = refresh()

    override fun onInterrupt() = stop()

    override fun onUnbind(intent: Intent?): Boolean {
        running = null
        stop()
        hideOrb()
        return false
    }

    private fun refresh() {
        ui.removeCallbacks(update)
        ui.postDelayed(update, 300)
    }

    private fun params(width: Int, height: Int, focusable: Boolean = false) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        if (focusable) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    )

    private fun round() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(palette.surface)
        setStroke(dp(2), palette.accent)
    }

    private fun showOrb() {
        if (orb != null) return
        val size = dp(56)
        val store = savedValues(this, "assistant_orb")
        val screen = resources.displayMetrics
        val at = params(size, size).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = store.get("phone_x") as? Int ?: (screen.widthPixels - size)
            y = store.get("phone_y") as? Int ?: (screen.heightPixels / 2)
        }
        val away = TextView(this).apply {
            text = "\u2715"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(palette.text)
            background = round()
        }
        val view = TextView(this).apply {
            text = "\u2726"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(palette.accent)
            background = round()
            contentDescription = getString(R.string.asst_overlay_orb_open)
            setOnClickListener { ask() }
        }
        var downX = 0f
        var downY = 0f
        var fromX = 0
        var fromY = 0
        var dragging = false
        var near = false
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    fromX = at.x
                    fromY = at.y
                    dragging = false
                    near = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && hypot(dx, dy) > ViewConfiguration.get(this).scaledTouchSlop) {
                        dragging = true
                        wm.addView(away, params(size, size).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(48) })
                    }
                    if (dragging) {
                        at.x = fromX + dx.toInt()
                        at.y = fromY + dy.toInt()
                        wm.updateViewLayout(v, at)
                        val spot = IntArray(2)
                        away.getLocationOnScreen(spot)
                        near = away.width > 0 && hypot(event.rawX - spot[0] - size / 2f, event.rawY - spot[1] - size / 2f) < size
                        away.scaleX = if (near) 1.3f else 1f
                        away.scaleY = away.scaleX
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        wm.removeView(away)
                        if (near && event.actionMasked == MotionEvent.ACTION_UP) {
                            assistantSettings(this).orbHidden = true
                            hideOrb()
                        } else {
                            store.put("phone_x", at.x)
                            store.put("phone_y", at.y)
                        }
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        v.performClick()
                    }
                }
            }
            true
        }
        wm.addView(view, at)
        orb = view
    }

    private fun hideOrb() {
        orb?.let { wm.removeView(it) }
        orb = null
    }

    private fun close() {
        deaf()
        panel?.let { wm.removeView(it) }
        panel = null
        sheet?.let { wm.removeView(it) }
        sheet = null
    }

    private fun stop() {
        run++
        http?.cancel()
        close()
        refresh()
    }

    private fun button(label: String, primary: Boolean, click: () -> Unit) = Button(this).apply {
        text = context.ui(label)
        AppTheme.button(this@PhoneService, this, palette, primary)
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
        hideOrb()
        val asSheet = assistantSettings(this).bubbleSheet
        val card = LinearLayout(this).apply {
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
                AppTheme.card(this@PhoneService, palette, 20f)
            }
        }
        if (asSheet) {
            val title = TextView(this).apply {
                setText(R.string.asst_bubble_group)
                textSize = 12f
                setTextColor(palette.muted)
                setPadding(0, 0, 0, dp(8))
            }
            card.addView(title)
        }
        val text = TextView(this).apply {
            this.text = context.ui(words)
            textSize = 16f
            setTextColor(palette.text)
        }
        val inside = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text)
            if (extra != null) addView(extra)
            for ((name, click) in picks) addView(button(name, false, click), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        val limit = resources.displayMetrics.heightPixels / (if (extra != null) 2 else 3)
        val scroll = object : ScrollView(this) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) =
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST))
        }
        scroll.addView(inside)
        card.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        if (field != null) {
            field.background = AppTheme.rounded(this, palette.key, 12f, palette.outline)
            field.setPadding(dp(12), dp(10), dp(12), dp(10))
            card.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        val row = LinearLayout(this)
        for ((label, click) in buttons) {
            val primary = label == R.string.asst_phone_ask || label == R.string.asst_phone_allow
            row.addView(button(getString(label), primary, click), LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(6) })
        }
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        wm.addView(card, place(card, asSheet, typing = field != null))
        panel = card
        return text
    }

    private fun place(card: View, asSheet: Boolean, typing: Boolean): WindowManager.LayoutParams {
        val screen = resources.displayMetrics
        val width = if (asSheet) -1 else minOf(dp(320), screen.widthPixels - dp(24))
        val at = params(width, -2, focusable = typing)
        at.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        if (asSheet) {
            at.gravity = Gravity.BOTTOM
        } else if (typing) {
            // Kept at the bottom, where the window moves up for the keyboard.
            at.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            at.y = dp(24)
        } else {
            card.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(screen.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val store = savedValues(this, "assistant_orb")
            val size = dp(56)
            val x = (store.get("phone_x") as? Int ?: (screen.widthPixels - size)).toFloat()
            val y = (store.get("phone_y") as? Int ?: (screen.heightPixels / 2)).toFloat()
            val area = Box(dp(8).toFloat(), dp(8).toFloat(), (screen.widthPixels - dp(8)).toFloat(), (screen.heightPixels - dp(48)).toFloat())
            val to = Placement.beside(Box(x, y, x + size, y + size), width.toFloat(), card.measuredHeight.toFloat(), area, dp(8).toFloat())
            at.gravity = Gravity.TOP or Gravity.LEFT
            at.x = to.x.toInt()
            at.y = to.y.toInt()
        }
        return at
    }

    private fun tell(words: String) {
        show(words, null, R.string.common_close to { stop() })
    }

    /** The box to type a request in. */
    private fun ask(intro: String = getString(R.string.asst_phone_intro)) {
        val field = EditText(this).apply {
            hint = getString(R.string.asst_phone_hint)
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
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            close()
            startActivity(Intent(this, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return ask(getString(R.string.asst_voice_no_service))
        val shown = show(
            getString(R.string.asst_phone_listening), null,
            R.string.asst_phone_keyboard to { ask() }, R.string.common_close to { stop() },
        )
        val made = SpeechRecognizer.createSpeechRecognizer(this)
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
                val words = heard(results) ?: return ask(getString(R.string.asst_dict_nothing_heard))
                deaf()
                handle(words)
            }

            override fun onError(error: Int) {
                if (recognizer === made) ask(getString(R.string.asst_dict_nothing_heard))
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
            Personal.Ask.Summary -> tell(PersonalTools.summary(this))
            is Personal.Ask.Add -> {
                PersonalStore.of(this).addTodo(own.text, null)
                checklist()
            }
            null -> openOrAsk(request)
        }
    }

    private fun checklist() {
        card(
            getString(R.string.personal_todos), null, emptyList(), listOf(R.string.common_close to { stop() }),
            TodoViews.list(this, palette),
        )
    }

    /** A tool of the Assistant section that the model asked for. */
    private fun personal(request: String, done: MutableList<String>, call: ToolCall) {
        if (done.size >= PhoneActions.MAX_STEPS) return tell(getString(R.string.asst_phone_too_many))
        val step = try {
            PersonalTools.step(this, call)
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
        val saved = name?.let { PersonalTools.saved(this, it) }
        // A saved trigger goes first: it names its own app, or none when it is a website.
        val wanted = if (saved != null) PersonalTools.appName(this, saved) else name
        val found = wanted?.let { apps(it) }.orEmpty()
        val sites = if (found.isNotEmpty()) emptyList() else saved?.let { listOf(it) } ?: name?.let { PersonalTools.sites(this, it) }.orEmpty()
        val routine = PersonalTools.routine(this, request)
        when {
            sites.size == 1 -> {
                val site = sites[0]
                if (assistantSettings(this).phoneAuto) browse(site) else {
                    propose("", getString(R.string.asst_phone_open, site.name), PhoneStep.Open(site.name.substringBefore(',')), null) { browse(site) }
                }
            }
            found.isEmpty() && routine != null -> next(PersonalTools.routineRequest(routine), mutableListOf())
            found.isEmpty() -> next(request, mutableListOf())
            found.size > 1 -> choose(found) { go(it) }
            assistantSettings(this).phoneAuto -> go(found[0])
            else -> {
                val app = found[0]
                propose("", getString(R.string.asst_phone_open, app.name), PhoneStep.Open(app.name), null) { go(app) }
            }
        }
    }

    private fun browse(site: PersonalStore.Entry) {
        close()
        if (runCatching { PersonalTools.open(this, site) }.isSuccess) refresh() else tell(getString(R.string.asst_phone_cant_open, site.name))
    }

    private fun go(app: App) {
        close()
        if (launch(app)) refresh() else tell(getString(R.string.asst_phone_cant_open, app.name))
    }

    private fun choose(found: List<App>, pick: (App) -> Unit) {
        card(
            getString(R.string.asst_phone_which), null,
            found.take(MAX_CHOICES).map { app -> app.name to { pick(app) } },
            listOf(R.string.common_close to { stop() }),
        )
    }

    /** Sends [messages] on another thread and gives the answer back, unless the request was stopped meanwhile. */
    private fun send(messages: List<ChatMessage>, done: (String) -> Unit) {
        val settings = assistantSettings(this)
        settings.missing()?.let { return tell(it) }
        val id = ++run
        val wire = HttpsHostHttp(120_000, loopbackHttp = true)
        http = wire
        show(getString(R.string.asst_thinking), null, R.string.asst_phone_stop to { stop() })
        Thread {
            val answer = try {
                Result.success(AssistantClient(settings, wire).ask(Prepared("Phone", messages)).text)
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, "Asking about the phone screen", e)
                Result.failure(e)
            }
            ui.post {
                if (id != run) return@post
                answer.onSuccess(done).onFailure {
                    tell((it as? IOException)?.message?.ifBlank { null } ?: getString(R.string.asst_failed_log))
                }
            }
        }.start()
    }

    private fun explain(request: String, about: String) {
        val body = request + "\n\n" + Protocol.data("What the person circled", about)
        send(listOf(ChatMessage("system", PhoneActions.EXPLAIN), ChatMessage("user", body))) { tell(Protocol.parse(it).say.ifBlank { it }) }
    }

    /** Reads the screen once the panel is off it, asks for one step, and shows it for the person to allow. */
    private fun next(request: String, done: MutableList<String>) {
        close()
        ui.postDelayed({
            val seen = read()
            val screen = PhoneActions.describe(seen.map { it.info }, assistantSettings(this).maxChars)
            var body = "The request: $request\n\n" + Protocol.data("The screen", screen)
            if (done.isNotEmpty()) body += "\n\nSteps done so far:\n" + done.joinToString("\n")
            send(listOf(ChatMessage("system", PhoneActions.SYSTEM + PersonalTools.prompt(this)), ChatMessage("user", body))) { answer ->
                val reply = Protocol.parse(answer)
                val call = reply.calls.firstOrNull()
                if (call != null && call.tool in PersonalTools.NAMES) {
                    personal(request, done, call)
                    return@send
                }
                val step = PhoneActions.step(reply)
                val target = step?.let { s -> seen.firstOrNull { it.info.id == idOf(s) } }
                when {
                    step == null || (idOf(step) != null && target == null) -> tell(reply.say.ifBlank { getString(R.string.asst_phone_no_step) })
                    done.size >= PhoneActions.MAX_STEPS -> tell(getString(R.string.asst_phone_too_many))
                    step is PhoneStep.Open && apps(step.app).size > 1 -> choose(apps(step.app)) { app ->
                        val did = launch(app)
                        done.add(getString(R.string.asst_phone_open, app.name) + if (did) "" else " (did not work)")
                        next(request, done)
                    }
                    else -> {
                        val what = describe(step, target?.info?.text.orEmpty())
                        propose(reply.say, what, step, target) { perform(request, done, step, target, what) }
                    }
                }
            }
        }, SETTLE_MS)
    }

    /** Shows the step and waits for Allow; a step that may go on by itself is shown with Stop and then runs. */
    private fun propose(say: String, what: String, step: PhoneStep, target: Seen?, go: () -> Unit) {
        val settings = assistantSettings(this)
        val words = listOf(say, what).filter { it.isNotBlank() }.joinToString("\n\n")
        val risky = PhoneActions.alwaysAsks(step, target?.info?.role.orEmpty(), target?.info?.text.orEmpty())
        val stop = R.string.asst_phone_stop to { stop() }
        val allow = R.string.asst_phone_allow to go
        when {
            risky -> show(words, null, allow, stop)
            settings.phoneAuto -> {
                show(words, null, stop)
                val id = run
                ui.postDelayed({ if (id == run) go() }, SHOWN_MS)
            }
            else -> {
                val always: Pair<Int, () -> Unit> = R.string.asst_phone_always to {
                    settings.phoneAuto = true
                    go()
                }
                show(words, null, allow, always, stop)
            }
        }
    }

    private fun idOf(step: PhoneStep): Int? = when (step) {
        is PhoneStep.LongPress -> step.id
        is PhoneStep.Tap -> step.id
        is PhoneStep.Type -> step.id
        is PhoneStep.Scroll -> step.id
        else -> null
    }

    private fun describe(step: PhoneStep, target: String): String = when (step) {
        is PhoneStep.Tap -> getString(R.string.asst_phone_tap, target)
        is PhoneStep.LongPress -> getString(R.string.asst_phone_long_press, target)
        is PhoneStep.Type -> getString(R.string.asst_phone_type, step.text, target)
        is PhoneStep.Scroll -> getString(if (step.forward) R.string.asst_phone_scroll_down else R.string.asst_phone_scroll_up)
        is PhoneStep.Open -> getString(R.string.asst_phone_open, step.app)
        PhoneStep.Back -> getString(R.string.asst_phone_back)
        PhoneStep.Home -> getString(R.string.asst_phone_home)
    }

    private fun perform(request: String, done: MutableList<String>, step: PhoneStep, target: Seen?, what: String) {
        close()
        val id = run
        ui.postDelayed({
            if (id != run) return@postDelayed
            // The screen may have changed while the person was reading; then nothing is touched and it is read again.
            val same = target == null || (target.node.refresh() && Rect().also { target.node.getBoundsInScreen(it) } == target.bounds &&
                label(target.node) == target.info.text)
            val did = same && when (step) {
                is PhoneStep.Tap -> tap(target!!)
                is PhoneStep.LongPress -> target!!.node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                is PhoneStep.Type -> !target!!.node.isPassword && target.node.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, step.text) },
                )
                is PhoneStep.Scroll -> target!!.node.performAction(
                    if (step.forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                )
                is PhoneStep.Open -> open(step.app)
                PhoneStep.Back -> performGlobalAction(GLOBAL_ACTION_BACK)
                PhoneStep.Home -> performGlobalAction(GLOBAL_ACTION_HOME)
            }
            done.add(what + if (did) "" else " (did not work)")
            next(request, done)
        }, SETTLE_MS)
    }

    private fun tap(target: Seen): Boolean {
        var node: AccessibilityNodeInfo? = target.node
        while (node != null && !node.isClickable) node = node.parent
        if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
        val path = Path().apply { moveTo(target.bounds.exactCenterX(), target.bounds.exactCenterY()) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build(), null, null)
    }

    /** The apps with a launcher icon that [name] may mean. */
    private fun apps(name: String): List<App> {
        val all = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { App(it.loadLabel(packageManager).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
        return PhoneActions.matchApps(name, all.map { it.name }).map { all[it] }
    }

    private fun launch(app: App): Boolean {
        val start = packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        return runCatching { startActivity(start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    private fun open(name: String): Boolean = apps(name).singleOrNull()?.let { launch(it) } == true

    private fun label(node: AccessibilityNodeInfo): String =
        if (node.isPassword) "" else (node.text?.takeIf { it.isNotEmpty() } ?: node.contentDescription ?: node.hintText ?: "").toString()

    /** What is showing in the app in front. */
    private fun read(): List<Seen> {
        val out = ArrayList<Seen>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (out.size >= MAX_NODES || depth > MAX_DEPTH || !node.isVisibleToUser) return
            val text = label(node)
            val useful = text.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable
            if (useful) {
                val bounds = Rect().also { node.getBoundsInScreen(it) }
                val role = if (node.isPassword) "password field" else node.className?.toString()?.substringAfterLast('.').orEmpty()
                out.add(Seen(node, bounds, PhoneNode(out.size + 1, role, text, node.isEditable && !node.isPassword, node.isScrollable)))
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, depth + 1) }
        }
        rootInActiveWindow?.let { walk(it, 0) }
        return out
    }

    /** A layer to draw a circle on; what lies inside it is what the question is about. */
    private fun circle() {
        close()
        val ink = InkView(this).apply { colors(palette) }
        val layer = FrameLayout(this).apply {
            setBackgroundColor(0x22000000)
            addView(ink, -1, -1)
            contentDescription = getString(R.string.asst_phone_circle)
        }
        var gesture: Gesture? = null
        val raw = ArrayList<Point>()
        layer.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    raw.clear()
                    raw.add(Point(event.rawX, event.rawY))
                    gesture = Gesture(event.x, event.y, ViewConfiguration.get(this).scaledTouchSlop * 1.5f)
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
                    if (!round) stop() else ui.postDelayed({
                        val inside = read().filter {
                            val b = it.bounds
                            it.info.text.isNotBlank() && Region.covers(raw, Box(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()))
                        }
                        if (inside.isEmpty()) tell(getString(R.string.asst_overlay_cant_read))
                        else explain(getString(R.string.asst_phone_explain), PhoneActions.describe(inside.map { it.info }, assistantSettings(this).maxChars))
                    }, SETTLE_MS)
                }
                MotionEvent.ACTION_CANCEL -> stop()
            }
            true
        }
        val full = params(-1, -1).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        wm.addView(layer, full)
        sheet = layer
    }

    companion object {
        /** The service while the system has it running. */
        var running: PhoneService? = null
            private set

        private const val MAX_CHOICES = 8
        /** How long a screen is given to settle after a window goes or a step is done. */
        const val SETTLE_MS = 600L
        /** How long a step that runs by itself is shown first, so that there is time to stop it. */
        const val SHOWN_MS = 1_200L
        const val MAX_NODES = 250
        const val MAX_DEPTH = 40
    }
}
