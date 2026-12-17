package io.folio.reader

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderZoomTest {
    @Test fun zoomKeepsTappedPointUnderFingerAndTracksTranslation() {
        val page = ReaderZoom(800, 1000, 1600, 2000)
        val focus = Offset(600f, 250f)
        val pan = page.offset(Offset.Zero, 1f, 2f, focus)
        assertEquals(Offset(-200f, 250f), pan)
        val shift = Offset(16f, -9f)
        assertEquals(Offset(-384f, 491f), page.offset(pan, 2f, 3f, focus, shift))
        assertEquals(Offset.Zero, page.offset(pan, 2f, 1f, focus))
        assertEquals(Offset(-300f, 375f), page.offset(pan, 2f, 3f))
    }

    @Test fun wideAndTallPagesStayCenteredAcrossUnusedAxis() {
        val wide = ReaderZoom(800, 1200, 1600, 400)
        val tall = ReaderZoom(1200, 800, 400, 1600)
        val drag = Offset(9000f, -9000f)
        val a = wide.offset(Offset.Zero, 1f, 3f, shift = drag)
        val b = tall.offset(Offset.Zero, 1f, 3f, shift = drag)
        assertEquals(800f, a.x, 0f)
        assertEquals(0f, a.y, 0f)
        assertEquals(0f, b.x, 0f)
        assertEquals(-800f, b.y, 0f)
        assertEquals(0f, tall.offset(a, 3f, 3f).x, 0f)
    }
}
