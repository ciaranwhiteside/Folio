@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow

class NotebookSearchTest {
    @Test fun changeQueryInLargeLibrary() {
        val saved = List(20_000) { Page("atlas", "$it", "Entry $it") } +
            listOf(Page("atlas", "a", "River"), Page("atlas", "b", "Lake"))
        val notes = listOf(saved[110].copy(title = "A river near home"), saved[150].copy(title = "A mountain lake"))
        val prefs = mutableMapOf("saved" to saved.encode(), "notes" to notes.encode())
        val book = Book("atlas", "River and lake atlas", "", listOf(Page("atlas", "index", "Contents")))
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(listOf(book))
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
        }
        val scene = ImageComposeScene(width = 820, height = 940, density = Density(1f)) {
            Folio(platform, initial = Destination(search = true))
        }
        try {
            with(ReaderControls(scene)) {
                fun enter(term: String) {
                    assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString(term)))
                }
                enter("river")
                await("From your notebook · 20002")
                await("A river near home")
                await("River")
                enter("lake")
                await("A mountain lake")
                await("Lake")
                click("More from your notebook")
                await("Entry 0")
            }
        } finally {
            scene.close()
        }
    }
}
