package folio

import kotlin.test.*

class NotebookQueryTest {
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
