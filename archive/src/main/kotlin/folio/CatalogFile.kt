package folio

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class CatalogFile(
    private val file: File,
    private val fetch: suspend (Int) -> String = { fetchCatalogPage(it) },
) : OfflineCatalog {
    private val lock = Mutex()
    private val format = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault())

    private fun copy(items: List<Listing>) =
        CatalogCopy(items, format.format(Instant.ofEpochMilli(file.lastModified())))

    override suspend fun readCatalog() =
        withContext(Dispatchers.IO) {
            if (!file.isFile) return@withContext null
            require(file.length() in 1..32_000_000L)
            val items = snapshotListings(file.readText(), 50000)
            require(items.isNotEmpty())
            copy(items)
        }

    override suspend fun refreshCatalog(progress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val entries = linkedMapOf<String, Listing>()
                walkCatalog(progress, fetch) { page ->
                    require(page.isNotEmpty())
                    for (item in page) entries[item.url] = item
                }
                val items = entries.values.toList()
                val tmp = File.createTempFile("catalog-", ".part", file.parentFile)
                try {
                    tmp.writeText(snapshotJson(items))
                    require(tmp.length() in 1..32_000_000L)
                    ensureActive()
                    Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                    copy(items)
                } finally {
                    tmp.delete()
                }
            }
        }

    override suspend fun deleteCatalog() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                Files.deleteIfExists(file.toPath())
                Unit
            }
        }
}
