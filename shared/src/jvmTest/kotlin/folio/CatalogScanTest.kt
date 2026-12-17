package folio

import kotlinx.coroutines.*
import kotlin.test.*

class CatalogScanTest {
    @Test fun categorySearchRanksDirectMatchesAndKeepsSelectedRowsReachable() {
        val keys = listOf("@books", "wikibooks", "gutenberg", "stack_exchange", "", "ted", "@video")
        val counts = keys.associateWith { if (it == "ted") 0 else 2 }
        for (totals in listOf(null, counts)) {
            fun choices(q: String, ui: Navigation = Navigation.English) =
                ui.categoryChoices(keys, q, "ted", totals)
            assertEquals(listOf("", "ted"), choices("").take(2))
            assertEquals("gutenberg", choices("books").first())
            assertEquals("stack_exchange", choices("Stack-Exchange").first())
            assertEquals("ted", choices("conferences", Navigation.French).first())
            assertEquals("ted", choices("conférenCes", Navigation.French).first())
            assertEquals("@books", choices("books & literature").first())
            assertEquals("@books", Navigation.English.categoryChoices(keys.reversed(), "literature", null, totals).first())
            assertEquals("@books", choices("litterature livres", Navigation.French).first())
            assertEquals("@video", choices("videos y charlas", Navigation.Spanish).first())
            assertTrue(choices("astronauts").isEmpty())
        }
    }

    @Test fun sourceRecoveryPrefersRelatedCollectionsAndExcludesGroupMembers() {
        val counts = mapOf("" to 206, "wikipedia" to 200, "wikibooks" to 1,
            "gutenberg" to 0, "wikisource" to 2, "ted" to 3, "videos" to 0)
        assertEquals(listOf("wikisource", "wikibooks", "wikipedia"),
            counts.sourceSuggestions("gutenberg").map { it.key })
        assertEquals(listOf("wikipedia", "ted"),
            counts.sourceSuggestions("@books").map { it.key })
    }

    @Test fun repeatedSourceSwitchesReuseTheSameKeywordResults() {
        var reads = 0
        val catalog = object : AbstractList<Listing>() {
            override val size = 100_000
            override fun get(index: Int): Listing {
                reads++
                val source = if (index % 2 == 0) "ted" else "wikivoyage"
                val language = if (index % 5 == 0) "fra" else "eng"
                return Listing(if (index % 3 == 0) "Ocean" else "Sky",
                    "https://example.org/zim/$source/$index.zim", 123, "", language = language)
            }
        }
        val matches = OfflineMatches(catalog, "Ocean", "eng")
        val afterSearch = reads
        assertEquals(100_000, afterSearch)
        val talks = matches["ted"]
        val travel = matches["wikivoyage"]
        assertEquals(matches.all.size, talks.size + travel.size)
        assertTrue(talks.isNotEmpty() && travel.isNotEmpty())
        repeat(1000) {
            assertSame(talks, matches["ted"])
            assertSame(travel, matches["wikivoyage"])
            assertSame(matches.all, matches[""])
            assertTrue(matches["maps"].isEmpty())
        }
        assertEquals(afterSearch, reads)
        assertFailsWith<CancellationException> { OfflineMatches(catalog, "", "") { throw CancellationException() } }
    }

    @Test fun sourceCountsRespectQueryLanguageAndEditionFilters() {
        val hit = Listing("Ocean", "https://example.org/zim/ted/ocean.zim", 12, "",
            language = "eng", pictures = true)
        val rows = listOf(hit, hit,
            hit.copy(title = "Moon", url = "https://example.org/zim/ted/moon.zim"),
            hit.copy(language = "fra", url = "https://example.org/zim/ted/ocean_fr.zim"),
            hit.copy(pictures = false, url = "https://example.org/zim/wikivoyage/ocean.zim"))
        val criteria = SourceCriteria("ocean", EditionFilters(images = true))
        assertEquals(mapOf("" to 1, "ted" to 1, "wikivoyage" to 0),
            rows.sourceCounts("eng", criteria = criteria))
        assertEquals(0, rows.sourceCounts("eng", criteria = criteria.copy(updates = EditionIndex(emptyList())))[""])
    }

    @Test fun toggleCountsMatchEveryCombination() {
        val items = List(32) { i ->
            val name = if (i % 7 == 0) "maps_$i" else "book_$i"
            Listing("Book $i", "https://example.org/zim/other/$name.zim",
                listOf(0L, 42L, 999_999_999L, 1_000_000_000L)[i % 4], "",
                pictures = i and 4 != 0, indexed = i and 8 != 0)
        }
        val entries = CatalogEntries(items + items, EditionIndex(emptyList()))
        val extra = mapOf(items[3].url to 1L)
        fun select(mask: Int): CatalogSelection {
            fun on(c: CatalogConstraint) = mask and c.bit != 0
            val space = 20_000_000L
            val filters = EditionFilters(on(CatalogConstraint.Size), on(CatalogConstraint.Images),
                on(CatalogConstraint.Index), space.takeIf { on(CatalogConstraint.Space) }, extra,
                space.takeUnless { on(CatalogConstraint.Space) })
            return entries.select(filters, CatalogOrder.Relevant, on(CatalogConstraint.Updates))
        }
        val states = List(1 shl CatalogConstraint.entries.size) { select(it) }
        states.forEachIndexed { mask, state ->
            for (key in CatalogConstraint.entries)
                assertEquals(states[mask xor key.bit].count, state.afterToggle[key], "$mask toggling $key")
        }
        assertNull(entries.select(EditionFilters(), CatalogOrder.Relevant, false).afterToggle[CatalogConstraint.Space])
    }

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

    @Test fun automaticCategoryScanStopsAfterTwoEmptyPages() = runBlocking {
        val offsets = mutableListOf<Int>()
        var next = 0
        scanCatalog(page(0), 30, { false }, {
            offsets.add(it)
            page(it)
        }, mode = ScanMode.FirstMatch) { next = it.next }
        assertEquals(listOf(30, 60), offsets)
        assertEquals(90, next)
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
