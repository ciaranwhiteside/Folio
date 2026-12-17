package io.folio.reader

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.work.*
import folio.*
import java.io.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

private const val CHANGED_PREFIX = "Saved bytes changed. Retry to check the download again."

internal data class Ticket(
    val id: String,
    val label: String,
    val source: String,
    val wifi: Boolean,
    val created: Long = System.currentTimeMillis(),
    val reason: String = "",
    val generation: Int = 0,
    val bytes: Long = 0,
    val removing: Boolean = false,
    val retryAt: Long = 0,
    val conflictStamp: String? = null,
) {
    val changedEdition get() = remote && !removing &&
        (reason == EditionChanged.MESSAGE || reason == EditionChanged.LEGACY)

    val remote
        get() = source.startsWith("https://")

    fun encode() =
        JSONObject()
            .put("label", label)
            .put("source", source)
            .put("wifi", wifi)
            .put("created", created)
            .put("reason", reason)
            .put("generation", generation)
            .put("bytes", bytes)
            .put("removing", removing)
            .put("retryAt", retryAt)
            .put("conflictStamp", conflictStamp)
            .toString()

    companion object {
        fun decode(id: String, raw: String) =
            JSONObject(raw).run {
                Ticket(
                    id,
                    getString("label"),
                    getString("source"),
                    getBoolean("wifi"),
                    getLong("created"),
                    if (optBoolean("removing")) "Removal interrupted" else getString("reason"),
                    getInt("generation"),
                    optLong("bytes"),
                    optBoolean("removing"),
                    optLong("retryAt"),
                    optString("conflictStamp").takeIf { it.isNotEmpty() },
                )
            }
    }
}

// WorkManager can start any eligible lane. The disk gate still serializes file work.
// A retry already owns a WorkManager request with independent backoff. Restore it
// once after restart, without letting it block fresh work on the same network.
internal fun Collection<Ticket>.eligibleHeads(restoreRetries: Boolean = false): List<Ticket> {
    val lanes = mutableSetOf<Boolean?>()
    return filter {
        it.reason.isEmpty() && when {
            it.retryAt > 0 -> restoreRetries
            else -> lanes.add(if (it.remote) it.wifi else null)
        }
    }
}

internal fun localImportLabel(name: String): String =
    name.substringAfterLast('/').substringAfterLast('\\')
        .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT ||
            it.category == CharCategory.LINE_SEPARATOR || it.category == CharCategory.PARAGRAPH_SEPARATOR }
        .trim().take(160).trimEnd { it.isHighSurrogate() }.ifBlank { "Local ZIM" }

// Only an exact provider URI can reclaim a checkpoint. A matching filename is insufficient.
internal fun Ticket.reselected(sourceUri: String, displayName: String): Ticket? {
    if (remote || source != sourceUri || removing || reason.isEmpty()) return null
    return copy(label = localImportLabel(displayName), reason = "", retryAt = 0)
}

internal enum class Connection { Unknown, Offline, Unvalidated, UnvalidatedMetered, Metered, Unmetered }

internal fun Ticket.waitStatus(connection: Connection, deferred: String? = null): String {
    if (reason.isNotEmpty()) return reason
    if (remote) {
        when (connection) {
            Connection.Offline -> return "Waiting for a connection"
            Connection.Unvalidated, Connection.UnvalidatedMetered ->
                return if (wifi && connection == Connection.UnvalidatedMetered)
                    "Waiting for an unmetered connection" else "Waiting for internet access"
            Connection.Metered -> if (wifi) return "Waiting for an unmetered connection"
            else -> Unit
        }
    }
    if (retryAt > 0) {
        val label = deferred ?: "Interrupted"
        if (retryAt <= System.currentTimeMillis()) return "$label · Waiting to retry"
        val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM)
            .format(java.util.Date(retryAt))
        return "$label · Retry after $time"
    }
    return deferred ?: if (wifi && remote) "Queued · Unmetered only" else "Queued"
}

