package folio

import androidx.compose.runtime.*
import kotlinx.coroutines.*

internal data class DownloadSpace(
    val free: Long,
    val active: Long,
    val paused: Long,
    val unknown: Int,
    val extraByUrl: Map<String, Long> = emptyMap(),
) {
    val available = (free - active).coerceAtLeast(0)
    val overBudget = active > 0 && available <= 16_000_000L
    val summary: String
        get() = listOfNotNull(
            if (active > 0) "${active.sizeLabel()} still to download" else null,
            if (paused > 0) "${paused.sizeLabel()} paused, excluded" else null,
            if (unknown > 0) "$unknown with unknown size" else null,
        ).joinToString(" · ")
}

internal fun downloadSpace(free: Long, tasks: List<Transfer>): DownloadSpace {
    var active = 0L
    var paused = 0L
    var unknown = 0
    val extraByUrl = mutableMapOf<String, Long>()
    for (task in tasks) {
        if (task.removing) continue
        if (task.total <= 0) {
            unknown++
            continue
        }
        val remaining = task.total - task.retained.coerceIn(0L, task.total)
        // Active bytes are already reserved. A paused job only needs its unsaved portion.
        task.catalogUrl?.let { extraByUrl[it] = if (task.paused) remaining else 0L }
        if (task.paused) paused += remaining.coerceAtMost(Long.MAX_VALUE - paused)
        else active += remaining.coerceAtMost(Long.MAX_VALUE - active)
    }
    return DownloadSpace(free.coerceAtLeast(0), active, paused, unknown, extraByUrl)
}

// Sample retained bytes alongside free space. Mixing a stale disk reading with fresh
// progress would count newly written bytes as additional free space.
internal suspend fun Transfers.readSpace() = withContext(Dispatchers.Default) {
    val snapshot = tasks.value
    downloadSpace(available(), snapshot)
}

@Composable
internal fun rememberDownloadSpace(queue: Transfers, monitor: Boolean = true): DownloadSpace? {
    val tasks by queue.tasks.collectAsState()
    val membership = tasks.map { it.id to it.paused }
    return key(queue, membership) {
        val space by produceState<DownloadSpace?>(null, monitor) {
            while (true) {
                value = queue.readSpace()
                if (!monitor) break
                delay(5000)
            }
        }
        space
    }
}
