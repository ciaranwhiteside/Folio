package io.folio.reader

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ReadingCopyTest {
    @Test fun freezeOnlySimpleDataTables() {
        val table = "<table><tr><th>City<th>Low<th>High<tr><td>Tokyo<td>18<td>23</table>"
        val html = table + table.replace("<table>", "<table class=infobox>") +
            table.replace("<td>Tokyo", "<td colspan=2>Tokyo") + table.replace("<th>", "<td>")
        val result = Jsoup.parse(readingCopy(html.encodeToByteArray(), photos = mutableListOf()).decodeToString())
        assertEquals(1, result.select("table.folio-data").size)
    }

    @Test fun longGalleryKeepsStableNumbersForRepeatedImages() {
        val images = (listOf(1, 1) + (2..520)).joinToString("") {
            """<img width="240" height="180" src="image$it.jpg" alt="Image $it">"""
        }
        val doc = Jsoup.parse(images)
        val photos = collectPhotos(doc, "chapter.xhtml")
        assertEquals(512, photos.size)
        assertEquals("image512.jpg", photos.last().path)
        val links = doc.select("a.folio-photo").eachAttr("href")
        assertEquals(513, links.size)
        assertEquals(links[0], links[1])
        assertTrue(links.last().endsWith("/511"))
    }

    @Test fun wikipediaGlacierReferences() {
        val file = java.io.File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        folio.LocalZim(file).use { zim ->
            val path = zim.canonical("Glacier")
            val html = zim.resource(path).second
            val notes = mutableListOf<String>()
            val prepared = readingCopy(html, path, references = notes)
            val targets = Jsoup.parse(prepared.decodeToString()).select("a[href^=https://folio.invalid/.folio/reference/]")
            val spans = folio.readingBlocks(path, html).flatMap { it.spans }.mapNotNull { it.reference }
            println("Glacier: ${notes.size} notes, ${targets.size} WebView links, ${spans.size} desktop links")
            assertTrue(notes.isNotEmpty() && targets.isNotEmpty())
            assertTrue(targets.all { it.attr("href").substringAfterLast('/').toInt() in notes.indices })
            assertTrue(spans.any { it in notes })
        }
    }

    @Test fun previewSamePageReferencesOnly() {
        val html = """
            <p>Sea <a href="#cite_note-1"><span>[</span>1<span>]</span></a> <a href="Sea#cite_note-1">[2]</a>
            <a href="#foot">[3]</a> <a href="#History">History</a>
            <a href="Ocean#foot">Ocean</a> <a href="#cite_note-empty">Empty</a></p>
            <ol><li id="cite_note-1"><span class="mw-cite-backlink">↑</span>
            <span class="reference-text">Tides <i>and</i> currents.</span></li></ol>
            <aside id="foot" epub:type="footnote"><a role="doc-backlink">Return</a>Moon phases</aside>
            <div id="cite_note-empty"></div><h2 id="History">History</h2>
        """.trimIndent().encodeToByteArray()
        val notes = mutableListOf<String>()
        val doc = Jsoup.parse(readingCopy(html, "Sea", references = notes).decodeToString())
        assertEquals(listOf("Tides and currents.", "Moon phases"), notes)
        assertEquals(listOf("https://folio.invalid/.folio/reference/0", "https://folio.invalid/.folio/reference/0",
            "https://folio.invalid/.folio/reference/1", "#History", "Ocean#foot", "#cite_note-empty"),
            doc.select("p a").eachAttr("href"))
        val spans = folio.readingBlocks("Sea", html).flatMap { it.spans }
        assertEquals(listOf(notes[0], notes[0], notes[1]), spans.mapNotNull { it.reference })
    }

    @Test
    fun styleBeforeBodyKeepsPrologueAndByteOffsets() {
        val header = "\uFEFF<!DOCTYPE html>\n<html lang='fr' title='Fôret'><head>"
        val body = "<title>Océan</title></head><body>🌊</body></html>"
        val css = "<style>body{color:green}</style>"
        assertEquals(
            header + css + body,
            styledArticle((header + body).encodeToByteArray(), css).reader().readText(),
        )
        assertEquals(
            css + "<p>Hi",
            styledArticle("<p>Hi".encodeToByteArray(), css).reader().readText(),
        )
    }

    @Test
    fun excerptsOmitCitationsWithoutChangingArticle() {
        val html =
            """<p>The River Thames<sup class="reference">[9]</sup> flows through London on its way to the sea.</p>"""
        var excerpt = ""
        val result = readingCopy(html.encodeToByteArray()) { excerpt = it }
        assertEquals("The River Thames flows through London on its way to the sea.", excerpt)
        assertTrue(result.decodeToString().contains("[9]"))
    }

    @Test
    fun photosRespectOriginAnchorsAndDeduplication() {
        val photos = mutableListOf<ArchivePhoto>()
        val html =
            """<h1>London</h1><table class="infobox"><tr><td><img width="250" src="../i/River%20Thames.webp"></td></tr></table>
<figure><a href="bridge"><img src="./bridge.jpg"></a><figcaption>Tower Bridge</figcaption></figure>
<figure><img src="./bridge.jpg"><img src="https://evil.invalid/x.jpg"><img src="//evil.invalid/z.jpg"><img src="%2e%2e/q.jpg"><img width="12" src="flag.png"></figure>"""
        val doc =
            Jsoup.parse(readingCopy(html.encodeToByteArray(), "a/London", photos).decodeToString())
        assertEquals(listOf("i/River Thames.webp", "a/bridge.jpg"), photos.map { it.path })
        assertEquals("Tower Bridge", photos.last().caption)
        assertEquals("2 images", doc.selectFirst(".folio-lead")!!.text())
        assertNotNull(doc.selectFirst("a[href=bridge] > img"))
        assertEquals(2, doc.select(".folio-photo").size)
    }

    @Test
    fun speedResetsOnResumeAndVerification() {
        val rate = TransferMeter()
        assertEquals(0L, rate.sample("Downloading", 3000000, 100))
        assertEquals(2000000L, rate.sample("Downloading", 4000000, 600))
        assertEquals(0L, rate.sample("Downloading", 0, 700))
        assertEquals(0L, rate.sample("Checking", 500000, 900))
    }

    @Test
    fun localRefreshResolvesSectionAndRejectsOffsiteDestinations() {
        fun link(href: String) =
            sectionLink(
                "Glacier_flow",
                """<meta http-equiv="refresh" content="0;URL='$href'">""".toByteArray(),
            )
        assertEquals(SectionLink("Glacier", "Motion"), link("./Glacier#Motion"))
        assertNull(link("//other.example/path#Motion"))
        assertNull(link("https://other.example/path#Motion"))
        assertNull(link("../secret#Motion"))
        assertNull(link("Glacier_flow#Motion"))
        val html =
            "<div><h2 id='Motion'>Motion</h2></div><figure>Photo</figure><p>Glaciers move downhill under gravity.</p>"
                .toByteArray()
        assertEquals("Glaciers move downhill under gravity.", sectionExcerpt(html, "Motion"))
        assertNull(sectionExcerpt(html, "Types"))
    }

    @Test
    fun emptyWikipediaImagesKeepCaptionsAndRealMedia() {
        val blank =
            """<img src="data:image/svg+xml;charset=UTF-8,%3Csvg%20alt-text-clip" alt="Ice">"""
        val input =
            """<figure id="a">$blank<figcaption>Greenland</figcaption></figure>
            <figure>$blank<figcaption>Alps</figcaption></figure>
            <p>First paragraph</p>
            <figure><img src="glacier.jpg"></figure>
            <figure>$blank<img src="diagram.svg"></figure>"""
        val doc = Jsoup.parse(readingCopy(input.toByteArray()).decodeToString())
        assertEquals(1, doc.select("details.folio-captions").size)
        assertEquals("Image captions", doc.select("summary").text())
        assertEquals(2, doc.select("details figure").size)
        assertTrue(doc.select("#a").text().contains("Ice"))
        assertTrue(doc.select("details").text().contains("Alps"))
        assertEquals(3, doc.select("img").size)
        assertEquals("First paragraph", doc.select("details + p").text())
    }

    @Test
    fun addMissingSectionTargetsAndKeepExistingIds() {
        val raw = "<h1>Intro</h1><h2>First</h2><h3 id='keep'>Second</h3>".toByteArray()
        val doc = Jsoup.parse(readingCopy(raw) {}.decodeToString())
        assertEquals("folio-heading-0", doc.select("h2").first()!!.id())
        assertEquals("keep", doc.select("h3").first()!!.id())
    }

    @Test
    fun factsStayAvailable() {
        val source =
            """<h1>London</h1><table class="infobox vcard"><tr><td><a href="Thames">River</a></td></tr></table><p>Intro</p>"""
        val result = Jsoup.parse(readingCopy(source.toByteArray()).decodeToString())
        assertEquals("Quick facts", result.select("details > summary").text())
        assertEquals("Thames", result.select("details table a").attr("href"))
        assertEquals("Intro", result.select("details + p").text())
        assertFalse(result.select("details").hasAttr("open"))
    }

    @Test
    fun excludesTemplateDiagnosticsAndKeepsSecondaryFacts() {
        val source =
            """<table class="infobox"><tr><td>City</td></tr></table>
            <div class="preview-warning">Preview warning: old parameter</div>
            <table class="infobox"><tr><th>Local names</th></tr></table>
            <p>The city is on the coast.</p><div class="warning">Public notice</div>"""
        val doc = Jsoup.parse(readingCopy(source.toByteArray()).decodeToString())
        assertEquals(2, doc.select("details > table").size)
        assertEquals("Local names", doc.select("summary").last()?.text())
        assertFalse(doc.text().contains("Preview warning"))
        assertTrue(doc.text().contains("Public notice"))
        assertEquals("The city is on the coast.", doc.select("p").text())
    }

    @Test
    fun ordinaryPagesPassThrough() {
        val bytes = "<h1>Other</h1>".toByteArray()
        assertSame(bytes, readingCopy(bytes))
    }
}