// Observe only the default network, and only while remote work is pending.
// WorkManager remains responsible for enforcing each ticket's constraints.
private fun Application.connections() = callbackFlow {
    val manager = getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        private var received = false

        @Synchronized
        fun initial() {
            if (received) return
            val network = manager.activeNetwork
            trySend(if (network == null) Connection.Offline
                else manager.getNetworkCapabilities(network).connection())
        }

        @Synchronized
        override fun onLost(network: Network) {
            received = true
            trySend(Connection.Offline)
        }

        @Synchronized
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            received = true
            trySend(caps.connection())
        }
    }
    manager.registerDefaultNetworkCallback(callback)
    try {
        callback.initial()
        awaitClose()
    } finally {
        manager.unregisterNetworkCallback(callback)
    }
}.conflate().catch { emit(Connection.Unknown) }

private fun NetworkCapabilities?.connection(): Connection {
    val capabilities = this
    return when {
        capabilities == null -> Connection.Unknown
        !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ->
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
                Connection.Unvalidated else Connection.UnvalidatedMetered
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> Connection.Unmetered
        else -> Connection.Metered
    }
}

class TransferQueue(private val app: Application, private val library: Library) : Transfers {
    @androidx.compose.runtime.Composable
    override fun NotificationControl() = TransferAlerts(library)
    private val manager by lazy { WorkManager.getInstance(app) }
    private val prefs = app.getSharedPreferences("queue", 0)
    private val directory = File(app.filesDir, "transfers")
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Keep rapid preference changes and Resume in tap order, off the UI thread.
    private val controls = Dispatchers.IO.limitedParallelism(1)
    private val pendingRestrictions = mutableSetOf<String>()
    private val entries = linkedMapOf<String, Ticket>()
    private val cleaning = mutableSetOf<String>()
    private val running = mutableMapOf<String, Transfer>()
    private val observeNetwork = MutableStateFlow(false)
    private var connection = Connection.Unknown
    private val deferred = mutableMapOf<String, String>()
    private val partial = mutableMapOf<String, Long>()
    internal val gate = Mutex()
    override val tasks = MutableStateFlow<List<Transfer>>(emptyList())

    override fun available() = android.os.StatFs(app.filesDir.path).availableBytes

    init {
        io.launch {
            observeNetwork.collectLatest { pending ->
                if (pending) app.connections().collect { state ->
                    synchronized(this@TransferQueue) {
                        if (connection != state) {
                            connection = state
                            refresh()
                        }
                    }
                }
            }
        }
        directory.mkdirs()
        prefs.all
            .mapNotNull { (id, v) -> runCatching { Ticket.decode(id, v.toString()) }.getOrNull() }
            .sortedBy { it.created }
            .forEach { entries[it.id] = it }
        refresh()
        io.launch {
            synchronized(this@TransferQueue) {
                for ((id, ticket) in entries.toMap()) {
                    val staging = stage(id)
                    partial[id] = staging.part.length()
                    if (!ticket.changedEdition) continue
                    val stamp = staging.prefixStamp()
                    val restored = if (stamp == null || ticket.conflictStamp != null && ticket.conflictStamp != stamp)
                        ticket.copy(reason = CHANGED_PREFIX, conflictStamp = null)
                    else ticket.copy(conflictStamp = stamp)
                    if (ticket != restored && persist(id, restored)) entries[id] = restored
                }
                refresh()
                directory
                    .listFiles()
                    ?.filter { it.name.substringBefore('.') !in entries }
                    ?.forEach { it.delete() }
                schedule(restoreRetries = true)
            }
        }
    }

    internal fun stage(id: String) = Staging(File(directory, "$id.part"))

