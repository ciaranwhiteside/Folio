import folio.LocalZim
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.StandardOpenOption.*
import kotlin.test.*

class LargeArchiveTest {
    @Test fun countTitleReads() {
        val file = File("../build/top.zim")
        org.junit.Assume.assumeTrue("Missing $file", file.isFile)
        val input = object : java.io.FileInputStream(file) {
            var reads = 0
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                reads++
                return super.read(bytes, offset, length)
            }
        }
        LocalZim(input).use { zim ->
            // Ordered path hashes from the uncached search on the pinned Wikipedia fixture.
            val expected = mapOf("new york city" to 81550945, "isle of man" to 1863840821,
                "history of the world" to 117365019, "zzzzz absent phrase" to 1)
            var total = 0
            for ((query, hash) in expected) {
                input.reads = 0
                val hits = zim.search(query)
                println("Lookup $query reads=${input.reads} hits=${hits.map { it.path }.hashCode()}")
                assertEquals(hash, hits.map { it.path }.hashCode(), query)
                total += input.reads
            }
            // Allow implementation variance while staying below the 1,199-call baseline.
            assertTrue(total in 1..800, "Expected shared probes, got $total file reads")
        }
    }

    @Test fun seekBeyondFourGiB() = verifySingleArticle("text/html", 5L shl 30)

    @Test fun xhtmlArticle() = verifySingleArticle("application/xhtml+xml; charset=UTF-8", 256L)

    @Test fun alternateHtmlArticle() = verifySingleArticle("Application/HTML; charset=UTF-8", 256L)

    @Test fun titleCrossingDirectoryWindow() =
        verifySingleArticle("text/html", 70000L, "界".repeat(21840))

    private fun verifySingleArticle(mime: String, offset: Long, title: String = "") {
        val dir = Files.createTempDirectory("folio-offset")
        val path = dir.resolve("wide.zim")
        try {
            val content = "<p>Beyond the boundary</p>".toByteArray()
            Files.newByteChannel(path, CREATE_NEW, WRITE, SPARSE).use { out ->
                val header = ByteBuffer.allocate(200 + title.toByteArray().size).order(LITTLE_ENDIAN)
                header.putInt(0x044d495a).putShort(6).putShort(1)
                header.position(24)
                header.putInt(1).putInt(1).putLong(128).putLong(136).putLong(144).putLong(80)
                header.putLong(72, offset + 9 + content.size)
                header.position(80)
                header.put(mime.toByteArray())
                header.putLong(128, 152).putLong(144, offset)
                header.put(155, 'C'.code.toByte())
                header.position(168)
                header.put("Beyond".toByteArray()).put(0).put(title.toByteArray())
                header.rewind()
                out.write(header)
                out.position(offset)
                val cluster = ByteBuffer.allocate(9 + content.size + 16).order(LITTLE_ENDIAN)
                cluster.put(1).putInt(8).putInt(8 + content.size).put(content)
                cluster.rewind()
                out.write(cluster)
            }
            LocalZim(path.toFile()).use { zim ->
                val hit = zim.search("beyond").single()
                assertContentEquals(content, zim.resource(hit.path).second)
                assertEquals("Beyond the boundary", zim.article(hit.path).second)
                if (title.isEmpty()) assertEquals(hit.path, zim.nearbyTitles("book", "beynod").single().path)
                assertEquals(hit.path, zim.random()?.path)
                assertEquals(hit.path, zim.titles(0).second.single().first)
                val indexed = requireNotNull(zim.indexEntry(0))
                assertEquals(hit.path, indexed.first)
                assertEquals(title.ifBlank { "Beyond" }, indexed.second)
                assertContentEquals(content, indexed.third)
            }
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(dir)
        }
    }

    @Test
    fun scanWikipediaTop() {
        val file = File("../build/top.zim")
        org.junit.Assume.assumeTrue("Missing $file", file.isFile)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var articles = 0
        val elapsed = kotlin.system.measureTimeMillis {
            LocalZim(file).use { zim ->
                for (i in 0 until zim.entryCount) {
                    val (path, title, bytes) = zim.indexEntry(i) ?: continue
                    digest.update(path.toByteArray())
                    digest.update(0)
                    digest.update(title.toByteArray())
                    digest.update(0)
                    digest.update(bytes)
                    articles++
                }
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        println("Top scan $articles articles $elapsed ms $hash")
        assertEquals(50002, articles)
        assertEquals("b7fcc16b71bc3a4bc863a803fcc895a56e8a7641a71f7730b08f730eb760e774", hash)
    }

    @Test
    fun wikipediaTop() {
        val file = File("../build/top.zim")
        org.junit.Assume.assumeTrue("Missing $file", file.isFile)
        LocalZim(file).use { zim ->
            val words =
                listOf(
                    "London",
                    "Earth",
                    "Paris",
                    "Australia",
                    "New York City",
                    "Mars",
                    "Europe",
                    "Ocean",
                )
            val elapsed =
                words
                    .flatMap { word ->
                        List(25) {
                            val start = System.nanoTime()
                            val page = zim.search(word).first()
                            assertTrue(zim.article(page.path).second.isNotBlank())
                            (System.nanoTime() - start) / 1000
                        }
                    }
                    .sorted()
            println(
                "Wikipedia Top 200 prefix searches + article extractions in microseconds, p50=" +
                    elapsed[99] +
                    " p95=" +
                    elapsed[189]
            )
        }
    }
}
