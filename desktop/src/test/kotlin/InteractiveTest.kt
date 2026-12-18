import io.folio.reader.*
import java.io.File
import kotlin.test.*

class InteractiveTest {
    @Test fun sessionBoundary() {
        val host = "folio.invalid"
        fun key(url: String) = interactiveKey(host, url, "GET")
        assertEquals("C/Café cat?x=a%20b", key("https://$host/C/Caf%C3%A9%20cat?x=a%20b#top"))
        for (url in listOf(
            "https://$host:443/a", "https://$host@else.invalid/a",
            "https://%66olio.invalid/a", "https://$host/%2Foutside",
            "https://$host/a%2F..%2Fb", "https://$host/%5Cfoo",
            "https://$host/abc%00", "https://$host/%0a", "http://$host/file",
            "https://$host/" + "a".repeat(32768),
        )) assertFails { key(url) }
        assertFails { interactiveKey(host, "https://$host/", "POST") }
        assertEquals("nosniff", interactiveHeaders["X-Content-Type-Options"])
        assertContains(INTERACTIVE_POLICY, "form-action 'none'")
    }

    @Test
    fun resources() {
        val source =
            object : ArticleSource {
                override fun canonical(path: String): String {
                    require(path == "js/app.mjs")
                    return path
                }

                override fun resource(path: String) = "text/plain" to "ok".encodeToByteArray()
            }
        val host = "folio.invalid"
        assertEquals(
            "application/javascript",
            interactiveResponse(source, host, "https://folio.invalid/js/app.mjs?version=3", "GET")
                .first,
        )
        for (url in
            listOf(
                "file:///private",
                "https://external.invalid/js/app.mjs",
                "https://folio.invalid/%2e%2e/js/app.mjs",
            )) assertFails { interactiveResponse(source, host, url, "GET") }
        assertFails {
            interactiveResponse(source, host, "https://folio.invalid/js/app.mjs", "POST")
        }
    }

    @Test
    fun gutenberg() {
        val file = File("../build/gutenberg17.zim")
        org.junit.Assume.assumeTrue(
            "Requires local Gutenberg and Edge",
            file.exists() && System.getProperty("os.name").startsWith("Windows"),
        )
        var done = false
        runInteractive(file, "", true, { !done }) { tab ->
            tab.onPageError { println("Page error: " + it.take(120)) }
            tab.waitForTimeout(1200.0)
            println(tab.locator("body").innerText().take(300))
            tab.screenshot(
                com.microsoft.playwright.Page.ScreenshotOptions()
                    .setPath(File("build/gutenberg.png").toPath())
            )
            assertTrue(tab.locator("body").innerText().contains("Libahunt"))
            done = true
        }
    }
}
