package com.whatcode.assistant

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.cos
import kotlin.math.sin

/**
 * A damped spring, solved exactly, so it behaves the same at 60, 90 or 120 frames a second. Changing [target] keeps the
 * value and the speed, which is what makes every animation interruptible. No Android here (unit tested).
 */
class Spring(
    start: Float,
    private val stiffness: Float = 380f,
    private val damping: Float = 0.8f,
    private val rest: Float = 0.001f,
) {
    var value = start
        private set
    var velocity = 0f
    var target = start

    val settled: Boolean get() = value == target && velocity == 0f

    /** Gives the spring a speed, such as the finger's when it lets go. */
    fun kick(speed: Float) {
        velocity = speed
    }

    fun snap(to: Float) {
        value = to
        target = to
        velocity = 0f
    }

    /** Moves on by [seconds]; true while it is still moving. */
    fun step(seconds: Float): Boolean {
        if (settled) return false
        val t = seconds.coerceIn(0f, 0.064f)
        val w = sqrt(stiffness)
        val z = damping.coerceIn(0.05f, 1f)
        val x = value - target
        val v = velocity
        if (z >= 0.999f) {
            val c = v + w * x
            val e = exp(-w * t)
            value = target + (x + c * t) * e
            velocity = (v - w * c * t) * e
        } else {
            val wd = w * sqrt(1 - z * z)
            val b = (v + z * w * x) / wd
            val e = exp(-z * w * t)
            val cs = cos(wd * t)
            val sn = sin(wd * t)
            value = target + e * (x * cs + b * sn)
            velocity = e * ((b * wd - z * w * x) * cs - (x * wd + z * w * b) * sn)
        }
        if (abs(value - target) < rest && abs(velocity) < rest * 20) snap(target)
        return !settled
    }
}

class Point(val x: Float, val y: Float)

class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2
    fun intersects(o: Box) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
    fun contains(x: Float, y: Float) = x >= left && x <= right && y >= top && y <= bottom

    companion object {
        fun around(points: List<Point>) = Box(
            points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y },
        )
    }
}

/**
 * Tells one finger's tap from a drag. It becomes a drag once the finger has gone further than [slop] from where it
 * started and stays one, even if it comes back (as a circle does). A press that stays put is a tap however long.
 */
class Gesture(private val startX: Float, private val startY: Float, private val slop: Float) {
    var dragging = false
        private set
    val points = arrayListOf(Point(startX, startY))

    fun move(x: Float, y: Float) {
        points.add(Point(x, y))
        if (!dragging && hypot(x - startX, y - startY) > slop) dragging = true
    }

    /** True when the drag encloses enough room to mean a circle: at least [min] both ways. */
    fun isCircle(min: Float): Boolean {
        if (!dragging || points.size < 3) return false
        val b = Box.around(points)
        return b.width >= min && b.height >= min
    }
}

/** What the drawn outline holds. The ends are joined, so an open loop counts. */
object Region {

    fun contains(outline: List<Point>, x: Float, y: Float): Boolean {
        var inside = false
        var j = outline.size - 1
        for (i in outline.indices) {
            val a = outline[i]
            val b = outline[j]
            if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    /** True when a good part of [item] is inside, or the outline was drawn within [item]. */
    fun covers(outline: List<Point>, item: Box): Boolean {
        val around = Box.around(outline)
        if (!around.intersects(item)) return false
        if (item.contains(around.centerX, around.centerY)) return true
        var hit = 0
        for (i in 1..3) for (j in 1..3) {
            if (contains(outline, item.left + item.width * i / 4, item.top + item.height * j / 4)) hit++
        }
        return hit >= 3
    }
}

/** Where the orb may rest and where its bubble goes, so that neither leaves the screen. */
object Placement {

    /** [fraction] (0 to 1) of the room from [start] to [end] for something [size] long, and back. */
    fun fromFraction(fraction: Float, start: Float, end: Float, size: Float): Float =
        start + fraction.coerceIn(0f, 1f) * max(0f, end - start - size)

    fun toFraction(position: Float, start: Float, end: Float, size: Float): Float {
        val room = end - start - size
        return if (room <= 0f) 0f else ((position - start) / room).coerceIn(0f, 1f)
    }

    fun clamp(position: Float, start: Float, end: Float, size: Float): Float = max(start, min(position, end - size))

    /**
     * The top left corner of a card [width] by [height] next to [anchor], inside [area]: beside the anchor towards the
     * wider side of the screen, level with it, or above or below when neither side has room.
     */
    fun beside(anchor: Box, width: Float, height: Float, area: Box, gap: Float): Point {
        val right = area.right - anchor.right - gap
        val left = anchor.left - area.left - gap
        if (max(left, right) >= width) {
            val x = if (right >= left) anchor.right + gap else anchor.left - gap - width
            return Point(x, clamp(anchor.centerY - height / 2, area.top, area.bottom, height))
        }
        val x = clamp(anchor.centerX - width / 2, area.left, area.right, width)
        val below = anchor.bottom + gap
        val y = if (below + height <= area.bottom) below else anchor.top - gap - height
        return Point(x, clamp(y, area.top, area.bottom, height))
    }
}

/** The points of an outline, evened out so that it can flow into another shape. */
object Shape {

    /** [count] points evenly spaced along the closed outline through [points]. */
    fun resample(points: List<Point>, count: Int): List<Point> {
        if (points.isEmpty() || count <= 0) return emptyList()
        val lengths = FloatArray(points.size)
        var total = 0f
        for (i in points.indices) {
            val b = points[(i + 1) % points.size]
            lengths[i] = hypot(b.x - points[i].x, b.y - points[i].y)
            total += lengths[i]
        }
        if (total == 0f) return List(count) { points[0] }
        var segment = 0
        var before = 0f
        return List(count) { n ->
            val at = total * n / count
            while (segment < points.size - 1 && before + lengths[segment] < at) before += lengths[segment++]
            val a = points[segment]
            val b = points[(segment + 1) % points.size]
            val t = if (lengths[segment] == 0f) 0f else (at - before) / lengths[segment]
            Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        }
    }

    /** An oval filling [box] with one point for each of [from], starting and turning the same way, so nothing twists. */
    fun oval(box: Box, from: List<Point>): List<Point> {
        if (from.isEmpty()) return emptyList()
        var area = 0f
        for (i in from.indices) {
            val a = from[i]
            val b = from[(i + 1) % from.size]
            area += a.x * b.y - b.x * a.y
        }
        val turn = if (area >= 0f) 1f else -1f
        val start = kotlin.math.atan2(from[0].y - box.centerY, from[0].x - box.centerX)
        return List(from.size) { i ->
            val angle = start + turn * 2f * Math.PI.toFloat() * i / from.size
            Point(box.centerX + box.width / 2 * cos(angle), box.centerY + box.height / 2 * sin(angle))
        }
    }
}
