package folio

import kotlin.test.*

class SearchExcerptTest {
    @Test fun formattedPhrasesOpenWithTheirOriginalSpelling() {
        val source = "oﬃce co\u00adoperate"
        val query = "office cooperate"
        val raw = "office " + "🌊 offshore ".repeat(150) + "$source, then $source"
        val preview = searchExcerpt(raw, query, before = 0)
        assertEquals("… $source, then $source", preview.text)
        assertEquals(listOf(source, source), preview.spanStyles.map { preview.text.substring(it.start, it.end) })
        assertEquals(source, Page("zim-test", "p", "Article", matchText = raw).openSearchResult(query).findPassage)
        assertEquals(query, excerptPassage(query, source))
    }

    @Test fun mixedSpellingsHighlightEachGlyphOnce() {
        val preview = searchExcerpt("office oﬃce of\u00adfice", "office")
        assertEquals(listOf("office", "oﬃce", "of\u00adfice"),
            preview.spanStyles.map { preview.text.substring(it.start, it.end) })
        assertEquals(1, searchExcerpt("ﬃ", "f").spanStyles.size)
        assertEquals("… office", searchExcerpt("oﬃce " + "notes ".repeat(200) + "office", "office", 0).text)
    }

    @Test fun latePhraseBeatsEarlierScatteredTerms() {
        val raw = "greenhouse " + "unrelated ".repeat(65) + "more GREENHOUSE\n gases remain"
        val preview = searchExcerpt(raw, "greenhouse gases")
        assertEquals("… unrelated more GREENHOUSE gases remain", preview.text)
        val marker = preview.spanStyles.single()
        assertEquals("GREENHOUSE gases", preview.text.substring(marker.start, marker.end))
        assertEquals("greenhouse gases", Page("zim-test", "p", "Example", matchText = raw)
            .openSearchResult("greenhouse gases").findPassage)
    }

    @Test fun excerptFindsTheTightestClusterEvenWhenOneTermIsMissing() {
        val raw = "carbon ".repeat(30) + "dioxide and other gases " +
            "unrelated ".repeat(20) + "gases carbon dioxide"
        val preview = searchExcerpt(raw, "carbon gases dioxide missing", before = 0)
        assertEquals("… gases carbon dioxide", preview.text)
        assertEquals(listOf("gases", "carbon", "dioxide"), preview.spanStyles.map {
            preview.text.substring(it.start, it.end)
        })
    }

    @Test fun isolatedRepetitionsDoNotOutrankDistinctTerms() {
        val text = "月".repeat(250) + "星の海" + "月".repeat(250)
        val preview = searchExcerpt(text, "海 月 星", before = 0)
        assertTrue(preview.text.startsWith("… 月星の海"))
        assertTrue(preview.spanStyles.all { it.start >= 2 && it.end <= preview.length })
        assertEquals("Mars and Jupiter", searchExcerpt("Mars and Jupiter", "Mars Venus").text)
    }

    @Test fun longResultKeepsLateHitsAndClipsStylesBeforeTheEllipsis() {
        val tail = "x".repeat(1023) + "🌙" + "z".repeat(50000)
        assertEquals("x".repeat(1023) + "…", searchExcerpt(tail, "missing").text)
        val preview = searchExcerpt(tail + " Sun and Moon " + "Sun ".repeat(20000), "Moon Sun missing", 0)
        assertTrue(preview.text.startsWith("… Moon Sun"))
        assertTrue(preview.length <= 1027)
        val clipped = searchExcerpt("月".repeat(1025), "月 星", 0)
        assertEquals(1024, clipped.spanStyles.last().end)
        assertTrue(preview.spanStyles.all { it.end < preview.length })
        assertTrue(searchExcerpt(tail + " target " + tail, "target").text.contains("target"))
    }

    @Test fun readerTargetsThePreviewWithoutBridgingIndexGaps() {
        fun find(text: String, query: String = "ice sea") =
            Page("zim-1", "Ice", "Ice", matchText = text).openSearchResult(query).findPassage
        assertEquals("sea and ice", find("ice " + "far ".repeat(50) + "sea and ice"))
        assertEquals("星の海", find("夜の星の海へ", "海 星"))
        assertEquals("", find("sea … ice"))
        for (decoy in listOf("sea … ice", "sea... ice", "seal iceberg")) {
            val text = decoy + " far".repeat(40) + " sea under the ice"
            assertEquals("sea under the ice", find(text))
            assertEquals("… sea under the ice", searchExcerpt(text, "ice sea", 0).text)
        }
        assertEquals("", find("sea... ice"))
        assertEquals("", find("seaside and ice"))
        assertEquals("", find("sea alone"))
        assertEquals("", find("sea " + "far ".repeat(50) + "ice"))
    }

    @Test fun separateWordsRemainDistinct() {
        val raw = "dioxide and later carbon emissions"
        val preview = searchExcerpt(raw, "carbon dioxide")
        assertEquals(listOf("dioxide", "carbon"), preview.spanStyles.map {
            preview.text.substring(it.start, it.end)
        })
        assertEquals("dioxide and later carbon", Page("zim-test", "p", "Example", matchText = raw)
            .openSearchResult("carbon dioxide").findPassage)
        assertTrue(searchExcerpt("sunflower", "flower moon").spanStyles.isEmpty())
    }

    @Test fun unspacedTermsMatchInsideSentencesAndMergeOverlaps() {
        fun marked(body: String, query: String) = searchExcerpt(body, query).let { result ->
            result.spanStyles.map { result.text.substring(it.start, it.end) }
        }
        assertEquals(listOf("東京都", "気候"), marked("昔の東京都の気候です", "東京 京都 気候"))
        assertEquals(listOf("𠀀山", "海"), marked("前𠀀山和海洋", "海 𠀀山"))
        assertEquals(listOf("ไทย", "ภาษา"), marked("ประเทศไทยมีภาษา", "ภาษา ไทย"))
        assertEquals(listOf("Mars"), marked("sunflower火星Marsupial", "flower Mars"))
        val terms = mutableListOf<String>()
        PassageMatcher(setOf("Mars", "ภาษา", "ไทย")).scan("Marsupialประเทศไทยมีภาษา") { word, _, _ ->
            terms.add(word)
        }
        assertEquals(listOf("ไทย", "ภาษา"), terms)
    }

    @Test fun denseHitsKeepTheLatePassageAndOnlyMarkVisibleWords() {
        val text = "seal iceberg ".repeat(20000) + "sea beneath ice " + "ice ".repeat(5000)
        val preview = searchExcerpt(text, "ice sea", 0)
        assertTrue(preview.text.startsWith("… sea beneath ice "))
        assertTrue(preview.spanStyles.size in 2..260)
        assertEquals("sea beneath ice", excerptPassage(text, "ice sea"))
        val clipped = searchExcerpt("sunflower火星", "flower 星", 7)
        assertEquals(listOf("星"), clipped.spanStyles.map { clipped.text.substring(it.start, it.end) })
    }

    @Test fun unicodeAndMissingMatches() {
        val preview = searchExcerpt("海".repeat(45) + "🌙" + "星".repeat(15) + "天文学", "天文学")
        assertFalse(preview.text[2].isLowSurrogate())
        assertEquals(17, preview.spanStyles.single().start)
        assertEquals("Mars", searchExcerpt("Mars", "Jupiter").text)
        assertTrue(searchExcerpt("Mars", " ").spanStyles.isEmpty())
    }
}
