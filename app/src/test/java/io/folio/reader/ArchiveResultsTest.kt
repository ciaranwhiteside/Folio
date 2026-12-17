package io.folio.reader

import folio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.last
import org.junit.Assert.*
import org.junit.Test

class ArchiveResultsTest {
    private val book = Book("one", "Climate", "")
    private val title = Page(book.id, "a", "Ice")
    private val body = Page(book.id, "b", "Glacier")

    @Test fun libraryTitleGainsExcerptWithoutLosingRank() = runBlocking {
        val hit = title.copy(title = "Redirect", matchText = "Ice forms")
        val expected = listOf(title.copy(matchText = hit.matchText), body)
        val result = staged(full = { listOf(body, hit) })
        assertEquals(expected, result.pages)
        assertEquals(mapOf(book.id to 2), result.matchesByBook)
        assertEquals(expected, archiveResults(title, null, { emptyList() }, { true }, { listOf(body, hit) }))
    }

    @Test fun expandedTitlesPublishBeforeBody() = runBlocking {
        val early = mutableListOf<Page>()
        val enriched = title.copy(matchText = "Ice forms")
        val results = archiveResults(title, { early.addAll(it) }, { listOf(title) }, { true }, {
            assertEquals(listOf(title), early)
            listOf(enriched, body)
        }, expand = true)
        assertEquals(listOf(enriched, body), results)
    }

    private suspend fun staged(
        suggestions: () -> List<Page> = { listOf(title) },
        indexed: () -> Boolean = { true },
        full: () -> List<Page> = { listOf(title, body) },
    ) = searchProgressively(listOf(book), "Ice", 10) { _, _, publish ->
        archiveResults(title, publish, suggestions, indexed, full)
    }.last()

    @Test fun missingIndexIsCompleteButUnreadableIndexIsRetryable() = runBlocking {
        val absent = staged(indexed = { false }, full = { throw AssertionError() })
        assertEquals(listOf(title), absent.pages)
        assertEquals(0, absent.failures)
        val broken = staged(indexed = { error("descriptor closed") })
        assertEquals(listOf(title), broken.pages)
        assertEquals(setOf(book.id), broken.incomplete)
    }

    @Test fun eachStagePreservesOtherHitsOnFailure() = runBlocking {
        val failedBody = staged(full = { error("unreadable") })
        assertEquals(listOf(title), failedBody.pages)
        assertEquals(setOf(book.id), failedBody.incomplete)
        val failedTitles = staged(suggestions = { error("unreadable") })
        assertEquals(listOf(title, body), failedTitles.pages)
        assertEquals(setOf(book.id), failedTitles.incomplete)
        val success = staged()
        assertEquals(listOf(title, body), success.pages)
        assertEquals(0, success.failures)
    }

    @Test fun directLookupKeepsTitlesAndRethrowsCancellation() = runBlocking {
        val hits = archiveResults(title, null, { emptyList() }, { true }, { error("unreadable") })
        assertEquals(listOf(title), hits)
        try {
            archiveResults(title, null, { throw CancellationException() }, { true }, { emptyList() })
            fail("Cancellation was swallowed")
        } catch (_: CancellationException) {
            Unit
        }
    }
}
