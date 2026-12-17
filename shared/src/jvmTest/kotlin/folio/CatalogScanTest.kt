package folio

import kotlinx.coroutines.*
import kotlin.test.*

class CatalogScanTest {
    @Test fun categoryUsesSourceRatherThanIncidentalPublisherMentions() {
        fun entry(path: String) = Listing("Wikipedia, TED and Gutenberg", "https://example.org/zim/$path.zim", 123, "")
        val books = listOf(entry("books/gutenberg_en_all"), entry("gutenberg/gutenberg_en_lcc-f"))
        val wiki = entry("wikipedia/wikipedia_en_all")
        val talks = entry("ted/ted_en_all")
        val catalog = books + wiki + talks
        assertEquals(books, catalog.filter { it.inTopic("gutenberg") })
        assertEquals(listOf(wiki), catalog.filter { it.inTopic("wikipedia") })
        assertEquals(listOf(talks), catalog.filter { it.inTopic("ted") })
        assertTrue(catalog.all { it.inTopic("") })
        assertTrue(catalog.none { it.inTopic("maps") })
    }

    @Test fun hundredThousandDistinctEditionsReuseIndexAndCancelOldWork() {
        val data = List(100000) { i ->
            Listing("Atlas ${100000 - i}", "https://example.org/atlas${i}_2026-01.zim",
                i + 1L, "", pictures = i % 2 == 0, indexed = i % 5 == 0)
        }
        val installed = EditionIndex(listOf(Book("atlas", "Atlas", "", editionFile = "atlas0_2025-01.zim")))
        val index = CatalogEntries(data + data.take(4), installed)
        assertEquals(1, index.updates)
        val filters = EditionFilters(images = true, indexed = true)
        var checks = 0
        assertFailsWith<CancellationException> {
            index.select(filters, CatalogOrder.Name, false) {
                if (++checks == 3) throw CancellationException("filters changed")
            }
        }
        assertEquals(3, checks)
        val results = index.select(filters, CatalogOrder.Size, false)
        assertEquals(10000, results.count)
        assertEquals(data[99990], results.groups.last().single())
        val alphabetical = index.select(filters, CatalogOrder.Name, false)
        assertEquals("Atlas 10", alphabetical.groups.first().single().title)
        val empty = index.select(filters.copy(available = 0), CatalogOrder.Name, false)
        assertEquals(0, empty.count)
        assertEquals(listOf(CatalogAlternative(listOf(CatalogConstraint.Space), 10000)), empty.alternatives)
        assertEquals(data.first(), index.select(filters, CatalogOrder.Date, true).groups.single().single())
    }

    @Test fun offlineSourceCountsAndSearchCancelObsoleteRequests() {
        val rows = List(100_000) { i ->
            val source = if (i % 2 == 0) "ted" else "wikivoyage"
            Listing("Atlas $i", "https://example.org/zim/$source/atlas$i.zim", 1, "",
                language = if (i % 4 == 0) "eng, fra" else "ENG")
        }
        assertSame(rows, rows.localCatalogSearch("", "", ""))
        assertEquals(mapOf("" to 25000, "ted" to 25000), rows.sourceCounts("fra"))
        assertEquals(mapOf("" to 100000, "ted" to 50000, "wikivoyage" to 50000), rows.sourceCounts("eng"))
        assertEquals(listOf(rows.last()), rows.localCatalogSearch("99999 Atlas", "eng", "wikivoyage"))
        var checks = 0
        fun cancel() { if (++checks == 3) throw CancellationException() }
        assertFailsWith<CancellationException> { rows.sourceCounts("eng", ::cancel) }
        checks = 0
        assertFailsWith<CancellationException> { rows.localCatalogSearch("atlas", "eng", "", ::cancel) }
    }

