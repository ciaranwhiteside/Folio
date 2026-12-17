import folio.Book
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class LibraryRestoreBenchmark {
    @get:Rule val folder = TemporaryFolder()

    @Test fun warmDocumentRestore() = runBlocking {
        assumeTrue(System.getenv("FOLIO_RESTORE_BENCH") == "1")
        val docs = DocumentIdentity(mutableMapOf()) { _, _ -> }
        val files = linkedMapOf<String, File>()
        val block = ByteArray(1024 * 1024)
        val random = java.util.Random(123)
        for (i in 1..40) {
            val file = folder.newFile("volume-$i.pdf")
            PDDocument().use { pdf ->
                pdf.addPage(PDPage())
                pdf.documentInformation.title = "Volume $i"
                val data = pdf.document.createCOSStream()
                data.createOutputStream().use { out ->
                    repeat(4) { random.nextBytes(block); out.write(block) }
                }
                pdf.documentCatalog.cosObject.setItem(COSName.getPDFName("FixtureData"), data)
                pdf.save(file)
            }
            files[docs.describe(file).id] = file
        }
        val epub = extractDocument(File("../build/gutenberg17.zim"),
            "Libahunt: Draama wiies vaatuses.44217.epub", "epub")
        try {
            files[docs.describe(epub).id] = epub
            assertEquals(41, files.size)
            val ids = files.keys.toList()
            val samples = mutableListOf<String>()
            suspend fun measure(verify: Boolean): String = coroutineScope {
                val books = MutableStateFlow(emptyList<Book>())
                val start = System.nanoTime()
                val first = async(Dispatchers.Unconfined) {
                    books.first { it.isNotEmpty() }
                    System.nanoTime() - start
                }
                val missing = restoreLibraryFiles(ids, { files.getValue(it).path }, { "" }, books) { file, id ->
                    // Control only: measure the same metadata parsing without reading every byte.
                    if (verify) docs.describe(file, id) else describeFile(file).copy(id = id)
                }
                val elapsed = System.nanoTime() - start
                assertTrue(missing.isEmpty())
                assertEquals(ids, books.value.map { it.id })
                "${first.await()/1000},${elapsed/1000}"
            }
            repeat(8) { run ->
                val order = if (run % 2 == 0) listOf(true, false) else listOf(false, true)
                val pair = order.associateWith { measure(it) }
                if (run > 0) samples += "${pair[true]},${pair[false]}"
            }
            File("build/restore-micros.csv").writeText("first,total,metadataFirst,metadataTotal\n" + samples.joinToString("\n"))
        } finally { epub.delete() }
    }
}
