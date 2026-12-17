import java.io.File
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class DocumentIdentityTest {
    private val saved = mutableMapOf<String, String>()
    private fun restart() = DocumentIdentity(saved.toMutableMap()) { id, value ->
        if (value == null) saved.remove(id) else saved[id] = value
    }

    @Test fun replacementAtSamePathCannotInheritOldNotebook() = runBlocking {
        val file = File.createTempFile("notebook", ".pdf")
        val moved = File.createTempFile("renamed", ".pdf")
        try {
            DocumentsTest().pdf(file)
            val old = describeFile(file).id
            val migrated = restart().describe(file, old)
            assertEquals(old, migrated.id)
            file.copyTo(moved, overwrite = true)
            DocumentsTest().pdf(file, listOf("Different"))
            val library = restart()
            assertFailsWith<IllegalArgumentException> { library.describe(file, old) }
            assertNotEquals(old, library.describe(file).id)
            assertEquals(old, library.describe(moved).id)
            assertEquals(old, restart().describe(moved, old).id)
            library.forget(old)
            assertNotEquals(old, restart().describe(moved).id)
        } finally {
            file.delete()
            moved.delete()
        }
    }

    @Test fun identicalLegacyCopiesKeepSeparateNotes() = runBlocking {
        val copies = List(3) { File.createTempFile("copy", ".pdf") }
        try {
            DocumentsTest().pdf(copies.first())
            copies.drop(1).forEach { copies.first().copyTo(it, overwrite = true) }
            val library = restart()
            val old = copies.take(2).map { file ->
                val id = describeFile(file).id
                assertEquals(id, library.describe(file, id).id)
                id
            }
            assertNotEquals(old.first(), old.last())
            val restored = restart()
            assertEquals(old, copies.take(2).map { restored.describe(it).id })
            assertFalse(restored.describe(copies.last()).id in old)
        } finally { copies.forEach { it.delete() } }
    }

    @Test fun movedGutenbergEpubKeepsContentId() = runBlocking {
        val archive = File("../build/gutenberg17.zim")
        org.junit.Assume.assumeTrue(archive.isFile)
        val file = extractDocument(archive, "Libahunt: Draama wiies vaatuses.44217.epub", "epub")
        val moved = File.createTempFile("moved", ".epub")
        try {
            val original = restart().describe(file)
            file.copyTo(moved, overwrite = true)
            assertEquals(original.id, restart().describe(moved).id)
            assertEquals(original.id, restart().describe(moved, original.id).id)
        } finally {
            file.delete()
            moved.delete()
        }
    }
}
