@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class EpubInteractionTest {
    @Test fun embeddedAndStandalone() {
        val archive = File("../build/gutenberg17.zim")
        org.junit.Assume.assumeTrue(archive.isFile)
        val path = "Libahunt: Draama wiies vaatuses.44217.epub"
        val copy = runBlocking { extractDocument(archive, path, "epub") }
        try {
            read(copy, "")
            read(archive, path)
        } finally {
            copy.delete()
        }
    }

    private fun read(file: File, path: String) {
        var page by mutableStateOf(Page("fixture", path, "Libahunt"))
        val scene = ImageComposeScene(width = 760, height = 680, density = Density(1f)) {
            MaterialTheme {
                CompositionLocalProvider(LocalDesktopTracking provides false) {
                    Surface {
                        key(page) { DocumentView(file, page, 100) { page = it } }
                    }
                }
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Find in book")
                val field = await("input")
                assertTrue(field.config[SemanticsActions.SetText].action!!(AnnotatedString("Kitzberg")))
                click("Libahunt.")
                await("Clear highlights")
                val heading = await("Libahunt., by A. Kitzberg", heading = true)
                val title = heading.config[SemanticsProperties.Text].single()
                assertTrue(title.spanStyles.any {
                    title.text.substring(it.start, it.end) == "Kitzberg" &&
                        it.item.background != androidx.compose.ui.graphics.Color.Unspecified
                }, "Missing highlight in ${title.spanStyles}")
                assertEquals("Kitzberg", page.findPassage)
                assertTrue(page.matchText.isEmpty())
                assertFalse(listOf(page).encode().contains("Kitzberg"))
                if (path.isNotEmpty()) assertTrue(page.path.startsWith("folio-epub:"))
                scene.render().use {
                    File("build/epub-find-${file.kind}.png").writeBytes(it.encodeToData()!!.bytes)
                }
                click("Next passage")
                await("2 / 4")
                click("Previous passage")
                await("1 / 4")
                click("Clear highlights")
                val cleared = await("Libahunt., by A. Kitzberg", heading = true)
                assertTrue(cleared.config[SemanticsProperties.Text].single().spanStyles.isEmpty())
                click("Find in book")
                assertEquals("Kitzberg", await("input").config[SemanticsProperties.EditableText].text)
                click("Libahunt.")
                await("Clear highlights")
            }
        } finally {
            scene.close()
        }
    }
}
