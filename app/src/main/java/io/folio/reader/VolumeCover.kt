package io.folio.reader

import android.graphics.*
import android.graphics.drawable.Drawable
import androidx.core.graphics.withClip
import folio.ShelfKind

/** Draw directly at row size. No document access or bitmap allocation while scrolling. */
internal class VolumeCover(
    private val kind: ShelfKind,
    seed: Int,
    private val progress: Int,
) : Drawable() {
    private val base = when (kind) {
        ShelfKind.Pdf -> 0xff71352f.toInt()
        ShelfKind.Epub -> 0xff30365e.toInt()
        ShelfKind.Map -> 0xff245776.toInt()
        else -> 0xff124a43.toInt()
    }
    private val thread = when (kind) {
        ShelfKind.Pdf -> 0xffffbb84.toInt()
        ShelfKind.Epub -> 0xffb4d6fa.toInt()
        else -> 0xff8be3c0.toInt()
    }
    private val crest = .5f + (seed and 31) / 120f
    private val curves = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("serif", Typeface.BOLD)
    }
    private var opacity = 255

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        curves.rewind()
        repeat(18) {
            val t = it / 17f
            curves.moveTo(0f, h * (1f + t))
            curves.cubicTo(w * .45f, h * (.98f - .35f * t),
                w * crest, h * (1.65f * t - .15f), w, h * (1.12f - t))
        }
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0 || h <= 0) return
        val wide = w > h * 1.15f
        canvas.withClip(bounds) {
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            paint.style = Paint.Style.FILL
            paint.color = base
            paint.alpha = opacity
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = h * .008f
            paint.color = thread
            paint.alpha = opacity / 2
            canvas.drawPath(curves, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.alpha = opacity
            paint.textSize = minOf(h * .28f, w * .27f)
            canvas.drawText(kind.label, w * (if (wide) .61f else .5f), h * .46f, paint)
            if (progress > 0) {
                paint.color = thread
                paint.alpha = opacity
                canvas.drawRect(0f, h * .944f, w * progress / 100f, h, paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
    @Deprecated("Required by Drawable") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
