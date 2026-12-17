import com.microsoft.playwright.*
import java.sql.DriverManager
import org.bytedeco.javacv.FFmpegFrameGrabber

// Exercise native loading and the browser driver from the packaged runtime, without reading a
// library.
internal fun verifyRuntime() {
    DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
        db.createStatement().use { s ->
            s.execute("CREATE VIRTUAL TABLE pages USING fts5(body)")
            s.execute("INSERT INTO pages VALUES ('Folio')")
            s.executeQuery("SELECT count(*) FROM pages WHERE pages MATCH 'folio'").use {
                check(it.next() && it.getInt(1) == 1)
            }
        }
    }
    println("SQLite FTS5 OK")
    FFmpegFrameGrabber.tryLoad()
    check(org.bytedeco.ffmpeg.global.avcodec.avcodec_version() > 0)
    println("FFmpeg OK")
    val bytes = "Folio".encodeToByteArray()
    check(
        com.github.luben.zstd.Zstd.decompress(
                com.github.luben.zstd.Zstd.compress(bytes),
                bytes.size,
            )
            .contentEquals(bytes)
    )
    println("Zstandard OK")
    org.apache.pdfbox.pdmodel.PDDocument().use { pdf ->
        pdf.addPage(org.apache.pdfbox.pdmodel.PDPage())
        check(org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImage(0, .1f).height > 0)
    }
    println("PDFBox OK")
    Playwright.create(
            Playwright.CreateOptions().setEnv(mapOf("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD" to "1"))
        )
        .use { pw ->
            val name =
                if (System.getProperty("os.name").startsWith("Windows")) "msedge" else "chrome"
            pw.chromium()
                .launch(
                    BrowserType.LaunchOptions()
                        .setChannel(name)
                        .setHeadless(true)
                        .setChromiumSandbox(true)
                )
                .use { browser ->
                    browser.newContext(Browser.NewContextOptions().setOffline(true)).use { ctx ->
                        val page = ctx.newPage()
                        page.setContent(
                            "<main>Folio</main><script>document.title=document.querySelector('main').textContent</script>"
                        )
                        check(page.title() == "Folio")
                    }
                }
        }
    println("Interactive runtime OK")
}
