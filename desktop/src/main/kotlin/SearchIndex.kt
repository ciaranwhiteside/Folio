import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import folio.*
import java.io.File
import java.sql.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import org.jsoup.Jsoup

internal data class Scan(
    val position: Int = 0,
    val total: Int = 0,
    val articles: Int = 0,
    val skipped: Int = 0,
    val active: Boolean = false,
    val problem: String = "",
) {
    val done
        get() = position == total && total > 0
}

internal class SearchIndex(
    private val folder: File,
    val available: () -> Long = { (if (folder.isDirectory) folder else folder.absoluteFile.parentFile).usableSpace },
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val slot = Semaphore(1)
    private val jobs = ConcurrentHashMap<String, Job>()
    val states = MutableStateFlow<Map<String, Scan>>(emptyMap())

    // Refresh the selected archive once when a job settles, never for each batch of entries.
    fun updates(book: Book) = states.map { it[book.id] }
        .distinctUntilChanged().drop(1).filter { it != null && !it.active }.map { Unit }

    fun db(book: Book): File {
        require(book.id.matches(Regex("zim-[0-9a-f]{32}")))
        return File(folder, book.id + ".sqlite")
    }

    private fun stamp(file: File) = "v1-${file.length()}-${file.lastModified()}"

    private fun connect(book: Book): Connection =
        DriverManager.getConnection("jdbc:sqlite:" + db(book).absolutePath)

    private fun status(c: Connection, file: File): Scan? =
        c.createStatement().use { s ->
            s.executeQuery("SELECT * FROM progress").use { r ->
                if (r.next() && r.getString(1) == stamp(file))
                    Scan(r.getInt(2), r.getInt(3), r.getInt(4), r.getInt(5))
                else null
            }
        }

    fun inspect(file: File, book: Book): Scan {
        if (!db(book).isFile) return Scan()
        return runCatching {
                connect(book).use { status(it, file) }
                    ?: Scan(problem = "Archive changed. Rebuild the index.")
            }
            .getOrDefault(Scan(problem = "Index unavailable. Rebuild to repair it."))
    }

    fun start(file: File, book: Book) {
        if (jobs[book.id]?.isCompleted == false) return
        jobs[book.id] =
            scope.launch {
                fun update(s: Scan) {
                    states.update { it + (book.id to s) }
                }
                update(inspect(file, book).copy(active = true, problem = ""))
                try {
                    slot.withPermit { build(file, book) { update(it.copy(active = true)) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    update(
                        inspect(file, book)
                            .copy(problem = if (e is IndexSpaceLow) e.message.orEmpty()
                                else "Index paused. Check disk space and archive access.")
                    )
                    return@launch
                } finally {
                    if (states.value[book.id]?.problem.isNullOrBlank() || !isActive)
                        update(inspect(file, book))
                }
            }
    }

    fun pause(book: Book) {
        jobs[book.id]?.cancel()
    }

    @Synchronized
    fun remove(book: Book): Job? {
        if (!book.id.startsWith("zim-")) return null
        val old = jobs[book.id]
        old?.cancel()
        val removal =
            scope.launch {
                old?.join()
                val target = db(book)
                val failed = target.exists() && !target.delete()
                states.update {
                    it + (book.id to Scan(problem = if (failed) "Could not remove index." else ""))
                }
            }
        jobs[book.id] = removal
        return removal
    }

    suspend fun build(file: File, book: Book, report: (Scan) -> Unit = {}) {
        checkIndexSpace(available())
        folder.mkdirs()
        val fingerprint = stamp(file)
        val target = db(book)
        if (target.exists() && inspect(file, book).problem.isNotBlank()) check(target.delete())
        LocalZim(file).use { zim ->
            require(zim.id == book.id)
            connect(book).use { c ->
                c.createStatement().use { s ->
                    s.execute("PRAGMA busy_timeout=5000")
                    s.execute(
                        "CREATE TABLE IF NOT EXISTS progress (stamp TEXT, cursor INTEGER, total INTEGER, articles INTEGER, skipped INTEGER)"
                    )
                    s.execute(
                        "CREATE VIRTUAL TABLE IF NOT EXISTS pages USING fts5(path UNINDEXED,title,body,tokenize='unicode61 remove_diacritics 2')"
                    )
                }
                var scan = status(c, file) ?: Scan(total = zim.entryCount)
                report(scan)
                c.autoCommit = false
                c.prepareStatement("INSERT INTO pages VALUES(?,?,?)").use { add ->
                    c.prepareStatement(
                            "INSERT OR REPLACE INTO progress(rowid,stamp,cursor,total,articles,skipped) VALUES(1,?,?,?,?,?)"
                        )
                        .use { save ->
                            while (!scan.done) {
                                currentCoroutineContext().ensureActive()
                                checkIndexSpace(available())
                                check(fingerprint == stamp(file))
                                val end = minOf(scan.total, scan.position + 128)
                                var count = scan.articles
                                var errors = scan.skipped
                                for (i in scan.position until end) {
                                    currentCoroutineContext().ensureActive()
                                    val row =
                                        try {
                                            zim.indexEntry(i)
                                        } catch (_: Exception) {
                                            errors++
                                            continue
                                        } ?: continue
                                    val (path, title, bytes) = row
                                    val text =
                                        try {
                                            val doc = Jsoup.parse(bytes.decodeToString())
                                            doc.select(
                                                    "script,style,nav,footer,noscript,.mw-editsection,.navbox"
                                                )
                                                .remove()
                                            doc.body().text().take(524288)
                                        } catch (_: Exception) {
                                            errors++
                                            continue
                                        }
                                    if (text.isBlank()) continue
                                    add.setString(1, path)
                                    add.setString(2, title.ifBlank { path })
                                    add.setString(3, text)
                                    add.executeUpdate()
                                    count++
                                }
                                scan = Scan(end, scan.total, count, errors)
                                save.setString(1, fingerprint)
                                save.setInt(2, end)
                                save.setInt(3, scan.total)
                                save.setInt(4, count)
                                save.setInt(5, errors)
                                save.executeUpdate()
                                c.commit()
                                report(scan)
                            }
                        }
                }
            }
        }
    }

    fun nearbyTextSearch(book: Book, file: File): SharedTextSearch = { term, offset ->
        val state = inspect(file, book)
        if (state.articles == 0) null
        else search(file, book, term, TEXT_PAGE_SIZE + 1, offset)
            .map { (page, excerpt) -> page.copy(matchText = excerpt) }
    }

    fun search(file: File, book: Book, query: String, limit: Int = 32, offset: Int = 0): List<Pair<Page, String>> {
        require(limit in 1..LIBRARY_LIMIT + 1 && offset >= 0)
        if (!db(book).isFile) return emptyList()
        val words =
            Regex("[\\p{L}\\p{N}]+").findAll(query.take(512)).take(12).map { it.value }.toList()
        if (words.isEmpty()) return emptyList()
        val match = words.joinToString(" AND ") { "\"$it\"" } + "*"
        return connect(book).use { c ->
            if (status(c, file) == null) return emptyList()
            c.prepareStatement(
                    "SELECT path,title,snippet(pages,2,'','',' … ',22) FROM pages WHERE pages MATCH ? ORDER BY bm25(pages,0,6,1), rowid LIMIT ? OFFSET ?"
                )
                .use { s ->
                    s.setString(1, match)
                    s.setInt(2, limit)
                    s.setInt(3, offset)
                    s.executeQuery().use { r ->
                        buildList {
                            while (r.next()) add(
                                Page(book.id, r.getString(1), r.getString(2)) to r.getString(3)
                            )
                        }
                    }
                }
        }
    }
}

@Composable
internal fun IndexPanel(index: SearchIndex, file: File, book: Book, search: Boolean = false) {
    val states by index.states.collectAsState()
    val live = states[book.id]
    // A backgrounded window can miss every active frame between two settled scans.
    val disk by produceState<Scan?>(null, file, book.id, live?.takeUnless { it.active }) {
        if (live?.active != true) value = withContext(Dispatchers.IO) { index.inspect(file, book) }
    }
    val s = live?.takeIf { it.active || it.problem.isNotEmpty() } ?: disk ?: return
    if (search && s.done && !s.active && s.problem.isEmpty()) {
        Text(
            "Text index · ${s.articles} articles" + if (s.skipped > 0) " · ${s.skipped} skipped" else "",
            Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    var confirm by remember { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            !search -> "Full-text search"
                            s.articles == 0 -> "Titles only"
                            else -> "Partial text index"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        when {
                            s.problem.isNotEmpty() -> s.problem
                            search && s.active -> "${s.articles} articles indexed · Results refresh when indexing stops"
                            search && s.position > 0 -> "Paused · ${s.articles} articles indexed"
                            search -> "Search inside articles. The index can be larger than the archive."
                            s.active || s.done || s.position > 0 ->
                                "${s.articles} articles · ${if(s.done)"Ready" else if(s.active)"Indexing" else "Paused"}" +
                                    if (s.skipped > 0) " · ${s.skipped} skipped" else ""
                            else -> "Search inside articles. The index can be larger than the archive."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton({
                    when {
                        s.active -> index.pause(book)
                        s.done -> confirm = true
                        else -> index.start(file, book)
                    }
                }) {
                    Text(
                        when {
                            s.active -> "Pause"
                            s.done -> "Remove"
                            s.position > 0 -> "Resume"
                            else -> "Build index"
                        }
                    )
                }
            }
            IndexSpaceLabel(index.db(book), s.active, s.done, index.available)
            if (!s.done && s.total > 0) {
                LinearProgressIndicator({ s.position.toFloat() / s.total }, Modifier.fillMaxWidth().padding(vertical = 12.dp))
                if (!search && !s.active) TextButton({ confirm = true }) { Text("Discard partial index") }
            }
        }
    }
    if (confirm)
        AlertDialog(
            { confirm = false },
            title = { Text("Remove search index?") },
            text = {
                Text("Title search will still work. Your archive and notes stay on this device.")
            },
            confirmButton = {
                TextButton({
                    index.remove(book)
                    confirm = false
                }) {
                    Text("Remove")
                }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
}
