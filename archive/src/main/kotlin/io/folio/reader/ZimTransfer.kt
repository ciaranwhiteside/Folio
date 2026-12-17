package io.folio.reader

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlinx.coroutines.*

internal class EditionUnavailable :
    IllegalStateException("This edition is unavailable. Choose a newer one.")

internal class MirrorRejected(code: Int) :
    IllegalStateException("Server refused the download (HTTP $code). Check Explore for another edition.")

internal class MirrorBusy(val waitSeconds: Long) : IOException(
    if (waitSeconds == 0L) "Server busy. Try again later."
    else "Server busy. Retry after " + java.text.DateFormat.getDateTimeInstance(
        java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM
    ).format(java.util.Date(System.currentTimeMillis() + waitSeconds * 1000))
)

internal fun retryAfterSeconds(value: String?, now: java.time.Instant = java.time.Instant.now()): Long {
    val raw = value?.trim()?.takeIf { it.length in 1..64 } ?: return 0
    val maximum = 365L * 86400
    if (raw.all { it in '0'..'9' }) return raw.toLongOrNull()?.coerceAtMost(maximum) ?: maximum
    return try {
        val deadline = java.time.ZonedDateTime.parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
        (deadline.toEpochSecond() - now.epochSecond).coerceIn(0, maximum)
    } catch (_: java.time.DateTimeException) {
        0
    }
}

internal class EditionChanged :
    IllegalStateException(MESSAGE) {
    companion object {
        const val MESSAGE = "The archive changed. Saved bytes no longer match."
        const val LEGACY = "The archive changed. Remove this transfer and download again."
    }
}

internal class InvalidArchive(message: String) : IOException(message)

// OPDS sizes are rounded. The embedded checksum offset gives the exact end of a modern ZIM.
internal fun zimLength(header: ByteArray): Long {
    if (header.size < 80 || !header.copyOfRange(0, 4).contentEquals(byteArrayOf(90, 73, 77, 4)))
        throw InvalidArchive("This file is not a ZIM archive")
    val end = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getLong(72)
    if (end !in 80..Long.MAX_VALUE - 16) throw InvalidArchive("Missing ZIM checksum")
    return end + 16
}

internal data class ResponseRange(val endExclusive: Long, val total: Long)

internal fun expectedRange(value: String?, offset: Long): ResponseRange {
    val match =
        Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(value.orEmpty())
            ?: throw IOException("Missing byte range")
    val (start, last, total) =
        match.groupValues.drop(1).map {
            it.toLongOrNull() ?: throw IOException("Invalid range length")
        }
    if (start != offset || last < start || last >= total)
        throw IOException("Unexpected byte range")
    return ResponseRange(last + 1, total)
}

private const val MAX_VALIDATOR_BYTES = 4096L

private fun strongTag(value: String?): String? = value?.takeIf { tag ->
    tag.length in 2..MAX_VALIDATOR_BYTES.toInt() && tag.first() == '"' && tag.last() == '"' &&
        (1 until tag.lastIndex).all { tag[it] in '!'..'~' && tag[it] != '"' }
}

