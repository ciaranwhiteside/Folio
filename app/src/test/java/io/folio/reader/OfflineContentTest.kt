package io.folio.reader

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class OfflineContentTest {
    @Test
    fun captionsAreReadableAndNeverTreatedAsMarkup() {
        val raw =
            "WEBVTT\n\n1\n00:00:00.000 --> 00:00:01.000\n<v Person>Hello &amp; welcome</v>\n\n2\n00:00:01.000 --> 00:00:02.000\nNext sentence."
        assertEquals(listOf("Hello & welcome Next sentence."), transcriptLines(raw))
        assertEquals("media/track.vtt", assetPath("folder/page", "../media/track.vtt"))
        assertNull(assetPath("story", "//example.org/video"))
        assertNull(assetPath("story", "../escape"))
    }

    @Test
    fun windowsRespectResourceBoundaries() {
        assertEquals(0L..9L, byteWindow(null, 10))
        assertEquals(2L..9L, byteWindow("bytes=2-", 10))
        assertEquals(6L..9L, byteWindow("bytes=-4", 10))
        assertEquals(3L..9L, byteWindow("bytes=3-222", 10))
        listOf(
                "bytes=-0",
                "bytes=10-",
                "bytes=4-3",
                "bytes=2-4,6-7",
                "bytes=1-999999999999999999999",
            )
            .forEach { assertNull(byteWindow(it, 10)) }
    }

    @Test
    fun linksPreferExactArchivePaths() {
        assertEquals(
            listOf("Article?view=text", "Article", "Article.html"),
            localCandidates("Article?view=text"),
        )
        assertEquals("docs/index.html", localCandidates("docs/")[1])
        assertEquals("text/html", readerMime("Application/XHTML+XML; charset=utf-8"))
    }

    @Test
    fun nativeIndexOnlyForEmptyShells() {
        var kind = ""
        fun parse(fragment: String) = prepareOffline(Jsoup.parse(fragment)) { kind = it }
        parse("<ul id=video-items><li><a href='talk'>Talk</a></li></ul>")
        assertEquals("", kind)
        parse("<ul id=video-items></ul>")
        assertEquals("talks", kind)
        parse("<table id=books_table></table>")
        assertEquals("books", kind)
        assertEquals("Jane.123", bookPath("Jane_cover.123"))
    }

    @Test
    fun nonScriptContentRemainsUsable() {
        val doc =
            Jsoup.parse(
                """<script>bad()</script><base href='https://example.com/'><img data-src="../a.jpg"><img data-src="//outside/a.jpg"><video autoplay></video><div class="answer accepted-answer"><div class="js-post-body">A</div></div>"""
            )
        assertTrue(prepareOffline(doc, null))
        assertEquals(0, doc.select("script,base,video[autoplay]").size)
        assertEquals(1, doc.select("video[controls]").size)
        assertEquals("../a.jpg", doc.select("img[src]").single().attr("src"))
        assertEquals("Accepted answer", doc.select("h3").text())
    }
}
