import folio.LocalZim
import java.io.File
import kotlin.test.*
import org.junit.Assume.assumeTrue

class LegacyArchiveTest {
    private fun fixture(name: String, test: (LocalZim) -> Unit) {
        val file = File("../build/legacy-$name.zim")
        assumeTrue("Run tools/fetch-legacy-fixtures.ps1 first", file.isFile)
        LocalZim(file).use { archive ->
            assertTrue(archive.describe().title.isNotBlank())
            assertTrue(archive.canonical("").startsWith("A/"))
            assertTrue(archive.article("").second.isNotBlank())
            test(archive)
        }
    }

    @Test fun xzHomeAndIcon() = fixture("small") { archive ->
        assertEquals("A/main.html", archive.canonical(""))
        assertEquals("I/favicon.png", archive.canonical("-/favicon"))
        val (mime, icon) = archive.resource("I/favicon.png")
        assertEquals("image/png", mime)
        assertTrue(icon.size > 8)
        assertEquals("A/main.html", archive.indexEntry(1)?.first)
    }

    @Test fun belarusianWikibooks() = fixture("wikibooks_be_all_nopic_2017-02") { archive ->
        val hit = archive.search("першая старонка").first()
        assertEquals("A/Першая_старонка.html", hit.path)
        assertEquals(archive.canonical(""), archive.canonical(hit.path))
        assertTrue(archive.resource("-/j/body.js").second.isNotEmpty())
    }

    @Test fun indexedWikibooksMatchesDirectReads() = fixture("wikibooks_be_all_nopic_2017-02") { archive ->
        var total = 0
        val elapsed = kotlin.system.measureTimeMillis {
            for (i in 0 until archive.entryCount) {
                val (_, _, bytes) = archive.indexEntry(i) ?: continue
                assertTrue(bytes.isNotEmpty())
                total++
            }
        }
        println("Indexed $total Wikibooks articles in $elapsed ms")
        assertEquals(66, total)
        for (i in archive.entryCount - 1 downTo 0) {
            val (path, _, bytes) = archive.indexEntry(i) ?: continue
            assertContentEquals(archive.resource(path).second, bytes, path)
        }
    }

    @Test fun wikipedia() = fixture("wikipedia_en_climate_change_mini_2024-06") { archive ->
        val hit = archive.search("climate change").first()
        assertTrue(archive.article(hit.path).second.contains("climate", ignoreCase = true))
        assertTrue(archive.resource("-/content.parsoid.css").second.isNotEmpty())
    }
}