private fun modifiedDate(value: String?): String? = value?.takeIf { date ->
    date.length == 29 && date.endsWith(" GMT") && date.all { it in ' '..'~' } &&
        try {
            java.time.ZonedDateTime.parse(date, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            true
        } catch (_: java.time.format.DateTimeParseException) {
            false
        }
}

internal fun https(url: String) =
    (URL(url).openConnection() as javax.net.ssl.HttpsURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 25000
        setRequestProperty("User-Agent", "Folio/0.34")
        setRequestProperty("Accept-Encoding", "identity")
    }

private const val STORAGE_RESERVE = 16_000_000L

internal class StorageShortfall(val missing: Long) :
    IllegalStateException("Free at least ${(missing - 1) / 1_000_000 + 1} MB and retry")

internal class Staging(
    val part: File,
    @Suppress("UsableSpace")
    private val freeBytes: () -> Long = { part.absoluteFile.parentFile!!.usableSpace },
) {
    // Check the destination directory even when the partial file does not exist yet.
    private fun requireSpace(remaining: Long, reclaimable: Long = 0) {
        val free = freeBytes().coerceAtLeast(0)
        val needed = (remaining - reclaimable).coerceAtLeast(0)
        val deficit = needed - free
        if (deficit > -STORAGE_RESERVE)
            throw StorageShortfall(deficit.coerceAtMost(Long.MAX_VALUE - STORAGE_RESERVE) + STORAGE_RESERVE)
    }

    private val validator = File(part.path + ".validator")

    // A bounded guard for a destructive confirmation, separate from full ZIM verification.
    fun prefixStamp(): String? = try {
        val info = java.nio.file.Files.readAttributes(part.toPath(),
            java.nio.file.attribute.BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS)
        val length = info.size()
        if (!info.isRegularFile || length <= 0) null else {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("$length:${info.lastModifiedTime()}:${info.fileKey()}".encodeToByteArray())
            RandomAccessFile(part, "r").use { file ->
                val buffer = ByteArray(minOf(length, 4096L).toInt())
                val end = length - buffer.size
                for (offset in longArrayOf(0, end / 2, end).distinct()) {
                    file.seek(offset)
                    file.readFully(buffer)
                    digest.update(buffer)
                }
            }
            java.util.Base64.getEncoder().encodeToString(digest.digest())
        }
    } catch (_: IOException) { null }

    fun discardConfirmedPrefix(bytes: Long, stamp: String?) {
        if (bytes <= 0 || stamp == null || part.length() != bytes || prefixStamp() != stamp)
            throw IOException("Saved bytes changed. Review the download again.")
        java.nio.file.Files.deleteIfExists(validator.toPath())
        java.nio.file.Files.delete(part.toPath())
    }

    fun clear() {
        part.delete()
        validator.delete()
    }

    suspend fun fetch(url: String, matching: (Long, Long) -> Unit, report: (Long, Long) -> Unit) =
        fetchFrom({ https(url) }, matching, report)

    internal suspend fun fetchFrom(connect: () -> HttpURLConnection, report: (Long, Long) -> Unit) =
        fetchFrom(connect, { _, _ -> }, report)

    internal suspend fun fetchFrom(
        connect: () -> HttpURLConnection,
        matching: (Long, Long) -> Unit,
        report: (Long, Long) -> Unit,
    ) {
        withContext(transferIo) { receive(connect, matching, report) }
    }

    private suspend fun receive(
        connect: () -> HttpURLConnection,
        matching: (Long, Long) -> Unit,
        report: (Long, Long) -> Unit,
    ) {
        var current = part.length()
        var overlap = 65536L
        var lastRecheck = -1L
        var checkedPrefix = 0L
        var replacementToken: String? = null
        var expected =
            if (current >= 80) part.inputStream().use { zimLength(it.readBytesExactly(80)) } else 0L
        if (current == expected && expected > 0) return
        // Request a small overlap even on mirrors without ETags. Never concatenate
        // incompatible byte streams or drop a usable prefix on an HTTP error.
        var resume = current in 80 until expected
        while (true) {
            currentCoroutineContext().ensureActive()
            val connection = connect()
            // A coroutine cancellation alone cannot wake a blocking HTTP read.
            // Keep disconnect off the caller's thread, even when Pause comes from the UI.
            val worker = Thread.currentThread()
            val closed = java.util.concurrent.atomic.AtomicBoolean()
            val owner = currentCoroutineContext().job
            val interrupt = CoroutineScope(currentCoroutineContext()).launch(
                Dispatchers.IO, start = CoroutineStart.UNDISPATCHED
            ) {
                try {
                    awaitCancellation()
                } finally {
                    if (!owner.isActive && closed.compareAndSet(false, true))
                        runCatching { abortTransfer(connection, worker) }
                }
            }
            try {
                // A torn sidecar is not evidence that a tail match is sufficient.
                // Compare the entire saved prefix before trusting a replacement token.
                val ifRange = if (resume && validator.isFile) {
                    val saved = if (validator.length() in 1..MAX_VALIDATOR_BYTES) validator.readText() else null
                    (strongTag(saved) ?: modifiedDate(saved)).also { if (it == null) resume = false }
                } else replacementToken
                val offset = if (resume) maxOf(0L, current - overlap) else checkedPrefix
                if (resume || checkedPrefix > 0) {
                    connection.setRequestProperty("Range", "bytes=$offset-")
                    if (ifRange != null) connection.setRequestProperty("If-Range", ifRange)
                }
                currentCoroutineContext().ensureActive()
                val response = connection.responseCode
                var range: ResponseRange? = null
                when (response) {
                    200 -> Unit
                    206 -> {
                        range = expectedRange(connection.getHeaderField("Content-Range"), offset)
                        val span = range.endExclusive - offset
                        val declared = connection.contentLengthLong
                        if (declared >= 0 && declared != span)
                            throw IOException("Inconsistent response length")
                        // Some mirrors ignore If-Range. A matching tail cannot establish
                        // that earlier bytes are unchanged when the validator conflicts.
                        val returned = ifRange?.let {
                            connection.getHeaderField(if (it.startsWith('"')) "ETag" else "Last-Modified")
                        }
                        if (checkedPrefix > 0 && returned != null && returned != ifRange)
                            throw IOException("Mirror changed during prefix check")
                        if (resume && (range.total != expected || (returned != null && returned != ifRange))) {
                            resume = false
                            continue
                        }
                        if (range.endExclusive < range.total) {
                            // Keep overlap below the mirror's cap so every request advances.
                            val next = minOf(65536L, maxOf(1L, span / 4))
                            if (resume && range.endExclusive <= current) {
                                if (next >= overlap) throw IOException("Range made no progress")
                                overlap = next
                                continue
                            }
                            overlap = next
                        }
                    }
                    416 -> {
                        if (!resume) throw IOException("Server rejected the download")
                        resume = false
                        continue
                    }
                    403,
                    404,
                    410 -> throw EditionUnavailable()
                    429, 503 -> throw MirrorBusy(retryAfterSeconds(connection.getHeaderField("Retry-After")))
                    408, 425, in 500..599 -> throw IOException("HTTP $response")
                    else -> throw MirrorRejected(response)
                }
                val input = connection.inputStream
                try {
                    if (resume && response == 206) {
                        val size = (current - offset).toInt()
                        val tail =
                            part.inputStream().use {
                                it.channel.position(offset)
                                it.readBytesExactly(size)
                            }
                        if (!input.readBytesExactly(size).contentEquals(tail)) {
                            resume = false
                            continue
                        }
                        report(current, expected)
                        val end = requireNotNull(range).endExclusive
                        appendResponse(input, current, report, end)
                        if (end == expected) return
                        current = end
                        continue
                    }
                    val token =
                        strongTag(connection.getHeaderField("ETag"))
                            ?: modifiedDate(connection.getHeaderField("Last-Modified"))
                    if (range != null && current in 80 until expected) {
                        if (range.total != expected) throw EditionChanged()
                        if (checkedPrefix == 0L) {
                            if (lastRecheck == current) throw IOException("Range made no progress")
                            lastRecheck = current
                            replacementToken = token
                            matching(0, current)
                        }
                        val end = range.endExclusive
                        checkPrefix(input, checkedPrefix, minOf(end, current), current, matching)
                        if (end <= current && input.read() != -1) throw IOException("Unexpected range data")
                        if (end < current) {
                            checkedPrefix = end
                            continue
                        }
                        checkedPrefix = 0
                        report(current, expected)
                        updateValidator(replacementToken, expected - current)
                        replacementToken = null
                        if (end > current) appendResponse(input, current, report, end)
                        if (end == expected) return
                        current = end
                        resume = true
                        continue
                    }
                    val header = input.readBytesExactly(80)
                    val length =
                        try {
                            zimLength(header)
                        } catch (e: InvalidArchive) {
                            if (current >= 80)
                                throw IOException("Mirror did not return an archive", e)
                            throw e
                        }
                    if (range != null && range.total != length)
                        throw IOException("Unexpected range total")
                    val end = range?.endExclusive ?: length
                    if (end < 80 || (connection.contentLengthLong >= 0 && connection.contentLengthLong != end))
                        throw IOException("Unexpected archive size")
                    val full = SequenceInputStream(header.inputStream(), input)
                    // A server ignoring Range still sends the entire file. Compare
                    // matching bytes in place so a second interruption loses no work.
                    if (current in 80 until expected) {
                        if (length != expected) throw EditionChanged()
                        if (end <= current) throw IOException("Range made no progress")
                        matching(0, current)
                        checkPrefix(full, 0, current, current, matching)
                        currentCoroutineContext().ensureActive()
                        report(current, expected)
                        // The complete prefix matched. A new mirror may use a different validator.
                        updateValidator(token, expected - current)
                        appendResponse(full, current, report, end)
                    } else {
                        currentCoroutineContext().ensureActive()
                        updateValidator(token, length - current)
                        copyResponse(full, false, report, end)
                    }
                    if (end == length) return
                    current = end
                    expected = length
                    resume = true
                } finally {
                    input.close()
                }
            } finally {
                interrupt.cancel()
                try {
                    if (closed.compareAndSet(false, true)) connection.disconnect()
                } finally {
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }

    private suspend fun checkPrefix(
        input: InputStream, start: Long, end: Long, total: Long, matching: (Long, Long) -> Unit,
    ) {
        val remote = DataInputStream(input)
        val buf = ByteArray(65536)
        val previous = ByteArray(buf.size)
        part.inputStream().use { old ->
            old.channel.position(start)
            val local = DataInputStream(old)
            var matched = start
            while (matched < end) {
                currentCoroutineContext().ensureActive()
                val n = minOf(end - matched, buf.size.toLong()).toInt()
                remote.readFully(buf, 0, n)
                local.readFully(previous, 0, n)
                // Both tails still contain the same bytes from the preceding block.
                if (!buf.contentEquals(previous)) throw EditionChanged()
                matched += n
                matching(matched, total)
            }
        }
    }

    private fun updateValidator(token: String?, remaining: Long) {
        if (token != null) requireSpace(remaining.coerceAtLeast(0))
        validator.delete()
        if (token != null) validator.writeText(token)
    }

    // Only the bytes appended by this response are suspect. InvalidArchive would cause
    // the transfer workers to discard the entire stage, including earlier good bytes.
    private suspend fun appendResponse(
        input: InputStream,
        checkpoint: Long,
        report: (Long, Long) -> Unit,
        end: Long,
    ) {
        try {
            copyResponse(input, true, report, end)
        } catch (e: InvalidArchive) {
            RandomAccessFile(part, "rw").use {
                if (it.length() > checkpoint) it.setLength(checkpoint)
                it.fd.sync()
            }
            validator.delete()
            throw IOException("Mirror sent inconsistent archive data", e)
        }
    }

    // Resume a seekable local document after cancellation. The ZIM header binds the UUID
    // and expected length, and the overlap guards against replacing a partial file.
    // A full trailer check still gates publication.
    private fun matchesPrefix(input: FileInputStream, offset: Long): Boolean {
        val channel = input.channel
        if (channel.position() != 0L || channel.size() < offset) return false
        val header = input.readBytesExactly(80)
        if (zimLength(header) != channel.size()) return false
        val span = minOf(65536L, offset).toInt()
        part.inputStream().use { old ->
            if (!old.readBytesExactly(80).contentEquals(header)) return false
            old.channel.position(offset - span)
            channel.position(offset - span)
            return old.readBytesExactly(span).contentEquals(input.readBytesExactly(span)) &&
                channel.position() == offset
        }
    }

    suspend fun copyLocal(open: () -> InputStream, report: (Long, Long) -> Unit) =
        copyLocal(open, { _, _ -> }, report)

    suspend fun copyLocal(
        open: () -> InputStream,
        matching: (Long, Long) -> Unit,
        report: (Long, Long) -> Unit,
    ) {
        val offset = part.length()
        if (offset >= 80) {
            open().use { input ->
                val seekable = input is FileInputStream && try {
                    input.channel.position() == 0L && input.channel.size() > 0
                } catch (_: IOException) { false }
                if (seekable) {
                    if (!matchesPrefix(input as FileInputStream, offset)) return@use
                    report(offset, input.channel.size())
                } else {
                    // Document providers can expose pipes through FileInputStream. Compare in
                    // place so a second interruption doesn't truncate the saved checkpoint.
                    val size = part.inputStream().use { zimLength(it.readBytesExactly(80)) }
                    if (offset > size) return@use
                    matching(0, offset)
                    try {
                        checkPrefix(input, 0, offset, offset, matching)
                    } catch (_: EditionChanged) {
                        return@use
                    }
                    report(offset, size)
                }
                copyStream(input, true, report)
                return
            }
        }
        currentCoroutineContext().ensureActive()
        open().use { copyStream(it, false, report) }
    }

    suspend fun copyStream(input: InputStream, append: Boolean, report: (Long, Long) -> Unit) =
        copyResponse(input, append, report, null)

    private suspend fun copyResponse(input: InputStream, append: Boolean, report: (Long, Long) -> Unit, end: Long?) {
        currentCoroutineContext().ensureActive()
        val start = if (append) part.length() else 0L
        val header = if (append) part.inputStream().use { it.readBytesExactly(80) }
            else input.readBytesExactly(80)
        val limit = zimLength(header)
        if (start > limit) throw InvalidArchive("Unexpected data after archive")
        // Check before truncating a previous attempt or consuming a large response.
        requireSpace(limit - start, if (append) 0 else part.length())
        var total = start
        val buf = ByteArray(256 * 1024)
        var checkedAt = start
        try {
            FileOutputStream(part, append).use { out ->
                if (!append) {
                    out.write(header)
                    total += header.size
                }
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > (end ?: limit) - total) throw InvalidArchive("Unexpected data after archive")
                    if (total - checkedAt >= STORAGE_RESERVE) {
                        requireSpace(limit - total)
                        checkedAt = total
                    }
                    out.write(buf, 0, n)
                    total += n
                    report(total, limit)
                }
                out.fd.sync()
            }
        } catch (e: IOException) {
            // A concurrent writer can consume the reserve between samples.
            if (e !is InvalidArchive) requireSpace((limit - part.length()).coerceAtLeast(0))
            throw e
        }
        if (total != (end ?: limit)) throw EOFException("Incomplete archive")
    }

    // One bounded pass checks the ZIM trailer and derives the same SHA-256 ID used by v0.1.
    suspend fun verify(report: (Long, Long) -> Unit): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val md5 = MessageDigest.getInstance("MD5")
        val length = part.length()
        if (length < 96 || part.inputStream().use { zimLength(it.readBytesExactly(80)) } != length)
            throw InvalidArchive("Incomplete ZIM archive")
        val buf = ByteArray(512 * 1024)
        var read = 0L
        part.inputStream().use { input ->
            while (read < length - 16) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf, 0, minOf(length - 16 - read, buf.size.toLong()).toInt())
                if (n < 0) throw EOFException()
                md5.update(buf, 0, n)
                sha.update(buf, 0, n)
                read += n
                report(read, length)
            }
            val trailer = input.readBytesExactly(16)
            if (!MessageDigest.isEqual(md5.digest(), trailer))
                throw InvalidArchive("Damaged ZIM. Retry with a fresh copy.")
            sha.update(trailer)
        }
        return sha.digest().joinToString("") { "%02x".format(it) }
    }
}

private fun InputStream.readBytesExactly(count: Int) =
    ByteArray(count).also { DataInputStream(this).readFully(it) }
