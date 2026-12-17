import folio.Book
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue

class LibraryRecoveryTest {
    @Test fun reconnectRealArchive() = runBlocking {
        val fixture = File("../build/climate.zim")
        assumeTrue(fixture.isFile)
        val book = describeFile(fixture)
        val books = MutableStateFlow(emptyList<Book>())
        var path = File(fixture.parentFile, "disconnected-drive/fixture.zim")
        suspend fun restore(ids: List<String>) =
            restoreLibraryFiles(ids, { path.path }, { "climate.zim" }, books)
        val ids = listOf(book.id)
        val missing = restore(ids)
        assertEquals(ids, missing)
        assertTrue(books.value.isEmpty())
        path = fixture
        assertTrue(restore(missing).isEmpty())
        assertEquals(book.copy(editionFile = "climate.zim"), books.value.single())
    }

    @Test fun concurrentChangesAndWrongArchiveCannotReplaceLibraryEntries() = runBlocking {
        val paths = mutableMapOf("a" to "a", "b" to "b", "c" to "c")
        val fresh = Book("a", "New", "")
        val books = MutableStateFlow(emptyList<Book>())
        val missing = restoreLibraryFiles(paths.keys.toList(), paths::get, { "" }, books) { it, _ ->
            if (it.name == "c") {
                books.value = listOf(fresh)
                paths.remove("b")
            }
            Book(if (it.name == "c") "wrong" else it.name, "Old", "")
        }
        assertEquals(listOf("c"), missing)
        assertEquals(listOf(fresh), books.value)
    }

    @Test fun firstAvailableBookIsVisibleBeforeNextFileOpens() = runBlocking {
        val books = MutableStateFlow(emptyList<Book>())
        val missing = restoreLibraryFiles(listOf("offline", "ready", "large"), { it }, { "" }, books) { _, id ->
            if (id == "offline") throw java.io.IOException()
            if (id == "large") assertEquals("ready", books.value.single().id)
            Book(id, id, "")
        }
        assertEquals(listOf("offline"), missing)
        assertEquals(listOf("ready", "large"), books.value.map { it.id })
    }

    @Test fun largeRestorePublishesBeforeLastFileAndRetriesOnlyMissingRows() = runBlocking {
        val books = MutableStateFlow(emptyList<Book>())
        val ids = (1..20000).map { it.toString() }
        val missing = restoreLibraryFiles(ids, { it }, { "" }, books) { it, _ ->
            if (it.name == "20000") assertTrue(books.value.size > 16000)
            if (it.name.toInt() % 100 == 0) throw java.io.IOException()
            Book(it.name, it.name, "")
        }
        assertEquals(19800, books.value.size)
        var calls = 0
        val left = restoreLibraryFiles(missing, { it }, { "" }, books) { it, _ ->
            calls++
            Book(it.name, it.name, "")
        }
        assertTrue(left.isEmpty())
        assertEquals(200, calls)
        assertEquals(ids.toSet(), books.value.map { it.id }.toSet())
    }
}
