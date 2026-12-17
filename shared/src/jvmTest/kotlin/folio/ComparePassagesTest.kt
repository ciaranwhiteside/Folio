package folio

import kotlin.test.*

class ComparePassagesTest {
    @Test fun researchBriefIsExtractiveDiverseAndCited() = kotlinx.coroutines.runBlocking {
        val first = hit("Atlas", "1").copy(matchText = "Ice sea changes rapidly every summer. Other details here.")
        val second = hit("Ocean", "2").copy(matchText = "… Sea ice reduces heat exchange in winter …")
        val extra = hit("Atlas", "3").copy(matchText = "Sea ice supports animals along the coast.")
        val pages = listOf(first, first.copy(book = "Reprint"), extra, second,
            hit("Other", "4").copy(matchText = "This sentence has unrelated content."))
        val quotes = researchBrief("ice sea", pages)
        assertEquals(3, quotes.size)
        assertEquals(listOf("Atlas", "Ocean"), quotes.take(2).map { it.source.book })
        assertTrue(quotes.all { it.text in it.source.matchText && '…' !in it.text })
        assertEquals(quotes, researchBrief("ice sea", pages))
        val text = briefText("ice sea", quotes, mapOf("Atlas" to "World Atlas", "Ocean" to "Oceans"))
        assertContains(text, "[2] Page 2 — Oceans")
        assertFalse("unrelated" in text)
    }

    @Test fun researchBriefSupportsCompactScriptsAndBoundsLargeSelections() = kotlinx.coroutines.runBlocking {
        val han = "海洋温度变化影响全球气候和海洋生态系统。"
        assertEquals(han, researchBrief("海洋", listOf(hit("z", "0").copy(matchText = han))).single().text)
        assertTrue(researchBrief("ice", listOf(hit("x", "a"))).isEmpty())
        val many = List(960) { hit("source$it", "$it").copy(matchText = "Sea ice changes at latitude$it in zone$it near island$it.") }
        assertEquals(6, researchBrief("sea ice", many).size)
    }

    private fun hit(book: String, path: String) = Page(book, path, "Page $path", matchText = "sea and ice")

    @Test fun shortenedSearchAvoidsIndexGapsAndBrokenWords() {
        assertNull(interiorPhrase("too short"))
        val phrase = interiorPhrase("strengthened the African monsoon, and increased greenhouse gases. During the preceding Last Glacial Maximum, the Sahara contained extensive dune")
        assertEquals("greenhouse gases", phrase)
        assertNull(interiorPhrase("a".repeat(120)))
    }

    @Test fun diverseStableAndDeduplicated() {
        val large = (1..950).map { hit("wiki", it.toString()) }
        val other = hit("doc-1", "1")
        val third = hit("climate", "1")
        val grouped = comparisonPages(large + large + other + third + third.copy(path = "empty", matchText = " "))
        assertEquals(952, grouped.size)
        assertEquals(listOf(large.first(), other, third, large[1]), grouped.take(4))
        assertEquals("sea and ice", grouped.first().openSearchResult("ice sea").findPassage)
    }

    @Test fun notebookCommitPreservesExistingNotesAndSkipsRepeatWrites() {
        val a = hit("a", "1")
        val b = hit("b", "1").copy(findPassage = "transient")
        val books = listOf(Book("a", "Atlas", ""), Book("b", "Ocean", "")).associateBy { it.id }
        val prior = a.copy(matchText = "", title = "Do not replace #climate")
        val saved = a.copy(matchText = "", anchor = "old")
        var writes = 0
        val result = saveComparison("ice", listOf(a, b), listOf(saved), listOf(prior), books, emptyMap()) {
            writes++
            assertEquals(setOf("notes", "saved", "saved-sources"), it.entries.keys)
        }
        assertEquals(1, writes)
        assertEquals(2, result.added)
        assertEquals(saved, result.pages.last())
        assertEquals("Do not replace #climate\n\n“sea and ice”", result.notes.first().title)
        assertTrue((result.notes + result.pages).all { it.matchText.isEmpty() && it.findPassage.isEmpty() })
        assertEquals(mapOf("a" to "Atlas", "b" to "Ocean"), result.sources)
        val repeated = saveComparison("ice", listOf(b, a), result.pages, result.notes, books, result.sources) {
            fail("Duplicate commit")
        }
        assertEquals(0, repeated.added)
    }

    @Test fun overflowOrStorageFailureCannotPartiallyUpdateNotebook() {
        val pages = listOf(hit("a", "1"), hit("b", "2"))
        val full = pages.last().copy(title = "z".repeat(NOTE_LIMIT))
        assertFailsWith<ComparisonLimit> {
            saveComparison("sea", pages, emptyList(), listOf(full), emptyMap(), emptyMap()) { fail() }
        }
        assertFailsWith<IllegalStateException> {
            saveComparison("sea", pages, emptyList(), emptyList(), emptyMap(), emptyMap()) { error("full") }
        }
        assertEquals(NOTE_LIMIT, full.title.length)
    }

    @Test fun copiesOnlySelectedPassagesInSelectionOrder() {
        val text = comparisonText("ice sea", listOf(hit("secret-id", "2"), hit("book", "1")),
            mapOf("secret-id" to "Atlas", "book" to "Ocean"))
        assertEquals("ice sea\n\n[1] Page 2 — Atlas\nsea and ice\n\n[2] Page 1 — Ocean\nsea and ice", text)
    }
}
