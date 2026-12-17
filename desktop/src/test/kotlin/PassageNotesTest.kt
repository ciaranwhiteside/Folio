@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow

class PassageNotesTest {
    @Test fun previewReadingStyleBeforeCommitting() {
        val page = Page("fixture", "A/sky", "Sky")
        val passage = "A passage from the current article."
        val prefs = mutableMapOf<String, String>()
        val fake = object : Platform by Desktop {
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
            override val archives = MutableStateFlow(listOf(Book("fixture", "Field guide", "")))
            @Composable override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
                ReportDocumentText(page, page.path, page.title) { passage }
                Text("Zoom $zoom")
            }
        }
        val scene = ImageComposeScene(width = 460, height = 1320, density = Density(1f)) {
            Folio(fake, initial = Destination(page = page))
        }
        try {
            with(ReaderControls(scene)) {
                fun choose(label: String) {
                    val node = generateSequence(await(label)) { it.parent }
                        .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) }
                    assertTrue(node.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!())
                }
                click("Reading preferences")
                await(passage)
                choose("Sepia")
                choose("Large print")
                await("130%")
                choose("Cancel")
                await("Zoom 100")
                assertNull(prefs["design"])
                click("Reading preferences")
                await("100%")
                choose("Sepia")
                choose("Large print")
                await("130%")
                choose("Done")
                await("Zoom 130")
                assertEquals(ReadingDesign(Paper.Warm, 2, 0), ReadingDesign.read(prefs["design"]))
                assertEquals("false", prefs["serif"])
            }
        } finally { scene.close() }
    }

    @Test fun reviewDiscardAndSaveWithExistingNote() = reviewPassage(true)
    @Test fun saveFirstNoteAndBookmarkTogether() = reviewPassage(false)

    private fun reviewPassage(existing: Boolean) {
        val page = Page("fixture", "A/sky", "Sky")
        val original = if (existing) "Observations #night" else ""
        val excerpt = "The northern lights appear across the night sky when charged particles reach the atmosphere."
        val body = readingBlocks(page.path, "<p>$excerpt</p>".encodeToByteArray())
        val prefs = mutableMapOf(
            "saved" to if (existing) listOf(page).encode() else "",
            "notes" to if (existing) listOf(page.copy(title = original)).encode() else "",
        )
        val fake = object : Platform by Desktop {
            override fun commitNotebook(snapshot: NotebookSnapshot) {
                if (!existing) check(snapshot.entries.keys == setOf("saved", "notes", "saved-sources"))
                prefs.putAll(snapshot.entries)
            }
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
            override val archives = MutableStateFlow(listOf(Book("fixture", "Field guide", "")))
            @Composable override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
                var show by remember { mutableStateOf(false) }
                TextButton({ show = true }) { Text("Read passages") }
                if (show) PassageDialog({ body }, { show = false }) { error("Wrong action") }
            }
        }
        val scene = ImageComposeScene(width = 700, height = 800, density = Density(1f)) {
            Folio(fake, initial = Destination(page = page))
        }
        val expected = if (existing) "$original\n\n“$excerpt”" else "“$excerpt”"
        fun stored() = prefs.getValue("notes").decode(emptyList()).singleOrNull()?.title.orEmpty()
        try {
            with(ReaderControls(scene)) {
                repeat(2) { i ->
                    click("Read passages")
                    click("Add to note")
                    val input = await("input")
                    assertEquals(expected, input.config[SemanticsProperties.EditableText].text)
                    assertEquals(original, stored())
                    if (i == 0) {
                        val replace = input.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!
                        assertTrue(replace(androidx.compose.ui.text.AnnotatedString("b".repeat(50000))))
                        await("Text too long. Your draft is unchanged.")
                        val kept = await("input")
                        assertEquals(expected, kept.config[SemanticsProperties.EditableText].text)
                        assertTrue(replace(androidx.compose.ui.text.AnnotatedString("a".repeat(4005))))
                        await("Remove 5 characters to save")
                        click("Save note")
                        assertEquals(original, stored())
                        click("Cancel")
                        click("Discard")
                        assertEquals(original, stored())
                    } else click("Save note")
                }
                // The reader remains behind the modal until the durable write finishes.
                val deadline = System.nanoTime() + 5_000_000_000L
                do {
                    scene.render().close()
                    check(System.nanoTime() < deadline) { "Note editor did not close after saving" }
                    Thread.sleep(10)
                } while (scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                        .any { "Private note" in labels(it) || "Saving…" in labels(it) || "Save note" in labels(it) })
                click("Read passages")
                await("View in note")
                assertEquals(expected, stored())
                assertEquals("Field guide", prefs.getValue("saved-sources").decode(emptyList()).single().title)
                assertEquals(listOf(page), prefs.getValue("saved").decode(emptyList()))
            }
        } finally {
            scene.close()
        }
    }
}