    private fun refresh() {
        tasks.value =
            entries.values.map { t ->
                running[t.id]
                    ?: Transfer(
                        t.id,
                        t.label,
                        when {
                            t.id in cleaning -> "Removing…"
                            t.reason == EditionChanged.LEGACY -> EditionChanged.MESSAGE
                            else -> t.waitStatus(connection, deferred[t.id])
                        },
                        removing = t.removing,
                        paused = t.reason.isNotEmpty() && t.id !in cleaning,
                        restartStamp = t.conflictStamp?.takeIf { t.changedEdition && (partial[t.id] ?: 0) > 0 },
                        canChangeNetwork = !t.removing && t.remote && t.reason.isNotEmpty(),
                        unmetered = t.wifi || t.id in pendingRestrictions,
                        networkSavePending = !t.wifi && t.id in pendingRestrictions,
                        retained = partial[t.id] ?: 0,
                        total = t.bytes,
                        catalogUrl = t.source.takeIf { t.remote },
                    )
            }
    }

    private fun schedule(restoreRetries: Boolean = false) {
        observeNetwork.value = entries.values.any { it.remote && it.reason.isEmpty() }
        if (!observeNetwork.value) connection = Connection.Unknown
        entries.values.eligibleHeads(restoreRetries).forEach { t ->
            val request =
                OneTimeWorkRequestBuilder<TransferWorker>()
                    .setInputData(workDataOf("key" to t.id, "generation" to t.generation))
                    .setInitialDelay(
                        (t.retryAt - System.currentTimeMillis()).coerceAtLeast(0),
                        java.util.concurrent.TimeUnit.MILLISECONDS,
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, java.util.concurrent.TimeUnit.SECONDS)
                    .setConstraints(
                        Constraints.Builder()
                            .apply {
                                if (t.remote)
                                    setRequiredNetworkType(
                                        if (t.wifi) NetworkType.UNMETERED else NetworkType.CONNECTED
                                    )
                            }
                            .build()
                    )
                    .build()
            manager.enqueueUniqueWork(t.id, ExistingWorkPolicy.KEEP, request)
        }
    }

    // The KTX edit helper discards commit's Boolean. Check it before acknowledging a new ticket.
    @android.annotation.SuppressLint("UseKtx")
    private fun persist(id: String, next: Ticket?): Boolean {
        val previous = entries[id]
        if (prefs.edit().putString(id, next?.encode()).commit()) return true
        // A failed commit can still change the in-memory preferences.
        prefs.edit { putString(id, previous?.encode()) }
        library.notice.value = "Could not save transfer. Check available space and try again."
        return false
    }

    @Synchronized
    private fun save(t: Ticket) {
        if (!persist(t.id, t)) return
        entries[t.id] = t
        running.remove(t.id)
        deferred.remove(t.id)
        refresh()
        schedule()
    }

    @Synchronized
    internal fun current(id: String, generation: Int) =
        entries[id]?.takeIf { it.generation == generation && it.reason.isEmpty() }

    @Synchronized
    internal fun waiting(t: Ticket, message: String, saved: Long) {
        if (entries[t.id] != t) return
        partial[t.id] = saved
        running.remove(t.id)
        deferred[t.id] = message
        refresh()
    }

    @Synchronized
    internal fun retry(t: Ticket, message: String, saved: Long, seconds: Long) {
        if (entries[t.id] != t) return
        val next = t.copy(retryAt = System.currentTimeMillis() + seconds * 1000)
        if (persist(t.id, next)) entries[t.id] = next
        waiting(entries.getValue(t.id), message, saved)
        schedule()
    }

    @Synchronized
    internal fun progress(
        t: Ticket,
        state: String,
        fraction: Float? = null,
        done: Long? = null,
        size: Long = 0,
        speed: Long = 0,
        checking: Boolean = false,
    ) {
        if (entries[t.id] != t) return
        if (done != null) partial[t.id] = if (checking) size else done
        val eta = if (done != null && size > done && speed > 0) (size - done) / speed else null
        running[t.id] =
            Transfer(
                t.id,
                t.label,
                state,
                fraction,
                speed = speed,
                seconds = eta,
                unmetered = t.wifi,
                total = t.bytes,
                catalogUrl = t.source.takeIf { t.remote },
                retained = partial[t.id] ?: 0,
            )
        refresh()
    }

