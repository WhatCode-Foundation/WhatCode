package com.whatcode.ui

import android.app.Notification
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon as SystemIcon
import android.widget.ImageView
import kotlin.math.min

fun IconShape.toPath(): Path = Path().also { path ->
    for (step in steps) {
        val a = step.at
        when (step.type) {
            'M' -> path.moveTo(a[0], a[1])
            'L' -> path.lineTo(a[0], a[1])
            'Q' -> path.quadTo(a[0], a[1], a[2], a[3])
            'C' -> path.cubicTo(a[0], a[1], a[2], a[3], a[4], a[5])
            'Z' -> path.close()
        }
    }
}

/** A plugin's icon in [color], [sizePx] square. */
class PackDrawable(private val shape: IconShape, private val sizePx: Int, tint: Int = Color.WHITE) : Drawable() {
    private val path = shape.toPath()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = if (shape.stroke) Paint.Style.STROKE else Paint.Style.FILL
        strokeWidth = 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val s = min(bounds.width(), bounds.height()) / 24f
        canvas.save()
        canvas.translate(bounds.left + (bounds.width() - 24 * s) / 2f, bounds.top + (bounds.height() - 24 * s) / 2f)
        canvas.scale(s, s)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** A plugin's icon called [name] if there is one, else the app's image [resource]. */
fun ImageView.setPackImage(name: String, resource: Int) {
    val px = (24 * resources.displayMetrics.density).toInt()
    setImageDrawable(LiveIcon(name, context.getDrawable(resource)!!.mutate(), px))
}

/** The small icon of a notification: a plugin's "notification" icon if there is one, else [resource]. */
fun Notification.Builder.setPackSmallIcon(resource: Int): Notification.Builder {
    val shape = IconPack.find("notification") ?: return setSmallIcon(resource)
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    PackDrawable(shape, 96).apply { setBounds(0, 0, 96, 96) }.draw(Canvas(bitmap))
    return setSmallIcon(SystemIcon.createWithBitmap(bitmap))
}

/** A plugin's icon called [name], or [own] while no plugin replaces it. It is looked up each time it draws. */
class LiveIcon(private val name: String, private val own: Drawable, private val sizePx: Int) : Drawable() {
    private var filter: ColorFilter? = null

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val drawn = IconPack.find(name)?.let { PackDrawable(it, sizePx) } ?: own
        drawn.bounds = bounds
        drawn.colorFilter = filter
        drawn.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        own.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        filter = colorFilter
        invalidateSelf()
    }

    // ImageView tints through this, which a Drawable ignores unless it says otherwise.
    override fun setTintList(tint: ColorStateList?) {
        setColorFilter(tint?.let { PorterDuffColorFilter(it.defaultColor, PorterDuff.Mode.SRC_IN) })
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
