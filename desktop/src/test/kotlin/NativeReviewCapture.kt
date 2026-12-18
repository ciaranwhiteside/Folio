@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test

/** Opt-in gallery using the production workspace with isolated demo state. */
class NativeReviewCapture {
    @Test fun destinations() {
        if (System.getenv("FOLIO_NATIVE_REVIEW") != "1") return
        val output = File("build/native").apply { mkdirs() }
        val destinations = mapOf(
            "library" to Destination(),
            "explore" to Destination(tab = 1),
            "saved" to Destination(tab = 2),
            "history" to Destination(tab = 3),
            "notebook" to Destination(tab = 2),
            "recent" to Destination(tab = 3),
            "storage" to Destination(tab = STORAGE_TAB),
            "downloads" to Destination(tab = DOWNLOADS_TAB),
            "search" to Destination(search = true),
            "collection" to Destination(book = guides.first()),
            "reader" to Destination(page = guides.first().pages.first()),
            "preferences" to Destination(preferences = true),
            "tabs" to Destination(showTabs = true),
            "shortcuts" to Destination(),
            "tab-search" to Destination(showTabs = true, page = guides.first().pages.first()),
            "reading-style" to Destination(page = guides.first().pages.first(), preferences = true),
        )
        for (width in listOf(1180, 660)) {
            for ((name, initial) in destinations) {
                val sample = guides.flatMap { it.pages }.take(8)
                val platform = object : Platform by Desktop {
                    override val archives = MutableStateFlow(emptyList<Book>())
                    override val transfers = DesktopTransfers(output.resolve("downloads"))
                    override val updates: UpdateChecks? = null
                    override fun read(key: String) = when (key) {
                        "dark" -> (width == 660).toString()
                        "track" -> (name == "recent" || name == "tab-search").toString()
                        "reading-tabs" -> if (name == "tab-search") {
                            (sample + sample[1]).joinToString("") {
                                val encoded = listOf(it).encode()
                                "${encoded.length}:$encoded"
                            }
                        } else null
                        "saved" -> if (name == "notebook") sample.encode() else null
                        "notes" -> if (name == "notebook") {
                            listOf(sample.first().copy(title = "Look for the dark lanes between the stars. #sky")).encode()
                        } else null
                        "history" -> if (name == "recent") sample.encode() else null
                        else -> null
                    }
                    override fun write(key: String, value: String) {}
                }
                val dispatcher = FrameDispatcher()
                val scene = ImageComposeScene(
                    width = width,
                    height = 780,
                    density = Density(1f, if (width == 660) 1.35f else 1f),
                    coroutineContext = dispatcher,
                ) {
                    WithDesktopCovers { Folio(platform, commands = if (name == "shortcuts") kotlinx.coroutines.flow.flowOf(WorkspaceCommand.Shortcuts) else emptyFlow(), initial = initial, pick = {}) }
                }
                try {
                    val start = System.nanoTime()
                    repeat(28) { step ->
                        dispatcher.drain()
                        scene.render(start + step * 40_000_000L).use { frame ->
                            if (step == 27) {
                                output.resolve("$name-$width.png").writeBytes(requireNotNull(frame.encodeToData()).bytes)
                            }
                        }
                        Thread.sleep(12)
                    }
                } finally {
                    scene.close()
                }
            }
        }
    }
}
