package com.whatcode.assistant

import com.whatcode.ui.Glyph
import com.whatcode.ui.ui
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.Window
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import com.whatcode.R
import com.whatcode.hosting.savedValues
import com.whatcode.ui.AppTheme

/**
 * What one screen shows of the [Assistant]: the dimmed and blurred screen, the circle being drawn, the cards and the
 * orb. It keeps nothing that has to outlive the screen. Everything runs on the main thread.
 */
@SuppressLint("ClickableViewAccessibility")
class Overlay(val activity: Activity) {

    private val d = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    val palette: AppTheme.Palette = AppTheme.palette(activity)
    private val store = savedValues(activity, "assistant_orb")
    private val decor = activity.window.decorView as ViewGroup

    val root = FrameLayout(activity).apply { translationZ = 100 * d }
    private val scrim = View(activity).apply { setBackgroundColor(0xFF000000.toInt()); alpha = 0f }
    private val ink = InkView(activity).apply { colors(palette) }
    private val touch = View(activity).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val cards = Cards(activity, palette)
    private val bubble = cards.Bubble(::advance, Assistant::dismissWords, Assistant::stop)
    private val box = cards.Ask(::send, ::closeAsk) { ChatViews.dialog(activity) }
    private val question = cards.Question(Assistant::answer, Assistant::stop)
    private val quiz = cards.Quiz(Assistant::reply, Assistant::previousQuestion, Assistant::stop)
    private val orb = OrbView(activity).apply { colors(palette) }
    private val size = dp(64)

