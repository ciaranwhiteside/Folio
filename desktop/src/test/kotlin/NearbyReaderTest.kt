import com.microsoft.playwright.*
import folio.*
import java.io.File
import java.net.*
import kotlin.test.*
import org.jsoup.Jsoup

class NearbyReaderTest {
    private val loopback = InetAddress.getByName("127.0.0.1")

    @Test fun onlyLocalLinksAndRasterRequestsSurvive() {
        val html = readingBody("A/entry", """
            <base href="https://example.org"><script>bad()</script><form>submit</form>
            <a href="javascript:alert(1)">action</a><a href="//example.org">remote</a>
            <img onerror="bad()" src="https://example.org/img"><iframe src="outside"></iframe>
            <a href="Other%20page">Next</a><img src="../I/photo.jpg" onload="bad()">
            <h2 id="note">Note</h2><a href="#note">footnote</a>
        """)
        val doc = Jsoup.parse(html)
        assertEquals(listOf("?article=A%2FOther+page", "#s-note"), doc.select("a[href]").eachAttr("href"))
        assertEquals(listOf("?image=I%2Fphoto.jpg"), doc.select("img").eachAttr("src"))
        assertTrue(doc.select("script,form,iframe,base,[onload],[onerror]").isEmpty())
        assertEquals("Note", doc.getElementById("s-note")?.text())
    }

    @Test fun readingRequiresOptIn() {
        val file = File.createTempFile("folio", ".zim")
        try {
            LocalShare(file, loopback).use {
                val req = URL(it.url.substringBeforeLast('/') + "/read/0").openConnection(Proxy.NO_PROXY)
                assertEquals(404, (req as HttpURLConnection).responseCode)
            }
        } finally { file.delete() }
    }

    @Test fun browseWikipediaInEdge() {
        val file = File("../build/top.zim")
        org.junit.Assume.assumeTrue(file.isFile && System.getProperty("os.name").startsWith("Windows"))
        val opts = Playwright.CreateOptions().setEnv(mapOf("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD" to "1"))
        LocalShare(listOf(SharedArchive(file, "Wikipedia")), loopback, reading = true).use { server ->
            val missing = URL(server.url + "read/1").openConnection(Proxy.NO_PROXY) as HttpURLConnection
            assertEquals(404, missing.responseCode)
            Playwright.create(opts).use { engine ->
                engine.chromium().launch(BrowserType.LaunchOptions().setChannel("msedge")
                    .setChromiumSandbox(true).setHeadless(true)
                    .setArgs(listOf("--disable-background-networking", "--disable-sync"))).use { browser ->
                    val page = browser.newPage(Browser.NewPageOptions().setViewportSize(390, 810))
                    page.setDefaultTimeout(6000.0)
                    val external = mutableListOf<String>()
                    page.route("**/*") { route ->
                        if (route.request().url().startsWith(server.url)) route.resume()
                        else { external.add(route.request().url()); route.abort() }
                    }
                    page.navigate(server.url)
                    page.locator("a[href='read/0']").click()
                    page.locator("input").fill("New York City")
                    page.locator("button").click()
                    page.locator("main a").first().click()
                    val article = page.locator("article")
                    assertContains(article.innerText(), "New York")
                    assertEquals(0, article.locator("script,iframe,form").count())
                    assertFalse(article.innerText().contains("Preview warning:"))
                    assertEquals(1, article.locator("details summary").count())
                    assertTrue(article.locator("details summary").first().isVisible)
                    assertTrue(article.locator("p").first().boundingBox()!!.y < 810)
                    assertTrue(page.evaluate("document.documentElement.scrollWidth <= innerWidth") as Boolean)
                    page.screenshot(com.microsoft.playwright.Page.ScreenshotOptions().setPath(File("build/nearby-reader.png").toPath()))
                    article.locator("details summary").first().click()
                    assertTrue(article.locator("details[open] table").first().isVisible)
                    article.locator("details summary").first().click()
                    val before = page.url()
                    article.locator("p a[href^='?article=']").first().click()
                    article.waitFor()
                    assertNotEquals(before, page.url())
                    assertTrue(page.url().startsWith(server.url))
                    assertTrue(external.isEmpty(), external.toString())
                }
            }
        }
    }
}
