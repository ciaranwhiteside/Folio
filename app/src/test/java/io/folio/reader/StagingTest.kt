package io.folio.reader

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlinx.coroutines.*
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

    @Test
    fun pauseDisconnectsBlockedRequestExactlyOnce() = runBlocking<Unit> {
        val waiting = CompletableDeferred<Unit>()
        val released = java.util.concurrent.CountDownLatch(1)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val stage = Staging(temp.newFile())
        val connection = object : Reply(200, content) {
            override fun getResponseCode(): Int {
                waiting.complete(Unit)
                check(released.await(5, java.util.concurrent.TimeUnit.SECONDS))
                throw IOException("Disconnected")
            }

            override fun disconnect() {
                calls.incrementAndGet()
                released.countDown()
            }
        }
        val job = launch { stage.fetchFrom({ connection }) { _, _ -> fail() } }
        withTimeout(2000) { waiting.await() }
        withTimeout(2000) { job.cancelAndJoin() }
        assertEquals(1, calls.get())
        assertEquals(0L, stage.part.length())
    }

    @Test
    fun mirrorRetryHintsSupportSecondsAndHttpDates() {
        val now = java.time.Instant.parse("2026-12-17T10:00:00Z")
        assertEquals(45L, retryAfterSeconds(" 45 ", now))
        assertEquals(90L, retryAfterSeconds("Thu, 17 Dec 2026 10:01:30 GMT", now))
        assertEquals(0L, retryAfterSeconds("Thu, 17 Dec 2026 09:59:59 GMT", now))
        for (bad in listOf(null, "", "-1", "tomorrow")) assertEquals(0L, retryAfterSeconds(bad, now))
        assertEquals(31536000L, retryAfterSeconds("9".repeat(32), now))
    }

    @Test
    fun serverBackoffAndPermanentRefusalsKeepSavedBytes() {
        val stage = Staging(temp.newFile())
        val prefix = content.copyOf(150000)
        stage.part.writeBytes(prefix)
        for (status in listOf(429, 503, 401, 400, 410, 408, 502)) {
            val reply = object : Reply(status, byteArrayOf()) {
                override fun getHeaderField(name: String?) = if (name == "Retry-After") "180" else null
            }
            val error = assertThrows(Exception::class.java) {
                runBlocking { stage.fetchFrom({ reply }) { _, _ -> fail() } }
            }
            when (status) {
                429, 503 -> assertEquals(180L, (error as MirrorBusy).waitSeconds)
                401, 400 -> assertTrue(error is MirrorRejected)
                410 -> assertTrue(error is EditionUnavailable)
                else -> assertEquals(IOException::class.java, error.javaClass)
            }
            assertArrayEquals(prefix, stage.part.readBytes())
        }
    }

    private open class Reply(val code: Int, val bytes: ByteArray, val range: String? = null, val declared: Long = -1L) :
        java.net.HttpURLConnection(java.net.URL("https://example.invalid/test")) {
        override fun connect() {}

        override fun disconnect() {}

        override fun usingProxy() = false

        override fun getResponseCode() = code

        override fun getInputStream() = bytes.inputStream()

        override fun getHeaderField(name: String?) = if (name == "Content-Range") range else null

        override fun getContentLengthLong() = declared
    }

    @Test
    fun fullMirrorReportsMatchingSeparatelyFromNewBytes() = runBlocking<Unit> {
        val file = stage()
        val saved = 350003
        file.part.writeBytes(content.copyOf(saved))
        val matches = mutableListOf<Long>()
        val accepted = mutableListOf<Long>()
        file.fetchFrom({ Reply(200, content) }, { done, total ->
            assertEquals(saved.toLong(), total)
            assertEquals(total, file.part.length())
            assertTrue(accepted.isEmpty())
            matches.add(done)
        }) { done, _ -> accepted.add(done) }
        assertEquals(listOf(0L, 65536L, 131072L, 196608L, 262144L, 327680L, 350003L), matches)
        assertEquals(saved.toLong(), accepted.first())
        assertEquals(content.size.toLong(), accepted.last())
        assertArrayEquals(content, file.part.readBytes())
    }

    @Test
    fun mismatchAtLastSavedByteDoesNotCompleteMatching() {
        val file = stage()
        val saved = content.copyOf(350003).also { it[it.lastIndex] = 42 }
        file.part.writeBytes(saved)
        var matched = 0L
        assertThrows(EditionChanged::class.java) {
            runBlocking {
                file.fetchFrom({ Reply(200, content) }, { n, _ -> matched = n }) { _, _ ->
                    fail("Appended mismatched bytes")
                }
            }
        }
        assertEquals(327680L, matched)
        assertArrayEquals(saved, file.part.readBytes())
    }

    @Test
    fun interruptedFullResponseKeepsPrefix() =
        runBlocking<Unit> {
            val file = stage()
            val prefix = content.copyOf(350000)
            file.part.writeBytes(prefix)
            assertThrows(EOFException::class.java) {
                runBlocking { file.fetchFrom({ Reply(200, content.copyOf(118000)) }) { _, _ -> } }
            }
            assertArrayEquals(prefix, file.part.readBytes())
            file.fetchFrom({ Reply(200, content) }) { _, _ -> }
            assertArrayEquals(content, file.part.readBytes())
        }

    @Test
    fun resumesAfterRangeRejectionWithoutDestructiveRestart() =
        runBlocking<Unit> {
            val file = stage()
            val prefix = content.copyOf(270000)
            file.part.writeBytes(prefix)
            var calls = 0
            file.fetchFrom({
                assertArrayEquals(prefix, file.part.readBytes())
                if (++calls == 1) Reply(416, byteArrayOf()) else Reply(200, content)
            }) { _, _ ->
            }
            assertEquals(2, calls)
            assertArrayEquals(content, file.part.readBytes())
        }

    @Test
    fun changedEditionKeepsExistingBytes() {
        val file = stage()
        val prefix = content.copyOf(150000)
        file.part.writeBytes(prefix)
        for (changeLength in listOf(true, false)) {
            val other = content.copyOf()
            if (changeLength)
                ByteBuffer.wrap(other).order(ByteOrder.LITTLE_ENDIAN).putLong(72, 450000)
            else other[27] = 4
            assertThrows(EditionChanged::class.java) {
                runBlocking { file.fetchFrom({ Reply(200, other) }) { _, _ -> } }
            }
            assertArrayEquals(prefix, file.part.readBytes())
        }
    }

    @Test
    fun conflictingRangeValidatorRequiresFullPrefixComparison() {
        for ((header, old, new) in listOf(
            Triple("ETag", "\"first\"", "\"second\""),
            Triple("Last-Modified", "Mon, 01 Jun 2026 00:00:00 GMT", "Tue, 02 Jun 2026 00:00:00 GMT")
        )) {
            val file = stage()
            val prefix = content.copyOf(265536)
            file.part.writeBytes(prefix)
            val validator = File(file.part.path + ".validator")
            validator.writeText(old)
            // Identical size and overlap, but a change far before the overlap.
            val changed = content.copyOf().apply { this[100] = (this[100] + 1).toByte() }
            val partial = object : Reply(206, changed.copyOfRange(200000, changed.size), "bytes 200000-600015/600016") {
                override fun getHeaderField(name: String?) = if (name == header) new else super.getHeaderField(name)
            }
            val full = Reply(200, changed)
            var calls = 0
            assertThrows(EditionChanged::class.java) {
                runBlocking { file.fetchFrom({ if (++calls == 1) partial else full }) { _, _ -> } }
            }
            assertEquals(2, calls)
            assertNull(full.getRequestProperty("Range"))
            assertEquals(old, validator.readText())
            assertArrayEquals(prefix, file.part.readBytes())
        }
    }

    @Test
    fun checksMirrorOverlap() =
        runBlocking<Unit> {
            for (changed in listOf(true, false)) {
                val file = stage()
                file.part.writeBytes(content.copyOf(265536))
                val rest = content.copyOfRange(200000, content.size)
                if (changed) rest[12] = 1
                val response = Reply(206, rest, "bytes 200000-600015/600016")
                var calls = 0
                file.fetchFrom({ if (++calls == 1) response else Reply(200, content) }) { _, _ -> }
                assertEquals("bytes=200000-", response.getRequestProperty("Range"))
                assertEquals(if (changed) 2 else 1, calls)
                assertArrayEquals(content, file.part.readBytes())
            }
        }

    @Test
    fun overlongMirrorResponseRollsBackOnlyThisAttempt() = runBlocking<Unit> {
        for (partial in listOf(true, false)) {
            val file = stage()
            val prefix = content.copyOf(165536)
            file.part.writeBytes(prefix)
            val rest = content.copyOfRange(100000, content.size)
            val bad = if (partial) Reply(206, rest + 1.toByte(), "bytes 100000-600015/600016")
                else Reply(200, content + 1.toByte())
            val progress = mutableListOf<Long>()
            val error = assertThrows(IOException::class.java) {
                runBlocking { file.fetchFrom({ bad }) { done, _ -> progress.add(done) } }
            }
            assertFalse(error is InvalidArchive)
            assertTrue(progress.last() > prefix.size)
            assertArrayEquals(prefix, file.part.readBytes())
            val good = Reply(206, rest, "bytes 100000-600015/600016")
            file.fetchFrom({ good }) { _, _ -> }
            assertEquals("bytes=100000-", good.getRequestProperty("Range"))
            assertArrayEquals(content, file.part.readBytes())
            assertEquals(64, file.verify { _, _ -> }.length)
        }
    }

    @Test
    fun contradictoryRangeHeadersCannotAppend() {
        val file = stage()
        val prefix = content.copyOf(165536)
        file.part.writeBytes(prefix)
        val bad = Reply(206, content.copyOfRange(100000, content.size),
            "bytes 100000-600015/600016", 500015)
        assertThrows(IOException::class.java) {
            runBlocking { file.fetchFrom({ bad }) { _, _ -> fail("Appended inconsistent data") } }
        }
        assertArrayEquals(prefix, file.part.readBytes())
    }

    @Test
    fun matchedFullResponseRetiresStaleValidatorAfterInterruption() = runBlocking<Unit> {
        val file = stage()
        file.part.writeBytes(content.copyOf(165536))
        File(file.part.path + ".validator").writeText("\"old-mirror\"")
        val full = Reply(200, content.copyOf(265536))
        assertThrows(EOFException::class.java) {
            runBlocking { file.fetchFrom({ full }) { _, _ -> } }
        }
        assertEquals("\"old-mirror\"", full.getRequestProperty("If-Range"))
        val next = Reply(206, content.copyOfRange(200000, content.size), "bytes 200000-600015/600016")
        file.fetchFrom({ next }) { _, _ -> }
        assertNull(next.getRequestProperty("If-Range"))
        assertArrayEquals(content, file.part.readBytes())
    }

    private fun stage() = Staging(temp.newFile())

    @Test fun middleSampleChangesInvalidateRestartEvenWhenLengthAndTimestampMatch() {
        val file = stage()
        file.part.writeBytes(content)
        val modified = file.part.lastModified()
        val stamp = requireNotNull(file.prefixStamp())
        RandomAccessFile(file.part, "rw").use {
            it.seek(content.size / 2L)
            it.write(42)
        }
        assertTrue(file.part.setLastModified(modified))
        assertThrows(IOException::class.java) { file.discardConfirmedPrefix(file.part.length(), stamp) }
        assertTrue(file.part.exists())
    }

    @Test fun changedCheckpointInvalidatesRestartConfirmation() {
        val file = stage()
        file.part.writeBytes(content.copyOf(1024))
        val validator = File(file.part.path + ".validator")
        validator.writeText("existing")
        val stamp = requireNotNull(file.prefixStamp())
        assertThrows(IOException::class.java) { file.discardConfirmedPrefix(512, stamp) }
        assertThrows(IOException::class.java) { file.discardConfirmedPrefix(1024, null) }
        assertArrayEquals(content.copyOf(1024), file.part.readBytes())
        assertEquals("existing", validator.readText())
        file.discardConfirmedPrefix(1024, stamp)
        assertFalse(file.part.exists())
        assertFalse(validator.exists())
    }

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
    fun repeatedRecheckWithoutNewBytesStops() {
        val file = stage()
        val prefix = content.copyOf(131072)
        file.part.writeBytes(prefix)
        var requests = 0
        assertThrows(IOException::class.java) {
            runBlocking {
                file.fetchFrom({
                    check(++requests <= 4)
                    if (requests % 2 == 1) Reply(416, byteArrayOf())
                    else Reply(206, prefix, "bytes 0-131071/${content.size}")
                }) { _, _ -> }
            }
        }
        assertEquals(4, requests)
        assertArrayEquals(prefix, file.part.readBytes())
    }

    @Test
    fun cappedRecheckEndingExactlyAtSavedLengthResumesWithOverlap() = runBlocking<Unit> {
        val file = stage()
        file.part.writeBytes(content.copyOf(262144))
        val responses = listOf(
            Reply(416, byteArrayOf()),
            Reply(206, content.copyOf(131072), "bytes 0-131071/${content.size}"),
            Reply(206, content.copyOfRange(131072, 262144), "bytes 131072-262143/${content.size}"),
            Reply(206, content.copyOfRange(229376, content.size), "bytes 229376-600015/${content.size}")
        )
        val iterator = responses.iterator()
        file.fetchFrom({ iterator.next() }) { _, _ -> }
        assertEquals("bytes=229376-", responses.last().getRequestProperty("Range"))
        assertArrayEquals(content, file.part.readBytes())
    }

    @Test
    fun cappedReplacementMirrorChecksEntirePrefixBeforeAppending() = runBlocking<Unit> {
        for (changed in listOf(false, true)) {
            val file = stage()
            val prefix = content.copyOf(265536)
            file.part.writeBytes(prefix)
            val validator = File(file.part.path + ".validator")
            validator.writeText("\"old\"")
            val mirror = content.copyOf()
            if (changed) mirror[140000] = 42
            var matched = 0L
            var calls = 0
            val replies = mutableListOf<Reply>()
            suspend fun download() = file.fetchFrom({
                val start = when (++calls) {
                    1 -> 200000
                    2 -> 0
                    3 -> 131072
                    4 -> 262144
                    else -> error("Unexpected retry")
                }
                val end = if (calls == 4) mirror.size else start + 131072
                object : Reply(206, mirror.copyOfRange(start, end), "bytes $start-${end - 1}/${mirror.size}") {
                    override fun getHeaderField(name: String?) = if (name == "ETag") "\"new\"" else super.getHeaderField(name)
                }.also { replies.add(it) }
            }, { done, total ->
                assertEquals(prefix.size.toLong(), total)
                assertTrue(done >= matched)
                matched = done
            }) { _, _ -> assertEquals(prefix.size.toLong(), matched) }
            if (changed) {
                assertThrows(EditionChanged::class.java) { runBlocking { download() } }
                assertArrayEquals(prefix, file.part.readBytes())
                assertEquals("\"old\"", validator.readText())
            } else {
                download()
                assertEquals("\"new\"", validator.readText())
                assertArrayEquals(content, file.part.readBytes())
            }
            assertEquals("bytes=131072-", replies[2].getRequestProperty("Range"))
            assertEquals("\"new\"", replies[2].getRequestProperty("If-Range"))
        }
    }

    @Test
    fun cappedMirrorContinuesFromFreshAndRestoredDownloads() = runBlocking<Unit> {
        for (saved in listOf(0, 165536)) {
            val file = stage()
            file.part.writeBytes(content.copyOf(saved))
            var requests = 0
            var last = saved.toLong()
            file.fetchFrom({
                check(++requests < 40)
                val offset = when {
                    requests == 1 -> maxOf(0, saved - 65536)
                    else -> last.toInt() - 8192
                }
                val end = minOf(offset + 32768, content.size)
                Reply(206, content.copyOfRange(offset, end), "bytes $offset-${end - 1}/${content.size}",
                    (end - offset).toLong())
            }) { done, total ->
                assertEquals(content.size.toLong(), total)
                assertTrue(done >= last)
                last = done
            }
            assertTrue(requests > 1)
            assertArrayEquals(content, file.part.readBytes())
            file.verify { _, _ -> }
        }
    }

    @Test
    fun cappedMirrorOverrunRollsBackOnlyTheCurrentRange() = runBlocking<Unit> {
        val file = stage()
        val first = Reply(206, content.copyOf(131072), "bytes 0-131071/${content.size}")
        val next = Reply(206, content.copyOfRange(98304, 229377), "bytes 98304-229375/${content.size}")
        val replies = listOf(first, next).iterator()
        assertThrows(IOException::class.java) {
            runBlocking { file.fetchFrom({ replies.next() }) { _, _ -> } }
        }
        assertEquals("bytes=98304-", next.getRequestProperty("Range"))
        assertArrayEquals(content.copyOf(131072), file.part.readBytes())
    }

    @Test
    fun validatesRange() {
        assertEquals(ResponseRange(512, 512), expectedRange("bytes 7-511/512", 7))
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
    fun lowSpaceKeepsLocalCheckpointAndResumesAfterFreeingSpace() {
        val source = temp.newFile().apply { writeBytes(content) }
        val prefix = content.copyOf(310_000)
        val part = temp.newFile().apply { writeBytes(prefix) }
        var free = 15_000_000L
        val stage = Staging(part) { free }
        val shortfall = assertThrows(StorageShortfall::class.java) {
            runBlocking { stage.copyLocal({ source.inputStream() }) { _, _ -> } }
        }
        assertEquals(1_000_000L + content.size - prefix.size, shortfall.missing)
        assertEquals("Free at least 2 MB and retry", shortfall.message)
        assertArrayEquals(prefix, part.readBytes())
        free += shortfall.missing
        val progress = mutableListOf<Long>()
        runBlocking { stage.copyLocal({ source.inputStream() }) { done, _ -> progress.add(done) } }
        assertEquals(prefix.size.toLong(), progress.first())
        assertArrayEquals(content, part.readBytes())
    }

    @Test
    fun detectsPressureBeforeTruncatingOrReadingPastHeader() {
        val part = temp.newFile().apply { writeBytes(content.copyOf(1234)) }
        val input = content.inputStream()
        assertThrows(StorageShortfall::class.java) {
            runBlocking { Staging(part) { 0 }.copyStream(input, false) { _, _ -> } }
        }
        assertEquals(content.size - 80, input.available())
        assertArrayEquals(content.copyOf(1234), part.readBytes())
    }

    @Test
    fun concurrentStorageLossKeepsRemoteBytesInsteadOfRetryingNetwork() {
        val file = temp.newFile()
        var free = 20_000_000L
        val stage = Staging(file) { free }
        assertThrows(StorageShortfall::class.java) {
            runBlocking {
                stage.fetchFrom({ Reply(200, content) }) { _, _ ->
                    free = 0
                    throw IOException("No space left on device")
                }
            }
        }
        assertTrue(file.length() in 81L until content.size.toLong())
        assertArrayEquals(content.copyOf(file.length().toInt()), file.readBytes())
        free = 20_000_000L
        runBlocking { stage.fetchFrom({ Reply(200, content) }) { _, _ -> } }
        assertArrayEquals(content, file.readBytes())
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
    fun workerKeepsInterruptedCopiesButRejectsDamagedArchives() {
        for (error in listOf(EOFException(), FileNotFoundException(), SecurityException())) {
            assertTrue(keepCheckpoint(false, true, error))
            assertFalse(keepCheckpoint(false, false, error))
        }
        assertTrue(keepCheckpoint(false, false, StorageShortfall(1024)))
        assertTrue(keepCheckpoint(true, false, IOException()))
        for (remote in listOf(true, false)) {
            assertFalse(keepCheckpoint(remote, !remote, InvalidArchive("bad checksum")))
        }
    }

    @Test
    fun streamingProviderKeepsCheckpointThroughRepeatedInterruptions() = runBlocking {
        val file = stage()
        val saved = content.copyOf(123456)
        file.part.writeBytes(saved)
        for (cut in listOf(100, 65537, 123455)) {
            try {
                file.copyLocal({ content.inputStream(0, cut) }) { _, _ -> fail() }
                fail("Expected an incomplete provider stream")
            } catch (_: EOFException) {}
            assertArrayEquals(saved, file.part.readBytes())
        }
        var opens = 0
        val matched = mutableListOf<Long>()
        val copied = mutableListOf<Long>()
        file.copyLocal({ opens++; content.inputStream() }, { done, _ -> matched.add(done) }) {
            done, _ -> copied.add(done)
        }
        assertEquals(1, opens)
        assertEquals(listOf(0L, 65536L, 123456L), matched)
        assertEquals(123456L, copied.first())
        assertEquals(64, file.verify { _, _ -> }.length)
        assertArrayEquals(content, file.part.readBytes())
    }

    @Test
    fun changedStreamingSourceReplacesMismatchedPrefix() = runBlocking {
        val file = stage()
        file.part.writeBytes(content.copyOf(123456).apply { this[80000] = 42 })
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
