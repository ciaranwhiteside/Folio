import io.folio.reader.*
import java.io.File
import kotlin.test.*

class InteractiveTest {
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
