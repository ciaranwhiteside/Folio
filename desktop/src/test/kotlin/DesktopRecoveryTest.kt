import folio.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assume.assumeTrue

class DesktopRecoveryTest {
    private val source = File("../build/climate.zim")
    private val item =
        Listing("Climate", "https://example.invalid/climate.zim", source.length(), "")

    @Test
    fun confirmedRestartKeepsTheTicketAndRejectsStaleConfirmation() = runBlocking<Unit> {
        assumeTrue(source.isFile)
        val dir = java.nio.file.Files.createTempDirectory("folio-edition").toFile()
        val mirror = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, String?>>()
        try {
            mirror.createContext("/archive") { exchange ->
                exchange.use {
                    requests.add(it.requestHeaders.getFirst("Range") to it.requestHeaders.getFirst("If-Range"))
                    it.responseHeaders.add("ETag", "\"new\"")
                    it.sendResponseHeaders(200, source.length())
                    source.inputStream().use { stream -> stream.copyTo(it.responseBody) }
                }
            }
            mirror.start()
            val url = java.net.URI("http://127.0.0.1:${mirror.address.port}/archive").toURL()
            val attempts = AtomicInteger()
            val registered = CompletableDeferred<File>()
            fun openQueue() = DesktopTransfers(dir, { file, _ -> registered.complete(file) }) { stage, _, report ->
                val validator = File(stage.part.path + ".validator")
                if (attempts.incrementAndGet() == 1) {
                    val prefix = source.inputStream().use { it.readNBytes(300000) }
                    // Same header, length and last 64 KiB, different earlier content.
                    prefix[1024] = (prefix[1024].toInt() xor 1).toByte()
                    stage.part.writeBytes(prefix)
                    validator.writeText("\"old\"")
                } else {
                    check(!stage.part.exists() && !validator.exists())
                }
                stage.fetchFrom({ url.openConnection() as java.net.HttpURLConnection }, report)
            }
            val first = openQueue()
            first.enqueue(item, false)
            val failed = withTimeout(5000) { first.tasks.first { it.singleOrNull()?.canRestart == true }.single() }
            val queue = openQueue()
            val restored = queue.tasks.value.single()
            assertTrue(restored.canRestart, "Restart action disappeared after relaunch")
            assertEquals(failed.status, restored.status)
            assertEquals(300000L, failed.retained)
            queue.restart(restored.copy(retained = 1))
            assertEquals(restored, queue.tasks.value.single())
            queue.restart(restored)
            withTimeout(15000) { queue.tasks.first { it.isEmpty() } }
            assertEquals(2, attempts.get())
            assertEquals(listOf("bytes=234464-" to "\"old\"", null to null), requests.toList())
            assertEquals(source.length(), registered.await().length())
            assertEquals(listOf(registered.await()), dir.listFiles()!!.toList())
        } finally {
            mirror.stop(0)
            dir.deleteRecursively()
        }
    }

