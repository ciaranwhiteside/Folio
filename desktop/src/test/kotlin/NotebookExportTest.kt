@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow

class NotebookExportTest {
    @Test fun exportOnlyFilteredPages() {
        val pages = List(20_000) { Page("archive", "private/$it", "Article $it") }
        val notes = pages.filterIndexed { i, _ -> i % 100 == 0 }.map { it.copy(title = "#sky confidential") }
        val prefs = mutableMapOf("saved" to pages.encode(), "notes" to notes.encode())
        var expected = NotebookFormat.BibTeX
        var output = ""
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
            @Composable
            override fun rememberNotebookSaver(format: NotebookFormat): (NotebookWriter) -> Unit = { write ->
                assertEquals(expected, format)
                output = buildString { write(this) }
            }
        }
        val scene = ImageComposeScene(width = 820, height = 940, density = Density(1f)) {
            Folio(platform, initial = Destination(tab = 2))
        }
        try {
            with(ReaderControls(scene)) {
                await("20000 saved pages")
                click("#sky")
                await("200 saved pages")
                click("Export")
                click("References (BibTeX)")
                click("Choose file")
                scene.render().close()
            }
            assertEquals(200, output.lineSequence().count { it.startsWith("@misc") })
            assertContains(output, "{{Article 19900}}")
            assertFalse("private/" in output || "confidential" in output || "#sky" in output)
            expected = NotebookFormat.Guide
            with(ReaderControls(scene)) {
                click("Export")
                click("Reading guide (HTML)")
                await("Include private notes and tags")
                click("Review guide")
                await("200 of 200 selected")
                click("Clear all")
                await("0 of 200 selected")
                click("Select all")
                await("200 of 200 selected")
                click("Include page 1 in guide")
                await("199 of 200 selected")
                click("Back")
                await("Include private notes and tags")
                click("Review guide")
                await("199 of 200 selected")
                click("Choose file")
                scene.render().close()
            }
            val guide = org.jsoup.Jsoup.parse(output)
            assertFalse("Article 0" in output)
            assertEquals(199, guide.select("article").size)
            assertEquals(199, guide.select("nav a").size)
            assertEquals("Article 19900", guide.select("article h2").last()!!.text())
            assertFalse("private/" in output || "confidential" in output || "#sky" in output)
            assertTrue(guide.select("script, img, link, iframe, form").isEmpty())
        } finally {
            scene.close()
        }
    }
}
