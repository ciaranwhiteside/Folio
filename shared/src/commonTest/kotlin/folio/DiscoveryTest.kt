package folio

import kotlin.test.*

class DiscoveryTest {
    @Test fun readingPresetsRoundTrip() {
        for (paper in Paper.entries) {
            val styles = readerStyles(paper)
            for ((_, style) in styles) assertEquals(style, ReaderStyle.read(style.encode()))
            assertEquals(paper, styles.single { it.first == "Large print" }.second.design.paper)
        }
        assertNull(ReaderStyle.read("Warm,0,1|true|500"))
        assertNull(ReaderStyle.read("Missing,0,1|true|110"))
    }

    @Test fun reusableFiltersPreserveEveryCombination() {
        for (sort in CatalogOrder.entries) for (bits in 0..15) {
            val value = CatalogDefaults(sort, bits and 1 != 0, bits and 2 != 0,
                bits and 4 != 0, bits and 8 != 0)
            assertEquals(value, CatalogDefaults.read(value.encode()))
        }
        assertEquals(CatalogDefaults(), CatalogDefaults.read("removed|true|true|false|true"))
    }

    @Test fun shortcutsRankRealMatchesAndPreserveOrderOnTies() {
        val books = List(10000) { Book("$it", "Book $it", "") }
        val hits = books.associate { it.id to 1 } + mapOf("0" to 0, "9999" to 30, "deleted" to 42)
        assertEquals(listOf("9999","1","2","3","4","5"), topSources(books, hits).map { it.first.id })
    }
}
