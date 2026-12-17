@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow

class NotebookSearchTest {
    @Test fun browsePastRankedResults() {
        val offsets = mutableListOf<Int>()
        var expandedCalls = 0
        val book = Book("zim-" + "a".repeat(32), "Atlas", "")
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(listOf(book))
            override fun read(key: String): String? = null
            override fun write(key: String, value: String) {}
            @androidx.compose.runtime.Composable
            override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
                androidx.compose.material3.Text("Reading ${page.title}")
            }
            override suspend fun cover(page: Page) = null
            override suspend fun searchInStages(book: Book, query: String,
                early: suspend (List<Page>) -> Unit) = List(3) { Page(book.id, "$it", "River $it") }
            override suspend fun searchArchive(book: Book, query: String,
                early: suspend (List<Page>) -> Unit) = List(961) {
                    Page(book.id, "$it", "River $it", matchText = if (it == 960) "river" else "")
                }.also { expandedCalls++ }
            override suspend fun fullTextPage(book: Book, query: String, offset: Int) =
                List(minOf(121, 1085 - offset)) {
                    Page(book.id, "${it+offset}", "Stream ${it+offset}", matchText = "river")
                }.also { offsets.add(offset) }
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 1100, density = Density(1f),
            coroutineContext = dispatcher) { Folio(platform, initial = Destination(search = true)) }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("River")))
                click("Sources · 2")
                click("3 results")
                click("Search deeper in this archive")
                click("Browse all full-text matches")
                for (i in 0..8) {
                    await("Stream ${120*i}")
                    if (i < 8) click("Next")
                }
                val list = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                    .first { it.config.contains(SemanticsActions.ScrollToIndex) }
                val scroll = list.config[SemanticsActions.ScrollToIndex].action!!
                assertTrue(scroll(38))
                val y = await("Stream 1000").boundsInRoot.top
                click("Stream 1000")
                await("Reading Stream 1000")
                click("Back")
                assertEquals(y, await("Stream 1000").boundsInRoot.top, 1f)
                assertEquals((0..8).map { it * 120 }, offsets)
                val restored = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                    .first { it.config.contains(SemanticsActions.ScrollToIndex) }
                assertTrue(restored.config[SemanticsActions.ScrollToIndex].action!!(0))
                click("Previous")
                await("Stream 840")
                click("Back to ranked results")
                await("River 0")
                assertEquals(1, expandedCalls)
                assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("Water")))
                await("Search deeper in this archive")
                assertEquals(1, expandedCalls)
            }
        } finally { scene.close() }
    }

    @Test fun expandedPreviewFollowsArticleWhenLateExactMatchArrives() {
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val book = Book("zim-test", "Atlas", "")
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(listOf(book))
            override fun read(key: String): String? = null
            override suspend fun excerpt(page: Page) = "Preview for ${page.path}"
            override suspend fun cover(page: Page) = null
            override suspend fun searchInStages(book: Book, query: String,
                early: suspend (List<Page>) -> Unit): List<Page> {
                early(listOf(Page(book.id, "a", "River banks"), Page(book.id, "b", "River deltas")))
                release.await()
                return listOf(Page(book.id, "c", "River"))
            }
        }
        val scene = ImageComposeScene(width = 410, height = 1100, density = Density(1f)) {
            Folio(platform, initial = Destination(search = true))
        }
        try {
            with(ReaderControls(scene)) {
                assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("River")))
                click("Preview River deltas")
                await("Preview for b")
                release.complete(Unit)
                await("Preview for c")
                await("Preview for b")
                click("Hide preview")
                await("Preview River deltas")
            }
        } finally { release.cancel(); scene.close() }
    }

    @Test fun changeQueryInLargeLibrary() = exerciseSearch(820)
    @Test fun editNoteAtPhoneWidth() = exerciseSearch(360)

    private fun exerciseSearch(width: Int) {
        val saved = List(20_000) { Page("atlas", "$it", "Entry $it") } +
            listOf(Page("atlas", "a", "River"), Page("atlas", "b", "Lake"))
        val notes = listOf(saved[110].copy(title = "A river near home"), saved[150].copy(title = "A mountain lake"))
        val prefs = mutableMapOf("saved" to saved.encode(), "notes" to notes.encode())
        val book = Book("atlas", "River and lake atlas", "", listOf(Page("atlas", "index", "Contents")))
        var attempts = 0
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(listOf(book))
            override fun commitNotebook(snapshot: NotebookSnapshot) {
                check(snapshot.entries.keys == setOf("notes"))
                if (attempts++ in setOf(0, 2, 4)) throw java.io.IOException("disk full")
                prefs.putAll(snapshot.entries)
            }
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
        }
        val scene = ImageComposeScene(width = width, height = 940, density = Density(1f)) {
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
                click("A mountain lake")
                await("Save note")
                val field = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                    .single { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "A mountain lake" }
                assertTrue(field.config[SemanticsActions.SetText].action!!(AnnotatedString("A glacial lake")))
                click("Save note")
                await("Couldn’t save. Check available storage and try again.")
                assertEquals(notes.encode(), prefs["notes"])
                click("Save note")
                await("A glacial lake")
                assertEquals(saved.encode(), prefs["saved"])
                val changed = prefs.getValue("notes").decode(emptyList()).single { it.path == "150" }
                assertEquals("A glacial lake", changed.title)
                click("Add note for Lake")
                await("Save note")
                click("Cancel")
                await("A glacial lake")
                enter("Entry 150")
                click("Edit note for Entry 150")
                await("Save note")
                click("Cancel")
                enter("lake")
                await("A glacial lake")
                click("More from your notebook")
                await("Entry 0")
                click("A glacial lake")
                click("Delete note")
                await("Couldn’t delete. Your saved note is unchanged.")
                assertEquals(changed, prefs.getValue("notes").decode(emptyList()).single { it.path == "150" })
                click("Delete note")
                await("Undo")
                assertEquals(listOf(notes.first()), prefs.getValue("notes").decode(emptyList()))
                click("Undo")
                await("Couldn’t save. Check available storage and try again.")
                click("Save note")
                await("A glacial lake")
                assertEquals(changed, prefs.getValue("notes").decode(emptyList()).single { it.path == "150" })
                assertEquals(saved.encode(), prefs["saved"])
                click("A glacial lake")
                click("Delete note")
                click("Undo")
                await("A glacial lake")
                assertEquals(saved.encode(), prefs["saved"])
            }
        } finally {
            scene.close()
        }
    }
}
