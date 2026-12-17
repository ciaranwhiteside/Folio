import folio.*
import io.folio.reader.*
import java.io.File
import java.nio.*
import java.util.zip.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import org.apache.pdfbox.pdmodel.*
import org.apache.pdfbox.pdmodel.font.*
import org.apache.pdfbox.pdmodel.encryption.*
import org.apache.pdfbox.Loader

class DocumentsTest {
    internal fun pdf(file: File, labels: List<String> = listOf("Beginning", "Aurora on the coast")) {
        PDDocument().use { pdf ->
            for (text in labels) {
                val p = PDPage()
                pdf.addPage(p)
                if (text.isEmpty()) continue
                PDPageContentStream(pdf, p).use { out ->
                    out.beginText()
                    out.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 18f)
                    out.newLineAtOffset(30f, 500f)
                    out.showText(text)
                    out.endText()
                }
            }
            pdf.save(file)
        }
    }

    @Test
    fun progressivePdfSearchPreservesOrderUnderBackpressure() = runBlocking {
        val file = File.createTempFile("stream", ".pdf")
        try {
            pdf(file, (1..120).map { "Aurora $it" })
            val book = describeFile(file)
            val batches = mutableListOf<List<Page>>()
            val tail = findDocument(file, book, "Aurora", {
                batches.add(it)
                if (batches.size == 1) delay(50)
            }, 113)
            assertEquals("1", batches.first().single().path)
            assertEquals((1..113).map { it.toString() }, (batches.flatten() + tail).map { it.path })
            val updates = searchProgressively(listOf(book), "Aurora", 120) { b, q, emit ->
                findDocument(file, b, q, emit)
            }.toList()
            assertTrue(updates.any { it.scanned == 0 && it.pages.isNotEmpty() })
            assertEquals(DOCUMENT_PREVIEW, updates.last().pages.size)
            assertEquals(0, updates.last().failures)
        } finally { file.delete() }
    }

    @Test
    fun restrictedPdfIsIncompleteWithoutDisclosingText() = runBlocking {
        val original = File.createTempFile("original", ".pdf")
        val file = File.createTempFile("restricted", ".pdf")
        try {
            pdf(original)
            Loader.loadPDF(original).use { doc ->
                val access = AccessPermission().apply { setCanExtractContent(false) }
                doc.protect(StandardProtectionPolicy("test-owner", "", access))
                doc.save(file)
            }
            val book = describeFile(file)
            val updates = searchProgressively(listOf(book), "Aurora", 120) { b, q, emit ->
                findDocument(file, b, q, emit)
            }.toList()
            assertTrue(updates.all { it.pages.isEmpty() })
            assertEquals(setOf(book.id), updates.last().incomplete)
        } finally {
            original.delete()
            file.delete()
        }
    }

    @Test
    fun pdfReadingAndSearchPreserveBlankPageNumbers() = runBlocking {
        val file = File.createTempFile("text-mode", ".pdf")
        try {
            pdf(file, listOf("", "Northern", "", "lights") + List(34) { "Aurora $it" })
            assertEquals("", pdfPageText(file, 0))
            assertEquals("Northern", pdfPageText(file, 1))
            assertFailsWith<IllegalArgumentException> { pdfPageText(file, 38) }
            val book = describeFile(file)
            assertTrue(findDocument(file, book, "Northern lights").isEmpty())
            assertEquals("Office floor", pdfExcerpt("Oﬃce\n  ﬂoor", "office floor"))
            assertEquals("Office floor", pdfExcerpt("Office floor", "oﬃce"))
            assertEquals("Aurora 21", documentExcerpt("Aurora\r\n  21", documentTerm("Aurora   21")))
            assertEquals("4", findDocument(file, book, "lights").single().path)
            val hits = findDocument(file, book, "aurora")
            assertEquals((5..34).map { it.toString() }, hits.map { it.path })
            assertEquals("Aurora 29", hits.last().matchText.trim())
            val expanded = findDocument(file, book, "aurora", maxHits = LIBRARY_LIMIT + 1)
            assertEquals((5..38).map { it.toString() }, expanded.map { it.path })
        } finally {
            file.delete()
        }
    }

    private fun zim(
        file: File,
        bytes: ByteArray,
        mime: String = "application/pdf",
        path: String = "Book.pdf",
        paths: List<String> = listOf(path),
        legacy: Boolean = false,
        compression: Int = 1,
    ) {
        val cluster = 128 + paths.size * 136
        val header = ByteBuffer.allocate(cluster).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(0x044d495a).putShort(6).putShort(if (legacy) 0 else 1)
        header.position(24)
        header.putInt(paths.size).putInt(1).putLong(104).putLong(-1).putLong(104L + paths.size * 8).putLong(80)
        val raw = ByteBuffer.allocate(8 + bytes.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(8).putInt(8 + bytes.size).put(bytes).array()
        val payload = when (compression) {
            4 -> java.io.ByteArrayOutputStream().apply {
                org.tukaani.xz.XZOutputStream(this, org.tukaani.xz.LZMA2Options(0)).use { it.write(raw) }
            }.toByteArray()
            5 -> com.github.luben.zstd.Zstd.compress(raw)
            else -> raw
        }
        if (legacy) header.putInt(64, paths.indexOfFirst { it.startsWith("A/") })
        header.putLong(72, cluster.toLong() + 1 + payload.size)
        header.position(80)
        header.put(mime.encodeToByteArray())
        header.putLong(104 + paths.size * 8, cluster.toLong())
        paths.forEachIndexed { i, name ->
            val offset = 128 + paths.size * 8 + i * 128
            header.putLong(104 + i * 8, offset.toLong())
            header.put(offset + 3, (if (legacy) name.first() else 'C').code.toByte())
            header.position(offset + 16)
            header.put((if (legacy) name.drop(2) else name).encodeToByteArray())
        }
        file.outputStream().use { out ->
            out.write(header.array())
            out.write(compression)
            out.write(payload)
            out.write(ByteArray(16))
        }
    }

    @Test
    fun xzLegacyClusterHonoursMemoryLimitAndKeepsArchiveOpen() {
        val file = File.createTempFile("folio-xz", ".zim")
        try {
            val payload = "<p>Older archive</p>".encodeToByteArray()
            zim(file, payload, "text/html", paths = listOf("A/Home"), legacy = true, compression = 4)
            LocalZim(file).use { archive ->
                assertEquals("Older archive", archive.article("").second)
                assertContentEquals(payload, archive.resource("A/Home").second)
                assertContentEquals(payload, archive.indexEntry(0)?.third)
            }
            // Change just the LZMA2 dictionary declaration and refresh the block header CRC.
            val data = file.readBytes()
            val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val block = buffer.getLong(buffer.getLong(48).toInt()).toInt() + 1 + 12
            assertEquals(0x21, data[block + 2].toInt())
            data[block + 4] = 32 // 256 MiB
            val length = data[block].toInt() * 4
            val crc = java.util.zip.CRC32().apply { update(data, block, length) }
            buffer.putInt(block + length, crc.value.toInt())
            file.writeBytes(data)
            LocalZim(file).use { archive ->
                assertFailsWith<org.tukaani.xz.MemoryLimitException> { archive.article("") }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun largeClusterIndexFallsBackToStreaming() {
        val file = File.createTempFile("folio-stream", ".zim")
        try {
            val content = ByteArray(2 * 1024 * 1024 + 1) { it.toByte() }
            zim(file, content, "text/html", compression = 5)
            LocalZim(file).use { archive ->
                repeat(2) { assertContentEquals(content, archive.indexEntry(0)?.third) }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun compressedLegacyMainPage() {
        val file = File.createTempFile("folio-legacy", ".zim")
        try {
            zim(file, "<p>Home</p>".encodeToByteArray(), "text/html",
                paths = listOf("-/style", "A/Home"), legacy = true, compression = 5)
            LocalZim(file).use { archive ->
                assertEquals("A/Home", archive.canonical(""))
                assertEquals("Home", archive.article("").second)
                val css = java.net.URI(archive.canonical("")).resolve("../-/style").path
                assertEquals("-/style", archive.canonical(css))
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun legacyArticleAndResourceNamespaces() {
        val file = File.createTempFile("folio-legacy", ".zim")
        val content = "<p>Ice</p>".encodeToByteArray()
        try {
            val paths = listOf("-/style", "A/Glacier", "I/Glacier", "J/slide", "M/Secret")
            zim(file, content, "text/html", paths = paths, legacy = true)
            LocalZim(file).use { archive ->
                val page = archive.search("glacier").single()
                assertEquals("A/Glacier", page.path)
                assertEquals("Ice", archive.article(page.path).second)
                assertEquals(page.path, archive.canonical("Glacier"))
                assertEquals(page.path, archive.indexEntry(1)?.first)
                assertNull(archive.indexEntry(2))
                assertEquals(page.path, archive.titles(0).second.single().first)
                assertEquals(page.path, archive.nearbyTitles("legacy", "glaceir").single().path)
                for (path in paths.take(4)) {
                    assertEquals(path, archive.canonical(path))
                    assertContentEquals(content, archive.resource(path).second)
                }
                assertFails { archive.resource("M/Secret") }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun mixedUnicodePathsUseArchiveByteOrder() {
        val file = File.createTempFile("folio-unicode", ".zim")
        val content = "<p>Unicode</p>".encodeToByteArray()
        val paths = listOf("A", "海", "Ａ", "🌊", "𠀀", "𠀁").sortedWith { a, b ->
            java.util.Arrays.compareUnsigned(a.encodeToByteArray(), b.encodeToByteArray())
        }
        try {
            zim(file, content, "text/html", paths = paths)
            LocalZim(file).use { archive ->
                for (path in paths) {
                    assertEquals(path, archive.search(path, 1).singleOrNull()?.path, path)
                    assertContentEquals(content, archive.resource(path).second)
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun unindexedMultiwordSearch() {
        val archive = File.createTempFile("folio-phrases", ".zim")
        try {
            for ((path, query) in listOf(
                "New_York_City" to "new  york city",
                "Isle of Man" to "ISLE_OF_MAN",
                "Grande_Barrière" to "grande barrie\u0300re",
                "São Paulo" to "são\u00a0paulo",
                "Climate_change" to "CLIMATE CHANGE",
                "eBay_US" to "eBay US",
            )) {
                zim(archive, "<p>Read</p>".encodeToByteArray(), "text/html", path)
                LocalZim(archive).use { source ->
                    assertEquals(path, source.search(query, 1).single().path)
                    assertTrue(source.search("  ").isEmpty())
                    assertTrue(source.search("not present").isEmpty())
                }
            }
        } finally {
            archive.delete()
        }
    }

    @Test
    fun nearbyTitleWindow() {
        val archive = File.createTempFile("folio-window", ".zim")
        try {
            zim(archive, "<p>Ice</p>".encodeToByteArray(), "text/html", "Glacier")
            LocalZim(archive).use { zim ->
                val p = zim.nearbyTitles("linked", "glaceir").single()
                assertEquals("linked", p.book)
                assertEquals("Glacier", p.title)
                assertEquals("Glacier", p.path)
            }
            zim(archive, byteArrayOf(1, 2), "image/png", "Glacier")
            LocalZim(archive).use { assertTrue(it.nearbyTitles("linked", "glaceir").isEmpty()) }
        } finally {
            archive.delete()
        }
    }

    @Test
    fun embeddedMedia() =
        runBlocking<Unit> {
            val archive = File.createTempFile("folio-media", ".zim")
            try {
                val clip = File("src/test/resources/fixture.webm")
                zim(archive, clip.readBytes(), "video/webm", "video.webm")
                val mime = LocalZim(archive).use { it.mime("video.webm") }
                val copy = extractDocument(archive, "video.webm", mediaExtensions.getValue(mime))
                try {
                    decoder(copy).use { g ->
                        g.start()
                        assertTrue(g.hasAudio() && g.hasVideo())
                        assertNotNull(g.grabImage())
                    }
                } finally {
                    copy.delete()
                }
            } finally {
                archive.delete()
            }
        }

    @Test
    fun pdfAndEmbedded() = runBlocking {
        val file = File.createTempFile("folio", ".pdf")
        val archive = File.createTempFile("folio", ".zim")
        try {
            pdf(file)
            val hit = findDocument(file, describeFile(file), "aurora").single()
            assertEquals("2", hit.path)
            assertEquals("Page 2", hit.title)
            assertTrue(hit.matchText.contains("Aurora on the coast"))
            assertEquals(2, renderPdf(file, 0, 768).first)
            zim(archive, file.readBytes())
            val copy = extractDocument(archive, "Book.pdf", "pdf")
            try {
                assertContentEquals(file.readBytes(), copy.readBytes())
                assertEquals("Aurora on the coast", pdfPageText(copy, 1))
                assertTrue(renderPdf(copy, 1, 800).second.width in 795..805)
            } finally {
                copy.delete()
            }
        } finally {
            file.delete()
            archive.delete()
        }
    }

    @Test
    fun chaptersAndText() {
        checkChapters(Charsets.UTF_8)
        checkChapters(Charsets.UTF_16)
    }

    private fun checkChapters(encoding: java.nio.charset.Charset) =
        runBlocking<Unit> {
            val file = File.createTempFile("folio", ".epub")
            try {
                ZipOutputStream(file.outputStream()).use { z ->
                    fun entry(name: String, text: String) {
                        z.putNextEntry(ZipEntry(name))
                        z.write(text.toByteArray(encoding))
                        z.closeEntry()
                    }
                    entry(
                        "META-INF/container.xml",
                        """<container><rootfile full-path="text/book.opf"/></container>""",
                    )
                    entry(
                        "text/book.opf",
                        """<package><metadata><dc:title>Atlas</dc:title></metadata><manifest><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/><item id="b" href="b.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="b"/><itemref idref="a"/></spine></package>""",
                    )
                    entry("text/b.xhtml", "<p>Introduction</p>")
                    entry("text/a.xhtml", "<p>Aurora o<em>ﬃ</em>ce co&shy;operate</p>")
                }
                val book = describeFile(file)
                assertEquals("Atlas", book.title)
                assertEquals("text/b.xhtml", file.source { it.canonical("") })
                val hit = findDocument(file, book, "aurora").single()
                assertEquals("text/a.xhtml", hit.path)
                assertEquals("aurora", hit.findPassage)
                assertTrue(hit.matchText.contains("Aurora"))
                val phrase = findDocument(file, book, "office cooperate").single()
                assertEquals("oﬃce cooperate", phrase.findPassage)
                assertEquals(phrase.path, findDocument(file, book, "co\u00adoperate").single().path)
                val range = DesktopPhrase("office cooperate").ranges(phrase.matchText).single()
                assertEquals(phrase.findPassage, phrase.matchText.substring(range))
                assertFails { file.source { it.resource("../private") } }
            } finally {
                file.delete()
            }
        }

    @Test
    fun unreadableChapterKeepsEarlyAndLateMatches() = runBlocking<Unit> {
        val file = File.createTempFile("partial-search", ".epub")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun write(path: String, text: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.encodeToByteArray())
                    zip.closeEntry()
                }
                write("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                val chapters = 1..1000
                val items = chapters.joinToString("") {
                    """<item id="c$it" href="$it.xhtml" media-type="application/xhtml+xml"/>"""
                }
                val spine = chapters.joinToString("") { """<itemref idref="c$it"/>""" }
                write("book.opf", "<package><manifest>$items</manifest><spine>$spine</spine></package>")
                for (i in chapters) {
                    if (i == 4) {
                        zip.putNextEntry(ZipEntry("4.xhtml"))
                        val chunk = ByteArray(65536)
                        repeat(92) { zip.write(chunk) }
                        zip.closeEntry()
                    } else write("$i.xhtml", "<p>Aurora $i</p>")
                }
            }
            val book = describeFile(file)
            val batches = searchProgressively(listOf(book), "Aurora", LIBRARY_LIMIT) { b, q, send ->
                findDocument(file, b, q, send, LIBRARY_LIMIT + 1)
            }.toList()
            assertEquals("1.xhtml", batches.first().pages.single().path)
            val final = batches.last()
            assertEquals(setOf(book.id), final.incomplete)
            assertEquals(1, final.failures)
            assertEquals(LIBRARY_LIMIT + 1, final.matchesByBook[book.id])
            assertTrue(final.more)
            assertEquals((1..LIBRARY_LIMIT + 1).filter { it != 4 }.map { "$it.xhtml" }, final.pages.map { it.path })
            assertEquals(final.pages.take(DOCUMENT_PREVIEW), findDocument(file, book, "Aurora"))
        } finally {
            file.delete()
        }
    }

    @Test fun embeddedLocationsSurviveNotebookExchange() {
        val entry = "A/books/夜: atlas.pdf"
        val pdf = DocumentRoute.prefix("pdf", entry) + "493"
        val epub = DocumentRoute.prefix("epub", "A/books/夜: atlas.epub") + "OPS/Chap:二.xhtml"
        val pages = listOf(Page(id, pdf, "Page 493"), Page(id, epub, "Second"))
        val exchange = NotebookExchange(mapOf(id to id))
        val restored = exchange.decode(exchange.encode(pages, pages)).notes
        assertEquals(pages, restored)
        assertEquals(DocumentRoute("pdf", entry, "493"), DocumentRoute.parse(restored[0].path))
        assertEquals("OPS/Chap:二.xhtml", DocumentRoute.parse(restored[1].path)?.location)
        assertNull(DocumentRoute.parse("folio-epub:***:text"))
        assertNull(DocumentRoute.parse(DocumentRoute.prefix("pdf", entry) + "0"))
    }

    private val id = "zim-123456789abcdef0123456789abcdef0"

    @Test
    fun identicalPathsInLinkedAndCopiedArchivesKeepBothNotes() {
        val linked = "link-$id"
        val both = NotebookExchange(mapOf(linked to id, "copy" to id))
        val pages = listOf(Page(linked, "Snow", "Snow"), Page("copy", "Snow", "Snow"))
        val notes = pages.map { it.copy(title = "Note for " + it.book) }
        val backup = both.encode(pages, notes)
        assertEquals(notes, both.decode(backup).notes)
        assertEquals(notes, NotebookExchange(emptyMap()).decode(backup).notes)
        val portable =
            NotebookExchange(emptyMap()).encode(listOf(Page(id, "Snow", "Snow")), emptyList())
        assertEquals(id, both.decode(portable).saved.single().book)
    }

    @Test
    fun migration() {
        val codec = NotebookExchange(mapOf("local" to id))
        val xml =
            """<bookmarks><bookmark><book><id>12345678-9abc-def0-1234-56789abcdef0</id><title>Atlas</title></book><title>Snow</title><url>https://kiwix.app/A/Snow%20and%20ice</url></bookmark></bookmarks>"""
        val imported = codec.decode(xml.encodeToByteArray())
        assertEquals(Page("local", "Snow and ice", "Snow"), imported.saved.single())
        assertEquals(
            1,
            codec.decode(xml.replace("kiwix.app", "elsewhere.net").encodeToByteArray()).skipped,
        )
        val offline = NotebookExchange(emptyMap()).decode(xml.encodeToByteArray())
        assertEquals(0, offline.skipped)
        assertEquals(id, offline.saved.single().book)
        assertEquals("Atlas", offline.sources[id])
        assertFails { codec.decode(("<!DOCTYPE bookmarks>" + xml).encodeToByteArray()) }
        val encoded =
            codec.encode(
                imported.saved,
                listOf(imported.saved.first().copy(title = "A note")),
                imported.sources,
            )
        val back = NotebookExchange(mapOf(id to id)).decode(encoded)
        assertEquals(id, back.saved.single().book)
        assertEquals("Atlas", back.sources[id])
        val offlineBackup = NotebookExchange(emptyMap()).decode(encoded)
        assertEquals(back, offlineBackup)
        val old = org.json.JSONObject(encoded.decodeToString()).apply { remove("sources") }
        assertEquals(
            back.copy(sources = emptyMap()),
            NotebookExchange(mapOf(id to id)).decode(old.toString().encodeToByteArray()),
        )
        assertEquals("A note", back.notes.single().title)
        assertFails { codec.decode(ByteArray(4000001)) }
    }
}
