import folio.*
import java.io.File
import java.net.*
import kotlin.test.*

class CompatibilityTest {
    private fun waitUntil(condition: () -> Boolean) {
        repeat(500) {
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Transfer state did not change")
    }

    @Test
    fun safeDownloadNames() {
        val header = shareDisposition("../Éire\r\nX: \"Atlas\"")
        assertFalse(header.contains('\r') || header.contains('\n') || header.contains('/'))
        assertContains(header, "filename*=UTF-8''Folio%20-%20%C3%89ire")
        assertContains(header, "Atlas.zim")
    }

    @Test
    fun stoppingShareInterruptsSlowReceiver() {
        val file = File.createTempFile("folio-slow", ".zim")
        try {
            java.io.RandomAccessFile(file, "rw").use { it.setLength(32L * 1024 * 1024) }
            LocalShare(file, InetAddress.getByName("127.0.0.1")).use { server ->
                val url = URL(server.url)
                Socket().use { client ->
                    client.receiveBufferSize = 8192
                    client.soTimeout = 5000
                    client.connect(InetSocketAddress(url.host, url.port))
                    client.getOutputStream().write("GET ${url.path} HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
                    assertTrue(client.getInputStream().read() >= 0)
                    waitUntil { server.activeTransfers == 1 && server.bytesSent > 0 }
                    server.close()
                    waitUntil { server.activeTransfers == 0 }
                    assertTrue(server.bytesSent < file.length())
                    assertFalse(server.isRunning)
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun nearbyCatalogExposesOnlySelectedFiles() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val a = dir.resolve("private-a.zim").apply { writeText("alphabet") }
            val b = dir.resolve("private-b.zim").apply { writeText("second") }
            dir.resolve("hidden.zim").writeText("unselected")
            val selected = mutableListOf(SharedArchive(a, "Coast & <script>"), SharedArchive(b, "Éire"))
            LocalShare(selected, InetAddress.getByName("127.0.0.1")).use { server ->
                selected.clear()
                fun request(path: String) = URL(server.url + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
                val root = request("")
                assertContains(root.getHeaderField("Content-Security-Policy"), "default-src 'none'")
                val html = root.inputStream.bufferedReader().use { it.readText() }
                assertContains(html, "Coast &amp; &lt;script&gt;")
                assertContains(html, "Éire")
                assertContains(html, "href=\"1.zim\"")
                assertFalse(html.contains("private-") || html.contains("hidden") || html.contains("<script>"))
                assertEquals(0L, server.bytesSent)
                assertEquals(404, request("2.zim").responseCode)
                assertEquals(404, request("hidden.zim").responseCode)
                assertEquals(404, request("../0.zim").responseCode)
                val first = request("0.zim").apply { setRequestProperty("Range", "bytes=2-4") }
                assertEquals("pha", first.inputStream.bufferedReader().use { it.readText() })
                assertEquals("second", request("1.zim").inputStream.bufferedReader().use { it.readText() })
                waitUntil { server.activeTransfers == 0 }
                assertEquals(9L, server.bytesSent)
                b.writeText("changed archive")
                assertEquals(410, request("1.zim").responseCode)
                assertEquals(200, request("0.zim").apply { requestMethod = "HEAD" }.responseCode)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sharing() {
        val file = File.createTempFile("folio", ".zim")
        try {
            file.writeText("0123456789")
            val address = InetAddress.getByName("127.0.0.1")
            assertFailsWith<IllegalArgumentException> { LocalShare(file, address, minutes = 0) }
            val server = LocalShare(file, address, "Ocean atlas", 60)
            fun connect(url: String = server.url) =
                URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            server.use {
                assertEquals(
                    404,
                    connect(server.url.substringBeforeLast('/') + "/else").responseCode,
                )
                assertEquals(10, connect().apply { requestMethod = "HEAD" }.contentLength)
                assertEquals(0L, server.bytesSent)
                val suffix = connect().apply { setRequestProperty("Range", "bytes=-3") }
                assertEquals("789", suffix.inputStream.bufferedReader().use { it.readText() })
                assertEquals("bytes 7-9/10", suffix.getHeaderField("Content-Range"))
                val request = connect().apply { setRequestProperty("Range", "bytes=4-6") }
                assertContains(request.getHeaderField("Content-Disposition"), "Ocean atlas.zim")
                assertEquals(206, request.responseCode)
                assertEquals("456", request.inputStream.bufferedReader().use { it.readText() })
                assertEquals(
                    416,
                    connect().apply { setRequestProperty("Range", "bytes=15-") }.responseCode,
                )
                assertEquals(
                    "0123456789",
                    connect().inputStream.bufferedReader().use { it.readText() },
                )
            }
            assertFalse(server.isRunning)
            // A client can receive the last byte before the sender resumes from write().
            waitUntil { server.activeTransfers == 0 }
            assertEquals(16L, server.bytesSent)
            assertFails { connect().inputStream }
        } finally {
            file.delete()
        }
    }

    @Test
    fun markup() {
        val blocks =
            readingBlocks(
                "A/Topic",
                """<h1>One</h1><p id="x">Hello <a href="Page">other</a></p><img src="../I/test.jpg"><script>bad()</script>"""
                    .encodeToByteArray(),
            )
        assertEquals("A/Page", blocks[1].spans.last().link)
        assertEquals("x", blocks[1].anchor)
        assertEquals("I/test.jpg", blocks[2].image)
        assertNull(localReference("a", "//external.com/test"))
        assertNull(localReference("a", "javascript:alert(1)"))
        assertEquals("A/Topic#test", localReference("A/Topic", "#test"))
    }

    @Test
    fun mediaAndCache() {
        val media =
            readingBlocks(
                "A/Test",
                """<video><source src="../V/item.webm"></video><audio src="https://outside.invalid/x.mp3"></audio>"""
                    .encodeToByteArray(),
            )
        assertEquals("V/item.webm", media.single().spans.single().link)
        val listings =
            listOf(
                Listing(
                    "Atlas",
                    "https://example.org/atlas.zim",
                    3000000000L,
                    "Book",
                    pictures = true,
                    indexed = null,
                )
            )
        assertEquals(listings, snapshotListings(snapshotJson(listings)))
        assertTrue(snapshotListings("bad").isEmpty())
    }

    @Test
    fun catalog() {
        val entry =
            """<entry><title>Example</title><dc:language>eng</dc:language><tags>_pictures:yes;_ftindex:no</tags><link type="application/x-zim" href="https://example.org/a.zim.meta4" length="9000000000"/></entry>"""
        val item = parseCatalog(entry.byteInputStream()).single()
        assertEquals(9000000000L, item.bytes)
        assertEquals(true, item.pictures)
        assertEquals(false, item.indexed)
        assertEquals("eng", item.language)
        assertTrue(parseCatalog(entry.replace("https:", "http:").byteInputStream()).isEmpty())
    }

    @Test
    fun editionComparison() {
        val mini = File("../build/climate.zim")
        val full = File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue("Both editions needed", mini.isFile && full.isFile)
        for (file in listOf(mini, full)) {
            LocalZim(file).use { z ->
                val path = z.canonical("Glacier")
                val blocks = readingBlocks(path, z.resource(path).second)
                val sections = blocks.filter { it.tag in listOf("h2", "h3", "h4") }
                println("${file.name} Glacier ${sections.size} headings, ${blocks.size} blocks")
                if (file == full) {
                    assertTrue(sections.any { it.text == "Motion" })
                    val redirect = z.canonical("Glacier_flow")
                    val result =
                        resolvedBlocks(redirect, z.resource(redirect).second, null) { dest ->
                            z.canonical(dest) to z.resource(dest).second
                        }
                    println("Redirect starts at " + result.first().text)
                    assertEquals("Motion", result.first().text)
                } else assertTrue(sections.isEmpty())
            }
        }
    }

    @Test
    fun liveCatalogFixture() {
        val file = File("../build/catalog15.xml")
        org.junit.Assume.assumeTrue("Missing $file", file.isFile)
        val entries = file.inputStream().use { parseCatalog(it) }
        assertTrue(entries.any { it.url.contains("climate-change_nopic") && it.bytes > 0 })
    }

    @Test
    fun realArchive() {
        val file = File("../build/climate.zim")
        org.junit.Assume.assumeTrue("Missing $file", file.isFile)
        LocalZim(file).use { z ->
            val hits = z.search("climate")
            assertTrue(hits.isNotEmpty())
            val path = z.canonical(hits.first().path)
            val blocks = readingBlocks(path, z.resource(path).second)
            assertTrue(blocks.any { it.text.isNotBlank() })
            println("Read $path with ${blocks.size} blocks")
        }
    }
}
