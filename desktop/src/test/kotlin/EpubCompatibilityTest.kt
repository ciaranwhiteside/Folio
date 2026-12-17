import io.folio.reader.EpubSource
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class EpubCompatibilityTest {
    private fun fixture(nav: String?, check: (EpubSource) -> Unit) {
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
                    <p:itemref idref="b"/><p:itemref idref="second"/></p:spine></p:package>""")
                put("My Book/text/Ice & sea.xhtml", "<p>Readable fallback</p>")
                put("My Book/text/end.xhtml", "<p>Last chapter</p>")
                put("My Book/old.ncx", """<ncx><navMap>
                    <navPoint><navLabel><text>First</text></navLabel><content src="cover.svg"/></navPoint>
                    <navPoint><navLabel><text>Last</text></navLabel><content src="text/end.xhtml#end"/></navPoint>
                    </navMap></ncx>""")
                if (nav != null) put("My Book/nav.xhtml", nav)
            }
            EpubSource.open(file).use(check)
        } finally { file.delete() }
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
