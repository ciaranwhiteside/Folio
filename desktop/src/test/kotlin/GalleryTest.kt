@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import folio.*
import androidx.compose.ui.input.key.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class GalleryTest {
    @Test fun keyboardNavigationAndLargeEpubImage() {
        val file = File.createTempFile("folio-gallery", ".epub")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, text: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.encodeToByteArray())
                    zip.closeEntry()
                }
                entry("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                entry("book.opf", """<package><manifest>
                    <item id="c" href="index.xhtml" media-type="application/xhtml+xml"/>
                    <item id="p" href="plate.png" media-type="image/png"/>
                    </manifest><spine><itemref idref="c"/></spine></package>""")
                entry("index.xhtml", "<p>Atlas</p>")
                zip.putNextEntry(ZipEntry("plate.png"))
                javax.imageio.ImageIO.write(java.awt.image.BufferedImage(3200, 1600, 1), "png", zip)
                zip.closeEntry()
            }
            kotlinx.coroutines.runBlocking {
                for (edge in listOf(320, 1600, 3200)) {
                    val image = assertNotNull(articleImage(file, "plate.png", edge))
                    assertEquals(edge, image.width)
                    assertEquals(edge / 2, image.height)
                }
            }
            var current by mutableIntStateOf(0)
            var closed = false
            val pictures = listOf("plate.png", "missing.png", "last.png").map {
                ArticleBlock("img", emptyList(), it, caption = it)
            }
            val scene = ImageComposeScene(width = 720, height = 640, density = Density(1f)) {
                MaterialTheme { ArticlePhoto(file, pictures, current, { current = it }, { closed = true }) }
            }
            try {
                with(ReaderControls(scene)) {
                    fun press(key: Key) {
                        scene.render().close()
                        assertTrue(scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown)), key.toString())
                    }
                    await("Image 1 of 3")
                    press(Key.Equals)
                    await("150%")
                    press(Key.Zero)
                    await("100%")
                    click("Browse images")
                    await("Images · 3")
                    click("Caption or image number")
                    assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("plate")))
                    await("Images · 1")
                    scene.sendKeyEvent(KeyEvent(Key.DirectionRight, KeyEventType.KeyDown))
                    scene.render().close()
                    assertEquals(0, current)
                    click("Close gallery")
                    await("Image 1 of 3")
                    press(Key.DirectionRight)
                    await("Image 2 of 3")
                    await("Image unavailable in this archive")
                    press(Key.MoveEnd)
                    await("Image 3 of 3")
                    press(Key.MoveHome)
                    await("Image 1 of 3")
                    press(Key.Escape)
                    assertTrue(closed)
                }
            } finally { scene.close() }
        } finally { file.delete() }
    }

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
