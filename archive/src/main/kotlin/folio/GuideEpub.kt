package folio

import java.io.OutputStream
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun String.guideXml() = buildString {
    for (c in this@guideXml) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '\uFFFF', '\uFFFE' -> append(' ')
        else -> append(if (c.isISOControl() && c !in "\r\n\t") ' ' else c)
    }
}

internal fun GuideBook.writeEpub(output: OutputStream) {
    val id = UUID.randomUUID()
    val modified = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    val heading = title.guideXml()
    ZipOutputStream(output.buffered()).use { zip ->
        fun entry(name: String, text: String) {
            val bytes = text.encodeToByteArray()
            val item = ZipEntry(name)
            if (name == "mimetype") {
                item.method = ZipEntry.STORED
                item.size = bytes.size.toLong()
                item.compressedSize = item.size
                item.crc = CRC32().apply { update(bytes) }.value
            }
            zip.putNextEntry(item)
            zip.write(bytes)
            zip.closeEntry()
        }
        entry("mimetype", "application/epub+zip")
        entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
        val toc = StringBuilder()
        val manifest = StringBuilder()
        val spine = StringBuilder()
        val root = """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="en">"""
        // Keep the spine and navigation XML small enough for the offline reader.
        // Buffer only a prefix to decide whether to group long notebooks.
        val remaining = chapters().iterator()
        val prefix = buildList {
            while (size <= 512 && remaining.hasNext()) add(remaining.next())
        }
        val batch = if (prefix.size > 512) 50 else 1
        var number = 0
        (prefix.asSequence() + remaining.asSequence()).chunked(batch).forEachIndexed { i, group ->
            val name = if (batch == 1) group.first().title else "Pages ${number + 1}–${number + group.size}"
            val label = name.guideXml()
            toc.append("""<li><a href="p$i.xhtml" dir="auto">$label</a></li>""")
            manifest.append("""<item id="p$i" href="p$i.xhtml" media-type="application/xhtml+xml"/>""")
            spine.append("""<itemref idref="p$i"/>""")
            entry("p$i.xhtml", buildString {
                append("""$root<head><title>$label</title><style>
body{margin:6%;line-height:1.6}h1{font-size:1.8em;line-height:1.2}p{white-space:pre-wrap}
section+section{margin-top:3em;page-break-before:always}
</style></head><body>""")
                for (chapter in group) {
                    number++
                    append("""<section><small dir="auto">${chapter.source.guideXml()}</small><h1 dir="auto">${chapter.title.guideXml()}</h1>""")
                    for (paragraph in chapter.paragraphs) append("""<p dir="auto">${paragraph.guideXml()}</p>""")
                    append("</section>")
                }
                append("""<footer><a href="contents.xhtml">Contents</a></footer></body></html>""")
            })
        }
        require(spine.isNotEmpty())
        entry("contents.xhtml", """$root<head><title>$heading</title></head><body>
<h1 dir="auto">$heading</h1><nav epub:type="toc"><h2>Contents</h2><ol>$toc</ol></nav></body></html>""")
        entry("book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="book">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="book">urn:uuid:$id</dc:identifier>
<dc:title>$heading</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">$modified</meta></metadata>
<manifest><item id="toc" href="contents.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifest</manifest>
<spine><itemref idref="toc"/>$spine</spine></package>""")
    }
}
