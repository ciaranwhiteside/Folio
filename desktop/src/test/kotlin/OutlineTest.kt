@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import kotlin.test.*

class OutlineTest {
    private val blocks =
        readingBlocks(
            "Index",
            """<h1>Climate</h1><p>Ice at sea</p><h2>Ice sheets</h2><p>Sea ice</p><h4>Flow</h4><h6>Ice cores</h6>"""
                .encodeToByteArray(),
        )

    @Test
    fun contentsAndPassages() {
        val headings = passageMatches(blocks, "", true)
        assertEquals(listOf(0, 2, 4, 5), headings)
        assertEquals(listOf(2, 5), passageMatches(blocks, "ice", true))
        assertEquals(listOf(1, 2, 3, 5), passageMatches(blocks, "ICE", false))
        assertEquals(emptyList(), passageMatches(blocks, "", false))
        assertEquals(1, headings.sectionAt(3))
        assertEquals(3, headings.sectionAt(5))
        assertEquals(-1, listOf(2, 3).sectionAt(1))
        val excerpt = passagePreview("a".repeat(90000) + "Ice" + "z".repeat(500), "ice")
        assertContains(excerpt, "Ice")
        assertTrue(excerpt.length <= 242)
    }

    @Test
    fun positionBelongsToTheArticle() {
        val page = Page("book", "A/Climate", "Climate")
        assertEquals(
            articlePositionKey(page),
            articlePositionKey(page.copy(title = "Read more", anchor = "ice")),
        )
        assertNotEquals(articlePositionKey(page), articlePositionKey(page.copy(book = "other")))
        assertEquals(15 to 0, restoreArticlePosition("15", 20))
        assertEquals(15 to 428, restoreArticlePosition("15:428", 20))
        assertEquals(0 to 0, restoreArticlePosition("20:10", 20))
        assertEquals(15 to 0, restoreArticlePosition("15:-4", 20))
    }

    @Test
    fun outlineLayout() {
        for (w in listOf(350, 760)) {
            val scene =
                ImageComposeScene(width = w, height = 240, density = Density(1f)) {
                    MaterialTheme {
                        Surface {
                            Column {
                                val state = rememberLazyListState()
                                DesktopOutline(blocks, state, "", {}) {
                                    TextButton({}) { Text("Browse") }
                                    TextButton({}) { Text("Interactive") }
                                }
                                LazyColumn(state = state) {
                                    items(blocks) { Text(it.text, Modifier.padding(12.dp)) }
                                }
                            }
                        }
                    }
                }
            try {
                scene.render().use {
                    File("build/outline-$w.png").writeBytes(it.encodeToData()!!.bytes)
                }
            } finally {
                scene.close()
            }
        }
    }
}
