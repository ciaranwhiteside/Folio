package folio

import com.github.luben.zstd.ZstdInputStream
import io.folio.reader.readerMime
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.channels.Channels
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.jsoup.Jsoup

// Each WebView request owns a separate archive cursor. Share the XZ memory budget.
private val xzSlot = Semaphore(1, true)
// A slow receiver must not occupy the local reader's XZ slot. Limit shared
// decoding to one stream across sessions, including Zstandard dictionaries.
private val sharedMediaSlot = Semaphore(1, true)
private typealias MediaWindow = (Long, (Long, Long) -> InputStream) -> Unit

private val smallWords = setOf("a", "an", "and", "at", "by", "for", "in", "of", "on", "or", "the", "to", "with")

/**
 * Reads a seekable file descriptor without needing its filesystem path. Each instance owns one
 * cursor.
 */
class LocalZim(
    private val source: FileInputStream,
    private val fallback: String = "Linked archive",
) : Closeable {
    constructor(file: File) : this(FileInputStream(file), file.nameWithoutExtension)

    private val channel = source.channel
    private var input = DataInputStream(source)

    private fun seek(offset: Long, buffered: Boolean = false) {
        channel.position(offset)
        input = DataInputStream(if (buffered) BufferedInputStream(source, 1024) else source)
    }

    override fun close() = source.close()

    private fun bytes(n: Int) = ByteArray(n).also { input.readFully(it) }

    private fun number(at: Long): Long {
        require(at >= 0 && at <= channel.size() - 8)
        seek(at)
        return java.lang.Long.reverseBytes(input.readLong())
    }

    private fun string(): String {
        val out = ByteArrayOutputStream()
        while (out.size() < 65536) {
            val c = input.readUnsignedByte()
            if (c == 0) return out.toByteArray().decodeToString()
            out.write(c)
        }
        error("Invalid ZIM text")
    }

    private val header by lazy {
        seek(0)
        ByteBuffer.wrap(bytes(80)).order(LITTLE_ENDIAN).also {
            require(
                it.getInt(0) == 0x044d495a && when (it.getShort(4).toInt()) {
                    5 -> it.getShort(6).toInt() == 0
                    6 -> it.getShort(6) >= 0
                    else -> false
                }
            )
            require(it.getLong(72) + 16 == channel.size())
        }
    }
    private val legacy by lazy { header.getShort(6).toInt() == 0 }
    private val articleNamespace get() = if (legacy) 'A' else 'C'

    // Keep the namespace in legacy reader URLs so ../I/image and ../-/style resolve.
    private fun Entry.readerPath(): String =
        if (legacy) key.first() + "/" + key.drop(1) else key.drop(1)

    private val types by lazy {
        seek(header.getLong(56))
        buildList {
            while (size < 4096) {
                val mime = string()
                if (mime.isEmpty()) break
                add(mime)
            }
        }
    }
    internal val descriptor
        get() = source.fd

    val fileSize
        get() = channel.size()

    val entryCount
        get() = count

    private val count
        get() = header.getInt(24)

    val id by lazy { "zim-" + (8..23).joinToString("") { "%02x".format(header.get(it)) } }

    private data class Entry(
        val mime: Int,
        val first: Int,
        val second: Int,
        val key: String,
        val title: String,
    )

    private fun entry(index: Int): Entry {
        require(index in 0 until count)
        seek(number(header.getLong(32) + 8L * index), true)
        return readEntry()
    }

    private fun readEntry(): Entry {
        val data = ByteBuffer.wrap(bytes(12)).order(LITTLE_ENDIAN)
        val mime = data.getShort(0).toInt() and 65535
        val second = if (mime == 65535) -1 else Integer.reverseBytes(input.readInt())
        val name = string()
        val title = string().ifEmpty { name.replace('_', ' ') }
        return Entry(mime, data.getInt(8), second, data.get(3).toInt().toChar() + name, title)
    }

    private fun resolve(index: Int): Entry = resolve(entry(index))

    private fun resolve(initial: Entry): Entry {
        var current = initial
        repeat(16) {
            if (current.mime != 65535) return current
            current = entry(current.first)
        }
        error("Circular redirect")
    }

    // Valid UTF-8 sorts by code point. JVM string order instead puts supplementary
    // characters before U+E000..U+FFFF, which can send binary search the wrong way.
    private fun precedes(left: String, right: String): Boolean {
        var i = 0
        while (i < left.length && i < right.length) {
            val a = left.codePointAt(i)
            val b = right.codePointAt(i)
            if (a != b) return a < b
            i += Character.charCount(a)
        }
        return left.length < right.length
    }

    private fun lower(key: String, probes: MutableMap<Int, Entry>? = null): Int {
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = lo + (hi - lo) / 2
            val row = probes?.get(mid) ?: entry(mid).also {
                // Bound transient memory even for malformed archives with very long titles.
                if (probes != null && probes.size < 256 && it.key.length + it.title.length <= 1024)
                    probes[mid] = it
            }
            if (precedes(row.key, key)) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun copyEntry(path: String, out: OutputStream, limit: Long, check: () -> Unit) {
        blob(target(path), out, limit, check = check)
    }

    // One bounded decompressed cluster per indexing cursor. Reader and media paths
    // keep streaming individual blobs without allocating an indexing buffer.
    private class IndexCluster {
        private val bytes = ByteArray(2 * 1024 * 1024)
        private val offsets = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        private var cluster = -1
        private var table = 0
        private var size = 0

        fun get(e: Entry): ByteArray? {
            if (cluster != e.first) return null
            require(e.second < table / 4 - 1)
            val start = offsets.getInt(e.second * 4)
            val end = offsets.getInt(e.second * 4 + 4)
            require(start in table..size && end in start..size)
            return bytes.copyOfRange(start, end)
        }

        fun load(e: Entry, data: DataInputStream): ByteArray? {
            cluster = -1
            data.readFully(bytes, 0, 4)
            table = offsets.getInt(0)
            require(table >= 8 && table % 4 == 0)
            if (table > 65536) return null
            data.readFully(bytes, 4, table - 4)
            size = offsets.getInt(table - 4)
            if (size !in table..bytes.size) return null
            data.readFully(bytes, table, size - table)
            cluster = e.first
            return get(e)
        }
    }

    private var indexCluster: IndexCluster? = null
    private var lastIndexCluster = -1

    private fun blob(
        e: Entry,
        out: OutputStream? = null,
        limit: Long = 8_000_000,
        indexing: Boolean = false,
        check: () -> Unit = {},
        window: MediaWindow? = null,
    ): ByteArray {
        require(e.first in 0 until header.getInt(28) && e.second >= 0)
        // Directory order can be unrelated to cluster order. Only read ahead after
        // consecutive requests for the same cluster, retaining a previous hit across gaps.
        val repeated = indexing && lastIndexCluster == e.first
        if (indexing) {
            lastIndexCluster = e.first
            indexCluster?.get(e)?.let { return it }
        }
        val offset = number(header.getLong(48) + e.first * 8L)
        seek(offset)
        val kind = input.readUnsignedByte()
        val width = if (kind and 16 == 0) 4 else 8
        if (window != null) {
            require((kind and 15) in 4..5)
            while (!sharedMediaSlot.tryAcquire(50, TimeUnit.MILLISECONDS)) check()
            try {
                check()
                return decodeBlob(e, kind, width, out, limit, check, false, window)
            } finally {
                sharedMediaSlot.release()
            }
        }
        if (kind and 15 != 4) return decodeBlob(e, kind, width, out, limit, check, repeated)
        while (!xzSlot.tryAcquire(50, TimeUnit.MILLISECONDS)) check()
        try {
            check()
            return decodeBlob(e, kind, width, out, limit, check, repeated)
        } finally {
            xzSlot.release()
        }
    }

    private fun decodeBlob(
        e: Entry, kind: Int, width: Int, out: OutputStream?, limit: Long, check: () -> Unit, indexing: Boolean,
        window: MediaWindow? = null,
    ): ByteArray {
        val raw = Channels.newInputStream(channel)
        val stream =
            when (kind and 15) {
                0,
                1 -> raw
                // Stop at one cluster and keep ownership of the archive channel.
                4 -> org.tukaani.xz.SingleXZInputStream(
                    object : BufferedInputStream(raw, 32768) {
                        override fun close() {}
                    },
                    65 * 1024, // 64 MiB dictionary plus decoder bookkeeping, in KiB
                )
                5 ->
                    ZstdInputStream(
                            object : FilterInputStream(raw) {
                                override fun close() {}
                            }
                        )
                        .setLongMax(26)
                else -> error("Unsupported compression")
            }
        try {
            val data = if (indexing && width == 4 && (kind and 15) in 4..5) {
                val buffered = DataInputStream(BufferedInputStream(stream))
                buffered.mark(65536)
                val cache = indexCluster ?: IndexCluster().also { indexCluster = it }
                cache.load(e, buffered)?.let { return it }
                // Large clusters fall back to the normal bounded streaming path.
                buffered.reset()
                buffered
            } else DataInputStream(stream)
            fun readOffset() =
                if (width == 4) Integer.reverseBytes(data.readInt()).toLong()
                else java.lang.Long.reverseBytes(data.readLong())
            val skip = width.toLong() * e.second
            require(skip in 0..32_000_000)
            fun advance(delta: Long) {
                var left = delta
                while (left > 0) {
                    check()
                    val n = data.skip(minOf(left, 262144L))
                    if (n <= 0) {
                        if (data.read() == -1) throw EOFException()
                        left--
                    } else left -= n
                }
            }
            advance(skip)
            val begin = readOffset()
            val size = readOffset() - begin
            if (size > limit) throw EOFException("limit")
            require(size >= 0 && begin in (skip + 2 * width)..128_000_000)
            if (window != null) {
                var opened = false
                window(size) { start, length ->
                    require(!opened && start >= 0 && length >= 0 && start <= size - length)
                    opened = true
                    advance(begin - skip - 2 * width + start)
                    bounded(data, length)
                }
                return byteArrayOf()
            }
            advance(begin - skip - 2 * width)
            if (out == null) return ByteArray(size.toInt()).also { data.readFully(it) }
            val buf = ByteArray(65536)
            var left = size
            while (left > 0) {
                check()
                val n = minOf(left, buf.size.toLong()).toInt()
                data.readFully(buf, 0, n)
                out.write(buf, 0, n)
                left -= n
            }
            return byteArrayOf()
        } finally {
            if (stream !== raw) stream.close()
        }
    }

    fun describe(): Book {
        val idx = lower("MTitle")
        val title =
            if (idx < count && entry(idx).key == "MTitle") blob(resolve(idx)).decodeToString()
            else fallback
        val isMap =
            runCatching {
                    val name = lower("MName")
                    name < count &&
                        entry(name).key == "MName" &&
                        blob(resolve(name), limit = 512).decodeToString().startsWith("maps_") &&
                        mapRegion(canonical("")) != null
                }
                .getOrDefault(false)
        return Book(
            id,
            title,
            channel.size().sizeLabel() + if (isMap) " · Offline map" else " · ZIM",
        )
    }

    private val articleTypes by lazy {
        BooleanArray(types.size) { readerMime(types[it]) == "text/html" }
    }

    private fun Entry.isArticle() = articleTypes.getOrNull(mime) == true

    // Index scans alternate between the pointer table, directory and article clusters.
    // Read the two metadata streams independently without disturbing the blob cursor.
    private inner class Window {
        val buffer: ByteBuffer = ByteBuffer.allocate(65536).order(LITTLE_ENDIAN)
        private var base = -1L

        fun at(offset: Long, needed: Int): Int {
            require(offset >= 0)
            if (base < 0 || offset < base || offset - base > buffer.limit() - needed) {
                base = -1L
                buffer.clear()
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer, offset + buffer.position()) <= 0) break
                }
                buffer.flip()
                if (buffer.remaining() < needed) throw EOFException()
                base = offset
            }
            return (offset - base).toInt()
        }
    }

    private val pointers by lazy { Window() }
    private val directory by lazy { Window() }

    internal fun indexEntry(index: Int): Triple<String, String, ByteArray>? {
        require(index in 0 until count)
        val pointer = pointers.at(header.getLong(32) + 8L * index, 8)
        val offset = pointers.buffer.getLong(pointer)
        val pos = directory.at(offset, 4)
        val buf = directory.buffer
        val mime = buf.getShort(pos).toInt() and 65535
        if (mime == 65535 || buf.get(pos + 3) != articleNamespace.code.toByte() ||
            articleTypes.getOrNull(mime) != true) return null
        input = DataInputStream(ByteArrayInputStream(buf.array(), pos, buf.limit() - pos))
        val row = try {
            readEntry()
        } catch (_: EOFException) {
            // A path or title straddles the window. The normal reader handles long strings.
            entry(index)
        }
        return Triple(row.readerPath(), row.title, blob(row, limit = 6000000, indexing = true))
    }

    internal fun mapPlaces(query: String): List<String> = buildList {
        val q = query.trim()
        for (name in
            listOf(q, q.lowercase().replaceFirstChar { it.uppercase() }, q.uppercase())
                .distinct()) {
            val prefix = "Csearch/$name"
            val first = lower(prefix)
            for (i in first until minOf(count, first + 12)) {
                val key = entry(i).key
                if (!key.startsWith(prefix)) break
                val label = key.removePrefix("Csearch/")
                if (label.length in 1..150 && label !in this) add(label)
                if (size == 12) return@buildList
            }
        }
    }

    // Binary search the sorted path directory, then read a small window around
    // the insertion point. No article bodies or full index scans for corrections.
    fun nearbyTitles(book: String, query: String): List<Page> {
        val q = query.trim().lowercase()
        require(q.length in 3..80)
        val found = linkedMapOf<String, Page>()
        for (key in
            listOf(q, q.replaceFirstChar { it.uppercase() })
                .flatMap { listOf(it, it.replace(' ', '_')) }
                .distinct()) {
            val center = lower("$articleNamespace$key")
            for (i in maxOf(0, center - 20) until minOf(count, center + 20)) {
                val e = entry(i)
                if (e.key.startsWith(articleNamespace) && (e.mime == 65535 || e.isArticle())) {
                    val path = e.readerPath()
                    found[path] = Page(book, path, e.title)
                }
            }
        }
        return found.values.toList()
    }

    fun search(query: String, limit: Int = 30, checkActive: () -> Unit = {}): List<Page> {
        require(limit in 1..LIBRARY_LIMIT + 1)
        val original = query.trim()
        if (original.isEmpty()) return emptyList()
        val spaced = java.text.Normalizer.normalize(original, java.text.Normalizer.Form.NFC)
            .split(Regex("[\\s_\\p{Zs}]+")).joinToString(" ")
        val lowerCase = spaced.lowercase()
        val keys = linkedSetOf(original.replace(' ', '_'), original)
        // Archives use both literal spaces and underscores. Probe common title forms
        // with binary searches, without scanning or building an index at startup.
        fun addForm(text: String) {
            keys.add(text.replace(' ', '_'))
            keys.add(text)
        }
        addForm(spaced)
        addForm(lowerCase)
        addForm(lowerCase.replaceFirstChar { it.titlecase() })
        if (' ' in lowerCase) {
            val words = lowerCase.split(' ')
            addForm(words.joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } })
            addForm(words.mapIndexed { index, word ->
                if (index > 0 && word in smallWords) word else word.replaceFirstChar { it.titlecase() }
            }.joinToString(" "))
        }
        val result = linkedMapOf<String, Page>()
        // Case and spacing variants share binary search paths. Cache only probes for this query.
        val probes = HashMap<Int, Entry>()
        for (prefix in keys) {
            checkActive()
            val key = "$articleNamespace$prefix"
            val start = lower(key, probes)
            for (i in start until start + minOf(count - start, maxOf(50, limit * 2))) {
                if ((i - start) % 32 == 0) checkActive()
                val e = probes[i] ?: entry(i)
                if (!e.key.startsWith(key)) break
                if (e.mime == 65535 || e.isArticle()) {
                    if (result.size < 16) rememberEntry(e.key, e)
                    result[e.key] = Page(id, e.readerPath(), e.title)
                }
                if (result.size >= limit) return result.values.toList()
            }
        }
        return result.values.toList()
    }

    // One archive cursor owns this cache. Never retain article bytes or share entries across files.
    private val recent = LinkedHashMap<String, Entry>(32, 0.75f, true)

    private fun rememberEntry(key: String, row: Entry) {
        if (key.length + row.key.length + row.title.length > 1024) return
        recent[key] = row
        if (recent.size > 32) recent.remove(recent.keys.first())
    }

    private fun target(path: String): Entry {
        if (path.isEmpty()) return resolve(header.getInt(64))
        val key = when {
            !legacy -> "C$path"
            path.getOrNull(1) == '/' && path.first() in "AIJ-" -> path.first() + path.drop(2)
            else -> "A$path"
        }
        val row = recent[key] ?: run {
            val i = lower(key)
            require(i < count)
            entry(i).also { require(it.key == key) }
        }
        return resolve(row).also { rememberEntry(key, it) }
    }

    // Read a window of the title listing without materialising a multi-million-entry index.
    fun titles(start: Int): Pair<Int, List<Pair<String, String>>> {
        val key = "Xlisting/titleOrdered/v1"
        val index = lower(key)
        val listing = if (index < count && entry(index).key == key) entry(index) else null
        val range = listing?.let { rawRange(it) }
        val total =
            if (range == null) count else (range.second / 4).coerceAtMost(count.toLong()).toInt()
        require(start in 0..total)
        val rows = buildList {
            for (i in start until start + minOf(48, total - start)) {
                val id =
                    if (range == null) i
                    else {
                        seek(range.first + i * 4L)
                        Integer.reverseBytes(input.readInt())
                    }
                val e = entry(id)
                if (e.key.startsWith(articleNamespace) && (range != null || e.isArticle()))
                    add(e.readerPath() to e.title)
            }
        }
        return total to rows
    }

    // A fresh LocalZim owns the cursor for each stream. Never copy a whole video into memory.
    private fun rawRange(e: Entry): Pair<Long, Long>? {
        require(e.first in 0 until header.getInt(28) && e.second >= 0)
        val offset = number(header.getLong(48) + e.first * 8L)
        seek(offset)
        val kind = input.readUnsignedByte()
        if ((kind and 15) !in 0..1) return null
        val width = if (kind and 16 == 0) 4 else 8
        val skip = e.second.toLong() * width
        require(skip in 0..32_000_000 && offset in 0 until channel.size())
        seek(offset + 1 + skip)
        fun boundary() =
            if (width == 4) Integer.reverseBytes(input.readInt()).toLong() and 0xffffffffL
            else java.lang.Long.reverseBytes(input.readLong())
        val first = boundary()
        val end = boundary()
        require(first >= skip + 2 * width && end in first..(channel.size() - offset - 1))
        return (offset + 1 + first) to (end - first)
    }

    fun mime(path: String) = types[target(path).mime].substringBefore(';')

    fun media(path: String): Pair<String, Long>? {
        val item = target(path)
        val type = types[item.mime].substringBefore(';')
        if (!type.startsWith("video/") && !type.startsWith("audio/")) return null
        val (offset, length) = rawRange(item) ?: return null
        seek(offset)
        return type to length
    }

    suspend fun withMedia(path: String, setSource: suspend (FileDescriptor, Long, Long) -> Unit) {
        val (_, length) = requireNotNull(media(path))
        setSource(source.fd, channel.position(), length)
    }

    fun mediaStream(skip: Long, length: Long): InputStream {
        require(skip >= 0 && length >= 0 && skip <= channel.size() - channel.position() - length)
        channel.position(channel.position() + skip)
        return bounded(source, length)
    }

    internal fun compressedMedia(
        path: String, check: () -> Unit, serve: (Long, (Long, Long) -> InputStream) -> Unit,
    ) {
        val item = target(path)
        require(types[item.mime].substringBefore(';').lowercase() in nearbyMediaTypes)
        blob(item, limit = 512L * 1024 * 1024, check = check, window = serve)
    }

    private fun bounded(input: InputStream, length: Long): InputStream {
        return object : FilterInputStream(input) {
            var remaining = length

            override fun read(): Int {
                if (remaining == 0L) return -1
                return super.read().also { if (it >= 0) remaining-- }
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (remaining == 0L) return -1
                return super.read(b, off, minOf(remaining, len.toLong()).toInt()).also {
                    if (it > 0) remaining -= it
                }
            }

            override fun skip(n: Long) = super.skip(minOf(n, remaining)).also { remaining -= it }

            override fun available() = minOf(remaining, super.available().toLong()).toInt()
        }
    }

    fun canonical(path: String) = target(path).readerPath()

    fun resource(path: String): Pair<String, ByteArray> {
        val e = target(path)
        return types[e.mime] to blob(e)
    }

    fun random(): Page? {
        repeat(100) {
            val e = entry(kotlin.random.Random.nextInt(count))
            if (e.key.startsWith(articleNamespace) && e.isArticle()) return Page(id, e.readerPath(), e.title)
        }
        return null
    }

    fun article(path: String): Pair<String, String> {
        val e = target(path)
        require(e.isArticle())
        val doc = Jsoup.parse(blob(e).decodeToString())
        doc.select("style,script,nav,footer,aside,noscript").remove()
        return doc.title().ifBlank { e.title } to
            doc.body()
                .wholeText()
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")
    }
}
