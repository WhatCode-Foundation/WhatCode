package com.whatcode.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.whatcode.ui.AppTheme
import kotlin.math.PI
import kotlin.math.sin

/** What the orb is doing. Each look fades into the next. */
enum class OrbMood { IDLE, LISTENING, THINKING, SPEAKING }

/** The floating orb. The overlay moves it on by [step]; at rest only its size changes, so nothing is drawn again. */
class OrbView(context: Context) : View(context) {

    var mood = OrbMood.IDLE
        set(value) {
            field = value
            listen.target = if (value == OrbMood.LISTENING) 1f else 0f
            think.target = if (value == OrbMood.THINKING) 1f else 0f
            speak.target = if (value == OrbMood.SPEAKING) 1f else 0f
        }

    /** How loud the voice being heard is, from 0 to 1. */
    var level = 0f

    private val listen = Spring(0f, 120f, 1f)
    private val think = Spring(0f, 120f, 1f)
    private val speak = Spring(0f, 120f, 1f)
    private var time = 0f
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = RectF()
    private var accent = 0
    private var ink = 0

    fun colors(palette: AppTheme.Palette) {
        accent = palette.accent
        ink = palette.onAccent
        shade()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = shade()

    private fun shade() {
        if (width == 0) return
        val light = Contrast.mix(accent, 0xFFFFFFFF.toInt(), 0.35f)
        fill.shader = RadialGradient(width * 0.4f, height * 0.35f, width * 0.55f, light, accent, Shader.TileMode.CLAMP)
    }

    /** Moves the looks on; true when the picture changed. [alive] is false while motion is turned off. */
    fun step(seconds: Float, alive: Boolean): Boolean {
        // `or`, so that every one of them moves on.
        val fading = if (alive) listen.step(seconds) or think.step(seconds) or speak.step(seconds) else false
        if (!alive) {
            listen.snap(listen.target)
            think.snap(think.target)
            speak.snap(speak.target)
        }
        val moving = alive && (mood != OrbMood.IDLE || fading)
        if (alive) time += seconds
        if (moving || !alive) invalidate()
        return moving
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = width * 0.34f
        val wave = sin(time * 2 * PI.toFloat())
        line.color = accent
        line.strokeWidth = 2 * d
        // Listening: rings that travel outwards.
        if (listen.value > 0.01f) for (i in 0..1) {
            val p = (time * 0.7f + i * 0.5f) % 1f
            line.alpha = (150 * (1 - p) * listen.value).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, r + (width / 2f - r - d) * p, line)
        }
        line.alpha = 70
        canvas.drawCircle(cx, cy, r + 3 * d, line)
        val saved = canvas.save()
        val swell = 1f + 0.18f * level * listen.value + 0.07f * speak.value * sin(time * 11f) * sin(time * 3.7f)
        canvas.scale(swell, swell, cx, cy)
        canvas.drawCircle(cx, cy, r, fill)
        canvas.restoreToCount(saved)
        // Thinking: an arc going round.
        if (think.value > 0.01f) {
            line.strokeWidth = 3 * d
            line.alpha = (255 * think.value).toInt().coerceIn(0, 255)
            arc.set(cx - r - 5 * d, cy - r - 5 * d, cx + r + 5 * d, cy + r + 5 * d)
            canvas.drawArc(arc, time * 300f % 360f, 100f + 40f * wave, false, line)
        }
        // The face of the orb: three dots that rise and fall while it speaks.
        line.color = ink
        line.strokeWidth = 4 * d
        for (i in -1..1) {
            val h = speak.value * 7 * d * kotlin.math.abs(sin(time * 8f + i * 1.3f))
            val x = cx + i * 8 * d
            canvas.drawLine(x, cy - h / 2, x, cy + h / 2 + 0.01f, line)
        }
    }

    private object Contrast {
        fun mix(a: Int, b: Int, t: Float) = com.whatcode.ui.Contrast.blend(a, b, t)
    }
}

/** The outline the finger draws; after release it can settle into an oval around the same place. */
class InkView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 3 * resources.displayMetrics.density
    }
    private val glow = Paint(stroke).apply { strokeWidth = 11 * resources.displayMetrics.density }
    private val wash = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var points: List<Point> = emptyList()
    private var oval: List<Point> = emptyList()
    private val morph = Spring(0f, 160f, 0.85f)
    private val shown = Spring(0f, 200f, 1f)

    fun colors(palette: AppTheme.Palette) {
        stroke.color = palette.accent
        glow.color = palette.accent
        wash.color = palette.accent
    }

    /** Shows the line as the finger draws it. */
    fun draw(outline: List<Point>) {
        points = outline
        oval = emptyList()
        morph.snap(0f)
        shown.snap(1f)
        invalidate()
    }

    /** Joins the ends and lets the line flow into an oval around what it holds. */
    fun settle() {
        if (points.size < 3) return clear()
        val box = Box.around(points)
        points = Shape.resample(points, SAMPLES)
        oval = Shape.oval(box, points)
        morph.snap(0f)
        morph.target = 1f
    }

    fun outline(box: Box) {
        points = Shape.resample(listOf(Point(box.left, box.top), Point(box.right, box.top), Point(box.right, box.bottom), Point(box.left, box.bottom)), SAMPLES)
        oval = emptyList()
        shown.snap(0f)
        shown.target = 1f
        invalidate()
    }

    fun clear() {
        shown.target = 0f
    }

    fun step(seconds: Float, alive: Boolean): Boolean {
        if (!alive) {
            morph.snap(morph.target)
            shown.snap(shown.target)
            invalidate()
            return false
        }
        val a = morph.step(seconds)
        val b = shown.step(seconds)
        if (a || b) invalidate()
        return a || b
    }

    override fun onDraw(canvas: Canvas) {
        val alpha = shown.value.coerceIn(0f, 1f)
        if (alpha <= 0f || points.size < 2) return
        val t = if (oval.size == points.size) morph.value else 0f
        fun x(i: Int) = if (t == 0f) points[i].x else points[i].x + (oval[i].x - points[i].x) * t
        fun y(i: Int) = if (t == 0f) points[i].y else points[i].y + (oval[i].y - points[i].y) * t
        path.rewind()
        path.moveTo(x(0), y(0))
        for (i in 1 until points.size) {
            path.quadTo(x(i - 1), y(i - 1), (x(i - 1) + x(i)) / 2, (y(i - 1) + y(i)) / 2)
        }
        path.lineTo(x(points.size - 1), y(points.size - 1))
        if (oval.isNotEmpty()) path.close()
        if (oval.isNotEmpty()) {
            wash.alpha = (28 * alpha * t.coerceIn(0f, 1f)).toInt()
            canvas.drawPath(path, wash)
        }
        glow.alpha = (60 * alpha).toInt()
        stroke.alpha = (255 * alpha).toInt()
        canvas.drawPath(path, glow)
        canvas.drawPath(path, stroke)
    }

    private companion object {
        const val SAMPLES = 72
    }
}
