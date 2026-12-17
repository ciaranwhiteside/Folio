import folio.*
import io.folio.reader.*
import java.io.*
import java.util.zip.*
import kotlin.test.*

class NotebookBackupTest {
    private val exchange = NotebookExchange(emptyMap())
    private fun NotebookBackup.bytes() = ByteArrayOutputStream().also { write(it) }.toByteArray()

    // Paired with NotebookRestartTest on a disposable Android device.
    @Test fun writeDesktopFixture() {
        val pages = List(25000) { Page("volume-${it % 100}", "path-$it", "Étoile $it") }
        val notes = pages.map { it.copy(title = "海 🌊\n${it.path} #research") }
        val sources = (0 until 100).associate { "volume-$it" to "Ocean & sky $it" }
        val file = File("build/desktop-notebook.zip")
        file.outputStream().use { exchange.backup(pages, notes, sources).write(it) }
        assertEquals(ImportResult(pages, notes, sources = sources), file.inputStream().use(exchange::read))
    }

    @Test fun beyondJsonLimit() {
        val pages = List(100000) { Page("volume-${it % 100}", "page/$it", "Étoile 🌟 $it") }
        val notes = pages.map { it.copy(title = "Ocean currents\n潮流 #science ${it.path}") }
        val labels = (0 until 100).associate { "volume-$it" to "Atlas $it" }
        val bytes = exchange.backup(pages, notes, labels).bytes()
        val restored = exchange.read(bytes.inputStream())
        assertEquals(pages, restored.saved)
        assertEquals(notes, restored.notes)
        assertEquals(labels, restored.sources)
        assertFails { exchange.backup(pages + pages.first(), notes, labels) }
        assertFails { exchange.read(bytes.inputStream(0, bytes.size / 2)) }
        assertFails { exchange.backup(List(4000) { Page("a", "b", "x".repeat(8192)) }, emptyList(), labels) }
    }

    @Test fun portableKeysAndLegacyImport() {
        val shared = "zim-" + "a".repeat(32)
        val origin = NotebookExchange(mapOf("local" to shared, "linked" to shared))
        val destination = NotebookExchange(mapOf("other" to shared))
        val pages = listOf(Page("local", "a", "One"), Page("linked", "a", "Two"))
        val single = pages.take(1)
        val labels = mapOf("local" to "First", "linked" to "Second")
        val legacy = destination.read(origin.encode(single, single, labels).inputStream())
        assertEquals("other", legacy.saved.single().book)
        assertEquals(legacy, destination.read(origin.backup(single, single, labels).bytes().inputStream()))
        val both = destination.read(origin.backup(pages, pages, labels).bytes().inputStream())
        assertEquals(pages, both.notes)
        assertEquals(labels, both.sources)
        assertTrue(exchange.read("<bookmarks/>".byteInputStream()).saved.isEmpty())
    }

    @Test fun rejectsUnexpectedMembersAndImpossibleLengths() {
        fun invalid(vararg members: String, values: List<Int> = listOf(0, 0, 0)) {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for (name in members) {
                    zip.putNextEntry(ZipEntry(name))
                    values.forEach { DataOutputStream(zip).writeInt(it) }
                    zip.closeEntry()
                }
            }
            assertFails { exchange.read(out.toByteArray().inputStream()) }
        }
        invalid("../folio-notebook-v1")
        invalid("folio-notebook-v1", "extra")
        invalid("folio-notebook-v1", values = listOf(100001))
        invalid("folio-notebook-v1", values = listOf(1, Int.MAX_VALUE))
        invalid("folio-notebook-v1", values = listOf(0, 0, 0, 1))
    }
}
