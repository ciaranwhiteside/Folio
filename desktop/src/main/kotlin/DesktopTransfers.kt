import folio.*
import io.folio.reader.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*

internal class DesktopTransfers(private val dir: File) : Transfers {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(2)
    private val jobs = mutableMapOf<String, Job>()
    override val tasks = MutableStateFlow(emptyList<Transfer>())
    override val supportsMeteredControl = false

    private fun ticket(id: String) = File(stage(id).part.path + ".queue")

    init {
        tasks.value =
            dir.listFiles()
                .orEmpty()
                .filter { it.extension == "queue" && it.length() <= 32768 }
                .mapNotNull { file ->
                    runCatching {
                            file
                                .inputStream()
                                .buffered()
                                .let { java.io.DataInputStream(it) }
                                .use {
                                    val url = it.readUTF()
                                    require(url.startsWith("https://") && ticket(url) == file)
                                    Transfer(
                                        url,
                                        it.readUTF(),
                                        "Paused",
                                        paused = true,
                                        total = it.readLong(),
                                        retained = stage(url).part.length(),
                                    )
                                }
                        }
                        .getOrNull()
                }
    }

    private val cancelling = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    override fun available() = dir.apply { mkdirs() }.usableSpace

    private fun stage(id: String) =
        Staging(
            File(dir, java.util.UUID.nameUUIDFromBytes(id.encodeToByteArray()).toString() + ".part")
        )

    override suspend fun enqueue(item: Listing, unmetered: Boolean) {
        dir.mkdirs()
        val id = item.url
        if (tasks.value.any { it.id == id }) return
        tasks.update { it + Transfer(id, item.title, "Queued", total = item.bytes) }
        runCatching {
                java.io.DataOutputStream(ticket(id).outputStream()).use { out ->
                    out.writeUTF(id)
                    out.writeUTF(item.title.take(4000))
                    out.writeLong(item.bytes)
                }
            }
            .onFailure {
                change(id) { it.copy(paused = true, status = "Unable to store download") }
                return
            }
        resume(id)
    }

    private fun change(id: String, f: (Transfer) -> Transfer) {
        tasks.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    override fun pause(id: String) {
        if (id in cancelling) return
        jobs[id]?.cancel()
        change(id) { it.copy(paused = true, status = "Paused") }
    }

    override fun cancel(id: String) {
        if (!cancelling.add(id)) return
        val job = jobs[id]
        job?.cancel()
        change(id) { it.copy(status = "Removing…") }
        jobs[id] =
            scope.launch {
                job?.join()
                stage(id).clear()
                ticket(id).delete()
                cancelling.remove(id)
                tasks.update { it.filterNot { row -> row.id == id } }
            }
    }

    override fun resume(id: String) {
        val old = jobs[id]
        if (id in cancelling || old?.isActive == true) return
        change(id) { it.copy(paused = false, status = "Queued") }
        jobs[id] =
            scope.launch {
                old?.join()
                val staging = stage(id)
                var last = 0L
                fun progress(label: String, n: Long, total: Long) {
                    val now = System.nanoTime()
                    if (n != total && now - last in 0..180000000) return
                    last = now
                    change(id) {
                        if (it.paused) it
                        else
                            it.copy(
                                status = label + " · " + n.sizeLabel(),
                                retained = staging.part.length(),
                                total = total,
                                progress = if (total > 0) n.toFloat() / total else null,
                            )
                    }
                }
                try {
                    var attempts = 0
                    while (true) {
                        try {
                            slots.withPermit {
                                staging.fetch(id) { n, t -> progress("Downloading", n, t) }
                            }
                            break
                        } catch (e: java.io.IOException) {
                            ensureActive()
                            if (e is InvalidArchive || attempts >= 4) throw e
                            val seconds = 3L shl attempts++
                            change(id) {
                                it.copy(
                                    status = "Interrupted · Retrying in ${seconds}s",
                                    retained = staging.part.length(),
                                )
                            }
                            delay(seconds * 1000)
                            ensureActive()
                        }
                    }
                    slots.withPermit {
                        val hash = staging.verify { n, t -> progress("Checking", n, t) }
                        ensureActive()
                        LocalZim(staging.part).use { it.describe() }
                        val dest = File(dir, "$hash.zim")
                        if (!dest.exists()) check(staging.part.renameTo(dest))
                        staging.clear()
                        withContext(NonCancellable) {
                            check(Desktop.add(dest, id.substringAfterLast('/'))) {
                                "Could not register download"
                            }
                            ticket(id).delete()
                        }
                        tasks.update { it.filterNot { row -> row.id == id } }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is InvalidArchive) staging.clear()
                    change(id) {
                        it.copy(
                            status = e.message ?: "Download interrupted",
                            paused = true,
                            retained = staging.part.length(),
                        )
                    }
                }
            }
    }
}
