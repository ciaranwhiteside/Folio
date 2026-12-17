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
    @Test fun reviewDiscardAndSaveWithExistingNote() {
        val page = Page("fixture", "A/sky", "Sky")
        val original = "Observations #night"
        val excerpt = "The northern lights appear across the night sky when charged particles reach the atmosphere."
        val body = readingBlocks(page.path, "<p>$excerpt</p>".encodeToByteArray())
        val prefs = mutableMapOf(
            "saved" to listOf(page).encode(),
            "notes" to listOf(page.copy(title = original)).encode(),
        )
        val fake = object : Platform by Desktop {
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
        val expected = "$original\n\n“$excerpt”"
        fun stored() = prefs.getValue("notes").decode(emptyList()).single().title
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
                click("Read passages")
                await("View in note")
                assertEquals(expected, stored())
                assertEquals(listOf(page), prefs.getValue("saved").decode(emptyList()))
            }
        } finally {
            scene.close()
        }
    }
}
