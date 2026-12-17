package folio

import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class SearchStressTest {
    @Test
    fun typoSuggestions() = runBlocking {
        val page = Page("sky", "meteor", "Meteor showers")
        val sky = Book("sky", "Astronomy", "", listOf(page))
        assertEquals(1_008, TitleMatcher("metoer").score(page.title))
        assertEquals(1000, TitleMatcher("glasier").score("Glacier"))
        assertEquals(1000, TitleMatcher("cafe").score("Café"))
        assertNull(TitleMatcher("stars").score("Earth"))
        assertEquals(
            page,
            suggestTitles(listOf(sky), listOf(page), "metoer", false) { _, _ -> emptyList() }
                .single()
                .page,
        )
        val shelves = List(50000) { Book(it.toString(), "Volume $it", "") } + sky
        var calls = 0
        val hits =
            suggestTitles(shelves, emptyList(), "astronmy", false) { _, _ ->
                calls++
                emptyList()
            }
        assertEquals(sky, hits.single().book)
        assertEquals(12, calls)
        assertTrue(
            suggestTitles(shelves.take(1), listOf(page), "metoer", true) { _, _ ->
                    error("unnecessary archive access")
                }
                .isEmpty()
        )
    }

    @Test
    fun partialFailureDoesNotLoseResults() = runBlocking {
        val books = listOf("ok", "missing", "timeout").map { Book(it, it, "") }
        val last =
            withTimeout(5000) {
                searchLibrary(books, "River") { book, q ->
                        when (book.id) {
                            "missing" -> error("Volume removed")
                            "timeout" -> throw CancellationException("local timeout")
                            else -> listOf(Page(book.id, "1", q))
                        }
                    }
                    .last()
            }
        assertEquals(3, last.scanned)
        assertEquals(2, last.failures)
        assertEquals("ok", last.pages.single().book)
    }

    @Test
    fun noteMatchesRespectScopeAndKeepTitle() {
        val p = Page("first", "A", "Glacier")
        val other = Page("second", "B", "River")
        val notes = mapOf(("first" to "A") to p.copy(title = "x".repeat(200) + " #River delta"))
        val hits = personalMatches(listOf(other, p), notes, setOf("first", "second"), null, "river")
        assertEquals(listOf(p, other), hits.map { it.page })
        assertTrue(hits.first().excerpt!!.contains("#River"))
        assertTrue(personalMatches(listOf(p), notes, setOf("first"), "second", "river").isEmpty())
        assertTrue(personalMatches(listOf(p), notes, emptySet(), null, "river").isEmpty())
    }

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
