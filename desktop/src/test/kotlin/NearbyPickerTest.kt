@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*

class NearbyPickerTest {
    @Test fun filteredSelectionSurvivesQueryChanges() {
        val books = List(10000) { Book("item-$it", "Field guide $it", "Volume $it") }
        var picked = emptyList<Book>()
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 810, density = Density(1f, 1.6f),
            coroutineContext = dispatcher) {
            MaterialTheme {
                NearbyPicker(books, emptyList(), { fail("Unexpected dismissal") }) { picked = it }
            }
        }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                fun filter(term: String) {
                    assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString(term)))
                }
                filter("9999")
                click("Field guide 9999")
                await("Done · 1")
                filter("not present")
                await("No matching collections")
                filter("3210")
                click("Field guide 3210")
                await("Done · 2")
                // Advance the offscreen clock through dialog, ripple and checkbox animations.
                repeat(25) { frame ->
                    dispatcher.drain()
                    scene.render((frame + 1L) * 20_000_000L).close()
                }
                scene.render(520_000_000L).use { java.io.File("build/nearby-picker.png").writeBytes(it.encodeToData()!!.bytes) }
                click("Done · 2")
                assertEquals(listOf(books[3210], books[9999]), picked)
            }
        } finally {
            scene.close()
        }
    }
}
