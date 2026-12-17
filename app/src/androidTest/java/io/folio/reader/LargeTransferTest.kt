package io.folio.reader

import androidx.test.platform.app.InstrumentationRegistry
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Transfer envelope only. This synthetic file must never be published to the library.
class LargeTransferTest {
    private val block = 1024 * 1024
    private val payload = 2056L * block
    private val size = payload + 16
    private val interrupted = 2050L * block + 123
    // Independent Node crypto digests over the indexed blocks below.
    private val trailer = "5065cfa82e5b894070876eb132798b33".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val sha = "e9fc18cec4a5d83bda98fed62e8eae6fd22f04cfa67a6ee2d064cc2d28cb7d86"

    private inner class Body(var position: Long, val end: Long) : InputStream() {
        private val bytes = ByteArray(block)
        private var loaded = -1
        override fun read(): Int = error("Expected buffered reads")
        override fun read(dest: ByteArray, off: Int, len: Int): Int {
            if (position >= end) return -1
            val index = (position / block).toInt()
            val offset = (position % block).toInt()
            if (loaded != index) {
                loaded = index
                bytes.fill((index % 251).toByte())
                val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                view.putInt(80, index)
                if (index == 0) {
                    view.put(byteArrayOf(90, 73, 77, 4))
                    view.putLong(72, payload)
                }
                if (position >= payload) trailer.copyInto(bytes)
            }
            val count = minOf(len, block - offset, (end - position).coerceAtMost(block.toLong()).toInt())
            bytes.copyInto(dest, off, offset, offset + count)
            position += count
            return count
        }
    }

    private inner class Mirror(val start: Long, val end: Long) :
        HttpURLConnection(URL("https://example.invalid/test.zim")) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getInputStream() = Body(start, end)
        override fun getResponseCode() = if (start == 0L) 200 else 206
        override fun getContentLengthLong() = size - start
        override fun getHeaderField(name: String?) =
            if (name == "Content-Range") "bytes $start-${size - 1}/$size" else null
    }

    @Test fun recover() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("largeTransfer")
        assumeTrue(phase == "interrupt" || phase == "resume")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.noBackupFilesDir.resolve("test-large-transfer.part")
        val stage = Staging(file)
        if (phase == "interrupt") {
            assertFalse(file.exists())
            assertTrue(file.parentFile!!.usableSpace > size + 512L * block)
            try {
                stage.fetchFrom({ Mirror(0, interrupted) }) { _, total -> assertEquals(size, total) }
                fail("Truncated response accepted")
            } catch (_: EOFException) {
                assertEquals(interrupted, file.length())
            }
        } else {
            assertEquals(interrupted, file.length())
            val offset = interrupted - 65536
            val mirror = Mirror(offset, size)
            var last = interrupted
            stage.fetchFrom({ mirror }) { done, total ->
                assertTrue(done >= last)
                assertEquals(size, total)
                last = done
            }
            assertEquals("bytes=$offset-", mirror.getRequestProperty("Range"))
            assertEquals(size, last)
            assertEquals(sha, stage.verify { _, total -> assertEquals(size, total) })
            stage.clear()
            assertFalse(file.exists())
        }
    }
}
