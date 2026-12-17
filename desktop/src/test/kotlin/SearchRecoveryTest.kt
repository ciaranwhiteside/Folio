@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import kotlin.test.*

class SearchRecoveryTest {
    @Test fun reviewPartialMatchesAndOpenRemainingSource() {
        val books = List(10000) { Book("$it", "Field guide $it", "Volume $it") }
        var selected: Book? = null
        var result by mutableStateOf(Batch(emptyList(), books.size, false, failures = 2,
            matchesByBook = mapOf("39" to 2, "40" to 3), incomplete = setOf("40", "9999")))
        val frames = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 820, density = Density(1f, 1.4f),
            coroutineContext = frames) {
            MaterialTheme {
                Column {
                    SearchRecovery(books, result, { selected = it }) {
                        result = result.copy(failures = 1, incomplete = setOf("40"))
                    }
                }
            }
        }
        try {
            with(ReaderControls(scene, frames::drain)) {
                click("Review sources")
                await("Incomplete sources")
                await("3 results · Incomplete")
                repeat(24) { frames.drain(); scene.render((it + 1L) * 20_000_000).close() }
                scene.render(520_000_000L).use { File("build/search-recovery.png").writeBytes(it.encodeToData()!!.bytes) }
                fun query(value: String) {
                    assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString(value)))
                }
                query("guide 39")
                await("No matching collections")
                query("9999")
                click("Field guide 9999")
                assertEquals(books.last(), selected)
                repeat(24) { frames.drain(); scene.render(540_000_000L + it * 20_000_000L).close() }
                click("Retry")
                await("Couldn’t finish searching Field guide 40.")
                click("Open collection")
                assertEquals(books[40], selected)
            }
        } finally { scene.close() }
    }
}
