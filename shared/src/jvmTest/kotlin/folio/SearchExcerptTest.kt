package folio

import kotlin.test.*

class SearchExcerptTest {
    @Test fun latePhraseBeatsEarlierScatteredTerms() {
        val raw = "greenhouse " + "unrelated ".repeat(65) + "more GREENHOUSE\n gases remain"
        val preview = searchExcerpt(raw, "greenhouse gases")
        assertEquals("… unrelated more GREENHOUSE gases remain", preview.text)
        val marker = preview.spanStyles.single()
        assertEquals("GREENHOUSE gases", preview.text.substring(marker.start, marker.end))
        assertEquals("", Page("zim-test", "p", "Example", matchText = raw)
            .openSearchResult("greenhouse gases").findPassage)
    }

    @Test fun separateWordsRemainDistinct() {
        val raw = "dioxide and later carbon emissions"
        val preview = searchExcerpt(raw, "carbon dioxide")
        assertEquals(listOf("dioxide", "carbon"), preview.spanStyles.map {
            preview.text.substring(it.start, it.end)
        })
        assertEquals("", Page("zim-test", "p", "Example", matchText = raw)
            .openSearchResult("carbon dioxide").findPassage)
        assertTrue(searchExcerpt("sunflower", "flower moon").spanStyles.isEmpty())
    }

    @Test fun unicodeAndMissingMatches() {
        val preview = searchExcerpt("海".repeat(45) + "🌙" + "星".repeat(15) + "天文学", "天文学")
        assertFalse(preview.text[2].isLowSurrogate())
        assertEquals(17, preview.spanStyles.single().start)
        assertEquals("Mars", searchExcerpt("Mars", "Jupiter").text)
        assertTrue(searchExcerpt("Mars", " ").spanStyles.isEmpty())
    }
}
