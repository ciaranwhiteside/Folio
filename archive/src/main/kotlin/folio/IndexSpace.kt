package folio

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.*

internal const val INDEX_RESERVE = 256_000_000L

internal class IndexSpaceLow(free: Long) : IllegalStateException(
    "Index paused. Free at least ${(INDEX_RESERVE - free.coerceAtLeast(0)) / 1_000_000 + 1} MB to continue."
)

internal fun checkIndexSpace(free: Long) {
    if (free <= INDEX_RESERVE) throw IndexSpaceLow(free)
}

internal fun indexFootprint(db: File) =
    db.length() + File(db.path + "-journal").length() +
        File(db.path + "-wal").length() + File(db.path + "-shm").length()

@Composable
internal fun IndexSpaceLabel(db: File, active: Boolean, done: Boolean, available: () -> Long) {
    val label by produceState("", db, active, done) {
        do {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val size = indexFootprint(db)
                    buildList {
                        if (size > 0) add("${size.sizeLabel()} index")
                        if (!done) add("${available().sizeLabel()} free")
                    }.joinToString(" · ")
                }.getOrDefault("")
            }
            if (!done) delay(if (active) 2000 else 10000)
        } while (!done)
    }
    if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
