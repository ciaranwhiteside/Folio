@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test

// Render the Windows content area with the stock guides and no personal library data.
class ReadmeCapture {
    @Test fun windows() {
        val output = File("build/screenshots").apply { mkdirs() }
        for (name in listOf("library", "reader")) {
            val state = mutableMapOf("dark" to (name == "reader").toString(), "desktop-grid" to "true")
            val platform = object : Platform by Desktop {
                override val archives = MutableStateFlow(emptyList<Book>())
                override val updates: UpdateChecks? = null
                override fun read(key: String) = state[key]
                override fun write(key: String, value: String) { state[key] = value }
            }
            val initial = when (name) {
                "reader" -> Destination(page = guides.first().pages.first())
                else -> Destination()
            }
            val dispatcher = FrameDispatcher()
            val keys = kotlinx.coroutines.flow.MutableSharedFlow<WorkspaceCommand>()
            val scene = ImageComposeScene(width = 1680, height = 1280, density = Density(1.5f),
                coroutineContext = dispatcher) { WithDesktopCovers { Folio(platform, commands = keys, initial = initial, pick = {}) } }
            try {
                ReaderControls(scene, dispatcher::drain).await(if (name == "reader") "The Milky Way" else "Ancient Worlds")
                repeat(28) {
                    dispatcher.drain()
                    scene.render().use { frame ->
                        if (it == 27) output.resolve("windows-$name.png").writeBytes(frame.encodeToData()!!.bytes)
                    }
                    Thread.sleep(22)
                }
            } finally { scene.close() }
        }
    }
}
