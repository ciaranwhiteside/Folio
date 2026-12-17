@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import io.folio.reader.EpubSource
import io.folio.reader.IncompleteEpubSearch
import io.folio.reader.searchChapters
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import folio.Page
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class EpubCompatibilityTest {
    @Test fun coversAndHeadingFallback() {
        for (modern in listOf(false, true)) {
            val file = File.createTempFile("folio-art", ".epub")
            try {
                ZipOutputStream(file.outputStream()).use { zip ->
                    fun put(path: String, content: String) {
                        zip.putNextEntry(ZipEntry(path))
                        zip.write(content.encodeToByteArray())
                        zip.closeEntry()
                    }
                    put("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                    val meta = if (modern) "" else """<meta name="cover" content="art"/>"""
                    val props = if (modern) """properties="cover-image"""" else ""
                    put("book.opf", """<package><metadata><title>Ocean</title>$meta</metadata>
                        <manifest><item id="art" href="cover%20art.png" media-type="image/png" $props/>
                        <item id="text" href="a.xhtml" media-type="application/xhtml+xml"/>
                        <item id="notes" href="notes.xhtml" media-type="application/xhtml+xml"/>
                        <item id="last" href="b.xhtml" media-type="application/xhtml+xml"/></manifest>
                        <spine><itemref idref="text"/><itemref idref="last"/></spine></package>""")
                    put("a.xhtml", """<title>Ocean</title><h1>Ice &amp; snow</h1>
                        <p><a href="notes.xhtml#n1" epub:type="noteref">Source note</a></p><p><a href="b.xhtml#next">Continue reading</a></p>""")
                    put("notes.xhtml", """<section id="history">History</section>
                        <aside epub:type="note endnote" id="n1">Source <i>one</i><a role="doc-backlink">Return</a></aside>
                        <li role="doc-footnote" id="n2">Source two</li>""")
                    put("b.xhtml", "<title>Currents</title><p>No heading</p>")
                    zip.putNextEntry(ZipEntry("cover art.png"))
                    javax.imageio.ImageIO.write(java.awt.image.BufferedImage(30, 50, 1), "png", zip)
                    zip.closeEntry()
                }
                EpubSource.open(file).use { epub ->
                    assertEquals("Source one", epub.reference("notes.xhtml", "n1"))
                    assertEquals("Source two", epub.reference("notes.xhtml", "n2"))
                    assertNull(epub.reference("notes.xhtml", "history"))
                    assertNull(epub.reference("notes.xhtml", "absent"))
                    assertNull(epub.reference("cover art.png", "n1"))
                    assertNull(epub.reference("../notes.xhtml", "n1"))
                    assertEquals("cover art.png", epub.coverPath)
                    val image = javax.imageio.ImageIO.read(epub.resource(epub.coverPath!!).second.inputStream())
                    assertEquals(50, image.height)
                    assertEquals(listOf("Ice & snow", "Currents"), epub.chapters.map { it.second })
                }
                if (modern) {
                    var navigation: Page? = null
                    val dispatcher = FrameDispatcher()
                    val scene = ImageComposeScene(width = 480, height = 800, density = Density(1f), coroutineContext = dispatcher) {
                        MaterialTheme {
                            CompositionLocalProvider(LocalDesktopTracking provides false) {
                                DocumentView(file, Page("doc-epub", "a.xhtml", "Ocean"), 100) { navigation = it }
                            }
                        }
                    }
                    try {
                        with(ReaderControls(scene, dispatcher::drain)) {
                            val before = await("Source note").boundsInRoot
                            click("Source note")
                            await("Source one")
                            click("Back to reading")
                            assertEquals(before, await("Source note").boundsInRoot)
                            assertNull(navigation)
                            click("Continue reading")
                            repeat(100) {
                                if (navigation == null) {
                                    dispatcher.drain()
                                    scene.render().close()
                                    Thread.sleep(10)
                                }
                            }
                            assertEquals("b.xhtml", navigation?.path)
                            assertEquals("next", navigation?.anchor)
                        }
                    } finally { scene.close() }
                }
                EpubSource.open(file, probeHeadings = false).use {
                    assertEquals("Chapter 1", it.chapters.first().second)
                }
            } finally { file.delete() }
        }
    }

    private fun fixture(nav: String?, primary: String? = null, last: String = "<p>Last chapter</p>", check: (EpubSource) -> Unit) {
        val file = File.createTempFile("folio-nav", ".epub")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun put(name: String, text: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.encodeToByteArray())
                    zip.closeEntry()
                }
                put("META-INF/container.xml", """<c:container xmlns:c="urn:container"><c:rootfiles>
                    <c:rootfile full-path="missing.opf"/><c:rootfile full-path="My%20Book/book.opf"/>
                    </c:rootfiles></c:container>""")
                put("My Book/book.opf", """<p:package xmlns:p="urn:opf" xmlns:d="http://purl.org/dc/elements/1.1/">
                    <p:metadata><d:title>Research &amp; 海</d:title></p:metadata>
                    <p:manifest>
                    <p:item id="photo" href="cover.svg" media-type="image/svg+xml" fallback="missing"/>
                    <p:item id="missing" href="missing.xhtml" media-type="application/xhtml+xml" fallback="page"/>
                    <p:item id="page" href="text/Ice%20%26%20sea.xhtml" media-type="application/xhtml+xml"/>
                    <p:item id="second" href="text/end.xhtml" media-type="application/xhtml+xml"/>
                    <p:item id="a" href="a" fallback="b"/><p:item id="b" href="b" fallback="a"/>
                    <p:item id="nav" properties="nav" href="nav.xhtml" media-type="application/xhtml+xml"/>
                    <p:item id="legacy" href="old.ncx" media-type="application/x-dtbncx+xml"/>
                    </p:manifest><p:spine toc="legacy">
                    <p:itemref idref="a"/><p:itemref idref="photo"/><p:itemref idref="page"/>
                    <p:itemref idref="a"/><p:itemref idref="extra" linear="no"/><p:itemref idref="b"/><p:itemref idref="second"/></p:spine></p:package>""")
                put("My Book/text/Ice & sea.xhtml", "<p>Readable fallback</p>")
                if (primary != null) put("My Book/missing.xhtml", primary)
                put("My Book/text/end.xhtml", last)
                put("My Book/old.ncx", """<ncx><navMap>
                    <navPoint><navLabel><text>First</text></navLabel><content src="cover.svg"/></navPoint>
                    <navPoint><navLabel><text>Last</text></navLabel><content src="text/end.xhtml#end"/></navPoint>
                    </navMap></ncx>""")
                if (nav != null) put("My Book/nav.xhtml", nav)
            }
            EpubSource.open(file).use(check)
        } finally { file.delete() }
    }

    @Test fun emptyAndOversizedHtmlUseReadableFallbackWithoutDuplicatingChapters() {
        for (primary in listOf("", "x".repeat(6_000_001))) {
            fixture(null, primary) { epub ->
                val first = "My Book/text/Ice & sea.xhtml"
                assertEquals(listOf("First", "Last"), epub.chapters.map { it.second })
                assertEquals(first, epub.canonical(""))
                assertEquals(0, epub.contents.resume("My Book/missing.xhtml", "My Book/text/end.xhtml"))
                assertEquals(0, epub.contents.resume("", "My Book/cover.svg", 1))
                assertEquals(1, epub.contents.resume("", "My Book/text/end.xhtml", 0))
                assertEquals(1, epub.contents.resume("", "", 500))
                assertEquals(-1, epub.contents.indexOf("unknown"))
                assertEquals(first, epub.canonical("My Book/missing.xhtml"))
                assertContains(epub.resource("My Book/missing.xhtml").second.decodeToString(), "Readable fallback")
            }
        }
        fixture(null, "<p>Preferred</p>") { epub ->
            assertEquals("My Book/missing.xhtml", epub.canonical(""))
        }
    }

    @Test fun emptyChapterWithoutSubstituteKeepsItsPositionAndReportsIncompleteSearch() =
        fixture(null, last = "") { epub ->
            assertEquals(listOf("First", "Last"), epub.chapters.map { it.second })
            runBlocking {
                val hits = mutableListOf<Page>()
                val error = assertFailsWith<IncompleteEpubSearch> {
                    epub.searchChapters("book", "Readable", { hits.addAll(it) })
                }
                assertEquals(3, error.unavailable)
                assertEquals("First", hits.single().title)
            }
        }

    @Test fun missingSpineEntriesPreserveMatchesAndFlagIncompleteSearch() = fixture(null) { epub ->
        assertEquals(2, epub.unavailableChapters)
        runBlocking {
            for (term in listOf("chapter", "absent")) {
                val hits = mutableListOf<Page>()
                val error = assertFailsWith<IncompleteEpubSearch> {
                    epub.searchChapters("book", term, { hits.addAll(it) })
                }
                assertEquals(2, error.unavailable)
                assertEquals(if (term == "chapter") listOf("Last") else emptyList(), hits.map { it.title })
            }
        }
    }

    @Test fun fallbackChainsAndMissingNavigation() = fixture(null) { epub ->
        assertEquals("Research & 海", epub.title)
        assertEquals(listOf("First", "Last"), epub.chapters.map { it.second })
        assertEquals("My Book/text/Ice & sea.xhtml", epub.canonical(""))
        assertContains(epub.resource(epub.canonical("")).second.decodeToString(), "Readable fallback")
        assertFails { epub.canonical("../book.opf") }
    }

    @Test fun contentsBeforePageNumbersAndLegacyLabels() = fixture("""
        <html xmlns:epub="http://www.idpf.org/2007/ops"><body>
        <nav epub:type="page-list"><a href="cover.svg">1</a></nav>
        <nav epub:type="toc"><a href="cover.svg#top">Opening</a></nav>
        </body></html>""") { epub ->
        assertEquals(listOf("Opening", "Last"), epub.chapters.map { it.second })
    }
}
