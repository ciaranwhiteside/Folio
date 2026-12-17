package folio

import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class SearchStressTest {
    @Test fun textPagesUseLookaheadAndPropagateCancellation() = runBlocking<Unit> {
        val book = Book("a", "Atlas", "")
        val rows = List(965) { Page(book.id, "$it", "Entry $it") }
        suspend fun fetch(book: Book, term: String, offset: Int): List<Page> {
            assertEquals("a", book.id)
            assertEquals("ice", term)
            return rows.drop(offset).take(TEXT_PAGE_SIZE + 1)
        }
        val failed = textPage(book, "ice", 960) { _, _, _ -> error("offline") }
        assertEquals(setOf("a"), failed.incomplete)
        val combined = mutableListOf<Page>()
        do {
            val page = textPage(book, " ice ", combined.size, ::fetch)
            assertTrue(page.pages.isNotEmpty())
            combined.addAll(page.pages)
        } while (page.more)
        assertEquals(rows, combined)
        assertFailsWith<CancellationException> {
            textPage(book, "ice", 120) { _, _, _ -> throw CancellationException() }
        }
    }

    @Test fun enrichPublishedTitlesAndPreserveExcerptsAcrossRetries() = runBlocking {
        val books = List(2) { Book("$it", "Volume $it", "") }
        val title = Page("0", "shared", "River")
        val excerpt = title.copy(matchText = "The river runs north")
        val batches = searchProgressively(books, "River", 2) { book, _, early ->
            if (book.id == "1") error("unavailable")
            early(listOf(title))
            early(listOf(title))
            listOf(excerpt.copy(title = "Redirect"), Page("0", "delta", "River delta"))
        }.toList()
        assertEquals(title, batches.first { it.pages.isNotEmpty() }.pages.first())
        val last = batches.last()
        assertEquals(excerpt, last.pages.first())
        assertEquals(mapOf("0" to 2), last.matchesByBook)
        assertFalse(last.more)
        val other = Page("1", "shared", "River")
        val retried = searchSources(books, "River", 2, last) { book, _, _ ->
            assertEquals("1", book.id)
            listOf(other)
        }.last()
        assertEquals(listOf(excerpt, other), retried.pages)
        assertTrue(retried.more)
    }

    @Test fun fullWindowPublishesWhenAllWorkersAreWaiting() = runBlocking {
        val books = List(40) { Book("$it", "Volume $it", "") }
        val resume = CompletableDeferred<Unit>()
        val ready = CompletableDeferred<Unit>()
        withTimeout(4000) {
            searchProgressively(books, "River", 1) { book, query, early ->
                when (book.id.toInt()) {
                    in 0..4 -> listOf(Page(book.id, "bank", "River bank"))
                    5 -> {
                        ready.await()
                        early(listOf(Page(book.id, "exact", query)))
                        resume.await()
                        emptyList()
                    }
                    else -> {
                        resume.await()
                        emptyList()
                    }
                }
            }.collect { batch ->
                if (batch.scanned >= 3) ready.complete(Unit)
                if (batch.pages.singleOrNull()?.title == "River") {
                    assertTrue(batch.more)
                    resume.complete(Unit)
                }
            }
        }
        assertTrue(resume.isCompleted)
    }

    @Test fun publishLateTitleWhileFinalFullTextStageIsWaiting() = runBlocking {
        val books = List(6) { Book("$it", "Volume $it", "") }
        val ready = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        withTimeout(4000) {
            searchProgressively(books, "River", 10) { book, q, early ->
                when (book.id) {
                    "0" -> listOf(Page(book.id, "bank", "River bank"))
                    "5" -> {
                        ready.await()
                        early(listOf(Page(book.id, "exact", q)))
                        resume.await()
                        emptyList()
                    }
                    else -> emptyList()
                }
            }.collect { batch ->
                if (batch.scanned >= 3) ready.complete(Unit)
                if (batch.pages.firstOrNull()?.title == "River") resume.complete(Unit)
            }
        }
        assertTrue(resume.isCompleted)
    }

    @Test fun quoteBoundaryInsideOneNote() {
        val note = (0..100).joinToString("\n") { "“Passage $it”" }
        val entries = listOf(Clip(Page("book", "path", "Title"), "Source", note, available = true))
        val first = quotePage(entries, "passage")
        val second = quotePage(entries, "passage", requireNotNull(first.next))
        val last = quotePage(entries, "passage", requireNotNull(second.next))
        assertEquals((0..100).map { "Passage $it" }, (first.hits + second.hits + last.hits).map { it.second })
        assertEquals(null, last.next)
    }

    @Test fun browseQuotesAcrossLargeNotebook() {
        val entries = List(20000) { i ->
            Clip(Page("book$i", "path", "Title"), "Source $i",
                "Private diary #research\n“Sea ice $i”\n“Sea ice $i”", available = i != 19999)
        }
        val query = "ICE sea"
        var cursor = QuoteCursor()
        var checksPerPage = 0
        repeat(400) { index ->
            val page = quotePage(entries, query, cursor) { checksPerPage++ }
            assertEquals(50, page.hits.size)
            assertEquals("Sea ice ${index * 50}", page.hits.first().second)
            if (index == 399) assertEquals(null, page.next)
            else cursor = requireNotNull(page.next)
        }
        assertEquals(400, checksPerPage)
        val previous = quotePage(entries, query, requireNotNull(cursor.previous))
        assertEquals("Sea ice 19900", previous.hits.first().second)
        val last = quotePage(entries, "19999")
        assertEquals(null, last.next)
        assertFalse(last.hits.single().first.available)
        assertTrue(quotePage(entries, "private").hits.isEmpty())
        var checks = 0
        assertFailsWith<CancellationException> {
            quotePage(entries, "absent") { if (++checks == 2) throw CancellationException() }
        }
    }

    @Test fun expandedTitlesArriveBeforeBodyAndGainExcerpts() = runBlocking {
        val book = Book("zim-1", "Climate", "")
        val page = Page(book.id, "Sea", "Sea ice")
        val release = CompletableDeferred<Unit>()
        val events = mutableListOf<Batch>()
        withTimeout(5000) {
            expandedArchiveSearch(book, "ice", 2) { _, _, early ->
                withContext(Dispatchers.IO) { early(listOf(page)) }
                release.await()
                early(listOf(page))
                listOf(page.copy(matchText = "Sea ice forms"), Page(book.id, "a", "ice"),
                    Page(book.id, "b", "Winter"))
            }.collect {
                events.add(it)
                release.complete(Unit)
            }
        }
        assertEquals(2, events.size)
        assertEquals(listOf(page), events.first().pages)
        assertEquals(0, events.first().scanned)
        val final = events.last()
        assertEquals(listOf("ice", "Sea ice"), final.pages.map { it.title })
        assertEquals("Sea ice forms", final.pages.last().matchText)
        assertEquals(3, final.matchesByBook[book.id])
        assertTrue(final.more)
        val broken = expandedArchiveSearch(book, "ice", 2) { _, _, early ->
            early(listOf(page))
            error("Index unavailable")
        }.last()
        assertEquals(listOf(page), broken.pages)
        assertEquals(setOf(book.id), broken.incomplete)
    }

    @Test fun lateTitleHitsDisplaceBodyAndPartialWordHitsEvenAfterRetry() = runBlocking {
        val books = List(3) { Book("$it", "Volume $it", "") }
        val published = CompletableDeferred<Unit>()
        val first = searchProgressively(books, "art", 6) { book, _, early ->
            when (book.id) {
                "0" -> {
                    early(List(12) { Page("0", "$it", "Painting $it") })
                    published.complete(Unit)
                    listOf(Page("0", "fragment", "Earth"), Page("0", "prefix", "Artisan"))
                }
                "1" -> {
                    published.await()
                    listOf("Modern art", "Art history", "ART", "Carthage and Art").map { Page("1", it, it) }
                }
                else -> error("Unavailable")
            }
        }.last()
        assertEquals(listOf("ART", "Art history", "Modern art", "Carthage and Art", "Artisan", "Earth"),
            first.pages.map { it.title })
        val result = searchSources(books, "art", 6, first) { book, q, _ ->
            assertEquals("2", book.id)
            listOf(Page(book.id, "exact", q))
        }.last()
        assertEquals(listOf("art", "ART", "Art history", "Modern art", "Carthage and Art", "Artisan"),
            result.pages.map { it.title })
        assertEquals(19, result.matchesByBook.values.sum())
    }

    @Test
    fun latePreviewProvidesNavigationOnlyWhenTapped() {
        val title = Page("zim-1", "Greenhouse", "Greenhouse Gases")
        val text = "Unlike other gases, greenhouse gases absorb radiation."
        val opened = title.openSearchResult("gases greenhouse", text)
        assertEquals("gases, greenhouse", opened.findPassage)
        assertEquals("", opened.matchText)
        assertEquals(title, title.openSearchResult("gases greenhouse"))
        assertEquals(title, title.openSearchResult("gases greenhouse", ""))
        assertEquals("", title.copy(anchor = "History").openSearchResult("gases", text).findPassage)
        assertEquals("", title.copy(book = "doc-1").openSearchResult("gases", text).findPassage)
    }

    @Test
    fun passageRequestsStayWithTheOpenedResult() {
        val page = Page("zim-1", "Ice", "Ice")
        val hit = page.copy(matchText = "A layer of SEA ICE covers the coast.")
        val opened = hit.openSearchResult("  sea ice ")
        assertEquals("sea ice", opened.findPassage)
        assertEquals("", opened.matchText)
        assertEquals(listOf(page).encode(), listOf(opened).encode())
        assertEquals(page, page.openSearchResult("ice"))
        assertEquals("ICE covers the coast", hit.openSearchResult("ice coast").findPassage)
        assertEquals("", hit.copy(anchor = "History").openSearchResult("ice").findPassage)
        assertEquals("custom", hit.copy(findPassage = "custom").openSearchResult("ice").findPassage)
        assertEquals("", hit.copy(book = "link-doc-1").openSearchResult("ice").findPassage)
    }

    @Test
    fun retriesOnlyIncompleteSourcesAndRestoresDisplacedHits() = runBlocking {
        val books = List(10_000) { Book("$it", "Book $it", "") }
        val failed = setOf("41", "9832")
        val first = searchProgressively(books, "Sea", 2) { b, q, publish ->
            if (b.id in failed) {
                publish(listOf(Page(b.id, "partial", q)))
                error("unavailable")
            }
            publish(listOf(Page(b.id, "early", "Sea ice")))
            listOf(Page(b.id, "last", "Sea levels"))
        }.last()
        assertEquals(failed, first.pages.map { it.book }.toSet())
        val calls = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val next = searchSources(books, "Sea", 2, first) { b, _, _ ->
            calls.add(b.id)
            if (b.id == "41") error("still offline")
            emptyList()
        }.toList()
        assertEquals(failed.sorted(), calls.sorted())
        assertEquals(9998, next.first().scanned)
        assertEquals(listOf("0", "1"), next.last().pages.map { it.book })
        assertEquals(setOf("41"), next.last().incomplete)
        assertEquals(9998, next.last().matchesByBook.size)
        val recovered = searchSources(books, "Sea", 2, next.last()) { b, q, _ ->
            assertEquals("41", b.id)
            listOf(Page(b.id, "fixed", q))
        }.last()
        assertEquals(listOf("41", "0"), recovered.pages.map { it.book })
        assertEquals(2, recovered.matchesByBook["9999"])
        assertTrue(recovered.more)
        assertEquals(0, recovered.failures)
        assertTrue(recovered.retained.isEmpty())
    }

    @Test
    fun fairRankingKeepsCountsBeyondDisplayLimit() = runBlocking {
        val books = List(5) { Book("$it", "Book $it", "") }
        val first = CompletableDeferred<Unit>()
        val last =
            searchProgressively(books, "Moon", 6) { book, q, early ->
                    if (book.id == "0") first.await()
                    if (book.id == "1") {
                        early(List(12) { Page(book.id, "$it", "Moon $it") })
                        first.complete(Unit)
                    }
                    if (book.id == "2") {
                        early(listOf(Page(book.id, "early", "Moon rise")))
                        error("Body search failed")
                    }
                    listOf(Page(book.id, "body", if (book.id == "4") q else "Moon phases"))
                }
                .last()
        assertEquals(listOf("4", "0", "1", "2", "3", "1"), last.pages.map { it.book })
        assertEquals("1", last.pages.last().path)
        assertEquals(setOf("2"), last.incomplete)
        assertEquals(mapOf("0" to 1, "1" to 13, "2" to 1, "3" to 1, "4" to 1), last.matchesByBook)
        assertTrue(last.more)
    }

    @Test
    fun fifthSourcePublishesWhileItsBodySearchIsStillRunning() = runBlocking {
        val books = List(5) { Book("$it", "Book $it", "") }
        val first =
            withTimeout(5000) {
                searchProgressively(books, "Ice", 5) { book, q, early ->
                        if (book.id == "4") {
                            early(listOf(Page(book.id, "ice", q)))
                            awaitCancellation()
                        }
                        emptyList()
                    }
                    .first { it.pages.isNotEmpty() }
            }
        assertEquals("4", first.pages.single().book)
    }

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
        assertEquals(50000, last.matchesByBook.size)
        assertEquals(50, last.matchesByBook["42000"])
        assertEquals(120, last.pages.map { it.book }.distinct().size)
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
