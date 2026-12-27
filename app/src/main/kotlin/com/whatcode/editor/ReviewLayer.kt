package com.whatcode.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import android.text.style.LineHeightSpan
import android.text.style.UpdateLayout

/**
 * A change waiting for review, shown in the editor: the lines that would go are red, and the lines that would come
 * are drawn green in room made under them. The text itself is not touched. Use it from the main thread only.
 */
class ReviewLayer(private val editor: CodeEditText) {

    /** Offsets [start] to [end] would be replaced by [added]; they are equal when nothing is removed. */
    class Mark(val start: Int, val end: Int, val added: List<String>)

    /** Room for [lines] extra rows under the line the span is on, or above it for the first line of the file. */
    private class Gap(val mark: Mark, val lines: Int, val above: Boolean, val height: Int) : LineHeightSpan, UpdateLayout {
        override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt) {
            val spanned = text as? Spanned ?: return
            if (above && start <= spanned.getSpanStart(this)) {
                fm.ascent -= height
                fm.top -= height
            } else if (!above && end >= spanned.getSpanEnd(this)) {
                fm.descent += height
                fm.bottom += height
            }
        }
    }

    private var marks: List<Mark> = emptyList()
    private val fill = Paint()
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG)

    fun show(list: List<Mark>) {
        val text = editor.text
        text.getSpans(0, text.length, Gap::class.java).forEach(text::removeSpan)
        marks = list.filter { it.start <= text.length && it.end <= text.length }
        for (m in marks) {
            if (m.added.isEmpty() || text.isEmpty()) continue
            val above = m.start == m.end && m.start == 0
            val at = when {
                m.end > m.start -> m.end - 1
                above -> 0
                else -> m.start - 1
            }.coerceIn(0, text.length - 1)
            var from = at
            while (from > 0 && text[from - 1] != '\n') from--
            var to = at
            while (to < text.length && text[to] != '\n') to++
            if (to < text.length) to++
            if (to <= from) continue
            text.setSpan(Gap(m, m.added.size, above, m.added.size * editor.lineHeight), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        editor.invalidate()
    }

    /** Draw before the text, so that the words stay on top of the colors. */
    fun draw(canvas: Canvas, l: Layout) {
        if (marks.isEmpty()) return
        val text = editor.text
        val top = editor.totalPaddingTop
        val left = editor.scrollX.toFloat()
        val right = left + editor.width
        val row = editor.lineHeight
        val gaps = text.getSpans(0, text.length, Gap::class.java)
        for (m in marks) {
            val gap = gaps.firstOrNull { it.mark === m }
            if (m.end > m.start && m.end <= text.length) {
                fill.color = REMOVED
                val first = l.getLineForOffset(m.start)
                val last = l.getLineForOffset(m.end - 1)
                val bottom = l.getLineBottom(last) - if (gap != null && !gap.above) gap.height else 0
                val begin = l.getLineTop(first) + if (gap != null && gap.above) gap.height else 0
                canvas.drawRect(left, (begin + top).toFloat(), right, (bottom + top).toFloat(), fill)
            }
            if (gap == null) continue
            val at = text.getSpanStart(gap)
            val to = text.getSpanEnd(gap)
            if (at < 0) continue
            var y = if (gap.above) l.getLineTop(l.getLineForOffset(at)) + top
            else l.getLineBottom(l.getLineForOffset(maxOf(at, to - 1))) + top - gap.height
            fill.color = ADDED
            canvas.drawRect(left, y.toFloat(), right, (y + gap.height).toFloat(), fill)
            words.typeface = editor.typeface
            words.textSize = editor.textSize
            words.color = editor.currentTextColor
            for (line in m.added) {
                val base = y + (row - (words.descent() - words.ascent())) / 2f - words.ascent()
                canvas.drawText(line.replace("\t", "    ").take(MAX_DRAWN), editor.totalPaddingLeft.toFloat(), base, words)
                y += row
            }
        }
    }

    private companion object {
        const val REMOVED = 0x40D9534F
        const val ADDED = 0x403DA35D
        const val MAX_DRAWN = 500
    }
}
