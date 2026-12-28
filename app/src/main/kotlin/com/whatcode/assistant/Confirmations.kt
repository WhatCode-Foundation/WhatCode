package com.whatcode.assistant

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** Something the Assistant has just saved, so that it can be shown, changed or taken back. */
class Saved(val kind: PersonalStore.Kind?, val id: Long, val text: String)

/**
 * The card that shows for a moment in the middle of the screen after something is saved: a tap on its words edits
 * them and Undo removes it. It goes over the bubble when that is open, else over the screen of the app in front.
 */
object Confirmations {

    private val ui = Handler(Looper.getMainLooper())

    /** The bubble's own place for cards while it is open outside the app. */
    var bubble: LinearLayout? = null

    fun layer(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        elevation = 48 * resources.displayMetrics.density
        tag = TAG
    }

    /** May be called from any thread. A null [Saved.kind] is a to-do. */
    fun post(saved: Saved) = ui.post {
        val layer = bubble ?: Assistant.frontScreen()?.let { over(it) } ?: return@post
        show(layer, saved)
    }.let { }

    private fun over(activity: Activity): LinearLayout? {
        val screen = activity.window.decorView as? ViewGroup ?: return null
        screen.findViewWithTag<LinearLayout>(TAG)?.let { return it }
        return layer(activity).also { screen.addView(it, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
    }

    private fun title(kind: PersonalStore.Kind?) = when (kind) {
        null -> R.string.asst_saved_todo
        PersonalStore.Kind.NOTES -> R.string.asst_saved_note
        PersonalStore.Kind.SITES -> R.string.asst_saved_site
        PersonalStore.Kind.ROUTINES -> R.string.asst_saved_routine
        PersonalStore.Kind.FACTS -> R.string.asst_saved_fact
    }

    private fun show(layer: LinearLayout, saved: Saved) {
        val context = layer.context
        val palette = AppTheme.palette(context)
        val cards = Cards(context, palette)
        val settings = assistantSettings(context)
        val animate = settings.cardAnimations
        fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = AppTheme.card(context, palette, 28f)
            setPadding(dp(20), dp(20), dp(20), dp(16))
            isClickable = true
        }
        val close = Runnable {
            if (animate) {
                card.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(250).withEndAction { layer.removeView(card) }
            } else {
                layer.removeView(card)
            }
        }
        fun words(value: String, size: Float, color: Int) = TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
        }
        val tick = Tick(context, palette.accent)
        card.addView(tick, LinearLayout.LayoutParams(dp(72), dp(72)))
        card.addView(words(context.getString(title(saved.kind)), 13f, palette.muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val body = words(saved.text, 18f, palette.text).apply {
            maxLines = 4
            setPadding(0, dp(8), 0, dp(12))
        }
        card.addView(body, LinearLayout.LayoutParams(-1, -2))

        val buttons = LinearLayout(context)
        val undo = cards.button(context.getString(R.string.asst_saved_undo)) {
            card.removeCallbacks(close)
            remove(context, saved)
            layer.removeView(card)
        }
        buttons.addView(undo, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(buttons, LinearLayout.LayoutParams(-1, -2))

        body.setOnClickListener {
            card.removeCallbacks(close)
            val field = EditText(context).apply {
                setText(saved.text)
                setTextColor(palette.text)
                textSize = 16f
                maxLines = 5
                setSelection(text.length)
            }
            val place = card.indexOfChild(body)
            card.removeView(body)
            card.addView(field, place, LinearLayout.LayoutParams(-1, -2))
            buttons.addView(cards.button(context.getString(R.string.common_save), true) {
                val text = field.text.toString().trim()
                if (text.isNotEmpty()) change(context, saved, text)
                layer.removeView(card)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            field.requestFocus()
            field.post { context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }
        }

        layer.addView(card, LinearLayout.LayoutParams(dp(280), -2).apply { topMargin = dp(8) })
        if (animate) {
            card.alpha = 0f
            card.scaleX = 0.6f
            card.scaleY = 0.6f
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(1.4f)).setDuration(350)
            tick.draw()
        }
        card.postDelayed(close, settings.cardSeconds * 1_000L)
    }

    private fun remove(context: Context, saved: Saved) {
        val store = PersonalStore.of(context)
        if (saved.kind == null) {
            Reminders.cancel(context, saved.id)
            store.deleteTodo(saved.id)
        } else {
            store.delete(saved.kind, saved.id)
        }
    }

    private fun change(context: Context, saved: Saved, text: String) {
        val store = PersonalStore.of(context)
        val kind = saved.kind
        if (kind == null) {
            store.renameTodo(saved.id, text)
            Reminders.sync(context)
            return
        }
        val old = store.list(kind).firstOrNull { it.id == saved.id } ?: return
        val name = if (kind == PersonalStore.Kind.NOTES || kind == PersonalStore.Kind.FACTS) text.lineSequence().first().take(60) else old.name
        // An address that is not one is left as it was.
        val value = if (kind == PersonalStore.Kind.SITES) runCatching { Personal.target(text) }.getOrNull() ?: return else text
        store.update(kind, saved.id, name, value)
    }

    /** A circle that fills in and a check mark drawn across it. */
    private class Tick(context: Context, private val color: Int) : View(context) {
        private var progress = 1f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val mark = Path()
        private val part = Path()

        fun draw() {
            progress = 0f
            val start = System.nanoTime()
            val ease = DecelerateInterpolator()
            post(object : Runnable {
                override fun run() {
                    val t = ((System.nanoTime() - start) / 600_000_000f).coerceAtMost(1f)
                    progress = ease.getInterpolation(t)
                    invalidate()
                    if (t < 1f) postOnAnimation(this)
                }
            })
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            paint.style = Paint.Style.FILL
            paint.color = color
            paint.alpha = 40
            canvas.drawCircle(w / 2, w / 2, w / 2 * progress, paint)
            mark.reset()
            mark.moveTo(w * 0.28f, w * 0.52f)
            mark.lineTo(w * 0.44f, w * 0.67f)
            mark.lineTo(w * 0.73f, w * 0.36f)
            val measure = PathMeasure(mark, false)
            part.reset()
            measure.getSegment(0f, measure.length * progress, part, true)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = w * 0.08f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = color
            canvas.drawPath(part, paint)
        }
    }

    const val TAG = "assistant_saved_cards"
}
