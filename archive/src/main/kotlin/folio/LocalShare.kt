package folio

import io.folio.reader.byteWindow
import java.io.*
import java.net.*
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import kotlin.concurrent.thread

internal fun lanAddress(): InetAddress =
    NetworkInterface.getNetworkInterfaces()
        .toList()
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
        .sortedByDescending { it.name.startsWith("wlan") }
        .flatMap { it.inetAddresses.toList() }
        .first { it is Inet4Address && it.isSiteLocalAddress }

internal fun shareDisposition(title: String): String {
    val stem = title.replace(Regex("[^\\p{L}\\p{N} _-]+"), " ").trim().take(60).trim()
        .ifEmpty { "collection" }
    val name = "Folio - $stem.zim"
    val ascii = name.replace(Regex("[^a-zA-Z0-9 _.-]"), "_")
    val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    return "attachment; filename=\"$ascii\"; filename*=UTF-8''$encoded"
}

internal class LocalShare(
    selection: List<SharedArchive>,
    address: InetAddress,
    minutes: Int = 15,
    private val reading: Boolean = false,
) : Closeable {
    constructor(file: File, address: InetAddress, title: String = "collection", minutes: Int = 15) :
        this(listOf(SharedArchive(file, title)), address, minutes)
    init { require(minutes in setOf(15, 60, 180)) }
    private val archives = selection.toList()
    private val root = "/" + UUID.randomUUID() + "/"
    private val catalog = if (reading || archives.size > 1) nearbyCatalog(archives, reading) else null
    private val routes = archives.mapIndexed { index, archive ->
        (root + if (catalog == null) "collection.zim" else "$index.zim") to archive
    }.toMap()
    private val sent = AtomicLong()
    private val transfers = ConcurrentHashMap<Socket, AtomicLong>()
    val bytesSent get() = sent.get()
    val activeTransfers get() = transfers.size
    val isRunning get() = running.get()
    private val running = AtomicBoolean(true)
    private val path = if (catalog == null) root + "collection.zim" else root
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val listener =
        ServerSocket().apply {
            require(archives.isNotEmpty() && (address.isSiteLocalAddress || address.isLoopbackAddress))
            bind(InetSocketAddress(address, 0), 4)
        }
    val url = "http://${address.hostAddress}:${listener.localPort}$path"
    private val timer =
        ScheduledThreadPoolExecutor(1, ThreadFactory { r ->
            Thread(r, "Folio timeout").apply { isDaemon = true }
        }).apply {
            // A stopped session must release its expiry task and archive references immediately.
            setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
            removeOnCancelPolicy = true
        }

    internal fun awaitTimerShutdown(timeout: Long, unit: TimeUnit) = timer.awaitTermination(timeout, unit)

    init {
        timer.schedule({ close() }, minutes.toLong(), TimeUnit.MINUTES)
        // Read timeouts cannot interrupt a stalled socket write. One timer per
        // session also avoids accumulating scheduled jobs for short range requests.
        // Avoid replaying missed sweeps in a burst when Android unfreezes the process.
        timer.scheduleWithFixedDelay({
            for ((socket, activity) in transfers) {
                if (System.nanoTime() - activity.get() > TimeUnit.SECONDS.toNanos(60))
                    runCatching { socket.close() }
            }
        }, 15, 15, TimeUnit.SECONDS)
        thread(isDaemon = true, name = "Folio share") {
            try {
                while (running.get()) {
                    val socket = listener.accept()
                    clients.add(socket)
                    if (
                        !running.get() ||
                            clients.size > 3 ||
                            !(socket.inetAddress.isSiteLocalAddress ||
                                socket.inetAddress.isLoopbackAddress)
                    ) {
                        clients.remove(socket)
                        socket.close()
                        continue
                    }
                    thread(isDaemon = true, name = "Folio transfer") {
                        try {
                            socket.use { serve(it) }
                        } catch (_: IOException) {} finally {
                            clients.remove(socket)
                        }
                    }
                }
            } catch (_: IOException) {} finally {
                close()
            }
        }
    }

    override fun close() {
        if (!running.compareAndSet(true, false)) return
        timer.shutdown()
        runCatching { listener.close() }
        clients.forEach { runCatching { it.close() } }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 5000
        val input = socket.getInputStream().buffered()
        val output = socket.getOutputStream()
        fun headers(status: String, extra: String = "") {
            output.write(
                "HTTP/1.1 $status\r\nCache-Control: no-store\r\nConnection: close\r\n$extra\r\n"
                    .encodeToByteArray()
            )
        }
        val request = StringBuilder()
        // Bound total header time even when a peer keeps resetting the read timeout.
        val startedAt = System.nanoTime()
        val budget = TimeUnit.SECONDS.toNanos(5)
        while (!request.endsWith("\r\n\r\n")) {
            if (request.length >= 8192) return
            if (input.available() == 0) {
                val remaining = budget - (System.nanoTime() - startedAt)
                if (remaining <= 0) return
                socket.soTimeout = TimeUnit.NANOSECONDS.toMillis(remaining).toInt().coerceAtLeast(1)
            }
            val b = input.read()
            if (b < 0) return
            request.append(b.toChar())
        }
        val lines = request.toString().lines()
        val verb = lines.first().substringBefore(' ')
        val target = lines.first().substringAfter(' ').substringBefore(' ')
        if (verb != "GET" && verb != "HEAD") return headers("404 Not Found")
        fun stream(size: Long, mime: String, disposition: String, source: (Long, Long) -> InputStream) {
            val ranges = lines.filter { it.startsWith("Range:", true) }
            val range = ranges.firstOrNull()?.substringAfter(':')?.trim()?.lowercase()
            val window = byteWindow(range, size)
            if (ranges.size > 1 || (window == null && range != null))
                return headers("416 Range Not Satisfiable", "Content-Range: bytes */$size\r\n")
            val start = window?.first ?: 0L
            var left = if (window == null) 0 else window.last - start + 1
            val partial = if (range == null) "" else "Content-Range: bytes $start-${window!!.last}/$size\r\n"
            headers(
                if (range == null) "200 OK" else "206 Partial Content",
                partial + "Content-Type: $mime\r\nContent-Disposition: $disposition\r\n" +
                    "X-Content-Type-Options: nosniff\r\nContent-Security-Policy: default-src 'none'\r\n" +
                    "Accept-Ranges: bytes\r\nContent-Length: $left\r\n",
            )
            if (verb == "HEAD" || left == 0L) return
            val lastWrite = AtomicLong(System.nanoTime())
            transfers[socket] = lastWrite
            try {
                source(start, left).use { data ->
                    val buffer = ByteArray(128 * 1024)
                    while (left > 0 && running.get()) {
                        val count = data.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        lastWrite.set(System.nanoTime())
                        sent.addAndGet(count.toLong())
                        left -= count
                    }
                }
            } finally {
                transfers.remove(socket)
            }
        }
        fun respond(response: NearbyResponse, status: String = "200 OK") {
            headers(status, "Content-Type: ${response.mime}\r\n" +
                "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; img-src 'self'; media-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'\r\n" +
                "Referrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nContent-Length: ${response.bytes.size}\r\n")
            if (verb == "GET") output.write(response.bytes)
        }
        if (catalog != null && target == root)
            return respond(NearbyResponse("text/html; charset=utf-8", catalog))
        if (reading && target.startsWith(root + "read/")) {
            val index = target.removePrefix(root + "read/").substringBefore('?').toIntOrNull()
                ?: return headers("404 Not Found")
            val item = archives.getOrNull(index) ?: return headers("404 Not Found")
            if (!item.unchanged()) return headers("410 Gone")
            val query = target.substringAfter('?', "")
            if (query.startsWith("media=")) {
                var started = false
                try {
                    item.file.inputStream().use { input ->
                        LocalZim(input).use { zim ->
                            val name = URLDecoder.decode(query.removePrefix("media="), "UTF-8")
                            require(name.length <= 2048)
                            val mime = zim.mime(name).lowercase()
                            if (mime !in nearbyMediaTypes) return headers("415 Unsupported Media Type")
                            val raw = zim.media(name)
                            if (raw != null) {
                                started = true
                                stream(raw.second, mime, "inline", zim::mediaStream)
                            } else {
                                zim.compressedMedia(name, {
                                    if (!running.get() || socket.isClosed) throw InterruptedIOException()
                                }) { size, source ->
                                    started = true
                                    stream(size, mime, "inline", source)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (!started) headers("404 Not Found")
                }
                return
            }
            val response = try {
                nearbyRead(item, query)
            } catch (_: Exception) {
                return respond(NearbyResponse("text/html; charset=utf-8",
                    """<!doctype html><meta name="viewport" content="width=device-width"><title>Folio</title>
                    <p>This entry is unavailable in browser reading mode. Download the collection to open it in Folio.</p>
                    <a href="../">Return to collections</a>""".encodeToByteArray()), "404 Not Found")
            }
            return respond(response)
        }
        val selected = routes[target] ?: return headers("404 Not Found")
        if (!selected.unchanged()) return headers("410 Gone")
        selected.file.inputStream().use { file ->
            stream(file.channel.size(), "application/x-zim", selected.disposition) { start, _ ->
                file.channel.position(start)
                file
            }
        }
    }
}