    @Test fun minimalChangesPreferKeepingStorageAndIgnoreDuplicateUrls() {
        val small = Listing("Atlas", "small", 100, "", pictures = false, indexed = false)
        val large = small.copy(url = "large", bytes = 800_000_000, pictures = true, indexed = true)
        val items = listOf(small, small, small.copy(url = "other"), large, large.copy(url = "both", indexed = false))
        val index = CatalogEntries(items, EditionIndex(emptyList()))
        val filters = EditionFilters(images = true, indexed = true, available = 200_000_000)
        val result = index.select(filters, CatalogOrder.Name, false)
        assertEquals(listOf(
            CatalogAlternative(listOf(CatalogConstraint.Images, CatalogConstraint.Index), 2),
            CatalogAlternative(listOf(CatalogConstraint.Space), 1),
        ), result.alternatives)
        assertEquals(2, index.select(filters.copy(images = false, indexed = false), CatalogOrder.Name, false).count)
    }

    private fun page(start: Int, size: Int = 30) = List(size) {
        val n = start + it
        Listing("Book $n", "https://example.org/$n.zim", 120, "", pictures = n >= 111)
    }

    @Test fun scanPastEmptyPagesAndCountDistinctMatches() = runBlocking {
        val events = mutableListOf<CatalogProgress>()
        val requests = mutableListOf<Int>()
        scanCatalog(page(0), 30, EditionFilters(images = true)::matches, {
            requests.add(it)
            page(it - 1)
        }) { events.add(it) }
        assertEquals(listOf(30, 60, 90, 120), requests)
        assertEquals(listOf(0, 0, 8, 38), events.map { it.matches })
        assertEquals(149, events.last().items.size)
        assertEquals(150, events.last().next)
        assertTrue(events.last().more)
    }

    @Test fun unsupportedEntriesOccupyOffsetsButAreNotDuplicateDownloads() = runBlocking {
        val events = mutableListOf<CatalogProgress>()
        scanCatalog(emptyList(), 0, { true }, { offset ->
            when (offset) {
                0, 30 -> CatalogPage(emptyList(), 30)
                60 -> CatalogPage(page(60, 2), 29)
                else -> error("Read beyond the final page")
            }
        }) { events.add(it) }
        assertEquals(listOf(30, 60, 90), events.map { it.next })
        assertTrue(events.none { it.repeated })
        assertFalse(events.last().more)
        assertEquals(2, events.last().matches)
    }

    @Test fun shortPagesEndTheScan() = runBlocking {
        for (batch in listOf(page(30, 4), emptyList())) {
            val events = mutableListOf<CatalogProgress>()
            scanCatalog(page(0), 30, { false }, { batch }) { events.add(it) }
            assertFalse(events.single().more)
        }
    }

    @Test fun repeatedPagesPauseWithoutHidingLaterEditions() = runBlocking {
        val events = mutableListOf<CatalogProgress>()
        scanCatalog(page(0), 30, { true }, { page(0) }) { events.add(it) }
        assertEquals(2, events.size)
        val pause = events.last()
        assertTrue(pause.more && pause.repeated)
        assertEquals(90, pause.next)
        scanCatalog(pause.items, pause.next, { true }, { page(it, 3) }) { events.add(it) }
        assertEquals(33, events.last().items.size)
        assertFalse(events.last().more)
    }

    @Test fun boundRequestsAndResumeAfterFailure() = runBlocking {
        var latest: CatalogProgress? = null
        assertFailsWith<IllegalStateException> {
            scanCatalog(page(0), 30, { false }, {
                if (it == 90) error("offline")
                page(it)
            }) { latest = it }
        }
        val prior = latest!!
        assertEquals(90, prior.next)
        scanCatalog(prior.items, prior.next, { false }, { page(it) }, resume = prior) { latest = it }
        assertEquals(330, latest!!.items.size)
        assertEquals(10, latest!!.pages)
        assertTrue(latest!!.more)
    }

    @Test fun stopRejectsLateResponses() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val events = mutableListOf<Int>()
        val job = launch {
            scanCatalog(page(0), 30, { false }, {
                if (it == 60) {
                    entered.complete(Unit)
                    withContext(NonCancellable) { yield() }
                }
                page(it)
            }) { events.add(it.next) }
        }
        entered.await()
        job.cancelAndJoin()
        assertEquals(listOf(60), events)
    }
}
