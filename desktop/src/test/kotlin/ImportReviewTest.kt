@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import folio.*
import io.folio.reader.*
import kotlin.test.*

class ImportReviewTest {
    private val page = Page("one", "path", "Tides")
    private val local = page.copy(title = "Original note")
    private val incoming = page.copy(title = "From my tablet")
    private val other = page.copy(book = "two")
    private val file = ImportResult(listOf(page, other), listOf(incoming, other.copy(title = "New note")))

    @Test fun reviewIsAdditiveAndRepeatable() {
        val plan = ImportPlan(file, listOf(page), listOf(local))
        assertEquals(listOf(other), plan.additions)
        assertEquals(listOf(file.notes.last()), plan.approved(emptySet()))
        val result = plan.approved(setOf(0))
        assertEquals("Original note\n\nFrom my tablet", result.last().title)
        val again = ImportPlan(file, file.saved, result)
        assertTrue(again.additions.isEmpty())
        assertTrue(again.conflicts.isEmpty())
        assertTrue(again.approved(setOf(0)).isEmpty())
        val full = ImportPlan(file, listOf(page), listOf(local.copy(title = "x".repeat(NOTE_LIMIT))))
        assertFalse(full.conflicts.single().fits)
        assertEquals(listOf(file.notes.last()), full.approved(setOf(0)))
    }

    @Test fun largeBackupPreservesDistinctSourcesAndRejectsDuplicates() {
        val pages = List(20000) { page.copy(book = "source-$it") }
        val exchange = NotebookExchange(emptyMap())
        val decoded = exchange.decode(exchange.encode(pages, pages))
        val plan = ImportPlan(decoded, pages.take(10000), pages.take(10000))
        assertEquals(10000, plan.additions.size)
        assertEquals(10000, plan.newNotes.size)
        assertEquals(2, ImportPlan(ImportResult(listOf(page, page), listOf(local, incoming)),
            emptyList(), emptyList()).skipped)
    }

    @Test fun failedSaveKeepsTheReviewOpen() {
        var attempts = 0
        var closed = false
        val scene = ImageComposeScene(width = 600, height = 820) {
            MaterialTheme {
                ImportReview(file, listOf(page), listOf(local), emptyMap(), { _, notes, _ ->
                    assertEquals("Original note\n\nFrom my tablet", notes.last().title)
                    if (++attempts == 1) throw java.io.IOException("disk full")
                }, { closed = true })
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Append to my note")
                click("Import changes")
                await("Couldn’t save. Check free space and try again.")
                assertFalse(closed)
                click("Import changes")
                await("Review import")
                assertTrue(closed)
                assertEquals(2, attempts)
            }
        } finally {
            scene.close()
        }
    }

    @Test fun cancelAndAppend() {
        for (cancel in listOf(true, false)) {
            var changes: List<Page>? = null
            var message: String? = null
            val scene = ImageComposeScene(width = 600, height = 820) {
                MaterialTheme {
                    ImportReview(file, listOf(page), listOf(local), emptyMap(),
                        { _, notes, _ -> changes = notes }, { message = it })
                }
            }
            try {
                with(ReaderControls(scene)) {
                    await("Original note")
                    await("From my tablet")
                    click("Review additions")
                    await("New note")
                    click("Hide additions")
                    click("Append to my note")
                    assertNull(changes)
                    click(if (cancel) "Cancel" else "Import changes")
                    if (cancel) {
                        assertNull(changes)
                        assertEquals("", message)
                    } else {
                        assertEquals("Original note\n\nFrom my tablet", changes!!.last().title)
                    }
                }
            } finally {
                scene.close()
            }
        }
    }
}
