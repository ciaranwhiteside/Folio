package io.folio.reader

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class StagingTest {
    @get:Rule val temp = TemporaryFolder()
    private val payload =
        ByteArray(600_000).apply {
            byteArrayOf(90, 73, 77, 4).copyInto(this)
            ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).putLong(72, size.toLong())
        }
    private val content = payload + MessageDigest.getInstance("MD5").digest(payload)

    private fun stage() = Staging(temp.newFile())

    @Test
    fun rejectsHtmlInsteadOfZim() {
        assertThrows(InvalidArchive::class.java) { zimLength(ByteArray(80)) }
    }

    @Test
    fun supportsLargeZim() {
        ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).putLong(72, 120_000_000_000)
        assertEquals(120_000_000_016, zimLength(payload))
    }

    @Test
    fun validatesRange() {
        assertEquals(512L, expectedRange("bytes 7-511/512", 7))
        for (header in
            listOf(
                null,
                "bytes 8-511/512",
                "bytes 7-512/512",
                "bytes 7-9/*",
                "bytes 7-999999999999999999999/1000000000000000000000",
            )) {
            assertThrows(IOException::class.java) { expectedRange(header, 7) }
        }
    }

    @Test
    fun resumesAcrossBufferBoundary() {
        val file = stage()
        val boundary = 262_151
        assertThrows(EOFException::class.java) {
            runBlocking { file.copyStream(content.inputStream(0, boundary), false) { _, _ -> } }
        }
        assertEquals(boundary.toLong(), file.part.length())
        runBlocking {
            val restored = Staging(file.part)
            restored.copyStream(content.inputStream(boundary, content.size - boundary), true) { _, _
                ->
            }
            val sha =
                MessageDigest.getInstance("SHA-256").digest(content).joinToString("") {
                    "%02x".format(it)
                }
            assertEquals(sha, restored.verify { _, _ -> })
        }
    }

    @Test
    fun restartReplacesOldBytes() = runBlocking {
        val file = stage()
        file.part.writeBytes(ByteArray(65))
        file.copyStream(content.inputStream(), false) { _, _ -> }
        assertArrayEquals(content, file.part.readBytes())
    }

    @Test
    fun resumesLocalWhenSourceMatches() = runBlocking {
        val source = temp.newFile().apply { writeBytes(content) }
        val file = stage()
        val boundary = 389_013
        file.part.writeBytes(content.copyOf(boundary))
        val progress = mutableListOf<Long>()
        file.copyLocal({ source.inputStream() }) { done, _ -> progress.add(done) }
        assertEquals(boundary.toLong(), progress.first())
        assertArrayEquals(content, file.part.readBytes())
        assertEquals(64, file.verify { _, _ -> }.length)
    }

    @Test
    fun changedLocalSourceRestarts() = runBlocking {
        val source = temp.newFile().apply { writeBytes(content) }
        for (index in listOf(10, 389_000)) {
            val file = stage()
            file.part.writeBytes(content.copyOf(389_013).apply { this[index] = 55 })
            file.copyLocal({ source.inputStream() }) { _, _ -> }
            assertArrayEquals(content, file.part.readBytes())
        }
    }

    @Test
    fun streamingProvidersRestartAtZero() = runBlocking {
        val file = stage()
        file.part.writeBytes(content.copyOf(123456))
        file.copyLocal({ content.inputStream() }) { _, _ -> }
        assertArrayEquals(content, file.part.readBytes())
    }

    @Test
    fun rejectsTruncatedStageBeforeHashing() {
        val file = stage()
        for (n in listOf(0, 50, 100)) {
            file.part.writeBytes(content.copyOf(n))
            assertThrows(InvalidArchive::class.java) { runBlocking { file.verify { _, _ -> } } }
        }
    }

    @Test
    fun detectsCorruptTrailer() {
        val file = stage()
        content[90] = 42
        file.part.writeBytes(content)
        assertThrows(InvalidArchive::class.java) { runBlocking { file.verify { _, _ -> } } }
    }
}
