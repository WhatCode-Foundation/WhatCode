package com.whatcode.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** One step of a path, with absolute coordinates: M, L (2 numbers), Q (4), C (6) or Z (none). */
data class PathStep(val type: Char, val at: List<Float>)

/** An icon that a plugin brings, on the 24 x 24 grid of the app's icons; filled unless [stroke]. */
data class IconShape(val steps: List<PathStep>, val stroke: Boolean)

/** The icons that plugins have put in place of the app's own, by name. Plain Kotlin, no Android (unit tested). */
object IconPack {
    @Volatile
    private var shapes: Map<String, IconShape> = emptyMap()

    private val NAME = Regex("(folder|file)_[a-z0-9]{1,12}")
    private val OTHERS = listOf("refresh", "check", "minus", "swap", "notification", "assistant_mic", "assistant_send", "assistant_circle", "assistant_history", "assistant_keyboard")

    fun isName(name: String): Boolean = NAME.matches(name) || name in OTHERS || Icon.values().any { it.name.lowercase() == name }

    fun set(icons: Map<String, IconShape>) {
        shapes = icons
    }

    /** The first of [names] that a plugin replaces, or null to draw the app's own. */
    fun find(vararg names: String): IconShape? = shapes.let { all -> names.firstNotNullOfOrNull { all[it] } }
}

