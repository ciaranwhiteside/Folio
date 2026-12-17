@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.last

class PortableReaderTest {
    private val id = "doc-" + "f".repeat(64)
    private val values = mutableMapOf<String, String>()
    private var writable = true
    private val store = object : ReaderStore {
        override fun value(key: String) = values[key]
        override fun persist(entries: Map<String, String>): Boolean {
            if (writable) values.putAll(entries)
            return writable
        }
        override fun clearOffsets() = values.keys.removeIf { it.startsWith("offset-") }
        override fun discard(identifier: String) = writable
        override fun choosePdf() = Unit
    }

    @Test fun savedPageRoundTripAndAtomicFailure() = runBlocking {
        val pages = listOf("First paragraph.", "", "An otter lives here.")
        val reader = PortableLibrary(store)
        assertFalse(reader.register(id, "Scan", listOf("")))
        assertFalse(reader.register("../bad", "Unsafe", pages))
        assertFalse(reader.register(id, "Oversized", List(501) { "Body" }))
        assertTrue(reader.register(id, "River", pages))
        assertTrue(reader.register(id, "River", pages))
        val book = reader.archives.value.single()
        val page = searchLibrary(listOf(book), "otter", search = reader::search).last().pages.single()
        assertEquals("3", page.path)
        reader.commitNotebook(NotebookSnapshot(listOf(page), listOf(page.copy(title = "Check habitat")), emptyMap()))
        val next = PortableLibrary(store)
        next.register(id, "Renamed", pages)
        val saved = next.read("saved")!!.decode(emptyList()).single()
        assertEquals(page, next.resolve(saved))
        writable = false
        assertFails { next.commitNotebook(NotebookSnapshot.notesOnly(emptyList())) }
        assertEquals("Check habitat", next.read("notes")!!.decode(emptyList()).single().title)
        assertFalse(next.remove(book))
        assertEquals(page, next.resolve(saved))
        writable = true
        assertTrue(next.remove(book))
        assertNull(next.resolve(saved))
    }

    @Test fun phoneReader() {
        val reader = PortableLibrary(store)
        reader.register(id, "River", listOf("First paragraph.", "An otter lives here."))
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 844, density = Density(1f),
            coroutineContext = dispatcher) { Folio(reader, pick = store::choosePdf) }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                await("Import PDF text")
                click("River")
                click("Start reading")
                await("First paragraph.")
                click("Page 2")
                await("An otter lives here.")
                scene.render().use { java.io.File("build/portable-reader.png").writeBytes(it.encodeToData()!!.bytes) }
            }
        } finally { scene.close() }
    }
}
