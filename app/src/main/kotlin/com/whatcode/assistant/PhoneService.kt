package com.whatcode.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

    override fun onServiceConnected() = refresh()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = refresh()

    override fun onInterrupt() = stop()

    override fun onUnbind(intent: Intent?): Boolean {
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

    private fun button(label: Int, click: () -> Unit) = Button(this).apply {
        setText(label)
        isAllCaps = false
        setTextColor(palette.accent)
        setBackgroundColor(0)
        setOnClickListener { click() }
    }

    /** A card at the bottom of the screen: the words, an optional box to type in, and its buttons. */
    private fun show(words: String, field: EditText?, vararg buttons: Pair<Int, () -> Unit>) {
        close()
        hideOrb()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.surface)
                setStroke(dp(1), palette.outline)
            }
        }
        val text = TextView(this).apply {
            this.text = words
            textSize = 15f
            setTextColor(palette.text)
        }
        val scroll = ScrollView(this).apply { addView(text) }
        val tall = words.length > 400
        card.addView(scroll, LinearLayout.LayoutParams(-1, if (tall) resources.displayMetrics.heightPixels / 3 else -2))
        if (field != null) card.addView(field, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(this).apply { gravity = Gravity.END }
        for ((label, click) in buttons) row.addView(button(label, click), LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row, LinearLayout.LayoutParams(-1, -2))
        val params = params(-1, -2, focusable = field != null).apply {
            gravity = Gravity.BOTTOM
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        wm.addView(card, params)
        panel = card
    }

    private fun tell(words: String) = show(words, null, R.string.common_close to { stop() })

    /** The box to type a request in. */
    private fun ask() {
        val field = EditText(this).apply {
            hint = getString(R.string.asst_phone_hint)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
        }
        val send: Pair<Int, () -> Unit> = R.string.asst_phone_ask to {
            val request = field.text.toString().trim()
            if (request.isNotEmpty()) next(request, mutableListOf())
        }
        show(getString(R.string.asst_phone_intro), field, R.string.asst_phone_circle to { circle() }, send, R.string.common_close to { stop() })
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
            send(listOf(ChatMessage("system", PhoneActions.SYSTEM), ChatMessage("user", body))) { answer ->
                val reply = Protocol.parse(answer)
                val step = PhoneActions.step(reply)
                val target = step?.let { s -> seen.firstOrNull { it.info.id == idOf(s) } }
                when {
                    step == null || (idOf(step) != null && target == null) -> tell(reply.say.ifBlank { getString(R.string.asst_phone_no_step) })
                    done.size >= PhoneActions.MAX_STEPS -> tell(getString(R.string.asst_phone_too_many))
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

    private fun open(name: String): Boolean {
        val launchers = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val app = launchers.firstOrNull { it.loadLabel(packageManager).toString().equals(name, ignoreCase = true) } ?: return false
        val start = packageManager.getLaunchIntentForPackage(app.activityInfo.packageName) ?: return false
        return runCatching { startActivity(start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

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

    private companion object {
        /** How long a screen is given to settle after a window goes or a step is done. */
        const val SETTLE_MS = 600L
        /** How long a step that runs by itself is shown first, so that there is time to stop it. */
        const val SHOWN_MS = 1_200L
        const val MAX_NODES = 250
        const val MAX_DEPTH = 40
    }
}