/** Reads SVG path data (the `d` of a `<path>`). */
object PathData {
    const val MAX_LENGTH = 4000
    private val SIZES = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'S' to 4, 'Q' to 4, 'T' to 2, 'A' to 7, 'Z' to 0)
    private val NUMBER = Regex("""[-+]?(\d+(\.\d*)?|\.\d+)([eE][-+]?\d{1,2})?""")

    /** The steps of [d], or null when it is not path data that can be drawn. */
    fun parse(d: String): List<PathStep>? {
        if (d.length > MAX_LENGTH) return null
        val out = ArrayList<PathStep>()
        var i = 0
        var command = ' '
        var x = 0f
        var y = 0f
        var startX = 0f
        var startY = 0f
        // The last control point, which S and T mirror, and the kind of curve it belongs to.
        var controlX = 0f
        var controlY = 0f
        var last = ' '

        fun skip() {
            while (i < d.length && (d[i].isWhitespace() || d[i] == ',')) i++
        }

        fun number(flag: Boolean): Float? {
            skip()
            // The two flags of an arc may be written with nothing between them and what follows.
            if (flag) return if (i < d.length && (d[i] == '0' || d[i] == '1')) (d[i++] - '0').toFloat() else null
            val m = NUMBER.matchAt(d, i) ?: return null
            i = m.range.last + 1
            return m.value.toFloat().takeIf { abs(it) <= 1000f }
        }

        while (true) {
            skip()
            if (i >= d.length) break
            if (d[i].isLetter()) command = d[i++] else if (command == ' ' || command.uppercaseChar() == 'Z') return null
            val kind = command.uppercaseChar()
            val size = SIZES[kind] ?: return null
            if (out.isEmpty() && kind != 'M') return null
            val n = FloatArray(size)
            for (k in 0 until size) n[k] = number(kind == 'A' && (k == 3 || k == 4)) ?: return null
            val relative = command.isLowerCase()
            val baseX = if (relative) x else 0f
            val baseY = if (relative) y else 0f
            fun mirrorX(after: String) = if (last in after) 2 * x - controlX else x
            fun mirrorY(after: String) = if (last in after) 2 * y - controlY else y
            fun add(type: Char, vararg at: Float) {
                out.add(PathStep(type, at.toList()))
                if (at.size >= 2) {
                    x = at[at.size - 2]
                    y = at[at.size - 1]
                }
            }
            when (kind) {
                'M' -> {
                    add('M', baseX + n[0], baseY + n[1])
                    startX = x
                    startY = y
                    // Further pairs after a move are lines.
                    command = if (relative) 'l' else 'L'
                }
                'L' -> add('L', baseX + n[0], baseY + n[1])
                'H' -> add('L', baseX + n[0], y)
                'V' -> add('L', x, baseY + n[0])
                'C', 'S' -> {
                    val x1 = if (kind == 'C') baseX + n[0] else mirrorX("CS")
                    val y1 = if (kind == 'C') baseY + n[1] else mirrorY("CS")
                    val o = if (kind == 'C') 2 else 0
                    controlX = baseX + n[o]
                    controlY = baseY + n[o + 1]
                    add('C', x1, y1, controlX, controlY, baseX + n[o + 2], baseY + n[o + 3])
                }
                'Q', 'T' -> {
                    val cx = if (kind == 'Q') baseX + n[0] else mirrorX("QT")
                    val cy = if (kind == 'Q') baseY + n[1] else mirrorY("QT")
                    val o = if (kind == 'Q') 2 else 0
                    controlX = cx
                    controlY = cy
                    add('Q', cx, cy, baseX + n[o], baseY + n[o + 1])
                }
                'A' -> {
                    val endX = baseX + n[5]
                    val endY = baseY + n[6]
                    arc(x, y, n[0], n[1], n[2], n[3] != 0f, n[4] != 0f, endX, endY).forEach { out.add(it) }
                    x = endX
                    y = endY
                }
                'Z' -> {
                    out.add(PathStep('Z', emptyList()))
                    x = startX
                    y = startY
                }
            }
            last = kind
        }
        return out.takeIf { steps -> steps.any { it.type != 'M' } }
    }

    /** An SVG arc as curves, by the conversion in the SVG specification (appendix B.2.4). */
    private fun arc(
        x0: Float, y0: Float, radiusX: Float, radiusY: Float, degrees: Float, large: Boolean, sweep: Boolean, x1: Float, y1: Float,
    ): List<PathStep> {
        if (x0 == x1 && y0 == y1) return emptyList()
        var rx = abs(radiusX).toDouble()
        var ry = abs(radiusY).toDouble()
        if (rx < 1e-4 || ry < 1e-4) return listOf(PathStep('L', listOf(x1, y1)))
        val phi = degrees * PI / 180
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val dx = (x0 - x1) / 2.0
        val dy = (y0 - y1) / 2.0
        val px = cosPhi * dx + sinPhi * dy
        val py = -sinPhi * dx + cosPhi * dy
        val scale = px * px / (rx * rx) + py * py / (ry * ry)
        if (scale > 1) {
            rx *= sqrt(scale)
            ry *= sqrt(scale)
        }
        val den = rx * rx * py * py + ry * ry * px * px
        val factor = (if (large == sweep) -1.0 else 1.0) * sqrt(max(0.0, (rx * rx * ry * ry - den) / den))
        val cxp = factor * rx * py / ry
        val cyp = -factor * ry * px / rx
        val cx = cosPhi * cxp - sinPhi * cyp + (x0 + x1) / 2.0
        val cy = sinPhi * cxp + cosPhi * cyp + (y0 + y1) / 2.0
        fun angle(ux: Double, uy: Double, vx: Double, vy: Double): Double {
            val a = acos(((ux * vx + uy * vy) / (sqrt(ux * ux + uy * uy) * sqrt(vx * vx + vy * vy))).coerceIn(-1.0, 1.0))
            return if (ux * vy - uy * vx < 0) -a else a
        }
        val start = angle(1.0, 0.0, (px - cxp) / rx, (py - cyp) / ry)
        var turn = angle((px - cxp) / rx, (py - cyp) / ry, (-px - cxp) / rx, (-py - cyp) / ry)
        if (!sweep && turn > 0) turn -= 2 * PI
        if (sweep && turn < 0) turn += 2 * PI
        val parts = max(1, ceil(abs(turn) / (PI / 2)).toInt())
        val step = turn / parts
        val k = 4.0 / 3.0 * tan(step / 4)
        fun pointX(u: Double, v: Double) = (cx + rx * cosPhi * u - ry * sinPhi * v).toFloat()
        fun pointY(u: Double, v: Double) = (cy + rx * sinPhi * u + ry * cosPhi * v).toFloat()
        return (0 until parts).map { part ->
            val a = start + part * step
            val b = a + step
            val u1 = cos(a) - k * sin(a)
            val v1 = sin(a) + k * cos(a)
            val u2 = cos(b) + k * sin(b)
            val v2 = sin(b) - k * cos(b)
            PathStep('C', listOf(pointX(u1, v1), pointY(u1, v1), pointX(u2, v2), pointY(u2, v2), pointX(cos(b), sin(b)), pointY(cos(b), sin(b))))
        }
    }
}
