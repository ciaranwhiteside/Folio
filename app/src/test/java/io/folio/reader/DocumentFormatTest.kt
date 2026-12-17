package io.folio.reader

import java.io.File
import java.util.zip.*
import org.junit.Assert.*
import org.junit.Test

class DocumentFormatTest {
    @Test
    fun resolvesSpineOrderAndEscapedNames() {
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16, Charsets.UTF_16LE, Charsets.UTF_16BE))
            checkBook(charset)
    }

    private fun checkBook(charset: java.nio.charset.Charset) {
        val file = File.createTempFile("folio-book", ".epub")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, text: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.toByteArray(charset))
                    zip.closeEntry()
                }
                entry(
                    "META-INF/container.xml",
                    """<container><rootfile full-path="OPS/package.opf"/></container>""",
                )
                entry(
                    "OPS/package.opf",
                    """<package><manifest>
                    <item id="a" href="part%201.xhtml" media-type="application/xhtml+xml"/>
                    <item id="b" href="part2.xhtml" media-type="application/xhtml+xml"/>
                    <item id="n" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="x" href="https://example.org/x" media-type="text/html"/>
                    </manifest><spine><itemref idref="b"/><itemref idref="a"/><itemref idref="x"/></spine></package>""",
                )
                entry("OPS/nav.xhtml", """<nav><a href="part%201.xhtml#topic">Details</a></nav>""")
                entry("OPS/part 1.xhtml", "<p>Second 東京 🌙</p>")
                val declaration = if (charset == Charsets.UTF_16)
                    """<?xml version="1.0" encoding="UTF-16"?>""" else ""
                entry("OPS/part2.xhtml", declaration + "<p>First</p>")
            }
            EpubSource.open(file).use {
                assertEquals("OPS/part2.xhtml", it.canonical(""))
                assertEquals("OPS/part 1.xhtml" to "Details", it.chapters[1])
                assertEquals(2, it.chapters.size)
                val html = it.resource("OPS/part2.xhtml").second.decodeToString()
                assertTrue(html.endsWith("<p>First</p>"))
                if (charset == Charsets.UTF_16) assertTrue(html.contains("UTF-8"))
                assertEquals("Second 東京 🌙", it.chapterExcerpt("OPS/part 1.xhtml", "東京"))
                assertThrows(IllegalArgumentException::class.java) { it.resource("../missing") }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun readLimitRejectsOversizeResources() {
        assertEquals(8, ByteArray(8).inputStream().limitedBytes(8).size)
        assertThrows(IllegalArgumentException::class.java) {
            ByteArray(9).inputStream().limitedBytes(8)
        }
    }

    @Test
    fun scriptContentTypesRespectDeclaredTypes() {
        assertEquals(
            "application/javascript",
            interactiveMime("application/octet-stream", "assets/site.js?rev=1"),
        )
        assertEquals("image/png", interactiveMime("image/png", "assets/site.js"))
    }
}
