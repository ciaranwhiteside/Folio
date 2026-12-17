package folio

import kotlin.test.*

class LibraryShelfTest {
    private val books = listOf(
        Book("link-doc-a", "A", "Linked · PDF"),
        Book("doc-b", "B", "EPUB · 2 chapters · 30 MB"),
        Book("doc-c", "C", "PDF · 4 pages · 1 MB"),
        Book("link-doc-d", "D", "Linked · EPUB"),
        Book("map", "M", "Offline map · ZIM"),
        Book("zim", "Z", "Archive · ZIM"),
        Book("guide", "G", "", listOf(Page("guide", "", "Intro"))),
    )

    @Test fun mixedFormatsPreservePinOrderAndHiddenHistoryIds() {
        val pins = setOf("doc-c", "map", "missing")
        val shelf = libraryShelf(books, pins, ShelfKind.Pdf)
        assertEquals(listOf("doc-c", "link-doc-a"), shelf.books.map { it.id })
        assertEquals(books.map { it.id }.toSet(), shelf.ids)
        assertEquals(listOf(7, 2, 1, 2, 2, 1, 1), ShelfKind.entries.map { shelf.counts[it] })
        assertEquals(listOf("doc-c", "map"), libraryShelf(books, pins, ShelfKind.Pinned).books.map { it.id })
    }

    @Test fun removingLastMatchingItemRestoresAll() {
        val result = libraryShelf(books, emptySet(), ShelfKind.Pinned)
        assertEquals(ShelfKind.All, result.selected)
        assertEquals(books, result.books)
        assertFalse(ShelfKind.Pinned in result.counts)
    }

    @Test fun hundredThousandDistinctRecords() {
        val source = List(100000) { i ->
            if (i % 4 == 0) Book("doc-$i", "Document $i", "PDF · 10 pages")
            else Book("zim-$i", "Archive $i", "ZIM")
        }
        val shelf = libraryShelf(source, setOf("doc-99996"), ShelfKind.Pdf)
        assertEquals(100000, shelf.ids.size)
        assertEquals(25000, shelf.books.size)
        assertEquals(75000, shelf.counts[ShelfKind.Archive])
        assertEquals("doc-99996", shelf.books.first().id)
    }
}
