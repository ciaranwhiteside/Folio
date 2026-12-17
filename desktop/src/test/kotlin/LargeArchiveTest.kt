import folio.LocalZim
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.StandardOpenOption.*
import kotlin.test.*

class LargeArchiveTest {
    @Test fun seekBeyondFourGiB() = verifySingleArticle("text/html", 5L shl 30)

    @Test fun xhtmlArticle() = verifySingleArticle("application/xhtml+xml; charset=UTF-8", 256L)

    @Test fun alternateHtmlArticle() = verifySingleArticle("Application/HTML; charset=UTF-8", 256L)

    private fun verifySingleArticle(mime: String, offset: Long) {
        val dir = Files.createTempDirectory("folio-offset")
        val path = dir.resolve("wide.zim")
        try {
            val content = "<p>Beyond the boundary</p>".toByteArray()
            Files.newByteChannel(path, CREATE_NEW, WRITE, SPARSE).use { out ->
                val header = ByteBuffer.allocate(200).order(LITTLE_ENDIAN)
                header.putInt(0x044d495a).putShort(6).putShort(1)
                header.position(24)
                header.putInt(1).putInt(1).putLong(128).putLong(136).putLong(144).putLong(80)
                header.putLong(72, offset + 9 + content.size)
                header.position(80)
                header.put(mime.toByteArray())
                header.putLong(128, 152).putLong(144, offset)
                header.put(155, 'C'.code.toByte())
                header.position(168)
                header.put("Beyond".toByteArray())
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
                assertEquals(hit.path, zim.nearbyTitles("book", "beynod").single().path)
                assertEquals(hit.path, zim.random()?.path)
                assertEquals(hit.path, zim.titles(0).second.single().first)
                assertEquals(hit.path, zim.indexEntry(0)?.first)
            }
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(dir)
        }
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
