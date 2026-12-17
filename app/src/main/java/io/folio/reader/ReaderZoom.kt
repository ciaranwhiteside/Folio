package io.folio.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified

/** Image uses ContentScale.Fit and a centre transform origin. All distances are pixels. */
internal class ReaderZoom(width: Int, height: Int, imageWidth: Int, imageHeight: Int) {
    private val center = Offset(width / 2f, height / 2f)
    private val fit = minOf(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
    private val half = Offset(imageWidth * fit / 2, imageHeight * fit / 2)

    fun offset(
        previous: Offset,
        from: Float,
        to: Float,
        focus: Offset = Offset.Unspecified,
        shift: Offset = Offset.Zero,
    ): Offset {
        if (to <= 1f) return Offset.Zero
        val anchor = if (focus.isSpecified) focus - center else Offset.Zero
        val next = anchor + (previous - anchor) * (to / from) + shift
        val bounds = half * to - center
        val x = bounds.x.coerceAtLeast(0f)
        val y = bounds.y.coerceAtLeast(0f)
        return Offset(next.x.coerceIn(-x, x), next.y.coerceIn(-y, y))
    }
}
