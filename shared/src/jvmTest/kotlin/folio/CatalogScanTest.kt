package folio

import kotlinx.coroutines.*
import kotlin.test.*

class CatalogScanTest {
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

    @Test fun shortAndRepeatedPagesEndTheScan() = runBlocking {
        for (batch in listOf(page(0), page(30, 4), emptyList())) {
            val events = mutableListOf<CatalogProgress>()
            scanCatalog(page(0), 30, { false }, { batch }) { events.add(it) }
            assertFalse(events.single().more)
        }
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
        scanCatalog(prior.items, prior.next, { false }, { page(it) }) { latest = it }
        assertEquals(390, latest!!.items.size)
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
