package folio

import kotlin.test.*

class LibraryTest {
    private val first = guides.first().pages.first()
    private val other = Page("id", "C/foo:bar\n🍀", "Title | 日本語")

    @Test
    fun bookmarksRoundTrip() {
        val pages = listOf(first, other)
        assertEquals(pages, pages.encode().decode(guides))
    }

    @Test
    fun invalidStoreIsRecoverable() {
        assertEquals(emptyList(), "100:a".decode(guides))
    }

    @Test
    fun revisitsMoveToFrontAndRefreshTitle() {
        val renamed = other.copy(title = "Title")
        assertEquals(listOf(renamed, first), listOf(first, other).updated(renamed))
    }

    @Test
    fun bookmarksScopedToArchive() {
        val second = other.copy(book = "another")
        assertEquals(listOf(second), listOf(other, second).updated(other, true))
    }

    @Test
    fun everyPageHasStableIdentity() {
        val pages = guides.flatMap { it.pages }
        assertEquals(pages.size, pages.distinctBy { it.book to it.path }.size)
        assertTrue(pages.all { it.body.isNotBlank() })
    }

    @Test
    fun sizesHandleLargeArchives() {
        assertEquals("100 B", 100L.sizeLabel())
        assertEquals("1 KB", 1000L.sizeLabel())
        assertEquals("112.4 GB", 112_432_000_000L.sizeLabel())
    }
}
