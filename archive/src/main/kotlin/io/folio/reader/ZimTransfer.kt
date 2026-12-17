package io.folio.reader

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlinx.coroutines.*

internal class InvalidArchive(message: String) : IOException(message)

// OPDS sizes are rounded. The embedded checksum offset gives the exact end of a modern ZIM.
internal fun zimLength(header: ByteArray): Long {
    if (header.size < 80 || !header.copyOfRange(0, 4).contentEquals(byteArrayOf(90, 73, 77, 4)))
        throw InvalidArchive("This file is not a ZIM archive")
    val end = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getLong(72)
    if (end !in 80..Long.MAX_VALUE - 16) throw InvalidArchive("Missing ZIM checksum")
    return end + 16
}

internal fun expectedRange(value: String?, offset: Long): Long {
    val match =
        Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(value.orEmpty())
            ?: throw IOException("Missing byte range")
    val (start, last, total) =
        match.groupValues.drop(1).map {
            it.toLongOrNull() ?: throw IOException("Invalid range length")
        }
    if (start != offset || last < start || last != total - 1)
        throw IOException("Unexpected byte range")
    return total
}

internal fun https(url: String) =
    (URL(url).openConnection() as javax.net.ssl.HttpsURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 25000
        setRequestProperty("User-Agent", "Folio/0.17")
        setRequestProperty("Accept-Encoding", "identity")
    }

internal class Staging(val part: File) {
    private val validator = File(part.path + ".validator")

    fun clear() {
        part.delete()
        validator.delete()
    }

    suspend fun fetch(url: String, report: (Long, Long) -> Unit) {
        val current = part.length()
        if (current >= 80) {
            val expected = part.inputStream().use { zimLength(it.readBytesExactly(80)) }
            if (current == expected) return
            if (current > expected) clear()
        }
        val connection = https(url)
        try {
            val offset = part.length()
            if (offset > 0) {
                connection.setRequestProperty("Range", "bytes=$offset-")
                if (validator.exists())
                    connection.setRequestProperty("If-Range", validator.readText())
            }
            val response = connection.responseCode
            val append =
                when (response) {
                    HttpURLConnection.HTTP_OK -> false
                    HttpURLConnection.HTTP_PARTIAL -> {
                        expectedRange(connection.getHeaderField("Content-Range"), offset)
                        offset > 0
                    }
                    416 -> {
                        clear()
                        throw IOException("Restart required")
                    }
                    403,
                    404,
                    410 -> error("This edition is no longer available. Choose a newer one.")
                    else -> throw IOException("HTTP $response")
                }
            connection.inputStream.use { input ->
                if (!append) {
                    clear()
                    val token =
                        connection.getHeaderField("ETag")?.takeIf { it.startsWith('"') }
                            ?: connection.getHeaderField("Last-Modified")
                    if (token != null) validator.writeText(token)
                }
                copyStream(input, append, report)
            }
        } finally {
            connection.disconnect()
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

    suspend fun copyLocal(open: () -> InputStream, report: (Long, Long) -> Unit) {
        val offset = part.length()
        if (offset >= 80) {
            open().use { input ->
                val resume =
                    input is FileInputStream &&
                        try {
                            matchesPrefix(input, offset)
                        } catch (_: IOException) {
                            false
                        }
                if (resume) {
                    report(offset, input.channel.size())
                    copyStream(input, true, report)
                    return
                }
            }
        }
        open().use { copyStream(it, false, report) }
    }

    suspend fun copyStream(input: InputStream, append: Boolean, report: (Long, Long) -> Unit) {
        val start = if (append) part.length() else 0
        var total = start
        var limit =
            if (start >= 80) part.inputStream().use { zimLength(it.readBytesExactly(80)) } else 0L
        val buf = ByteArray(256 * 1024)
        var nextCheck = 0L
        FileOutputStream(part, append).use { out ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                if (limit > 0 && n > limit - total)
                    throw InvalidArchive("Unexpected data after archive")
                out.write(buf, 0, n)
                total += n
                if (limit == 0L && total >= 80)
                    limit = part.inputStream().use { zimLength(it.readBytesExactly(80)) }
                if (total >= nextCheck) {
                    // Require real free space, without evicting another app's cache to fit a ZIM.
                    @Suppress("UsableSpace") val remaining = part.usableSpace
                    check(remaining - 16_000_000 > limit - total) {
                        "Not enough storage. Free space and retry."
                    }
                    nextCheck = total + 16_000_000
                }
                report(total, limit)
            }
            out.fd.sync()
        }
        if (limit == 0L || total != limit) throw EOFException("Incomplete archive")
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
