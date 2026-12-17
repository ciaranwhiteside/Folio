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
        try {
            val attempts = AtomicInteger()
            val registered = CompletableDeferred<File>()
            val queue = DesktopTransfers(dir, { file, _ -> registered.complete(file) }) { stage, _, report ->
                val validator = File(stage.part.path + ".validator")
                if (attempts.incrementAndGet() == 1) {
                    stage.part.writeBytes(ByteArray(4096))
                    validator.writeText("old")
                    throw io.folio.reader.EditionChanged()
                }
                check(!stage.part.exists() && !validator.exists())
                source.inputStream().use { stage.copyStream(it, false, report) }
            }
            queue.enqueue(item, false)
            val failed = withTimeout(5000) { queue.tasks.first { it.singleOrNull()?.canRestart == true }.single() }
            assertEquals(4096L, failed.retained)
            queue.restart(failed.copy(retained = 1))
            assertEquals(failed, queue.tasks.value.single())
            queue.restart(failed)
            withTimeout(15000) { queue.tasks.first { it.isEmpty() } }
            assertEquals(2, attempts.get())
            assertEquals(source.length(), registered.await().length())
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
