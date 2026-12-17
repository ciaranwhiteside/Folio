import folio.*
import java.io.File
import java.net.*
import kotlin.test.*

class CompatibilityTest {
    @Test
    fun sharing() {
        val file = File.createTempFile("folio", ".zim")
        try {
            file.writeText("0123456789")
            val server = LocalShare(file, InetAddress.getByName("127.0.0.1"))
            fun connect(url: String = server.url) =
                URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            server.use {
                assertEquals(
                    404,
                    connect(server.url.substringBeforeLast('/') + "/else").responseCode,
                )
                assertEquals(10, connect().apply { requestMethod = "HEAD" }.contentLength)
                val request = connect().apply { setRequestProperty("Range", "bytes=4-6") }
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
