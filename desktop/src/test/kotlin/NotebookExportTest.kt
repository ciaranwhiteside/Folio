@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow

class NotebookExportTest {
    private fun fixture(file: java.io.File, name: String) {
        val folder = System.getProperty("folio.guideFixtures")?.let { java.io.File(it) } ?: return
        folder.mkdirs()
        file.copyTo(folder.resolve("$name.epub"), overwrite = true)
    }
    @Test fun largeGuideStaysReadable() {
        val file = java.io.File.createTempFile("folio-large", ".epub")
        try {
            GuideBook("Atlas") {
                (1..20000).asSequence().map { GuideChapter("Title $it", "Source", listOf("Quote $it")) }
            }.writeEpub(file.outputStream())
            fixture(file, "large")
            io.folio.reader.EpubSource.open(file).use { epub ->
                assertEquals(401, epub.chapters.size)
                assertEquals("Pages 19951–20000", epub.chapters.last().second)
                val last = epub.resource(epub.chapters.last().first).second.decodeToString()
                assertContains(last, "Title 20000")
                assertContains(last, "Quote 20000")
            }
        } finally { file.delete() }
    }

    @Test fun epubRoundTrip() {
        val title = "Oceans & 海 🌊"
        val label = "Ice <script>alert(1)</script>"
        val text = "“Frozen & blue”\n\nNotes <img src='x'>"
        val book = GuideBook(title) { sequenceOf(GuideChapter(label, "Atlas & World", listOf(text))) }
        val file = java.io.File.createTempFile("folio-guide", ".epub")
        try {
            book.writeEpub(file.outputStream())
            fixture(file, "unicode")
            java.util.zip.ZipFile(file).use { zip ->
                val first = zip.entries().nextElement()
                assertEquals("mimetype", first.name)
                assertEquals(java.util.zip.ZipEntry.STORED, first.method)
                assertEquals("application/epub+zip", zip.getInputStream(first).reader().readText())
                val parser = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = true
                }.newDocumentBuilder()
                for (entry in zip.entries().asSequence().drop(1)) {
                    val xml = zip.getInputStream(entry).use { parser.parse(it) }
                    assertEquals(0, xml.getElementsByTagName("script").length)
                    assertEquals(0, xml.getElementsByTagName("img").length)
                }
            }
            io.folio.reader.EpubSource.open(file).use { epub ->
                assertEquals(title, epub.title)
                assertEquals(label, epub.chapters.last().second)
                val body = epub.resource(epub.chapters.last().first).second.decodeToString()
                assertEquals(text, org.jsoup.Jsoup.parse(body).selectFirst("p")!!.wholeText())
            }
        } finally { file.delete() }
    }

    @Test fun exportOnlyFilteredPages() {
        val pages = List(20_000) { Page("archive", "private/$it", "Article $it") }
        val notes = pages.filterIndexed { i, _ -> i % 100 == 0 }.map { it.copy(title = "#sky confidential") }
        val prefs = mutableMapOf("saved" to pages.encode(), "notes" to notes.encode())
        var expected = NotebookFormat.BibTeX
        var output = ""
        var exported: GuideBook? = null
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
            @Composable
            override fun rememberEpubSaver(): (GuideBook) -> Unit = { exported = it }
            @Composable
            override fun rememberNotebookSaver(format: NotebookFormat): (NotebookWriter) -> Unit = { write ->
                assertEquals(expected, format)
                output = buildString { write(this) }
            }
        }
        val scene = ImageComposeScene(width = 820, height = 940, density = Density(1f)) {
            Folio(platform, initial = Destination(tab = 2))
        }
        try {
            with(ReaderControls(scene)) {
                await("20000 saved pages")
                click("#sky")
                await("200 saved pages")
                click("Export")
                click("References (BibTeX)")
                click("Review references")
                click("Choose file")
                scene.render().close()
            }
            assertEquals(200, output.lineSequence().count { it.startsWith("@misc") })
            assertContains(output, "{{Article 19900}}")
            assertFalse("private/" in output || "confidential" in output || "#sky" in output)
            val bibKeys = output.lineSequence().filter { it.startsWith("@misc") }
                .map { it.substringAfter('{').substringBefore(',') }.toList()
            expected = NotebookFormat.Csl
            with(ReaderControls(scene)) {
                click("Export")
                click("References (CSL JSON)")
                click("Review references")
                click("Include reference 1")
                await("199 of 200 selected")
                click("Back")
                click("References (RIS)")
                click("Review references")
                await("199 of 200 selected")
                click("Back")
                click("References (CSL JSON)")
                click("Review references")
                click("Choose file")
                scene.render().close()
            }
            val records = org.json.JSONArray(output)
            assertEquals(199, records.length())
            assertEquals(bibKeys.drop(1), List(199) { records.getJSONObject(it).getString("id") })
            assertEquals("Article 19900", records.getJSONObject(198).getString("title"))
            assertFalse("private/" in output || "confidential" in output || "#sky" in output)
            expected = NotebookFormat.Guide
            with(ReaderControls(scene)) {
                click("Export")
                click("Reading guide (HTML)")
                await("Include private notes and tags")
                click("Review guide")
                await("200 of 200 selected")
                click("Clear all")
                await("0 of 200 selected")
                click("Select all")
                await("200 of 200 selected")
                click("Include page 1 in guide")
                await("199 of 200 selected")
                click("Back")
                await("Include private notes and tags")
                click("Review guide")
                await("199 of 200 selected")
                click("Choose file")
                scene.render().close()
            }
            val guide = org.jsoup.Jsoup.parse(output)
            assertFalse("Article 0" in output)
            assertEquals(199, guide.select("article").size)
            assertEquals(199, guide.select("nav a").size)
            assertEquals("Article 19900", guide.select("article h2").last()!!.text())
            assertFalse("private/" in output || "confidential" in output || "#sky" in output)
            assertTrue(guide.select("script, img, link, iframe, form").isEmpty())
            with(ReaderControls(scene)) {
                click("Export")
                click("Reading guide (EPUB)")
                click("Review guide")
                await("200 of 200 selected")
                click("Include page 1 in guide")
                click("Choose file")
                scene.render().close()
            }
            val reviewed = requireNotNull(exported)
            val guideFile = java.io.File.createTempFile("folio-reviewed", ".epub")
            try {
                reviewed.writeEpub(guideFile.outputStream())
                java.util.zip.ZipFile(guideFile).use { zip ->
                    for (entry in zip.entries().asSequence()) {
                        val xml = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                        assertFalse("confidential" in xml || "#sky" in xml || "private/" in xml)
                    }
                }
                fixture(guideFile, "reviewed")
            } finally { guideFile.delete() }
            val chapters = reviewed.chapters().toList()
            assertEquals(199, chapters.size)
            assertEquals("Article 100", chapters.first().title)
            assertTrue(chapters.all { it.paragraphs.isEmpty() })
        } finally {
            scene.close()
        }
    }
}