    @Synchronized
    internal fun fail(t: Ticket, reason: String) {
        if (entries[t.id] != t) return
        val next = t.copy(reason = reason, generation = t.generation + 1, conflictStamp = null)
        if (!next.changedEdition) return save(next)
        val stamp = stage(t.id).prefixStamp()
        save(if (stamp == null) next.copy(reason = CHANGED_PREFIX) else next.copy(conflictStamp = stamp))
    }

    override suspend fun enqueue(item: Listing, unmetered: Boolean) =
        withContext(Dispatchers.IO) { addTicket(item, unmetered) }

    @Synchronized
    private fun addTicket(item: Listing, unmetered: Boolean) {
        if (entries.values.any { it.source == item.url }) {
            library.notice.value = "Already in transfers"
            return
        }
        save(
            Ticket(
                UUID.randomUUID().toString(),
                item.transferTitle(),
                item.url,
                unmetered,
                bytes = item.bytes,
            )
        )
    }

    @Synchronized
    private fun queueImport(source: String, name: String) {
        val existing = entries.values.firstOrNull { it.source == source }
        if (existing == null) {
            save(Ticket(UUID.randomUUID().toString(), localImportLabel(name), source, false))
            return
        }
        val resumed = existing.reselected(source, name)
        if (resumed == null) {
            library.notice.value = if (existing.removing) "Removal in progress" else "Already in transfers"
            return
        }
        save(resumed)
        if (entries[existing.id] == resumed) library.notice.value = "Import resumed"
    }

    fun importFile(uri: Uri, name: String = "") {
        io.launch(controls) {
            try {
                // Ticket persistence can fail without throwing. Check ownership on return.
                library.linked.grants.registering(uri.toString(), checkAfter = true) {
                    queueImport(uri.toString(), name)
                }
            } catch (e: SecurityException) {
                library.notice.value = "Select a local file using Android Files."
            }
        }
    }

    override fun pause(id: String) {
        io.launch(controls) { pauseStored(id) }
    }

    @Synchronized
    private fun pauseStored(id: String) {
        val t = entries[id] ?: return
        if (t.reason.isNotEmpty()) return
        fail(t, "Paused")
        val paused = entries[id]
        if (paused == t) return
        manager.cancelUniqueWork(id)
        io.launch {
            gate.withLock {
                val actual = stage(id).part.length()
                synchronized(this@TransferQueue) {
                    if (entries[id]?.generation == paused?.generation && id in entries) {
                        partial[id] = actual
                        refresh()
                    }
                }
            }
        }
    }

    override fun setUnmetered(id: String, required: Boolean) {
        io.launch(controls) {
            synchronized(this@TransferQueue) {
                val t = entries[id] ?: return@synchronized
                if (t.removing || !t.remote || t.reason.isEmpty()) return@synchronized
                // Never fall back to mobile data if a stricter preference failed to persist.
                if (required) pendingRestrictions.add(id) else pendingRestrictions.remove(id)
                if (t.wifi != required) save(t.copy(wifi = required))
                if (entries[id]?.wifi == required) pendingRestrictions.remove(id)
                refresh()
            }
        }
    }

    override fun restart(confirmed: Transfer) {
        if (!confirmed.paused || !confirmed.canRestart) return
        io.launch(controls) {
            // EditionChanged is terminal and the worker has closed this file. Waiting for
            // the global gate here could block behind another multi-gigabyte download.
            synchronized(this@TransferQueue) {
                val id = confirmed.id
                val t = entries[id] ?: return@synchronized
                if (!t.remote || t.removing || t.reason.isEmpty() || confirmed !in tasks.value) return@synchronized
                val stage = stage(id)
                try {
                    stage.discardConfirmedPrefix(confirmed.retained, confirmed.restartStamp)
                } catch (_: IOException) {
                    partial[id] = stage.part.length()
                    if (stage.prefixStamp() != confirmed.restartStamp) {
                        save(t.copy(reason = CHANGED_PREFIX, conflictStamp = null))
                        return@synchronized
                    }
                    refresh()
                    library.notice.value = "Couldn’t clear saved bytes. Check storage and try again."
                    return@synchronized
                }
                partial[id] = 0
                save(t.copy(reason = "", retryAt = 0, conflictStamp = null, generation = t.generation + 1,
                    wifi = t.wifi || id in pendingRestrictions))
                if (entries[id]?.reason == "") pendingRestrictions.remove(id)
                refresh()
            }
        }
    }

