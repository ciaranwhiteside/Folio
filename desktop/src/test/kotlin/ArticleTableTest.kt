@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import kotlin.test.*

class ArticleTableTest {
    private fun parse(html: String) = readingBlocks("A/Coast", html.encodeToByteArray())

    private val sample =
        """<table id="ports"><caption>Ports of call</caption><thead><tr><th>Port</th><th>Country</th><th>Arrival</th><th>Departure</th></tr></thead>
<tr><td rowspan="2"><a href="Dublin">Dublin</a></td><td>Ireland</td><td>08:30</td><td>10:30</td></tr>
<tr id="last"><td colspan="3">Weather delay</td></tr></table>"""

    @Test
    fun structure() {
        val items = parse(sample)
        assertEquals("ports", items.first().anchor)
        assertEquals("last", items.last().anchor)
        assertEquals(4, items.last().row!!.columns)
        assertEquals(1, items.last().row!!.cells.single().column)
        assertEquals(3, items.last().row!!.cells.single().width)
        assertTrue(items[1].row!!.cells.all { it.header })
        assertEquals("A/Dublin", items[2].spans.first().link)
        assertTrue(items[2].text.contains("Ireland"))
        assertTrue(
            parse("<table><tr><td><img src='map.jpg'></td><td>Map</td></tr></table>").any {
                it.image == "A/map.jpg"
            }
        )
        assertEquals(
            listOf("4.  Mix", "8.  Rest", "9.  Bake"),
            parse("<ol start=4><li>Mix<li value=8>Rest<li>Bake</ol>").map { it.text },
        )
    }

    @Test fun keepLabelsVisibleWhileValuesScroll() {
        val html = """<table><tr><th>Port</th><th>Arrival</th><th>Departure</th></tr>
            <tr><td>Dublin</td><td>10:00</td><td>11:00<a href="#cite_note-1">[1]</a></td></tr></table>
            <li id="cite_note-1">Tide forecast</li>"""
        val rows = parse(html).mapNotNull { it.row }
        assertTrue(rows.all { it.pinFirst })
        assertFalse(parse(sample).any { it.row?.pinFirst == true })
        assertEquals("Tide forecast", rows.last().cells.last().spans.last().reference)
        val scroll = ScrollState(0)
        val scene = ImageComposeScene(width = 340, height = 260, density = Density(1f)) {
            Column {
                for (row in rows) ArticleTableRow(row, scroll, 100) {
                    AnnotatedString(it.joinToString("") { s -> s.text })
                }
            }
        }
        try {
            with(ReaderControls(scene)) {
                val before = await("Dublin").boundsInRoot
                scroll.dispatchRawDelta(scroll.maxValue.toFloat())
                assertEquals(140, scroll.value)
                assertEquals(before, await("Dublin").boundsInRoot)
                assertTrue(await("11:00[1]").boundsInRoot.left >= before.right)
            }
        } finally { scene.close() }
    }

    @Test
    fun render() {
        val rows = parse(sample).mapNotNull { it.row }
        val scroll = ScrollState(0)
        val scene =
            ImageComposeScene(width = 490, height = 260, density = Density(1f)) {
                Column {
                    for (row in rows) ArticleTableRow(row, scroll, 100) {
                        AnnotatedString(it.joinToString("") { s -> s.text })
                    }
                }
            }
        try {
            scene.render().use { File("build/table.png").writeBytes(it.encodeToData()!!.bytes) }
            assertEquals(150, scroll.maxValue)
            scroll.dispatchRawDelta(150f)
            scene.render().use { File("build/table-end.png").writeBytes(it.encodeToData()!!.bytes) }
            assertEquals(150, scroll.value)
        } finally {
            scene.close()
        }
    }
}
