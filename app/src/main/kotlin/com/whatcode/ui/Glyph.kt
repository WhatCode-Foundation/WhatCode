package com.whatcode.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan
import kotlin.math.max
import kotlin.math.roundToInt

/** The buttons that are written as a symbol, so that a plugin's icon can take the symbol's place. */
object Glyph {
    private val NAMES = mapOf(
        "\u22EE" to "more_vert", "\u21BB" to "refresh", "\u00D7" to "close", "\u2715" to "close", "\u2039" to "back",
        "\u203A" to "chevron_right", "\u25B8" to "chevron_right", "\u25BE" to "chevron_down", "\u2713" to "check",
        "<" to "previous", ">" to "next", "\u2190" to "previous", "\u2192" to "next", "\u2191" to "up", "\u2193" to "down",
        "\u25B2" to "up", "\u25BC" to "down", "\u2212" to "minus", "+" to "plus", "\u21C6" to "swap",
    )

    /** [text] as a button shows it; anything that is not one of the symbols comes back as it is. */
    fun of(text: String): CharSequence {
        val name = NAMES[text] ?: return text
        return SpannableString(text).apply { setSpan(Span(name), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** Looks the icon up each time it draws, so a button that is already shown follows the plugins. */
    private class Span(private val name: String) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) paint.getFontMetricsInt(fm)
            val width = paint.measureText(text, start, end)
            return (if (IconPack.find(name) == null) width else max(width, paint.textSize)).roundToInt()
        }

        override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val shape = IconPack.find(name)
            if (shape == null) {
                canvas.drawText(text, start, end, x, y.toFloat(), paint)
                return
            }
            val size = paint.textSize.roundToInt()
            val left = (x + (paint.measureText(text, start, end) - size) / 2f).roundToInt()
            val up = (top + bottom - size) / 2
            PackDrawable(shape, size, paint.color).apply { setBounds(left, up, left + size, up + size) }.draw(canvas)
        }
    }
}
