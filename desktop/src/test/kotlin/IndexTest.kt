import folio.*
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.*

class IndexTest {
    @Test
    fun climateSearch() =
        runBlocking<Unit> {
            val file = File("../build/climate.zim")
            org.junit.Assume.assumeTrue(file.isFile)
            val book = describeFile(file)
            val folder = java.nio.file.Files.createTempDirectory("folio-test-").toFile()
            try {
                val db = SearchIndex(folder)
                val first = launch { db.build(file, book) { if (it.position >= 128) cancel() } }
                first.join()
                assertEquals(128, db.inspect(file, book).position)
                db.build(file, book)
                val scan = db.inspect(file, book)
                assertTrue(scan.done)
                assertTrue(scan.articles > 100)
                val hits = db.search(file, book, "greenhouse gases")
                assertTrue(
                    hits.any {
                        !it.first.title.contains("greenhouse", true) &&
                            it.second.contains("greenhouse", true)
                    }
                )
                println("Indexed $scan · ${hits.size} body matches")
                assertTrue(db.search(file, book, " : *** ").isEmpty())
                assertTrue(
                    db.search(file, book, "greenhouse").distinctBy { it.first.path }.size ==
                        db.search(file, book, "greenhouse").size
                )
            } finally {
                folder.listFiles()?.forEach { it.delete() }
                folder.delete()
            }
        }
}
