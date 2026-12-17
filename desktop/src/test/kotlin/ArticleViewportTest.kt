@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.*

class ArticleViewportTest {
    @Test fun wikipediaMigratesAnOldOffsetWhileReading() {
        val file = File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        val page = LocalZim(file).use { it.search("Climate change").first() }
        val blocks = file.source { source ->
            val path = source.canonical(page.path)
            resolvedBlocks(path, source.resource(path).second, null) {
                val dest = source.canonical(it)
                dest to source.resource(dest).second
            }
        }
        val index = blocks.indices.filter { blocks[it].tag == "p" }.maxBy { blocks[it].text.length }
        val data = ConcurrentHashMap<String, String>()
        val store = PositionSessions(data::get) { key, value -> data[key] = value }
        val session = store.open(page.book)!!
        val key = articlePositionKey(page)
        session.save(key, "$index:160")
        fun open(width: Int, zoom: Int): String {
            val dispatcher = FrameDispatcher()
            val before = session.restore(key)
            val scene = ImageComposeScene(width = width, height = 520, density = Density(1f),
                coroutineContext = dispatcher) {
                CompositionLocalProvider(LocalDesktopPositions provides store) {
                    DesktopArticle(file, page, zoom, {})
                }
            }
            try {
                repeat(200) {
                    dispatcher.drain()
                    scene.render().close()
                    val value = session.restore(key)
                    if (value != null && value != before) return value
                    Thread.sleep(20)
                }
                error("Reader did not checkpoint $before")
            } finally { scene.close() }
        }
        val first = open(650, 100).split(':').map(String::toInt)
        assertEquals(index, first[0])
        assertTrue(first[2] in 1 until blocks[index].text.length)
        val next = open(380, 140).split(':').map(String::toInt)
        assertEquals(index, next[0])
        assertTrue(next[1] > first[1])
        assertEquals(first[2], next[2])
    }

    @Test fun keepsTheSamePassageAcrossResizeAndRestart() {
        val data = ConcurrentHashMap<String, String>()
        val session = PositionSessions(data::get) { key, value -> data[key] = value }.open()!!
        val paragraph = (1..300).joinToString(" ") { "Passage $it has distinct words." }
        val dispatcher = FrameDispatcher()
        var width by mutableStateOf(620)
        var size by mutableStateOf(18)
        lateinit var viewport: ArticleViewport
        lateinit var layout: TextLayoutResult
        fun scene(saved: String?) = ImageComposeScene(width = 760, height = 420, density = Density(1f),
            coroutineContext = dispatcher) {
            val state = rememberLazyListState(0, if (saved == null) 1800 else 0)
            val scope = rememberCoroutineScope()
            viewport = remember { ArticleViewport(state, saved, scope) }
            SaveArticlePosition(viewport, session, "page")
            Box {
                LazyColumn(Modifier.width(width.dp), state) {
                    item {
                        Text(paragraph, fontSize = size.sp, lineHeight = (size + 6).sp, onTextLayout = {
                            layout = it
                            viewport.layout(0, it, 0)
                        })
                    }
                }
            }
        }
        fun ImageComposeScene.frames() = repeat(8) {
            dispatcher.drain()
            render().close()
        }
        fun firstLine() = layout.getLineForVerticalPosition(viewport.state.firstVisibleItemScrollOffset.toFloat())
        fun assertPassage(character: Int) {
            assertEquals(layout.getLineForOffset(character), firstLine(), "Expected character $character on first line")
        }
        val reader = scene(null)
        val saved: String
        val character: Int
        try {
            reader.frames()
            val initial = layout.getLineStart(firstLine())
            assertTrue(initial > 500)
            // A window drag can deliver several layouts before the deferred scroll.
            for (next in listOf(525, 415, 370, 490)) {
                width = next
                reader.render().close()
                assertEquals(initial, viewport.position().substringAfterLast(':').toInt(),
                    "Saving during resize must preserve the original character")
            }
            width = 340
            size = 24
            reader.frames()
            assertEquals(340, layout.size.width)
            assertPassage(initial)
            character = initial
            repeat(60) {
                if (data["page"] == null) {
                    Thread.sleep(20)
                    reader.frames()
                }
            }
            saved = assertNotNull(data["page"], "No checkpoint while the reader was open")
            assertEquals(character, saved.substringAfterLast(':').toInt())
        } finally { reader.close() }
        width = 510
        size = 16
        val reopened = scene(saved)
        try {
            reopened.frames()
            assertPassage(character)
            width = 305
            reopened.render().close()
        } finally { reopened.close() }
        val interrupted = data.getValue("page")
        assertEquals(character, interrupted.substringAfterLast(':').toInt(),
            "Closing between layout and scroll must preserve the character")
        val finalReader = scene(interrupted)
        try {
            finalReader.frames()
            assertPassage(character)
            width = 490
            finalReader.render().close()
            val before = viewport.state.firstVisibleItemScrollOffset
            val consumed = viewport.state.dispatchRawDelta(-260f)
            assertEquals(-260f, consumed)
            finalReader.frames()
            assertEquals(before - 260, viewport.state.firstVisibleItemScrollOffset,
                "A queued resize must never undo a manual scroll")
            assertEquals(layout.getLineStart(firstLine()), viewport.position().substringAfterLast(':').toInt())
        } finally { finalReader.close() }
    }
}
