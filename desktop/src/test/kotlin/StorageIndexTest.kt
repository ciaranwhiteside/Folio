@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

class StorageIndexTest {
    @Test fun manageIndex() = runBlocking<Unit> {
        val file = File("../build/climate.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        val source = describeFile(file)
        val folder = Files.createTempDirectory("storage-index").toFile()
        val db = SearchIndex(folder)
        val note = listOf(Page(source.id, "A", "Keep my notes")).encode()
        val prefs = mutableMapOf("notes" to note)
        val platform = object : Platform by Desktop {
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
            override val archives = MutableStateFlow(listOf(source))
            override suspend fun storage() = StorageSnapshot(1234000000, emptyMap(), 0)
                .withIndexSizes(folder, archives.value, db::db)
            override suspend fun removeSearchIndex(book: Book): Boolean {
                check(book == source)
                db.remove(book)!!.join()
                return !db.db(book).exists()
            }
        }
        try {
            db.build(file, source)
            val size = db.db(source).length()
            assertTrue(size > 0)
            val journal = File(db.db(source).path + "-wal")
            journal.writeBytes(ByteArray(1024))
            assertEquals(size + 1024, platform.storage().indexSizes[source.id])
            assertTrue(journal.delete())
            val scene = ImageComposeScene(width = 670, height = 940, density = Density(1f)) {
                Folio(platform, initial = Destination(tab = STORAGE_TAB))
            }
            try {
                with(ReaderControls(scene)) {
                    click("Indexed")
                    val remove = "Remove search index for ${source.title}"
                    await("Index · ${size.sizeLabel()}")
                    click(remove)
                    await("Remove search index?")
                    click("Cancel")
                    assertTrue(db.search(file, source, "climate").isNotEmpty())
                    click(remove)
                    click("Remove index")
                    await("No local search indexes.")
                    assertFalse(db.db(source).exists())
                    assertEquals(note, prefs["notes"])
                    LocalZim(file).use { assertTrue(it.search("Climate").isNotEmpty()) }
                }
            } finally { scene.close() }
        } finally {
            folder.listFiles()?.forEach { it.delete() }
            folder.delete()
        }
    }
}
