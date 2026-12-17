package io.folio.reader

import androidx.test.platform.app.InstrumentationRegistry
import folio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ArticleIndexTest {
    @Test fun restart() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("indexPhase")
        assumeTrue(phase in listOf("pause", "resume", "remove"))
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (ctx.applicationContext as FolioApp).store
        library.ready.await()
        val book = library.archives.value.single { it.id == "noindex91" }
        val index = library.articleIndex
        suspend fun bodyHits(): Int {
            val result = searchProgressively(listOf(book), "greenhouse gases", LIBRARY_LIMIT, library::searchArchive).last()
            assertTrue(result.incomplete.isEmpty())
            return result.pages.count { it.matchText.contains("greenhouse gases", true) }
        }
        withTimeout(90000) {
            when (phase) {
                "pause" -> {
                    assertFalse(index.exists(book))
                    assertEquals(0, bodyHits())
                    index.start(book)
                    index.states.first { (it[book.id]?.articles ?: 0) > 10 || it[book.id]?.active == false }
                    index.pause(book)
                    val stopped = index.states.first { it[book.id]?.active == false }.getValue(book.id)
                    assertTrue(stopped.toString(), stopped.articles > 0 && !stopped.done)
                }
                "resume" -> {
                    val before = index.inspect(book)
                    assertTrue(before.articles > 0 && !before.done)
                    index.start(book)
                    val end = index.states.first { it[book.id]?.active == false }.getValue(book.id)
                    assertTrue(end.toString(), end.done && end.articles == 3701)
                    assertTrue(library.storage().indexes > 0)
                    assertTrue(bodyHits() > 0)
                }
                "remove" -> {
                    assertTrue(index.inspect(book).done)
                    assertTrue(bodyHits() > 0)
                    index.remove(book)
                    index.states.first { it[book.id] == IndexProgress() }
                    assertFalse(index.exists(book))
                    assertEquals(0L, library.storage().indexes)
                    assertEquals(0, bodyHits())
                    assertTrue(library.search(book, "Glacier").isNotEmpty())
                }
            }
        }
    }
}
