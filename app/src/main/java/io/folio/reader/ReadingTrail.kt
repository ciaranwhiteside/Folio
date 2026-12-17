package io.folio.reader

import kotlin.math.abs
import kotlin.math.roundToInt

// Relative offsets survive font and viewport changes. Keep only deliberate jumps.
internal fun FloatArray.withDeparture(y: Int, range: Int, target: Float? = null): FloatArray {
    if (range <= 0) return this
    val fraction = y.coerceIn(0, range).toFloat() / range
    if (target != null && abs(target - fraction) * range < 2f) return this
    if (isNotEmpty() && abs(last() - fraction) * range < 2f) return this
    return copyOfRange((size - 7).coerceAtLeast(0), size) + fraction
}

internal fun Float.readingOffset(range: Int) =
    (coerceIn(0f, 1f) * range.coerceAtLeast(0)).roundToInt()
