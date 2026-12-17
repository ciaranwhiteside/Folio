package folio

import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class SearchStressTest {
    @Test
    fun titlesArriveBeforeCompletion() = runBlocking {
        val book = Book("a", "Collection", "")
        val title = Page("a", "1", "London")
        val other = Page("a", "2", "England")
        val batches =
            searchProgressively(listOf(book), "London", 120) { _, _, publish ->
                    publish(listOf(title))
                    listOf(other)
                }
                .toList()
        assertEquals(listOf(title), batches.first().pages)
        assertEquals(0, batches.first().scanned)
        assertEquals(1, batches.last().scanned)
        assertEquals(listOf(title, other), batches.last().pages)
    }

    @Test
    fun fiftyThousandCollections() = runBlocking {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val books = List(50_000) { Book(it.toString(), "Shelf $it", "") }
        val start = System.nanoTime()
        val last =
            searchLibrary(books, "needle") { book, q ->
                    val n = active.incrementAndGet()
                    peak.updateAndGet { maxOf(n, it) }
                    try {
                        yield()
                        List(50) { i ->
                            Page(
                                book.id,
                                "$i",
                                when {
                                    book.id == "49999" && i == 0 -> q
                                    i == 1 -> "Needle in $i"
                                    else -> "Contains $q"
                                },
                            )
                        }
                    } finally {
                        active.decrementAndGet()
                    }
                }
                .onEach { assertTrue(it.pages.size <= 120) }
                .last()
        println(
            "50000 collections, 2500000 hits in " +
                (System.nanoTime() - start) / 1000000 +
                " ms, peak " +
                peak.get()
        )
        assertEquals(50000, last.scanned)
        assertEquals("needle", last.pages.first().title)
        assertEquals(120, last.pages.size)
        assertTrue(last.more)
        assertTrue(peak.get() in 1..3)
        assertEquals(0, active.get())
    }

    @Test
    fun cancellingStopsWork() = runBlocking {
        val started = AtomicInteger()
        val running = AtomicInteger()
        searchLibrary(List(10000) { Book("$it", "Shelf", "") }, "test") { _, _ ->
                started.incrementAndGet()
                running.incrementAndGet()
                try {
                    delay(2)
                    emptyList()
                } finally {
                    running.decrementAndGet()
                }
            }
            .first()
        assertTrue(started.get() < 10000)
        assertEquals(0, running.get())
    }
}
