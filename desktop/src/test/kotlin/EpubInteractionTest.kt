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
    @Test fun largeTextChapterNavigation() {
        val chapters = (1..30000).map { "$it.xhtml" to if (it == 19002) "Northern lights" else "Part $it" }
        var opened = -1
        val scene = ImageComposeScene(width = 380, height = 720, density = Density(1f, 1.7f)) {
            MaterialTheme { ChapterPicker(chapters, 20000, {}, { opened = it }, cover = {
                androidx.compose.ui.graphics.ImageBitmap(30, 50)
            }) }
        }
        try {
            with(ReaderControls(scene)) {
                await("Book cover")
                await("Chapter 20001 of 30000")
                fun filter(term: String) {
                    assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString(term)))
                }
                filter("lights NOR")
                await("1 match")
                await("19002   Northern lights")
                click("Go to 19002")
                assertEquals(19001, opened)
                filter("30000")
                await("30000   Part 30000")
                repeat(12) {
                    Thread.sleep(20)
                    scene.render().close()
                }
                scene.render().use {
                    File("build/chapter-picker.png").writeBytes(it.encodeToData()!!.bytes)
                }
                click("30000   Part 30000")
                assertEquals(29999, opened)
                filter("unknown")
                await("No matching chapters")
                click("Clear chapter filter")
                await("20001   Part 20001")
            }
        } finally {
            scene.close()
        }
    }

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
        var page by mutableStateOf(Page(if (path.isEmpty()) "doc-fixture" else "fixture", path, "Libahunt"))
        var bookmark: Page? = null
        val source = mutableStateOf<DocumentText?>(null)
        val scene = ImageComposeScene(width = 760, height = 680, density = Density(1f)) {
            MaterialTheme {
                CompositionLocalProvider(LocalDesktopTracking provides false, LocalDocumentText provides source, LocalDocumentLocation provides { bookmark = it }) {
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
                val active = requireNotNull(source.value)
                assertEquals("Libahunt.", active.label)
                assertContains(runBlocking { active.load() }, "August Kitzberg")
                assertEquals("Kitzberg", page.findPassage)
                assertTrue(page.matchText.isEmpty())
                assertFalse(listOf(page).encode().contains("Kitzberg"))
                if (path.isNotEmpty()) assertTrue(page.path.startsWith("folio-epub:"))
                assertEquals(page.path, bookmark?.path)
                assertEquals("", bookmark?.findPassage)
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
                page = listOf(requireNotNull(bookmark)).encode().decode(emptyList()).single()
                await("Libahunt., by A. Kitzberg", heading = true)
            }
        } finally {
            scene.close()
        }
    }
}
