import folio.LocalZim
import java.io.File
import kotlin.test.*

class LocalZimTest {
    @Test
    fun rejectsInvalidFiles() {
        val path = File.createTempFile("invalid", ".zim")
        try {
            path.writeBytes(ByteArray(128))
            assertFails { LocalZim(path).use { it.describe() } }
        } finally {
            path.delete()
        }
    }

    @Test
    fun climateArchive() {
        val f = File("../build/climate.zim")
        org.junit.Assume.assumeTrue("Missing $f", f.isFile)
        LocalZim(f).use {
            assertTrue(it.describe().title.contains("Climate"))
            val page = it.search("climate action").first()
            assertTrue(it.article(page.path).second.contains("climate", ignoreCase = true))
        }
    }
}
