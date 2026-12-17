package folio

import io.folio.reader.https
import io.folio.reader.limitedBytes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

internal fun fetchCatalogPage(offset: Int): String {
    val conn = https("https://library.kiwix.org/catalog/v2/entries?count=250&start=$offset")
    return try {
        conn.inputStream.use { it.limitedBytes(4000000).decodeToString() }
    } finally {
        conn.disconnect()
    }
}

internal suspend fun walkCatalog(
    progress: (Float) -> Unit,
    load: suspend (Int) -> String,
    consume: (List<Listing>) -> Unit,
) {
    var offset = 0
    var total = 0
    do {
        currentCoroutineContext().ensureActive()
        val feed = Jsoup.parse(load(offset), "", Parser.xmlParser())
        fun field(key: String) = requireNotNull(feed.selectFirst(key)).text().toInt()
        val count = field("totalResults")
        require(count in 1..50000 && field("startIndex") == offset)
        if (offset == 0) total = count else require(count == total)
        val entries = feed.select("entry").size
        require(entries in 1..500 && offset + entries <= total)
        consume(catalogListings(feed))
        offset += entries
        progress(offset.toFloat() / total)
    } while (offset < total)
}

// Walk the public feed with no query or library identifiers. Match locally and
// keep only the newest candidate for each installed language and variant.
internal suspend fun scanEditions(
    index: EditionIndex,
    progress: (Float) -> Unit,
    load: suspend (Int) -> String,
): UpdateReport {
    val matched = mutableSetOf<String>()
    val updates = mutableMapOf<String, Listing>()
    walkCatalog(progress, load) { items ->
        for (item in items) {
            val series = index.series(item) ?: continue
            matched += series
            if (!index.update(item)) continue
            val prev = updates[series]
            if (prev == null || item.url.substringAfterLast('/') > prev.url.substringAfterLast('/'))
                updates[series] = item
        }
    }
    return UpdateReport(
        items = updates.values.sortedBy { it.title.lowercase() },
        matched = matched.size,
        total = index.seriesCount,
    )
}

internal class CatalogUpdates(
    private val platform: Platform,
    override val scheduleLabel: String,
    private val configure: (Boolean) -> Unit = {},
) : UpdateChecks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    override val automatic = MutableStateFlow(platform.read("auto-editions") == "yes")
    override val report = MutableStateFlow(UpdateReport())
    private val format =
        DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm").withZone(ZoneId.systemDefault())
    private val key = "catalog-updates-v1"

    suspend fun restore() =
        withContext(Dispatchers.IO) {
            val last =
                runCatching {
                        val row = JSONObject(platform.read(key) ?: return@withContext 0L)
                        val stamp = row.getLong("time")
                        val result =
                            UpdateReport(
                                snapshotListings(row.getString("items"), 50000),
                                format.format(Instant.ofEpochMilli(stamp)),
                                row.getInt("matched"),
                                row.getInt("total"),
                            )
                        report.compareAndSet(UpdateReport(), result)
                        stamp
                    }
                    .getOrDefault(0L)
            last
        }

    override fun schedule(enabled: Boolean) {
        platform.write("auto-editions", if (enabled) "yes" else "no")
        automatic.value = enabled
        configure(enabled)
    }

    @Synchronized
    override fun refresh() {
        if (job?.isCompleted == false) return
        job = scope.launch { checkNow() }
    }

    @Volatile private var current: Job? = null

    @Synchronized
    override fun cancel() {
        current?.cancel()
        job?.cancel()
    }

    private val lock = kotlinx.coroutines.sync.Mutex()

    suspend fun checkNow(fetch: (suspend (Int) -> String)? = null): Boolean =
        withContext(Dispatchers.IO) {
            lock.lock()
            try {
                current = currentCoroutineContext().job
                val index = EditionIndex(platform.archives.value)
                if (index.seriesCount == 0) return@withContext true
                report.update { it.copy(busy = true, progress = 0f, failed = false) }
                val result =
                    scanEditions(index, { p -> report.update { it.copy(progress = p) } }) { offset
                        ->
                        if (fetch != null) return@scanEditions fetch(offset)
                        fetchCatalogPage(offset)
                    }
                ensureActive()
                val stamp = System.currentTimeMillis()
                val row =
                    JSONObject()
                        .put("time", stamp)
                        .put("matched", result.matched)
                        .put("total", result.total)
                        .put("items", snapshotJson(result.items))
                platform.write(key, row.toString())
                report.value = result.copy(checked = format.format(Instant.ofEpochMilli(stamp)))
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                report.update { it.copy(failed = true) }
                false
            } finally {
                current = null
                report.update { it.copy(busy = false) }
                lock.unlock()
            }
        }
}
