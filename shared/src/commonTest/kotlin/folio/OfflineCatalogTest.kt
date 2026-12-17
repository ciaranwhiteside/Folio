package folio

import kotlin.test.*

class OfflineCatalogTest {
    @Test fun combinePublisherAndLanguageWithContent() {
        val course = Listing("Astronomy", "https://example.org/zim/mooc/sky.zim", 42, "", language = "eng, fra")
        val forum = course.copy(url = "https://example.org/zim/stack_exchange/stars.zim", language = "eng")
        val rows = listOf(course, forum)
        val vi = course.copy(language = "vie")
        assertEquals(listOf(vi), (rows + vi).localCatalogSearch("Tiếng Việt sky", "", ""))
        for (query in listOf("Online courses astronomy", "French sky", "Français astronomy", "fra MOOC")) {
            assertEquals(listOf(course), rows.localCatalogSearch(query, "", ""), query)
        }
        assertEquals(listOf(forum), rows.localCatalogSearch("StackExchange English", "eng", ""))
        assertTrue(rows.localCatalogSearch("Stack Exchange French", "", "").isEmpty())
        assertTrue(rows.localCatalogSearch("English", "deu", "").isEmpty())
    }

    @Test
    fun localFiltersUseSourceNamesLanguagesAndMultipleWords() {
        val talk =
            Listing(
                "Ice shelves",
                "https://example.org/zim/ted/ted_mul_ice.zim",
                300,
                "Glaciers and climate",
                "maxi",
                "eng,fra",
            )
        val guide =
            talk.copy(
                title = "United States",
                url = "https://example.org/zim/wikivoyage/wikivoyage_en_all.zim",
                language = "eng",
            )
        val rows = listOf(talk, guide)
        assertEquals(rows, rows.localCatalogSearch("", "eng", ""))
        assertEquals(listOf(guide), rows.localCatalogSearch("states", "eng", "wikivoyage"))
        assertTrue(rows.localCatalogSearch("states", "eng", "ted").isEmpty())
        assertEquals(
            "gutenberg",
            talk.copy(url = "https://example.org/zim/books/gutenberg_en_all.zim").sourceKey(),
        )
        assertEquals("other", talk.copy(url = "https://example.org/ice.zim").sourceKey())
        assertEquals(listOf(talk), rows.localCatalogSearch("", "eng", "ted"))
        assertEquals(listOf(guide), rows.localCatalogSearch("", "", "wikivoyage"))
        assertEquals(listOf(talk), rows.localCatalogSearch("climate   ICE", "fra", ""))
        assertTrue(rows.localCatalogSearch("climate", "deu", "").isEmpty())
        assertTrue(rows.localCatalogSearch("climate earth", "", "").isEmpty())
    }
}
