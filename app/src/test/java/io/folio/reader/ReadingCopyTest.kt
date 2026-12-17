package io.folio.reader

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ReadingCopyTest {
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
