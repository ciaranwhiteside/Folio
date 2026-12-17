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
        var output = ""
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
            @Composable
            override fun rememberNotebookSaver(format: NotebookFormat): (NotebookWriter) -> Unit = { write ->
                assertEquals(NotebookFormat.BibTeX, format)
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
        } finally {
            scene.close()
        }
    }
}
