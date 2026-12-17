import folio.*
import io.folio.reader.*
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*

internal class DesktopTransfers(
    private val dir: File,
    private val register: suspend (File, String) -> Boolean = Desktop::add,
    private val download: (suspend (Staging, String, (Long, Long) -> Unit) -> Unit)? = null,
) : Transfers {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(2)
    private val jobs = mutableMapOf<String, Job>()
    override val tasks = MutableStateFlow(emptyList<Transfer>())
    override val supportsMeteredControl = false

    private fun ticket(id: String) = File(stage(id).part.path + ".queue")

    private fun removal(id: String) = File(stage(id).part.path + ".removing")

    // Keep the queue record readable by older versions. A conflict belongs to a
    // specific partial file, never to a completed archive or the URL alone.
    private fun conflict(part: File) = File(part.path + ".conflict")

    private fun conflictStamp(part: File): String? {
        val marker = conflict(part)
        if (!marker.isFile || marker.length() != 44L) return null
        return try {
            val current = Staging(part).prefixStamp()
            current?.takeIf { marker.inputStream().use { it.readNBytes(44) }.decodeToString() == it }
        } catch (_: java.io.IOException) { null }
    }

    private fun markConflict(part: File) {
        val stamp = Staging(part).prefixStamp() ?: throw java.io.IOException("Cannot identify saved bytes")
        val temp = File.createTempFile("folio-", ".tmp", dir)
        try {
            temp.outputStream().use { stream ->
                stream.write(stamp.encodeToByteArray())
                stream.fd.sync()
            }
            Files.move(temp.toPath(), conflict(part).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    // Legacy queue records end after the size. New records can also identify
    // an archive moved into place before the library registration completed.
    private fun record(row: Transfer, hash: String? = null) {
        val temp = File.createTempFile("folio-", ".tmp", dir)
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeUTF(row.id)
                out.writeUTF(row.label.take(4000))
                out.writeLong(row.total)
                if (hash != null) out.writeUTF(hash)
                out.flush()
                stream.fd.sync()
            }
            Files.move(temp.toPath(), ticket(row.id).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun restore(file: File): Pair<Transfer, File?> =
        DataInputStream(file.inputStream().buffered()).use { input ->
            val url = input.readUTF()
            val removing = file.extension == "removing"
            require(url.startsWith("https://") && (if (removing) removal(url) else ticket(url)) == file)
            val label = input.readUTF()
            val size = input.readLong()
            val expected =
                if (input.available() == 0) null
                else {
                    val hash = input.readUTF()
                    require(hash.matches(Regex("[a-f0-9]{64}")))
                    File(dir, "$hash.zim")
                }
            val completed = expected?.takeIf { it.isFile }
            val part = stage(url).part
            val changed = if (!removing && expected == null) conflictStamp(part) else null
            Transfer(
                url,
                label,
                when {
                    removing -> "Removal interrupted"
                    completed != null -> "Downloaded · Ready to add"
                    changed != null -> EditionChanged.MESSAGE
                    else -> "Paused"
                },
                restartStamp = changed,
                removing = removing,
                paused = true,
                total = size,
                catalogUrl = url,
                retained = if (removing) part.length() else (completed ?: part).length(),
            ) to expected
        }

    init {
        tasks.value =
            dir.listFiles()
                .orEmpty()
                .filter { (it.extension == "queue" || it.extension == "removing") && it.isFile && it.length() <= 32768 }
                .mapNotNull { file -> runCatching { restore(file).first }.getOrNull() }
    }

    private val cancelling = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    override fun available() = dir.apply { mkdirs() }.usableSpace

    private fun stage(id: String) =
        Staging(
            File(dir, java.util.UUID.nameUUIDFromBytes(id.encodeToByteArray()).toString() + ".part")
        )

    override suspend fun enqueue(item: Listing, unmetered: Boolean) {
        val id = item.url
        val row = Transfer(id, item.title, "Queued", total = item.bytes, catalogUrl = item.url)
        withContext(Dispatchers.IO) {
            synchronized(this@DesktopTransfers) {
                if (id in cancelling || tasks.value.any { it.id == id }) return@synchronized
                dir.mkdirs()
                try {
                    record(row)
                    tasks.update { it + row }
                    resume(id)
                } catch (_: java.io.IOException) {
                    tasks.update {
                        it + row.copy(paused = true, status = "Unable to store download")
                    }
                }
            }
        }
    }

    private fun change(id: String, f: (Transfer) -> Transfer) {
        tasks.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    // Call under the queue lock. A late completion must not remove a newer retry.
    private fun track(id: String, operation: suspend CoroutineScope.() -> Unit) {
        val job = scope.launch(start = CoroutineStart.LAZY, block = operation)
        jobs[id] = job
        job.invokeOnCompletion { synchronized(this) { jobs.remove(id, job) } }
        job.start()
    }

    @Synchronized
    override fun pause(id: String) {
        if (id in cancelling || tasks.value.any { it.id == id && it.removing }) return
        jobs[id]?.cancel()
        change(id) { it.copy(paused = true, status = "Paused") }
    }

    @Synchronized
    override fun cancel(id: String) {
        if (tasks.value.none { it.id == id } || !cancelling.add(id)) return
        val job = jobs[id]
        job?.cancel()
        change(id) { it.copy(status = "Removing…", removing = true, paused = false, progress = null, speed = 0) }
        track(id) {
            job?.join()
            val part = stage(id).part
            val marker = removal(id)
            var removed = false
            try {
                // Persist the cancellation before deleting any resumable state. Never touch a
                // published ZIM, which may also belong to a different library entry.
                val record = ticket(id)
                if (!Files.notExists(record.toPath())) {
                    if (!record.isFile) throw java.io.IOException("Cannot access queue record")
                    Files.move(record.toPath(), marker.toPath(), ATOMIC_MOVE)
                }
                Files.deleteIfExists(part.toPath())
                Files.deleteIfExists(File(part.path + ".validator").toPath())
                Files.deleteIfExists(conflict(part).toPath())
                Files.deleteIfExists(marker.toPath())
                removed = true
            } catch (_: java.io.IOException) {
                // A locked file can be retried after the other process releases it.
            } finally {
                synchronized(this@DesktopTransfers) {
                    cancelling.remove(id)
                    if (removed) tasks.update { it.filterNot { row -> row.id == id } }
                    else change(id) {
                        it.copy(status = "Couldn’t remove download. Check file access.",
                            paused = true, removing = true, progress = null, retained = part.length())
                    }
                }
            }
        }
    }

    override fun resume(id: String) = start(id, null)

    override fun restart(confirmed: Transfer) = start(confirmed.id, confirmed)

    @Synchronized
    private fun start(id: String, confirmed: Transfer?) {
        val row = tasks.value.firstOrNull { it.id == id } ?: return
        if (confirmed != null && (row != confirmed || !row.paused || !row.canRestart)) return
        val old = jobs[id]
        if (row.removing || id in cancelling || old?.isActive == true) return
        change(id) { it.copy(paused = false, status = "Queued", restartStamp = null) }
        track(id) {
            old?.join()
            val staging = stage(id)
            var completed: File? = null
            var partialOnly = false
            var last = 0L
            var lastPhase = ""
            fun progress(label: String, n: Long, total: Long) {
                val now = System.nanoTime()
                if (lastPhase == label && n != total && now - last in 0..180000000) return
                lastPhase = label
                last = now
                change(id) {
                    if (it.paused) it
                    else
                        it.copy(
                            status = label + " · " + n.sizeLabel(),
                            retained = (completed ?: staging.part).length(),
                            total = if (label == "Matching saved bytes") it.total else total,
                            progress = if (total > 0) n.toFloat() / total else null,
                        )
                }
            }
            try {
                if (!ticket(id).exists()) record(row)
                val (stored, expected) = restore(ticket(id))
                completed = expected?.takeIf { it.isFile }
                partialOnly = expected == null
                if (confirmed != null) {
                    check(partialOnly) { "This download is already complete. Retry adding it." }
                    check(stored.restartStamp == confirmed.restartStamp) { "Saved bytes changed. Retry to check the download again." }
                    ensureActive()
                    staging.discardConfirmedPrefix(confirmed.retained, confirmed.restartStamp)
                    Files.deleteIfExists(conflict(staging.part).toPath())
                    change(id) { it.copy(retained = 0, progress = null) }
                }
                var attempts = 0
                while (completed == null) {
                    try {
                        slots.withPermit {
                            val report = { n: Long, t: Long -> progress("Downloading", n, t) }
                            if (download != null) download(staging, id, report)
                            else staging.fetch(id, { n, saved ->
                                progress("Matching saved bytes", n, saved)
                            }, report)
                        }
                        break
                    } catch (e: java.io.IOException) {
                        ensureActive()
                        if (e is InvalidArchive || attempts >= 4) throw e
                        val wait = (e as? MirrorBusy)?.waitSeconds ?: 0L
                        if (wait > 120) throw e
                        val seconds = maxOf(wait, 3L shl attempts++)
                        val reason = if (e is MirrorBusy) "Server busy" else "Interrupted"
                        change(id) {
                            it.copy(
                                status = "$reason · Retrying in ${seconds}s",
                                retained = staging.part.length(),
                            )
                        }
                        delay(seconds * 1000)
                        ensureActive()
                    }
                }
                slots.withPermit {
                    val ready = completed
                    val dest =
                        if (ready != null) {
                            verifyExisting(ready) { n, t -> progress("Checking saved file", n, t) }
                            ready
                        } else {
                            val hash = staging.verify { n, t -> progress("Checking", n, t) }
                            ensureActive()
                            LocalZim(staging.part).use { it.describe() }
                            val target = File(dir, "$hash.zim")
                            if (expected != null && target != expected) throw EditionChanged()
                            if (target.exists()) {
                                verifyExisting(target) { n, t ->
                                    progress("Checking saved file", n, t)
                                }
                            }
                            ensureActive()
                            record(row, hash)
                            partialOnly = false
                            if (!target.exists()) Files.move(staging.part.toPath(), target.toPath())
                            completed = target
                            target
                        }
                    withContext(NonCancellable) {
                        check(register(dest, id.substringAfterLast('/'))) {
                            "Downloaded · Retry adding to library"
                        }
                        staging.clear()
                        Files.deleteIfExists(conflict(staging.part).toPath())
                        Files.deleteIfExists(ticket(id).toPath())
                        tasks.update { it.filterNot { row -> row.id == id } }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is InvalidArchive && completed == null) {
                    staging.clear()
                    conflict(staging.part).delete()
                }
                val conflictFailed = if (partialOnly && e is EditionChanged && staging.part.length() > 0) {
                    try {
                        markConflict(staging.part)
                        false
                    } catch (_: java.io.IOException) { true }
                } else false
                val restartable = if (partialOnly && completed == null) conflictStamp(staging.part) else null
                change(id) {
                    it.copy(
                        status = when {
                            conflictFailed -> "Archive changed. Check disk space and retry to save recovery options."
                            e is EditionChanged && !partialOnly -> EditionChanged.LEGACY
                            else -> e.message ?: "Download interrupted"
                        },
                        restartStamp = restartable,
                        paused = true,
                        progress = null,
                        retained = (completed ?: staging.part).length(),
                    )
                }
            }
        }
    }

    private suspend fun verifyExisting(file: File, report: (Long, Long) -> Unit) {
        val hash =
            try {
                Staging(file).verify(report)
            } catch (_: InvalidArchive) {
                null
            }
        check(hash == file.nameWithoutExtension) {
            "Saved file changed. Move it out of the downloads folder before retrying."
        }
    }
}