    override fun resume(id: String) {
        io.launch(controls) {
            synchronized(this@TransferQueue) {
                val t = entries[id] ?: return@synchronized
                if (!t.removing && t.reason.isNotEmpty()) {
                    save(t.copy(reason = "", retryAt = 0, conflictStamp = null, wifi = t.wifi || id in pendingRestrictions))
                    if (entries[id]?.reason == "") pendingRestrictions.remove(id)
                }
            }
        }
    }

    override fun cancel(id: String) {
        io.launch(controls) {
            synchronized(this@TransferQueue) {
                val t = entries[id] ?: return@synchronized
                if (!cleaning.add(id)) return@synchronized
                // Commit cancellation before touching files so a restart cannot resume this work.
                val pending = t.copy(removing = true, reason = "Removal interrupted", generation = t.generation + 1)
                save(pending)
                if (entries[id] != pending) {
                    cleaning.remove(id)
                    return@synchronized
                }
                manager.cancelUniqueWork(id)
                io.launch {
                    gate.withLock {
                        val part = stage(id).part
                        val removed = runCatching {
                            for (file in listOf(part, File(part.path + ".validator"))) {
                                if (file.isDirectory) return@runCatching false
                                java.nio.file.Files.deleteIfExists(file.toPath())
                            }
                            true
                        }.getOrDefault(false)
                        synchronized(this@TransferQueue) {
                            cleaning.remove(id)
                            if (entries[id] == pending) {
                                partial[id] = part.length()
                                if (!removed || !forget(pending)) refresh()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun forget(t: Ticket): Boolean {
        if (!persist(t.id, null)) return false
        pendingRestrictions.remove(t.id)
        entries.remove(t.id)
        partial.remove(t.id)
        running.remove(t.id)
        deferred.remove(t.id)
        if (!t.remote) library.linked.grants.releaseIfUnused(t.source)
        refresh()
        schedule()
        return true
    }

    @Synchronized
    internal fun publish(t: Ticket, stage: Staging, book: Book) {
        if (entries[t.id] != t) return
        library.install(
            stage.part,
            if (t.remote) book.copy(editionFile = t.source.substringAfterLast('/')) else book,
        )
        stage.clear()
        forget(t)
    }
}

internal fun keepCheckpoint(remote: Boolean, copyingLocal: Boolean, error: Exception): Boolean =
    error !is InvalidArchive && (remote || error is StorageShortfall ||
        (copyingLocal && (error is IOException || error is SecurityException)))

class TransferWorker(context: android.content.Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    private val library = (applicationContext as FolioApp).store
    private val queue = library.transfers

    private fun foreground(t: Ticket, status: String, percent: Int?): ForegroundInfo {
        val channel = TRANSFER_CHANNEL
        val service = applicationContext.getSystemService(NotificationManager::class.java)
        service.createNotificationChannel(
            NotificationChannel(channel, "Collection transfers", NotificationManager.IMPORTANCE_LOW)
        )
        val open =
            PendingIntent.getActivity(
                applicationContext,
                0,
                Intent(applicationContext, WorkspaceActivity::class.java)
                    .putExtra("tab", folio.DOWNLOADS_TAB),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val note =
            NotificationCompat.Builder(applicationContext, channel)
                .setContentTitle(if (t.remote) t.label else "Local ZIM")
                .setContentText(status)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setProgress(100, percent ?: 0, percent == null)
                .build()
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(201, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(201, note)
    }

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val key = inputData.getString("key") ?: return@withContext Result.failure()
            queue.gate.withLock {
                val t =
                    queue.current(key, inputData.getInt("generation", -1))
                        ?: return@withLock Result.success()
                val stage = queue.stage(key)
                var copyingLocal = false
                try {
                    setForeground(foreground(t, "Preparing", null))
                    library.ready.await()
                    var lastUpdate = 0L
                    var lastNotification = 0L
                    val meter = TransferMeter()
                    var lastPhase = ""
                    fun update(phase: String, done: Long, size: Long) {
                        val now = SystemClock.elapsedRealtime()
                        if (phase == lastPhase && now - lastUpdate < 350 && done != size) return
                        lastPhase = phase
                        lastUpdate = now
                        val progress =
                            if (size > 0) (done.toFloat() / size).coerceIn(0f, 1f) else null
                        val status =
                            "$phase · ${done.sizeLabel()}" +
                                if (size > 0) " / ${size.sizeLabel()}" else ""
                        queue.progress(
                            t,
                            status,
                            progress,
                            done,
                            size,
                            meter.sample(phase, done, now),
                            phase == "Checking" || phase == "Matching saved bytes",
                        )
                        if (now - lastNotification > 2000 && !isStopped) {
                            lastNotification = now
                            setForegroundAsync(
                                foreground(t, status, progress?.let { (it * 100).toInt() })
                            )
                        }
                    }
                    queue.progress(t, "Preparing")
                    if (t.remote)
                        stage.fetch(t.source, { done, saved ->
                            update("Matching saved bytes", done, saved)
                        }) { done, size -> update("Downloading", done, size) }
                    else {
                        copyingLocal = true
                        stage.copyLocal({
                            applicationContext.contentResolver.openInputStream(t.source.toUri())
                                ?: throw IOException("File unavailable")
                        }, { done, saved -> update("Matching saved bytes", done, saved) }) { done, size ->
                            update("Copying", done, size)
                        }
                        copyingLocal = false
                    }
                    lastUpdate = 0
                    val id = stage.verify { done, size -> update("Checking", done, size) }
                    val book = library.describe(stage.part).copy(id = id)
                    ensureActive()
                    queue.publish(t, stage, book)
                    Result.success()
                } catch (e: CancellationException) {
                    queue.waiting(t, "Waiting to resume", stage.part.length())
                    throw e
                } catch (e: Exception) {
                    if (!isActive) {
                        queue.waiting(t, "Waiting to resume", stage.part.length())
                        ensureActive()
                    }
                    val keep = keepCheckpoint(t.remote, copyingLocal, e)
                    if (!keep) {
                        stage.clear()
                        queue.progress(t, "Stopping", done = 0)
                    }
                    if (
                        e is IOException && e !is InvalidArchive && t.remote && runAttemptCount < 5 &&
                            (e !is MirrorBusy || e.waitSeconds <= (30L shl runAttemptCount))
                    ) {
                        val status = if (e is MirrorBusy) "Server busy" else "Connection interrupted"
                        queue.retry(t, status, stage.part.length(), 30L shl runAttemptCount)
                        Result.retry()
                    } else {
                        val reason =
                            when (e) {
                                is InvalidArchive,
                                is MirrorRejected,
                                is MirrorBusy,
                                is EditionUnavailable,
                                is StorageShortfall,
                                is EditionChanged -> e.message
                                is IllegalStateException ->
                                    "Not enough space"
                                        .takeIf { e.message?.startsWith("Not enough") == true }
                                        ?: "Could not finish. Retry or remove."
                                is SecurityException -> if (copyingLocal) "Select the same file again and choose Copy into Folio." else "File access lost. Restore access and retry."
                                is IOException ->
                                    if (copyingLocal) "Import interrupted. Check the source and retry."
                                    else if (t.remote) "Download interrupted"
                                    else "Choose a complete local file"
                                else -> "Cannot read this archive"
                            }
                        if (keep)
                            queue.progress(t, "Stopping", done = stage.part.length())
                        queue.fail(t, reason ?: "Transfer failed")
                        Result.failure()
                    }
                }
            }
        }
}
