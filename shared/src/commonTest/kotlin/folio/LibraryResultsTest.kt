package folio

import kotlin.test.*

class LibraryResultsTest {
    @Test
    fun fiftyThousandCollections() {
        val books =
            (1..50000).map {
                Book(
                    if (it % 2 == 0) "link-$it" else "copy-$it",
                    "Atlas $it",
                    if (it % 5 == 0) "French" else "English",
                )
            }
        val copies =
            books
                .filter { it.id.startsWith("copy") }
                .associate { it.id to it.title.substringAfter(" ").toLong() * 1000000 }
        val pins = setOf("guide")
        val all = libraryResults(books, copies, "", 0, 0, pins)
        assertEquals("copy-49999", all.books.first().id)
        assertEquals(625000000000000L, all.bytes)
        val selected = libraryResults(books, copies, "french ATLAS", 2, 2, pins)
        assertEquals(5000, selected.books.size)
        assertEquals(0L, selected.bytes)
        val pinned = libraryResults(books, copies, "", 3, 1, selected.updatePins(pins))
        assertEquals(5000, pinned.books.size)
        assertTrue(pinned.allPinned)
        assertEquals(pins, pinned.updatePins(selected.updatePins(pins)))
    }
}
