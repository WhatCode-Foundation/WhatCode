package com.whatcode.schema

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import com.whatcode.ui.AppTheme
import kotlin.math.abs

/** The tables as boxes joined by their foreign keys. Drag a box to move it, pinch to zoom, tap a box to change it. */
@SuppressLint("ViewConstructor")
class SchemaDiagramView(
    context: Context,
    private val palette: AppTheme.Palette,
    private val moved: (String, Float, Float) -> Unit,
    private val tapped: (String) -> Unit,
) : View(context) {

    var schema = Schema()
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var held: String? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val next = (zoom * d.scaleFactor).coerceIn(0.3f, 2.5f)
            // The point between the fingers stays where it is.
            panX = d.focusX - (d.focusX - panX) * next / zoom
            panY = d.focusY - (d.focusY - panY) * next / zoom
            zoom = next
            invalidate()
            return true
        }
    })

    private fun height(t: Table) = HEAD + ROW * t.columns.size + 6f
    private fun rowY(t: Table, column: String) = t.y + HEAD + ROW * (t.columns.indexOfFirst { it.name == column }.coerceAtLeast(0) + 0.5f)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(palette.background)
        canvas.translate(panX, panY)
        canvas.scale(zoom * density, zoom * density)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = palette.muted
        for (t in schema.tables) for (k in t.keys) {
            val to = schema.table(k.table) ?: continue
            val y1 = rowY(t, k.columns.first())
            val y2 = rowY(to, k.targets.first())
            val right = to.x > t.x + WIDE / 2
            val left = to.x + WIDE / 2 < t.x
            val x1 = if (left) t.x else t.x + WIDE
            val x2 = if (right) to.x else to.x + WIDE
            val bend = if (right) 50f else if (left) -50f else 60f
            val path = android.graphics.Path()
            path.moveTo(x1, y1)
            path.cubicTo(x1 + bend, y1, x2 + if (right) -bend else if (left) -bend else bend, y2, x2, y2)
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x2, y2, 3.5f, paint)
            paint.style = Paint.Style.STROKE
        }
        for (t in schema.tables) {
            paint.style = Paint.Style.FILL
            paint.color = palette.surface
            canvas.drawRoundRect(t.x, t.y, t.x + WIDE, t.y + height(t), 8f, 8f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = palette.muted
            canvas.drawRoundRect(t.x, t.y, t.x + WIDE, t.y + height(t), 8f, 8f, paint)
            canvas.drawLine(t.x, t.y + HEAD, t.x + WIDE, t.y + HEAD, paint)
            paint.style = Paint.Style.FILL
            paint.color = palette.text
            paint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText(fit(t.name, WIDE - 16f), t.x + 8f, t.y + 19f, paint)
            paint.typeface = Typeface.MONOSPACE
            t.columns.forEachIndexed { i, c ->
                val y = t.y + HEAD + ROW * i + 15f
                val mark = if (c.primary) "* " else if (t.keys.any { c.name in it.columns }) "> " else "  "
                paint.color = palette.text
                canvas.drawText(fit(mark + c.name, WIDE * 0.6f), t.x + 8f, y, paint)
                paint.color = palette.muted
                val type = fit(c.type, WIDE * 0.35f)
                canvas.drawText(type, t.x + WIDE - 8f - paint.measureText(type), y, paint)
            }
            paint.typeface = Typeface.DEFAULT
        }
    }

    private fun fit(text: String, room: Float): String {
        val n = paint.breakText(text, true, room, null)
        return if (n >= text.length) text else text.take((n - 1).coerceAtLeast(0)) + "…"
    }

    private fun at(x: Float, y: Float): Table? {
        val sx = (x - panX) / (zoom * density)
        val sy = (y - panY) / (zoom * density)
        return schema.tables.lastOrNull { sx >= it.x && sx <= it.x + WIDE && sy >= it.y && sy <= it.y + height(it) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        if (e.pointerCount > 1) {
            held = null
            dragging = true
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                held = at(e.x, e.y)?.name
                downX = e.x
                downY = e.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) + abs(e.y - downY) > slop) dragging = true
                // After a pinch the last point is stale, so the first move only records it.
                if (dragging && !scaler.isInProgress && abs(e.x - lastX) + abs(e.y - lastY) < 80 * density) {
                    val name = held
                    val t = name?.let { schema.table(it) }
                    if (t != null) {
                        moved(t.name, t.x + (e.x - lastX) / (zoom * density), t.y + (e.y - lastY) / (zoom * density))
                    } else {
                        panX += e.x - lastX
                        panY += e.y - lastY
                        invalidate()
                    }
                }
            }
            MotionEvent.ACTION_UP -> if (!dragging) held?.let(tapped)
        }
        lastX = e.x
        lastY = e.y
        return true
    }

    private companion object {
        const val WIDE = 200f
        const val HEAD = 28f
        const val ROW = 20f
    }
}
