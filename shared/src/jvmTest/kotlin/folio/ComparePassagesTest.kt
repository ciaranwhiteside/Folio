package folio

import kotlin.test.*

class ComparePassagesTest {
    private fun hit(book: String, path: String) = Page(book, path, "Page $path", matchText = "sea and ice")

    @Test fun diverseStableAndDeduplicated() {
        val large = (1..950).map { hit("wiki", it.toString()) }
        val other = hit("doc-1", "1")
        val third = hit("climate", "1")
        val grouped = comparisonPages(large + large + other + third + third.copy(path = "empty", matchText = " "))
        assertEquals(952, grouped.size)
        assertEquals(listOf(large.first(), other, third, large[1]), grouped.take(4))
        assertEquals("sea and ice", grouped.first().openSearchResult("ice sea").findPassage)
    }

    @Test fun copiesOnlySelectedPassagesInSelectionOrder() {
        val text = comparisonText("ice sea", listOf(hit("secret-id", "2"), hit("book", "1")),
            mapOf("secret-id" to "Atlas", "book" to "Ocean"))
        assertEquals("ice sea\n\n[1] Page 2 — Atlas\nsea and ice\n\n[2] Page 1 — Ocean\nsea and ice", text)
    }
}
