import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Playwright
import folio.*
import java.io.File
import java.net.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.*

class NearbyMediaTest {
    private val clip = File("src/test/resources/fixture.webm").readBytes()

    // One article and one video in a single cluster, followed by unrelated bytes.
    private fun fixture(compressed: Boolean, clip: ByteArray = this.clip, xz: Boolean = false, test: (String) -> Unit) {
        val file = File.createTempFile("nearby", ".zim")
        try {
            val html = """<h1>Field recording</h1><video autoplay onplay="bad()">
                <source src="https://external.invalid/clip"><source src="clip.webm"></video>""".encodeToByteArray()
            val raw = ByteBuffer.allocate(12 + html.size + clip.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(12).putInt(12 + html.size).putInt(12 + html.size + clip.size)
                .put(html).put(clip).array()
            val data = when {
                xz -> java.io.ByteArrayOutputStream().apply {
                    org.tukaani.xz.XZOutputStream(this, org.tukaani.xz.LZMA2Options(0)).use { it.write(raw) }
                }.toByteArray()
                compressed -> com.github.luben.zstd.Zstd.compress(raw)
                else -> raw
            }
            val header = ByteBuffer.allocate(400).order(ByteOrder.LITTLE_ENDIAN)
            header.putInt(0x044d495a).putShort(6).putShort(1)
            header.position(24)
            header.putInt(2).putInt(1).putLong(128).putLong(-1).putLong(144).putLong(80)
            header.putLong(72, 401L + data.size)
            header.position(80)
            header.put("text/html\u0000video/webm\u0000".encodeToByteArray())
            header.putLong(128, 160).putLong(136, 260).putLong(144, 400)
            listOf("Article", "clip.webm").forEachIndexed { i, name ->
                header.position(160 + i * 100)
                header.putShort(i.toShort()).put(0).put(67).putInt(0).putInt(0).putInt(i)
                    .put(name.encodeToByteArray())
            }
            file.outputStream().use {
                it.write(header.array())
                it.write(if (xz) 4 else if (compressed) 5 else 1)
                it.write(data)
                it.write(ByteArray(16) { 42 })
            }
            LocalShare(listOf(SharedArchive(file, "Atlas")), InetAddress.getByName("127.0.0.1"),
                reading = true).use { test(it.url + "read/0") }
        } finally { file.delete() }
    }

    @Test fun windowsStayInsideMediaEntry() {
        for (compressed in listOf(false, true)) fixture(compressed) { base ->
            fun request(range: String, path: String = "clip.webm") =
                (URL("$base?media=$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection)
                    .apply { setRequestProperty("Range", range) }
            val tail = request("bytes=-13")
            assertEquals(206, tail.responseCode)
            assertEquals("video/webm", tail.contentType)
            assertContentEquals(clip.takeLast(13).toByteArray(), tail.inputStream.use { it.readBytes() })
            val middle = request("bytes=1200-1600")
            assertEquals("bytes 1200-1600/${clip.size}", middle.getHeaderField("Content-Range"))
            assertContentEquals(clip.copyOfRange(1200, 1601), middle.inputStream.use { it.readBytes() })
            assertEquals(416, request("bytes=${clip.size}-").responseCode)
            assertEquals(416, request("bytes=3-9999999999999999999999").responseCode)
            assertEquals(415, request("bytes=0-", "Article").responseCode)
        }
    }

    @Test fun largeCompressedMediaSeekAndResume() {
        val large = ByteArray(12 * 1024 * 1024 + 97) { (it * 37 + it / 617).toByte() }
        for (xz in listOf(false, true)) fixture(true, large, xz) { base ->
            fun request() = URL("$base?media=clip.webm").openConnection(Proxy.NO_PROXY) as HttpURLConnection
            val head = request().apply { requestMethod = "HEAD" }
            assertEquals(large.size, head.contentLength)
            for (start in listOf(11_000_000, 128, large.size - 3)) {
                val end = minOf(start + 4095, large.lastIndex)
                val part = request().apply { setRequestProperty("Range", "bytes=$start-$end") }
                assertEquals(206, part.responseCode)
                assertContentEquals(large.copyOfRange(start, end + 1), part.inputStream.use { it.readBytes() })
            }
            val expected = java.security.MessageDigest.getInstance("SHA-256").digest(large)
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            request().inputStream.use { stream ->
                val buffer = ByteArray(32768)
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            assertContentEquals(expected, digest.digest())
        }
    }

    @Test fun playAndSeekInEdge() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        fixture(false) { base ->
            val opts = Playwright.CreateOptions().setEnv(mapOf("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD" to "1"))
            Playwright.create(opts).use { engine ->
                engine.chromium().launch(BrowserType.LaunchOptions().setChannel("msedge")
                    .setChromiumSandbox(true).setHeadless(true)).use { browser ->
                    val page = browser.newPage()
                    page.setDefaultTimeout(7000.0)
                    page.navigate("$base?article=Article")
                    val video = page.locator("video")
                    assertEquals(1, video.locator("source").count())
                    assertEquals("?media=clip.webm", video.locator("source").getAttribute("src"))
                    assertTrue(video.evaluate("v => v.controls && !v.autoplay && !v.onplay") as Boolean)
                    video.evaluate("v => { v.muted = true; v.play() }")
                    fun awaitVideo(condition: String) {
                        repeat(70) {
                            if (video.evaluate(condition) as Boolean) return
                            page.waitForTimeout(100.0)
                        }
                        fail("Video did not reach $condition")
                    }
                    awaitVideo("v => v.currentTime > 0.1")
                    video.evaluate("v => { v.pause(); v.currentTime = v.duration / 2 }")
                    awaitVideo("v => !v.seeking")
                    assertTrue(video.evaluate("v => v.videoWidth > 0 && Math.abs(v.currentTime-v.duration/2)<.1") as Boolean)
                }
            }
        }
    }
}
