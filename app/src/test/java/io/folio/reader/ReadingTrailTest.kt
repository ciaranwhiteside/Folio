package io.folio.reader

import org.junit.Assert.*
import org.junit.Test

class ReadingTrailTest {
    @Test fun savesOnlyDistinctJumpsAndScalesOnReflow() {
        val empty = floatArrayOf()
        assertSame(empty, empty.withDeparture(0, 0))
        assertSame(empty, empty.withDeparture(501, 1000, .5f))
        val first = empty.withDeparture(250, 1000, .9f)
        assertSame(first, first.withDeparture(500, 2000))
        assertEquals(750, first.last().readingOffset(3000))
        assertEquals(0, first.withDeparture(-30, 1000).last().readingOffset(3000))
    }

    @Test fun newestEightPositionsAreRetained() {
        var trail = floatArrayOf()
        repeat(40) { trail = trail.withDeparture(it * 10, 1000) }
        assertEquals(8, trail.size)
        assertEquals(320, trail.first().readingOffset(1000))
        assertEquals(390, trail.last().readingOffset(1000))
    }
}
