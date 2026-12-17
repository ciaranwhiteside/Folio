@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import kotlinx.coroutines.flow.*
import kotlin.test.*

class DesktopShelfTest {
    @Test fun switchFormatsAndLayout() {
        val prefs = mutableMapOf<String, String>()
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(listOf(
                Book("doc-1", "Field notes", "PDF · 12 pages · 2 MB"),
                Book("doc-2", "A room of one's own", "EPUB · 6 chapters · 860 KB"),
                Book("zim-3", "Wikipedia • Climate change", "Wikipedia · English · ZIM"),
                Book("zim-4", "Project Gutenberg", "Literature · English · ZIM"),
            ))
            override val updates: UpdateChecks? = null
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
        }
        val dispatcher = FrameDispatcher()
        val keys = MutableSharedFlow<WorkspaceCommand>()
        val scene = ImageComposeScene(width = 1120, height = 850, density = Density(1f),
            coroutineContext = dispatcher) { WithDesktopCovers { Folio(platform, commands = keys) } }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                await("Field notes")
                repeat(5) { dispatcher.drain(); scene.render().close() }
                scene.render().use { File("build/library.png").writeBytes(it.encodeToData()!!.bytes) }
                click("Pin Field notes")
                await("Pinned  1")
                assertEquals("doc-1", prefs["pins"])
                click("Pinned  1")
                await("Unpin Field notes")
                click("PDF  1")
                await("Field notes")
                click("EPUB  1")
                await("A room of one's own")
                click("All  8")
                click("Show as list")
                await("Field notes")
                assertEquals("false", prefs["desktop-grid"])
                click("Unpin Field notes")
                await("Pin Field notes")
                assertEquals("", prefs["pins"])
            }
        } finally { scene.close() }
    }
}
