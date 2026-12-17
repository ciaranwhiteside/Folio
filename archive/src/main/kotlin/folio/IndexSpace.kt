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

// One directory listing, including the temporary files belonging to each database.
// Avoid a filesystem probe for every unindexed book on a large shelf.
internal fun StorageSnapshot.withIndexSizes(
    folder: File,
    books: List<Book>,
    database: (Book) -> File?,
): StorageSnapshot {
    val sizes = mutableMapOf<String, Long>()
    var total = 0L
    for (file in folder.listFiles().orEmpty()) {
        val size = file.length()
        total += size
        val name = file.name.removeSuffix("-wal").removeSuffix("-shm").removeSuffix("-journal")
        sizes[name] = (sizes[name] ?: 0L) + size
    }
    if (sizes.isEmpty()) return this
    val byBook = buildMap {
        for (book in books) {
            val name = database(book)?.name ?: continue
            val size = sizes[name] ?: continue
            if (size > 0) put(book.id, size)
        }
    }
    return copy(indexes = total, indexSizes = byBook)
}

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
