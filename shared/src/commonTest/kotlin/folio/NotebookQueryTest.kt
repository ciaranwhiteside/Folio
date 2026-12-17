package folio

import kotlin.test.*

class NotebookQueryTest {
    @Test fun broadCollectionSearchRanksDirectHitsAndDefersExcerptReads() {
        val pages = List(100_000) { Page("guide", "$it", "Entry $it") } +
            listOf(Page("guide", "a", "River delta"), Page("guide", "b", "River"))
        var reads = 0
        val notes = object : Map<Pair<String, String>, Page> by emptyMap() {
            override fun get(key: Pair<String, String>): Page? {
                reads++
                return if (key.second == "99999") Page("guide", key.second, "Walk along the river") else null
            }
        }
        val hits = personalMatches(pages, notes, setOf("guide"), null, "river", mapOf("guide" to "River atlas"))
        assertEquals(pages.size, hits.size)
        assertEquals(pages.size, reads)
        assertEquals("River", hits[1].displayTitle)
        assertEquals("River delta", hits[2].displayTitle)
        assertEquals("0", hits[3].page.path)
        assertEquals("99998", hits.last().page.path)
        assertEquals(pages.size, reads)
        assertEquals("Walk along the river", hits.first().excerpt)
        assertEquals(pages.size + 1, reads)
        assertFailsWith<IndexOutOfBoundsException> { hits[hits.size] }
    }

    private val page = Page("sky", "meteor", "Meteor showers")
    private val clip = Clip(page, "Field guide", "Look before dawn #summer #夜")

    @Test fun matchesAcrossFieldsAndRespectsActiveFilter() {
        assertTrue(clip.matches("DAWN guide meteor #夜 #Summer", "notes"))
        assertFalse(clip.matches("dawn guide meteor #夜 #Summer", "missing"))
        assertFalse(clip.matches("meteor #夜 #sum", ""))
        assertFalse(clip.matches("meteor #夜 winter", ""))
        assertTrue(clip.matches("meteor #夜", "#summer"))
    }

    @Test fun phrasesStayInOneFieldAndHandleTyping() {
        assertTrue(clip.matches("\"before dawn\" showers", ""))
        assertTrue(clip.matches("\"before dawn", ""))
        assertFalse(clip.matches("\"meteor dawn\"", ""))
        assertTrue(clip.matches("\"#sum\"", ""))
    }

    @Test fun exactTagExcerptSkipsPrefixesAndInlineText() {
        val q = NotebookQuery("#夜")
        val note = "#夜空 x#夜 " + "🌙".repeat(120) + " #夜 #夜-trip"
        val excerpt = assertNotNull(q.excerpt(note))
        assertTrue(excerpt.startsWith("… 🌙"))
        assertEquals(1, q.marked(note, note = true).spanStyles.size)
        assertEquals(1, q.marked(excerpt, note = true).spanStyles.size)
        assertEquals(0, q.marked(note).spanStyles.size)
    }

    @Test fun privateSearchKeepsNavigationAndExportIntact() {
        val note = "private ".repeat(90) + "before dawn #summer"
        val hits = personalMatches(
            listOf(page), mapOf(("sky" to "meteor") to page.copy(title = note)),
            setOf("sky"), null, "meteor #summer dawn",
        )
        assertEquals(page, hits.single().page)
        assertTrue(hits.single().excerpt!!.contains("before dawn"))
        assertTrue(hits.single().excerpt!!.length < note.length)
        val out = StringBuilder()
        listOf(clip.copy(note = note)).writeMarkdown(out)
        assertTrue(out.contains(note.replace("#", "\\#")))
    }
}