    /** The X at the bottom, shown while the circle is dragged; letting go on it takes the circle away. */
    private val away = TextView(activity).apply {
        text = Glyph.of("\u2715")
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(palette.text)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.surface)
            setStroke(dp(1), palette.outline)
        }
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val orbX = Spring(0f, 260f, 0.68f, 0.5f)
    private val orbY = Spring(0f, 260f, 0.68f, 0.5f)
    private val dim = Spring(0f, 220f, 1f, 0.005f)
    private val blur = Spring(0f, 220f, 1f, 0.005f)
    private var blurred = 0f

    private val area = Rect()
    private var placed = false
    private var dragging = false
    private var gesture: Gesture? = null
    private var askAt: Point? = null
    private var asked: Step? = null
    private var sentence: String? = null
    private var ownWindow = false
    private var ownTyping = false
    private var removed = false
    private var nextPosted = false

    private val choreographer = Choreographer.getInstance()
    private var scheduled = false
    private var last = 0L
    private val frame = Choreographer.FrameCallback { now ->
        scheduled = false
        tick(now)
    }

    private val breathing = ObjectAnimator.ofPropertyValuesHolder(
        orb, PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.05f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.05f),
    ).apply { duration = 2_400; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE }

    private val next = Runnable { advance() }
    private val quiet = Runnable { if (!removed) render() }
    private val unmark = Runnable { if (asked == null && gesture == null) { ink.clear(); schedule() } }
    private var speakingUntil = 0L

    private val keys = Keys(activity.window.callback)

    private inner class Keys(val inner: Window.Callback) : Window.Callback by inner {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            val ours = !removed && when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> sheet != null || Assistant.active || Assistant.busy()
                // Escape belongs to the editor and the terminal unless assistant mode is open.
                KeyEvent.KEYCODE_ESCAPE -> Assistant.active
                else -> false
            }
            if (!ours) return inner.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                if (sheet != null) closePanel() else Assistant.back()
            }
            return true
        }

        override fun onPointerCaptureChanged(hasCapture: Boolean) = inner.onPointerCaptureChanged(hasCapture)

        override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
            inner.onProvideKeyboardShortcuts(data, menu, deviceId)
    }

    private val layout = ViewTreeObserver.OnGlobalLayoutListener { if (measureArea()) render() }

    init {
        root.addView(scrim, -1, -1)
        root.addView(ink, -1, -1)
        root.addView(touch, -1, -1)
        for (panel in listOf(box.panel, bubble.panel, question.panel, quiz.panel)) {
            root.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT))
        }
        root.addView(away, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT))
        root.addView(orb, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT))
        orb.visibility = View.INVISIBLE
        orb.isFocusable = true
        orb.setOnClickListener { if (Assistant.active || Assistant.busy()) Assistant.toggle() else openPanel() }
        orb.setOnTouchListener(OrbTouch())
        orb.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(TYPE_ACTION, activity.getString(R.string.asst_overlay_type_action)))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action != TYPE_ACTION) return super.performAccessibilityAction(host, action, args)
                if (!Assistant.active) Assistant.toggle()
                openAsk(Point(orbX.value, orbY.value))
                return true
            }
        }
        touch.setOnTouchListener { _, event -> onScreenTouch(event) }
        activity.window.callback = keys
        decor.addView(root, ViewGroup.LayoutParams(-1, -1))
        decor.viewTreeObserver.addOnGlobalLayoutListener(layout)
    }

    /** The same panel that is used over other apps, while it is open in this activity. */
    private var sheet: AssistPanel? = null

    /** Whether the last request here was spoken: its answers are then read aloud. */
    private var readReplies = false
    private var sheetView: View? = null

    private fun openPanel() {
        if (sheet != null) return
        assistantSettings(activity).orbHidden = false
        val found = Screen.read(activity, root).map {
            val box = android.graphics.Rect(it.box.left.toInt(), it.box.top.toInt(), it.box.right.toInt(), it.box.bottom.toInt())
            ScreenText.Seen(box, PhoneNode(it.number, it.role, it.label))
        }
        val panel = AssistPanel(activity, object : AssistPanel.Host {
            override val woken = true
            override fun dismiss() = closePanel()
            override fun open(intent: android.content.Intent) = activity.startActivity(intent)
            override fun handle(request: String, spoken: Boolean): Boolean {
                closePanel()
                readReplies = spoken
                if (!Assistant.active) Assistant.toggle()
                Assistant.ask(request)
                return true
            }
        })
        val view = panel.view()
        sheet = panel
        sheetView = view
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        panel.screen(found)
        panel.shown()
        render()
    }

    private fun closePanel() {
        val panel = sheet ?: return
        val view = sheetView
        sheet = null
        sheetView = null
        panel.hidden()
        panel.destroy()
        // Posted: this is often called from a touch on the panel itself, and it cannot be removed during that.
        root.post {
            root.removeView(view)
            if (!removed) render()
        }
    }

    fun remove() {
        closePanel()
        removed = true
        if (activity.window.callback === keys) activity.window.callback = keys.inner
        cancelNext()
        root.removeCallbacks(quiet)
        root.removeCallbacks(unmark)
        if (scheduled) choreographer.removeFrameCallback(frame)
        breathing.cancel()
        setBlur(0f)
        if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnGlobalLayoutListener(layout)
        detach()
    }

    private fun detach() {
        if (ownWindow) activity.windowManager.removeViewImmediate(root) else decor.removeView(root)
    }

    /** A dialog is a window of its own over the screen; a question must lie over it, so the layer gets a window too. */
    private fun host(top: Boolean, typing: Boolean) {
        // A window of its own takes no keyboard unless it may be focused, which an answer to write needs.
        if (top == ownWindow && (!top || typing == ownTyping)) return
        ownTyping = typing
        detach()
        ownWindow = top
        if (!top) return decor.addView(root, ViewGroup.LayoutParams(-1, -1))
        val params = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION,
            (if (typing) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        activity.windowManager.addView(root, params)
    }

    private fun alive() = ValueAnimator.areAnimatorsEnabled()

    /** The part of the screen that is free of system bars and the keyboard, in this layer's own pixels. */
    private fun measureArea(): Boolean {
        if (decor.width == 0) return false
        val frame = Rect()
        decor.getWindowVisibleDisplayFrame(frame)
        val at = IntArray(2)
        decor.getLocationOnScreen(at)
        frame.offset(-at[0], -at[1])
        frame.inset(dp(8), dp(8))
        if (frame == area || frame.width() <= size || frame.height() <= size) return false
        area.set(frame)
        val fx = (store.get("x") as? Int ?: 10_000) / 10_000f
        val fy = (store.get("y") as? Int ?: 6_500) / 10_000f
        val x = Placement.fromFraction(fx, area.left.toFloat(), area.right.toFloat(), size.toFloat())
        val y = Placement.fromFraction(fy, area.top.toFloat(), area.bottom.toFloat(), size.toFloat())
        if (!placed) {
            placed = true
            orbX.snap(x)
            orbY.snap(y)
            moveOrb()
            orb.visibility = View.VISIBLE
        } else if (!dragging) {
            orbX.target = x
            orbY.target = y
        }
        return true
    }

    /** Draws the assistant's present state; safe to call at any time and as often as wanted. */
    fun render() {
        if (removed) return
        measureArea()
        if (!placed) return
        val pending = Assistant.pending
        val busy = Assistant.busy()
        val open = Assistant.active && !busy
        if (!open) {
            gesture = null
            if (askAt != null) closeKeyboard()
            askAt = null
        }
        // Over a dialog too, so that a question can be answered and a task stopped.
        val asking = Assistant.asking
        host((pending != null || busy) && Screen.windows(activity, root).size > 1, asking != null)

        if (pending?.step !== asked) {
            val before = asked?.target
            asked = pending?.step
            val target = asked?.target
            if (target != null) {
                val at = location()
                ink.outline(Box(target.left - at[0], target.top - at[1], target.right - at[0], target.bottom - at[1]))
            } else if (before != null || pending == null) {
                ink.clear()
            }
            if (pending != null) {
                question.show(pending.step, area.height())
                placeQuestion()
            }
        } else if (pending != null) {
            placeQuestion()
        }
        if (pending == null) question.panel.dismiss()

        val at = askAt
        if (at != null && pending == null) placeBeside(box.panel, Box(at.x, at.y, at.x, at.y)) else box.panel.dismiss()

        if (asking != null && pending == null) {
            quiz.show(asking, area.height())
            placeQuiz()
        } else {
            if (quiz.field.hasFocus()) {
                keyboard().hideSoftInputFromWindow(quiz.field.windowToken, 0)
                quiz.field.clearFocus()
            }
            quiz.panel.dismiss()
        }

        renderBubble(pending == null && at == null && asking == null, busy)

        // The screen stays clear while the assistant works, so that the person sees where it goes.
        dim.target = when {
            pending != null || asking != null -> 0.24f
            open -> 0.16f
            else -> 0f
        }
        blur.target = if (open) 1f else 0f
        touch.visibility = if (open || pending != null || asking != null) View.VISIBLE else View.GONE

        orb.mood = when {
            busy -> OrbMood.THINKING
            askAt != null || gesture?.dragging == true -> OrbMood.LISTENING
            SystemClock.uptimeMillis() < speakingUntil -> OrbMood.SPEAKING
            Assistant.active -> OrbMood.LISTENING
            else -> OrbMood.IDLE
        }
        orb.contentDescription = when {
            busy -> activity.getString(R.string.asst_overlay_orb_working)
            Assistant.active -> activity.getString(R.string.asst_overlay_orb_close)
            else -> activity.getString(R.string.asst_overlay_orb_open)
        }
        val hidden = assistantSettings(activity).orbHidden && !busy && pending == null && asking == null && !Assistant.active
        // A sheet covers the bottom of the screen, so the bubble steps aside while one shows.
        val covered = !dragging && asSheet && listOf(box.panel, bubble.panel, question.panel, quiz.panel).any { it.wanted }
        orb.visibility = if (hidden || covered || sheet != null) View.INVISIBLE else View.VISIBLE
        breathe(orb.mood == OrbMood.IDLE && !dragging && !hidden && !covered)
        schedule()
    }

    private fun breathe(on: Boolean) {
        if (on && alive()) {
            if (!breathing.isStarted) breathing.start()
        } else if (breathing.isStarted) {
            breathing.cancel()
            orb.scaleX = 1f
            orb.scaleY = 1f
        }
    }

    private fun renderBubble(free: Boolean, busy: Boolean) {
        val words = Assistant.talk.current
        val status = Assistant.working?.let { "$it…" }
        val offer = Assistant.offer
        if (words != sentence) {
            sentence = words
            cancelNext()
            root.removeCallbacks(quiet)
            if (words != null) {
                bubble.words.animate().cancel()
                bubble.words.alpha = 0f
                bubble.words.animate().alpha(1f).setDuration(180).start()
                if (readReplies) Speaker.say(activity, words.toString())
                bubble.words.setOnClickListener { Speaker.say(activity, words.toString()) }
                speakingUntil = SystemClock.uptimeMillis() + minOf(Speech.readingMillis(words), 2_500L)
                root.postDelayed(quiet, minOf(Speech.readingMillis(words), 2_500L) + 50)
            }
        }
        if (!free || (words == null && !busy)) {
            cancelNext()
            bubble.panel.dismiss()
            return
        }
        bubble.words.text = words ?: status
        bubble.status.text = bubble.status.context.ui(status)
        bubble.status.visibility = if (words != null && status != null) View.VISIBLE else View.GONE
        bubble.place.text = if (Assistant.talk.hasNext) activity.getString(R.string.asst_overlay_tap_next, Assistant.talk.place) else Assistant.talk.place
        bubble.place.visibility = if (Assistant.talk.place.isEmpty()) View.GONE else View.VISIBLE
        bubble.offer.text = offer?.first
        bubble.run = offer?.second
        bubble.offer.visibility = if (offer != null && !Assistant.talk.hasNext) View.VISIBLE else View.GONE
        bubble.stopButton.visibility = if (busy) View.VISIBLE else View.GONE
        bubble.close.visibility = if (busy) View.GONE else View.VISIBLE
        placeBeside(bubble.panel, Box(orbX.target, orbY.target, orbX.target + size, orbY.target + size))

        // A screen reader reads at its own speed, so nothing is taken away from under it.
        val manager = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val moves = Assistant.talk.hasNext || (!busy && offer == null)
        if (words != null && moves && !manager.isTouchExplorationEnabled && !nextPosted) {
            root.postDelayed(next, Speech.readingMillis(words))
            nextPosted = true
        }
    }

    private fun cancelNext() {
        root.removeCallbacks(next)
        nextPosted = false
    }

    private fun advance() {
        cancelNext()
        if (Assistant.talk.advance()) render() else if (!Assistant.busy()) Assistant.dismissWords()
    }

    private val asSheet get() = assistantSettings(activity).bubbleSheet

    /** The bottom sheet look: the whole width, sliding in from the bottom, or from the top to leave a target clear. */
    private fun dock(panel: Panel, top: Boolean = false) {
        panel.fill = true
        box.wide(true)
        cards.measure(panel, minOf(dp(640), area.width()), area.height())
        val height = panel.measuredHeight.toFloat()
        val x = area.exactCenterX() - panel.measuredWidth / 2f
        val y = if (top) area.top.toFloat() else maxOf(area.top.toFloat(), area.bottom - height)
        panel.present(x, y, x, if (top) area.top - height else area.bottom.toFloat())
    }

    private fun placeBeside(panel: Panel, anchor: Box) {
        if (asSheet) return dock(panel)
        panel.fill = false
        box.wide(false)
        cards.measure(panel, minOf(dp(320), area.width()), area.height())
        val bounds = Box(area.left.toFloat(), area.top.toFloat(), area.right.toFloat(), area.bottom.toFloat())
        val to = Placement.beside(anchor, panel.measuredWidth.toFloat(), panel.measuredHeight.toFloat(), bounds, 8 * d)
        panel.present(to.x, to.y, anchor.centerX - panel.measuredWidth / 2f, anchor.centerY - panel.measuredHeight / 2f)
    }

    /** The question takes the half of the screen that the thing being asked about does not. */
    private fun placeQuestion() {
        val panel = question.panel
        val target = asked?.target
        val low = target != null && target.centerY - location()[1] > area.exactCenterY()
        if (asSheet) return dock(panel, top = low)
        panel.fill = false
        cards.measure(panel, minOf(dp(420), area.width()), area.height())
        val x = area.exactCenterX() - panel.measuredWidth / 2f
        val y = if (low) area.top.toFloat() else (area.bottom - panel.measuredHeight).toFloat()
        panel.present(x, maxOf(area.top.toFloat(), y), orbX.value, orbY.value)
    }

    /** At the bottom of what the keyboard leaves free. */
    private fun placeQuiz() {
        val panel = quiz.panel
        if (asSheet) return dock(panel)
        panel.fill = false
        cards.measure(panel, minOf(dp(420), area.width()), area.height())
        val x = area.exactCenterX() - panel.measuredWidth / 2f
        panel.present(x, maxOf(area.top.toFloat(), (area.bottom - panel.measuredHeight).toFloat()), orbX.value, orbY.value)
    }

    private fun location() = IntArray(2).also { root.getLocationOnScreen(it) }

    // ---------------------------------------------------------------- touches

    private fun onScreenTouch(event: MotionEvent): Boolean {
        // While a question waits, the screen under it must not change.
        if (Assistant.pending != null || Assistant.asking != null) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touch.requestUnbufferedDispatch(event)
                root.removeCallbacks(unmark)
                gesture = Gesture(event.x, event.y, ViewConfiguration.get(activity).scaledTouchSlop * 1.5f)
            }
            MotionEvent.ACTION_MOVE -> gesture?.let { g ->
                val was = g.dragging
                for (i in 0 until event.historySize) g.move(event.getHistoricalX(i), event.getHistoricalY(i))
                g.move(event.x, event.y)
                if (g.dragging) {
                    ink.draw(g.points)
                    if (!was) {
                        closeKeyboard()
                        askAt = null
                        Assistant.attached = null
                        Assistant.dismissWords()
                    }
                }
            }
            MotionEvent.ACTION_UP -> gesture?.let { g ->
                gesture = null
                when {
                    g.isCircle(24 * d) -> explain(g.points)
                    !g.dragging -> openAsk(Point(event.x, event.y))
                    else -> { ink.clear(); render() }
                }
            }
            // A second finger or the system taking the touch ends the gesture without doing anything.
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                gesture = null
                ink.clear()
                render()
            }
        }
        schedule()
        return true
    }

    private fun explain(points: List<Point>) {
        ink.settle()
        schedule()
        val at = location()
        val outline = points.map { Point(it.x + at[0], it.y + at[1]) }
        val inside = Screen.read(activity, root, Box.around(outline)).filter { Region.covers(outline, it.box) }
        root.postDelayed(unmark, 1_200)
        if (inside.isEmpty()) return Assistant.tell(activity.getString(R.string.asst_overlay_cant_read))
        Assistant.ask(
            "Explain the part of the app I circled, in short sentences. Do not take any action, but you may read help pages.",
            inside.joinToString("\n") { it.line() },
            act = false,
        )
    }

    /** Opens the request box in the middle of the screen. */
    fun ask() = root.post { openAsk(Point(root.width / 2f, root.height / 3f)); render() }

    private fun openAsk(at: Point) {
        askAt = at
        Assistant.dismissWords()
        box.field.requestFocus()
        box.field.post { keyboard().showSoftInput(box.field, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun closeAsk() {
        Assistant.attached = null
        closeKeyboard()
        askAt = null
        render()
    }

    private fun send(words: String) {
        closeKeyboard()
        askAt = null
        box.field.setText("")
        readReplies = false
        Assistant.ask(words)
    }

    private fun keyboard() = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun closeKeyboard() {
        if (!box.field.hasFocus()) return
        keyboard().hideSoftInputFromWindow(box.field.windowToken, 0)
        box.field.clearFocus()
    }

    /** Follows the finger exactly; on release the speed carries on into a spring. */
    private inner class OrbTouch : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var fromX = 0f
        private var fromY = 0f
        private var speed: VelocityTracker? = null

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            // Raw places, because the view moves under the finger.
            val raw = MotionEvent.obtain(event).apply { setLocation(event.rawX, event.rawY) }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.requestUnbufferedDispatch(event)
                    downX = event.rawX
                    downY = event.rawY
                    fromX = orbX.value
                    fromY = orbY.value
                    orbX.snap(fromX)
                    orbY.snap(fromY)
                    speed = VelocityTracker.obtain()
                    speed?.addMovement(raw)
                }
                MotionEvent.ACTION_MOVE -> {
                    speed?.addMovement(raw)
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && kotlin.math.hypot(dx, dy) > ViewConfiguration.get(activity).scaledTouchSlop) {
                        dragging = true
                        breathe(false)
                        away.translationX = area.exactCenterX() - size / 2f
                        away.translationY = (area.bottom - size).toFloat()
                        away.visibility = View.VISIBLE
                    }
                    if (dragging) {
                        orbX.snap(Placement.clamp(fromX + dx, area.left.toFloat(), area.right.toFloat(), size.toFloat()))
                        orbY.snap(Placement.clamp(fromY + dy, area.top.toFloat(), area.bottom.toFloat(), size.toFloat()))
                        moveOrb()
                        val near = overAway()
                        away.scaleX = if (near) 1.3f else 1f
                        away.scaleY = away.scaleX
                        if (bubble.panel.wanted) placeBeside(bubble.panel, Box(orbX.value, orbY.value, orbX.value + size, orbY.value + size))
                        schedule()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    speed?.addMovement(raw)
                    speed?.computeCurrentVelocity(1000)
                    val vx = speed?.xVelocity ?: 0f
                    val vy = speed?.yVelocity ?: 0f
                    speed?.recycle()
                    speed = null
                    if (dragging) release(vx, vy) else if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                }
            }
            raw.recycle()
            return true
        }

        private fun overAway() = kotlin.math.hypot(
            orbX.value - away.translationX, orbY.value - away.translationY,
        ) < size

        private fun release(vx: Float, vy: Float) {
            dragging = false
            val drop = overAway()
            away.visibility = View.GONE
            away.scaleX = 1f
            away.scaleY = 1f
            val w = size.toFloat()
            if (drop) {
                // It comes back where it was before this drag.
                orbX.snap(fromX)
                orbY.snap(fromY)
                moveOrb()
                Assistant.hideOrb(true)
                return
            }
            orbX.target = Placement.clamp(orbX.value + vx * GLIDE, area.left.toFloat(), area.right.toFloat(), w)
            orbY.target = Placement.clamp(orbY.value + vy * GLIDE, area.top.toFloat(), area.bottom.toFloat(), w)
            orbX.kick(vx)
            orbY.kick(vy)
            store.put("x", (Placement.toFraction(orbX.target, area.left.toFloat(), area.right.toFloat(), w) * 10_000).toInt())
            store.put("y", (Placement.toFraction(orbY.target, area.top.toFloat(), area.bottom.toFloat(), w) * 10_000).toInt())
            render()
        }
    }

    // ---------------------------------------------------------------- frames

    private fun moveOrb() {
        // The spring may overshoot; the orb never leaves the screen.
        orb.translationX = Placement.clamp(orbX.value, area.left.toFloat(), area.right.toFloat(), size.toFloat())
        orb.translationY = Placement.clamp(orbY.value, area.top.toFloat(), area.bottom.toFloat(), size.toFloat())
    }

    private fun schedule() {
        if (scheduled || removed) return
        scheduled = true
        choreographer.postFrameCallback(frame)
    }

    private fun tick(now: Long) {
        val seconds = if (last == 0L) 1f / 60f else (now - last) / 1_000_000_000f
        val motion = alive()
        var moving = false
        fun run(spring: Spring) {
            if (motion) moving = spring.step(seconds) || moving else spring.snap(spring.target)
        }
        if (!dragging) {
            run(orbX)
            run(orbY)
            moveOrb()
        }
        run(dim)
        run(blur)
        scrim.alpha = dim.value.coerceIn(0f, 1f)
        setBlur(blur.value)
        moving = box.panel.step(seconds, motion) || moving
        moving = bubble.panel.step(seconds, motion) || moving
        moving = question.panel.step(seconds, motion) || moving
        moving = quiz.panel.step(seconds, motion) || moving
        moving = ink.step(seconds, motion) || moving
        moving = orb.step(seconds, motion) || moving
        if (moving) {
            last = now
            schedule()
        } else {
            last = 0L
        }
    }

    /** A slight blur of everything under this layer (Android 12 and later; older phones only dim). */
    private fun setBlur(amount: Float) {
        if (Build.VERSION.SDK_INT < 31) return
        // Half pixel steps, so that the effect is not built again for changes nobody can see.
        val radius = Math.round(amount.coerceIn(0f, 1f) * 3f * d * 2) / 2f
        if (radius == blurred) return
        blurred = radius
        val effect = if (radius <= 0f) null else RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        for (i in 0 until decor.childCount) decor.getChildAt(i).let { if (it !== root) it.setRenderEffect(effect) }
    }

    private companion object {
        /** How far a flung orb glides on, in seconds of its speed. */
        const val GLIDE = 0.12f
        const val TYPE_ACTION = 0x02000001
    }
}
