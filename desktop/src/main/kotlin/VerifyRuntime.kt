import com.microsoft.playwright.*
import java.sql.DriverManager
import java.io.File
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.ffmpeg.global.avformat
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacpp.Pointer
import org.bytedeco.javacpp.PointerPointer
import org.json.JSONObject
import org.bytedeco.javacv.FFmpegFrameGrabber

private fun verifyMedia(folder: File) {
    val decoders = sortedSetOf<String>()
    PointerPointer<Pointer>(1L).use { cursor ->
        cursor.put(0L, null as Pointer?)
        while (true) {
            val codec = avcodec.av_codec_iterate(cursor) ?: break
            if (avcodec.av_codec_is_decoder(codec) != 0) decoders.add(codec.name().string)
        }
    }
    check(decoders.isNotEmpty())
    val sample = folder.resolve("fixture.webm")
    val decoded = decoder(sample).use { grabber ->
        grabber.start()
        var audio = false
        var video = false
        while (!audio || !video) {
            val frame = grabber.grab() ?: break
            if (frame.samples?.any { it.hasRemaining() } == true) audio = true
            if (frame.image?.any { it.hasRemaining() } == true) video = true
        }
        check(audio && video) { "WebM decode failed (audio=$audio, video=$video)" }
        listOf(grabber.audioCodecName, grabber.videoCodecName)
    }
    fun library(license: String, flags: String) = JSONObject()
        .put("license", license).put("configuration", flags)
    val report = JSONObject()
        .put("version", avutil.av_version_info().string)
        .put("avcodec", library(avcodec.avcodec_license().string, avcodec.avcodec_configuration().string))
        .put("avformat", library(avformat.avformat_license().string, avformat.avformat_configuration().string))
        .put("avutil", library(avutil.avutil_license().string, avutil.avutil_configuration().string))
        .put("decoders", decoders.toList())
        .put("decodedWebM", decoded)
    folder.resolve("media.json").writeText(report.toString(2))
    println("WebM audio and video OK")
}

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
    System.getProperty("folio.verifyMedia")?.let { verifyMedia(File(it)) }
    val bytes = "Folio".encodeToByteArray()
    check(
        com.github.luben.zstd.Zstd.decompress(
                com.github.luben.zstd.Zstd.compress(bytes),
                bytes.size,
            )
            .contentEquals(bytes)
    )
    println("Zstandard OK")
    val compressed = java.io.ByteArrayOutputStream()
    org.tukaani.xz.XZOutputStream(compressed, org.tukaani.xz.LZMA2Options(0)).use { it.write(bytes) }
    org.tukaani.xz.SingleXZInputStream(compressed.toByteArray().inputStream(), 65 * 1024).use {
        check(it.readBytes().contentEquals(bytes))
    }
    println("XZ OK")
    org.apache.pdfbox.pdmodel.PDDocument().use { pdf ->
        pdf.addPage(org.apache.pdfbox.pdmodel.PDPage())
        check(org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImage(0, .1f).height > 0)
    }
    val sample = desktopReaderSession.create("pdf")
    try {
        org.apache.pdfbox.pdmodel.PDDocument().use { pdf ->
            val sheet = org.apache.pdfbox.pdmodel.PDPage()
            pdf.addPage(sheet)
            org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, sheet).use { out ->
                out.beginText()
                out.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font(
                    org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA
                ), 12f)
                out.newLineAtOffset(30f, 300f)
                out.showText("Folio text")
                out.endText()
            }
            pdf.save(sample)
        }
        val extracted = pdfPageText(sample, 0)
        check(extracted == "Folio text")
        if (voiceAvailable) {
            val session = Narration(folio.DocumentText("Sample", null) { extracted })
            var audible = false
            var bytesPlayed = 0
            kotlinx.coroutines.runBlocking {
                session.stream(session.source.load()) { audio, offset, size ->
                    audible = audible || (offset until offset + size).any { audio[it].toInt() != 0 }
                    bytesPlayed += size
                    size
                }
            }
            check(audible && bytesPlayed > 4400)
            println(if (windowsVoice) "Windows narration OK" else "System narration OK")
        }
        kotlinx.coroutines.runBlocking {
            check(findDocument(sample, describeFile(sample), "folio").single().path == "1")
        }
    } finally {
        sample.delete()
    }
    println("PDFBox rendering, text and search OK")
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
