import folio.*
import java.nio.file.Files
import kotlin.test.*

class NotebookStoreTest {
    @Test fun editingOnlyNotesPreservesSavedAndSourcesAcrossRestart() {
        val root = Files.createTempDirectory("folio-edit").toFile()
        try {
            val pages = List(20000) { Page("a", "$it", "Title $it") }
            val initial = NotebookSnapshot(pages, emptyList(), mapOf("a" to "Archive"))
            NotebookStore(root).commit(initial)
            val edits = NotebookSnapshot.notesOnly(listOf(pages.last().copy(title = "New note")))
            assertEquals(setOf("notes"), edits.entries.keys)
            NotebookStore(root).commit(edits)
            val restarted = NotebookStore(root)
            for ((key, value) in initial.entries + edits.entries) assertEquals(value, restarted.read(key))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun interruptedPublicationResumesAtEveryBoundary() {
        val pages = List(20000) { Page("volume", "$it", "Ocean $it") }
        val snapshot = NotebookSnapshot(pages, pages.map { it.copy(title = "海 🌊\n${it.path}") },
            mapOf("volume" to "Ocean & sky"))
        for (moved in 0..snapshot.entries.size) {
            val root = Files.createTempDirectory("folio-restart").toFile()
            try {
                val ready = root.resolve("notebook.ready").apply { mkdir() }
                snapshot.entries.entries.forEachIndexed { i, (name, text) ->
                    root.resolve(name).writeText("old")
                    (if (i < moved) root else ready).resolve(name).writeText(text)
                }
                val restarted = NotebookStore(root)
                for ((name, text) in snapshot.entries) assertEquals(text, restarted.read(name))
                restarted.finish()
                assertFalse(ready.exists())
                for ((name, text) in snapshot.entries) assertEquals(text, root.resolve(name).readText())
                val replacement = NotebookSnapshot(pages.take(1), emptyList(), emptyMap())
                restarted.commit(replacement)
                for ((name, text) in replacement.entries) assertEquals(text, NotebookStore(root).read(name))
            } finally {
                root.deleteRecursively()
            }
        }
    }
}
