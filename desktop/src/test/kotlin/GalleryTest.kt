@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*

class GalleryTest {
    @Test fun retainFigureCaptionsAndAlternativeText() {
        val html = """<figure><img src="bay.jpg" alt="Bay"><figcaption>West coast of <i>Norway</i></figcaption></figure>"""
        val image = readingBlocks("Coast", html.encodeToByteArray()).single { it.image != null }
        assertEquals("Bay", image.text)
        assertEquals("West coast of Norway", image.caption)
    }

    @Test fun searchAndJumpWithoutLoadingWholeGallery() {
        val captions = List(500) { if (it == 499) "Polar night above the fjord" else "Field sketch ${it + 1}" }
        val requested = mutableSetOf<Int>()
        var current by mutableIntStateOf(0)
        val scene = ImageComposeScene(width = 390, height = 720, density = Density(1f)) {
            MaterialTheme {
                GalleryButton(captions, current, { current = it }) {
                    requested.add(it)
                    if (it == 499) error("Missing image")
                    androidx.compose.ui.graphics.ImageBitmap(40, 40)
                }
            }
        }
        try {
            with(ReaderControls(scene)) {
                fun type(value: String) {
                    assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString(value)))
                }
                click("Browse images")
                await("Images · 500")
                type("no matching caption")
                await("No matching images")
                type("FJORD polar")
                await("Images · 1")
                await("Thumbnail unavailable")
                assertTrue(499 in requested)
                click("Image 500")
                assertEquals(499, current)
                click("Browse images")
                await("Image 500")
                type("1")
                click("Clear image search")
                await("Images · 500")
                type("500")
                await("Image 500")
                click("Close gallery")
                assertEquals(499, current)
                assertTrue(requested.size < 50)
            }
        } finally { scene.close() }
    }
}
