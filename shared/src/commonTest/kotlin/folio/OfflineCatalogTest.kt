package folio

import kotlin.test.*

class OfflineCatalogTest {
    @Test
    fun localFiltersUseSourceNamesLanguagesAndMultipleWords() {
        val talk =
            Listing(
                "Ice shelves",
                "https://example.org/ted_mul_ice.zim",
                300,
                "Glaciers and climate",
                "maxi",
                "eng,fra",
            )
        val guide =
            talk.copy(
                title = "United States",
                url = "https://example.org/wikivoyage_en_all.zim",
                language = "eng",
            )
        val rows = listOf(talk, guide)
        assertEquals(listOf(talk), rows.localCatalogSearch("ted", "eng", true))
        assertEquals(listOf(guide), rows.localCatalogSearch("wikivoyage", "", true))
        assertEquals(listOf(talk), rows.localCatalogSearch("climate   ICE", "fra", false))
        assertTrue(rows.localCatalogSearch("climate", "deu", false).isEmpty())
        assertTrue(rows.localCatalogSearch("climate earth", "", false).isEmpty())
    }
}