    @Test
    fun staleConflictCannotDiscardAnUpdatedPrefix() = runBlocking<Unit> {
        val dir = java.nio.file.Files.createTempDirectory("folio-new-prefix").toFile()
        try {
            val attempts = AtomicInteger()
            fun queue() = DesktopTransfers(dir, { _, _ -> error("Unexpected registration") }) { stage, _, _ ->
                attempts.incrementAndGet()
                stage.part.writeBytes(ByteArray(4096))
                throw io.folio.reader.EditionChanged()
            }
            val original = queue()
            original.enqueue(item, false)
            withTimeout(5000) { original.tasks.first { it.singleOrNull()?.canRestart == true } }
            val restored = queue()
            val pending = restored.tasks.value.single()
            assertTrue(pending.canRestart)
            val part = dir.listFiles()!!.single { it.extension == "part" }
            val timestamp = part.lastModified()
            val updated = ByteArray(4096) { 42 }
            part.writeBytes(updated)
            assertTrue(part.setLastModified(timestamp))
            restored.restart(pending)
            val result = withTimeout(5000) {
                restored.tasks.first { it.single().paused && !it.single().canRestart }.single()
            }
            assertContains(result.status, "Saved bytes changed")
            assertContentEquals(updated, part.readBytes())
            assertEquals(1, attempts.get())
            val again = queue()
            assertFalse(again.tasks.value.single().canRestart)
            again.cancel(item.url)
            withTimeout(5000) { again.tasks.first { it.isEmpty() } }
            assertTrue(dir.listFiles()!!.isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun pauseWhileWaitingForHeadersPreservesPrefix() = stalledMirror(false)

    @Test
    fun pauseWhileWaitingForBodyPreservesPrefix() = stalledMirror(true)

    private fun stalledMirror(body: Boolean) = runBlocking<Unit> {
        assumeTrue(source.isFile)
        val mirror = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val waiting = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        val stage = io.folio.reader.Staging(File.createTempFile("folio-pause", ".part"))
        val prefix = source.inputStream().use { it.readNBytes(300000) }
        try {
            stage.part.writeBytes(prefix)
            mirror.createContext("/archive") { exchange ->
                exchange.use {
                    if (body) {
                        it.sendResponseHeaders(200, source.length())
                        it.responseBody.write(prefix, 0, 4096)
                        it.responseBody.flush()
                    }
                    waiting.complete(Unit)
                    release.await(8, java.util.concurrent.TimeUnit.SECONDS)
                }
            }
            mirror.start()
            val url = java.net.URI("http://127.0.0.1:${mirror.address.port}/archive").toURL()
            val download = launch(Dispatchers.IO) {
                stage.fetchFrom({
                    (url.openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection).apply {
                        readTimeout = 6000
                    }
                }) { _, _ -> }
            }
            withTimeout(5000) { waiting.await() }
            if (body) delay(150)
            withTimeout(2000) { download.cancelAndJoin() }
            assertContentEquals(prefix, stage.part.readBytes())
        } finally {
            release.countDown()
            mirror.stop(0)
            stage.part.delete()
        }
    }

    @Test
    fun damagedValidatorRecoversAcrossAnotherDisconnect() = runBlocking<Unit> {
        assumeTrue(source.isFile)
        val archive = source.readBytes()
        val mirror = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val part = File.createTempFile("folio-reconnect", ".part")
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, String?>>()
        try {
            part.writeBytes(archive.copyOf(300000))
            File(part.path + ".validator").writeText("\"broken\nheader")
            mirror.createContext("/archive") { exchange ->
                exchange.use {
                    val range = it.requestHeaders.getFirst("Range")
                    requests.add(range to it.requestHeaders.getFirst("If-Range"))
                    val offset = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    it.responseHeaders.add("ETag", "\"replacement\"")
                    if (range != null) it.responseHeaders.add("Content-Range", "bytes $offset-${archive.lastIndex}/${archive.size}")
                    it.sendResponseHeaders(if (range == null) 200 else 206, (archive.size - offset).toLong())
                    it.responseBody.write(archive, offset, if (requests.size == 1) 700000 else archive.size - offset)
                    it.responseBody.flush()
                }
            }
            mirror.start()
            val url = java.net.URI("http://127.0.0.1:${mirror.address.port}/archive").toURL()
            suspend fun reconnect() = io.folio.reader.Staging(part).fetchFrom({
                (url.openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection).apply {
                    readTimeout = 3000
                    connectTimeout = 3000
                }
            }) { _, _ -> }
            assertFailsWith<java.io.IOException> { reconnect() }
            val saved = part.length()
            assertTrue(saved in 300001L..700000L)
            reconnect()
            assertEquals(listOf<Pair<String?, String?>>(null to null, "bytes=${saved - 65536}-" to "\"replacement\""), requests.toList())
            assertEquals("dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67",
                io.folio.reader.Staging(part).verify { _, _ -> })
        } finally {
            mirror.stop(0)
            io.folio.reader.Staging(part).clear()
        }
    }

    @Test
    fun cappedHttpMirrorResumesRealArchive() = runBlocking<Unit> {
        assumeTrue(source.isFile)
        val mirror = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val archive = source.readBytes()
        val offsets = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val stage = io.folio.reader.Staging(File.createTempFile("folio-capped", ".part"))
        try {
            stage.part.writeBytes(archive.copyOf(300000))
            mirror.createContext("/archive") { exchange ->
                exchange.use {
                    val start = it.requestHeaders.getFirst("Range").removePrefix("bytes=").removeSuffix("-").toInt()
                    offsets.add(start)
                    val end = minOf(archive.size, start + 524288)
                    it.responseHeaders.add("Content-Range", "bytes $start-${end - 1}/${archive.size}")
                    it.sendResponseHeaders(206, (end - start).toLong())
                    it.responseBody.write(archive, start, end - start)
                }
            }
            mirror.start()
            val url = java.net.URI("http://127.0.0.1:${mirror.address.port}/archive").toURL()
            stage.fetchFrom({
                check(offsets.size < 100)
                (url.openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection).apply {
                    readTimeout = 5000
                    connectTimeout = 5000
                }
            }) { _, total -> assertEquals(source.length(), total) }
            assertEquals(300000 - 65536, offsets.first())
            assertTrue(offsets.size > 2)
            assertTrue(offsets.zipWithNext().all { (a, b) -> b - a == 524288 - 65536 })
            assertEquals("dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67",
                stage.verify { _, _ -> })
        } finally {
            mirror.stop(0)
            stage.clear()
        }
    }

    @Test
    fun windowsLockedPartialRemainsRecoverableAboveTwoGiB() = runBlocking<Unit> {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val dir = java.nio.file.Files.createTempDirectory("folio-lock").toFile()
        try {
            val length = Int.MAX_VALUE.toLong() + 8192
            val queue = DesktopTransfers(dir, { _, _ -> false }) { stage, _, _ ->
                java.nio.channels.FileChannel.open(stage.part.toPath(),
                    java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE,
                    java.nio.file.StandardOpenOption.SPARSE).use { channel ->
                    channel.position(length - 1)
                    channel.write(java.nio.ByteBuffer.wrap(byteArrayOf(42)))
                }
                File(stage.part.path + ".validator").writeText("etag")
                error("Paused for lock test")
            }
            queue.enqueue(item.copy(bytes = length + 1), false)
            withTimeout(5000) { queue.tasks.first { it.singleOrNull()?.paused == true } }
            val part = dir.listFiles()!!.single { it.extension == "part" }
            val validator = File(part.path + ".validator")
            java.nio.file.Files.newByteChannel(part.toPath(), java.nio.file.StandardOpenOption.READ,
                com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE).use {
                queue.cancel(item.url)
                val failed = withTimeout(5000) {
                    queue.tasks.first { it.singleOrNull()?.let { t -> t.paused && t.removing } == true }.single()
                }
                assertEquals(length, failed.retained)
                assertEquals(length, part.length())
                assertEquals("etag", validator.readText())
            }
            val restarted = DesktopTransfers(dir, { _, _ -> false }) { _, _, _ -> error("Unexpected download") }
            val pending = restarted.tasks.value.single()
            assertTrue(pending.removing)
            assertEquals(length, pending.retained)
            restarted.cancel(item.url)
            withTimeout(5000) { restarted.tasks.first { it.isEmpty() } }
            assertTrue(dir.listFiles()!!.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun interruptedCancellationDoesNotRedownloadOrLoseTrackOfFiles() = runBlocking<Unit> {
        val dir = java.nio.file.Files.createTempDirectory("folio-remove").toFile()
        try {
            val queue = DesktopTransfers(dir, { _, _ -> error("Unexpected registration") }) { staging, _, _ ->
                staging.part.writeText("prefix")
                error("Paused for test")
            }
            queue.enqueue(item, false)
            withTimeout(5000) { queue.tasks.first { it.singleOrNull()?.paused == true } }
            val part = dir.listFiles()!!.single { it.extension == "part" }
            // A non-empty directory at the validator path makes cleanup fail on every host.
            val blocker = File(part.path + ".validator").apply { mkdir() }
            val sentinel = blocker.resolve("keep").apply { writeText("untouched") }
            queue.cancel(item.url)
            val failed = withTimeout(5000) {
                queue.tasks.first { it.singleOrNull()?.let { t -> t.paused && t.removing } == true }.single()
            }
            assertEquals(0L, failed.retained)
            assertEquals("untouched", sentinel.readText())
            assertTrue(File(part.path + ".removing").isFile)
            val downloads = AtomicInteger()
            val restarted = DesktopTransfers(dir, { _, _ -> false }) { _, _, _ -> downloads.incrementAndGet() }
            val pending = restarted.tasks.value.single()
            assertTrue(pending.removing && pending.paused)
            assertEquals(item.url, pending.catalogUrl)
            restarted.resume(item.url)
            restarted.enqueue(item, false)
            assertEquals(listOf(pending), restarted.tasks.value)
            assertTrue(sentinel.delete() && blocker.delete())
            restarted.cancel(item.url)
            withTimeout(5000) { restarted.tasks.first { it.isEmpty() } }
            assertEquals(0, downloads.get())
            assertTrue(dir.listFiles()!!.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun busyMirrorsLeaveSlotsForOtherDownloads() = runBlocking<Unit> {
        assumeTrue(source.isFile)
        val dir = java.nio.file.Files.createTempDirectory("folio-busy").toFile()
        try {
            val busy = AtomicInteger()
            val gate = CompletableDeferred<Unit>()
            val installed = CompletableDeferred<File>()
            val queue = DesktopTransfers(dir, { file, _ -> installed.complete(file) }) { stage, id, report ->
                if (id != item.url) {
                    if (busy.incrementAndGet() == 2) gate.complete(Unit)
                    gate.await()
                    source.inputStream().use { stage.part.writeBytes(it.readNBytes(100000)) }
                    throw io.folio.reader.MirrorBusy(180)
                }
                stage.copyLocal({ source.inputStream() }, report)
            }
            for (n in 1..2) queue.enqueue(item.copy(url = "https://example.invalid/$n.zim"), false)
            withTimeout(5000) { gate.await() }
            queue.enqueue(item, false)
            assertEquals(source.length(), withTimeout(15000) { installed.await() }.length())
            val paused = withTimeout(5000) {
                queue.tasks.first { rows -> rows.size == 2 && rows.all { it.paused } }
            }
            assertEquals(2, busy.get())
            assertTrue(paused.all { it.status.startsWith("Server busy") && it.retained == 100000L })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun storagePauseSurvivesRestartAndFinishesWithoutLosingPrefix() = runBlocking<Unit> {
        assumeTrue(source.isFile)
        val dir = java.nio.file.Files.createTempDirectory("folio-pressure").toFile()
        try {
            val attempts = AtomicInteger()
            val checkpoint = 310_000L
            val first = DesktopTransfers(dir, { _, _ -> error("Premature registration") }) { stage, _, report ->
                attempts.incrementAndGet()
                source.inputStream().use { stage.part.writeBytes(it.readNBytes(checkpoint.toInt())) }
                io.folio.reader.Staging(stage.part) { 0L }.copyLocal({ source.inputStream() }, report)
            }
            first.enqueue(item, false)
            val paused = withTimeout(5000) { first.tasks.first { it.singleOrNull()?.paused == true }.single() }
            assertEquals(1, attempts.get())
            assertEquals(checkpoint, paused.retained)
            assertTrue(paused.status.startsWith("Free at least "))
            val progress = mutableListOf<Long>()
            val installed = CompletableDeferred<File>()
            val restarted = DesktopTransfers(dir, { file, _ -> installed.complete(file) }) { stage, _, report ->
                stage.copyLocal({ source.inputStream() }) { done, size ->
                    progress.add(done)
                    report(done, size)
                }
            }
            assertEquals(checkpoint, restarted.tasks.value.single().retained)
            restarted.resume(item.url)
            withTimeout(20000) { restarted.tasks.first { it.isEmpty() } }
            assertEquals(checkpoint, progress.first())
            assertEquals(source.length(), installed.await().length())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun completedPartialResumesWithLegacyOrNewRecord() =
        runBlocking<Unit> {
            assumeTrue(source.isFile)
            for (legacy in listOf(false, true)) {
                val dir = java.nio.file.Files.createTempDirectory("folio-move").toFile()
                try {
                    val name =
                        java.util.UUID.nameUUIDFromBytes(item.url.encodeToByteArray()).toString()
                    val part = source.copyTo(dir.resolve("$name.part"))
                    val digest = io.folio.reader.Staging(part).verify { _, _ -> }
                    java.io.DataOutputStream(dir.resolve("$name.part.queue").outputStream()).use {
                        it.writeUTF(item.url)
                        it.writeUTF(item.title)
                        it.writeLong(item.bytes)
                        if (!legacy) it.writeUTF(digest)
                    }
                    val installed = CompletableDeferred<File>()
                    val queue =
                        DesktopTransfers(dir, { file, _ -> installed.complete(file) }) {
                            stage,
                            _,
                            report ->
                            stage.fetchFrom({ error("Unexpected network connection") }, report)
                        }
                    assertEquals(item.bytes, queue.tasks.value.single().retained)
                    queue.resume(item.url)
                    withTimeout(20000) { queue.tasks.first { it.isEmpty() } }
                    assertEquals(dir.resolve("$digest.zim"), installed.await())
                    assertEquals(1, dir.listFiles()!!.size)
                } finally {
                    dir.deleteRecursively()
                }
            }
        }

    @Test
    fun registrationFailureSurvivesRestartWithoutNetwork() =
        runBlocking<Unit> {
            assumeTrue(source.isFile)
            val dir = java.nio.file.Files.createTempDirectory("folio-recovery").toFile()
            try {
                val downloads = AtomicInteger()
                val first =
                    DesktopTransfers(dir, { _, _ -> false }) { stage, _, _ ->
                        downloads.incrementAndGet()
                        source.copyTo(stage.part)
                    }
                first.enqueue(item, false)
                val paused =
                    withTimeout(20000) {
                        first.tasks.first { it.singleOrNull()?.paused == true }.single()
                    }
                assertEquals(source.length(), paused.retained)
                assertContains(paused.status, "Retry adding")
                val archive = dir.listFiles()!!.single { it.extension == "zim" }
                // A stale prefix and its conflict marker cannot supersede a completed ticket.
                val part = dir.listFiles()!!.single { it.extension == "queue" }.let {
                    File(dir, it.nameWithoutExtension)
                }
                part.writeText("stale")
                File(part.path + ".conflict").writeText(requireNotNull(io.folio.reader.Staging(part).prefixStamp()))
                val installed = CompletableDeferred<Pair<File, String>>()
                val restarted =
                    DesktopTransfers(dir, { file, name -> installed.complete(file to name) }) {
                        _,
                        _,
                        _ ->
                        downloads.incrementAndGet()
                        error("Unexpected network call")
                    }
                assertEquals("Downloaded · Ready to add", restarted.tasks.value.single().status)
                assertFalse(restarted.tasks.value.single().canRestart)
                restarted.resume(item.url)
                withTimeout(20000) { restarted.tasks.first { it.isEmpty() } }
                assertEquals(archive to "climate.zim", installed.await())
                assertEquals(1, downloads.get())
                assertEquals(listOf(archive), dir.listFiles()!!.toList())
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun changedDestinationIsNeitherRegisteredNorDeleted() =
        runBlocking<Unit> {
            val other = File("../build/gutenberg17.zim")
            assumeTrue(source.isFile && other.isFile)
            val dir = java.nio.file.Files.createTempDirectory("folio-changed").toFile()
            try {
                val initial =
                    DesktopTransfers(dir, { _, _ -> false }) { stage, _, _ ->
                        source.copyTo(stage.part)
                    }
                initial.enqueue(item, false)
                withTimeout(20000) { initial.tasks.first { it.singleOrNull()?.paused == true } }
                val dest = dir.listFiles()!!.single { it.extension == "zim" }
                other.copyTo(dest, overwrite = true)
                val restart =
                    DesktopTransfers(dir, { _, _ -> error("Wrong archive registered") }) { _, _, _
                        ->
                        error("Unexpected download")
                    }
                restart.resume(item.url)
                val failed =
                    withTimeout(20000) {
                        restart.tasks.first { it.singleOrNull()?.paused == true }.single()
                    }
                assertContains(failed.status, "Saved file changed")
                restart.cancel(item.url)
                withTimeout(20000) { restart.tasks.first { it.isEmpty() } }
                assertContentEquals(other.readBytes(), dest.readBytes())
            } finally {
                dir.deleteRecursively()
            }
        }
}
