package io.folio.reader

import org.junit.Assert.*
import org.junit.Test

class ArticleCacheTest {
    private class Source(val value: String) : ArticleSource {
        var reads = 0

        override fun canonical(path: String) = path

        override fun resource(path: String): Pair<String, ByteArray> {
            reads++
            return "text/html" to
                "<p>$value is an offline article that has enough words for a useful preview.</p>"
                    .toByteArray()
        }
    }

    @Test
    fun scopesByArchiveAndClearsStaleHtml() {
        val a = Source("Earth")
        val b = Source("Mars")
        val cache = ArticleCache()
        val first = cache.get(a, "one", "Main")
        assertTrue(first.excerpt.startsWith("Earth"))
        assertSame(first, cache.get(a, "one", "Main"))
        assertEquals(1, a.reads)
        assertTrue(cache.get(b, "two", "Main").excerpt.startsWith("Mars"))
        cache.clear()
        assertNotSame(first, cache.get(a, "one", "Main"))
        assertEquals(2, a.reads)
    }

    @Test
    fun largePagesBypassCache() {
        val a = Source("a".repeat(1_500_001))
        val cache = ArticleCache()
        repeat(2) { assertEquals("", cache.get(a, "one", "Main").excerpt) }
        assertEquals(2, a.reads)
    }
}
