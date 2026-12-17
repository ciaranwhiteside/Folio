package io.folio.reader

import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import folio.*
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jsoup.Jsoup

internal data class IndexProgress(
    val cursor: Int = 0, val total: Int = 0, val articles: Int = 0, val skipped: Int = 0,
    val active: Boolean = false, val problem: String = "", val lowSpace: Boolean = false,
) {
    val done get() = total > 0 && cursor == total
}

// Private FTS4 indexes for collections that ship without Xapian. The cursor and
// corresponding articles commit together so interrupted batches can be replayed.
internal class ArticleIndex(
    private val folder: File,
    val available: () -> Long = {
        android.os.StatFs((if (folder.isDirectory) folder else folder.parentFile!!).path).availableBytes
    },
    private val open: (Book) -> LocalZim,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val slot = Semaphore(1)
    private val jobs = ConcurrentHashMap<String, Job>()
    val states = MutableStateFlow<Map<String, IndexProgress>>(emptyMap())
    fun updates(book: Book) = states.map { it[book.id] }.distinctUntilChanged()
        .drop(1).filter { it != null && !it.active }.map { Unit }
    fun file(book: Book) = File(folder, "${UUID.nameUUIDFromBytes(book.id.toByteArray())}.db")
    fun snapshot(base: StorageSnapshot, books: List<Book>) = base.withIndexSizes(folder, books, ::file)
    fun bytes() = folder.listFiles().orEmpty().sumOf { it.length() }
    fun exists(book: Book) = file(book).isFile
    private fun read(book: Book) = SQLiteDatabase.openDatabase(
        file(book).path, null, SQLiteDatabase.OPEN_READONLY
    )

    private fun progress(db: SQLiteDatabase) =
        db.rawQuery("SELECT pos,total,articles,skipped FROM progress", null).use { row ->
            if (row.moveToFirst()) IndexProgress(row.getInt(0), row.getInt(1), row.getInt(2), row.getInt(3))
            else IndexProgress()
        }

    fun inspect(book: Book): IndexProgress = try {
        if (exists(book)) read(book).use(::progress) else IndexProgress()
    } catch (_: Exception) {
        IndexProgress(problem = "Index unavailable. Remove it and try again.")
    }

    fun search(book: Book, query: String, limit: Int, offset: Int = 0): List<Page> {
        val terms = Regex("[\\p{L}\\p{N}]+").findAll(query.take(512)).take(12).map { it.value }.toList()
        if (terms.isEmpty()) return emptyList()
        val match = terms.joinToString(" ") { "\"$it\"" }
        return read(book).use { db ->
            db.rawQuery(
                "SELECT path,title,snippet(pages,'','',' … ',2,24) FROM pages WHERE pages MATCH ? ORDER BY rowid LIMIT ? OFFSET ?",
                arrayOf(match, limit.toString(), offset.toString())
            ).use { rows ->
                buildList {
                    while (rows.moveToNext()) add(Page(book.id, rows.getString(0), rows.getString(1),
                        matchText = rows.getString(2).orEmpty().take(1200)))
                }
            }
        }
    }

    private fun update(book: Book, value: IndexProgress) {
        states.update { it + (book.id to value) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized
    fun start(book: Book) {
        if (jobs[book.id]?.isCompleted == false) return
        update(book, IndexProgress(active = true))
        jobs[book.id] = scope.launch(start = CoroutineStart.ATOMIC) {
            update(book, inspect(book).copy(active = true, problem = ""))
            var error = ""
            var lowSpace = false
            try {
                slot.withPermit { ensureActive(); build(book) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IndexSpaceLow) {
                lowSpace = true
                error = e.message.orEmpty()
            } catch (_: Exception) {
                error = "Index paused. Check storage and archive access."
            } finally {
                val disk = inspect(book)
                update(book, disk.copy(problem = disk.problem.ifEmpty { error }, lowSpace = lowSpace))
            }
        }
    }

    fun pause(book: Book) { jobs[book.id]?.cancel() }

    @Synchronized
    fun remove(book: Book): Job {
        val old = jobs[book.id]
        old?.cancel()
        val removal = scope.launch {
            old?.join()
            SQLiteDatabase.deleteDatabase(file(book))
            update(book, if (exists(book)) IndexProgress(problem = "Could not remove index.") else IndexProgress())
        }
        jobs[book.id] = removal
        return removal
    }

    private suspend fun build(book: Book) {
        checkIndexSpace(available())
        folder.mkdirs()
        open(book).use { zim ->
            SQLiteDatabase.openOrCreateDatabase(file(book), null).use { db ->
                db.enableWriteAheadLogging()
                db.execSQL("CREATE TABLE IF NOT EXISTS progress(pos INTEGER,total INTEGER,articles INTEGER,skipped INTEGER)")
                db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS pages USING fts4(path,title,body,notindexed=path,tokenize=unicode61)")
                var scan = progress(db).copy(total = zim.entryCount)
                db.compileStatement("INSERT INTO pages VALUES(?,?,?)").use { insert ->
                    while (!scan.done) {
                        currentCoroutineContext().ensureActive()
                        checkIndexSpace(available())
                        // Parse without holding SQLite's writer lock. Cap both the number of
                        // entries and the retained text, even on archives with very large pages.
                        val rows = ArrayList<Triple<String, String, String>>(64)
                        var end = scan.cursor
                        var characters = 0
                        var skipped = scan.skipped
                        while (end < scan.total && end - scan.cursor < 64 && characters < 524288) {
                            val i = end++
                            currentCoroutineContext().ensureActive()
                            val row = try {
                                val (path, title, bytes) = zim.indexEntry(i) ?: continue
                                val doc = Jsoup.parse(bytes.decodeToString())
                                doc.select("script,style,nav,footer,noscript,.mw-editsection,.navbox").remove()
                                Triple(path, title.ifBlank { path }, doc.body().text().take(524288))
                            } catch (_: Exception) {
                                skipped++
                                continue
                            }
                            if (row.third.isBlank()) continue
                            rows.add(row)
                            characters += row.first.length + row.second.length + row.third.length
                        }
                        val articles = scan.articles + rows.size
                        currentCoroutineContext().ensureActive()
                        db.transaction(exclusive = false) {
                            for (row in rows) {
                                insert.bindString(1, row.first)
                                insert.bindString(2, row.second)
                                insert.bindString(3, row.third)
                                insert.executeInsert()
                            }
                            db.execSQL("INSERT OR REPLACE INTO progress(rowid,pos,total,articles,skipped) VALUES(1,?,?,?,?)",
                                arrayOf(end, scan.total, articles, skipped))
                        }
                        scan = IndexProgress(end, scan.total, articles, skipped)
                        update(book, scan.copy(active = true))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArticleIndexPanel(index: ArticleIndex, book: Book, embedded: suspend () -> Boolean) {
    val builtIn by produceState<Boolean?>(null, book.id) {
        value = withContext(Dispatchers.IO) { runCatching { embedded() }.getOrNull() }
    }
    if (builtIn != false) {
        if (builtIn == true) Text("Built-in full-text index", Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.bodySmall)
        return
    }
    val states by index.states.collectAsState()
    val initial by produceState<IndexProgress?>(null, book.id) {
        value = withContext(Dispatchers.IO) { index.inspect(book) }
    }
    val scan = states[book.id] ?: initial ?: return
    var confirm by remember(book.id) { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(when {
                scan.done -> "Local text index"
                scan.active -> "Indexing articles"
                scan.cursor > 0 -> "Partial text index"
                else -> "Titles only"
            }, style = MaterialTheme.typography.titleMedium)
            Text(scan.problem.ifEmpty {
                if (scan.total == 0) "Search inside articles. The index can be larger than the archive."
                else "${scan.articles} articles indexed · ${scan.skipped} skipped"
            }, style = MaterialTheme.typography.bodySmall)
            IndexSpaceLabel(index.file(book), scan.active, scan.done, index.available)
            if (scan.total > 0 && !scan.done)
                LinearProgressIndicator({ scan.cursor.toFloat() / scan.total }, Modifier.fillMaxWidth().padding(vertical = 12.dp))
            FlowRow {
                if (scan.active) TextButton({ index.pause(book) }) { Text("Pause indexing") }
                else {
                    if (!scan.done) TextButton({ index.start(book) }) {
                        Text(if (scan.cursor == 0) "Build index" else "Resume indexing")
                    }
                    if (scan.total > 0 || (scan.problem.isNotEmpty() && !scan.lowSpace))
                        TextButton({ confirm = true }) { Text("Remove index") }
                }
            }
        }
    }
    if (confirm) AlertDialog({ confirm = false },
        title = { Text("Remove search index?") },
        text = { Text("Title search stays available. Your archive and notes will be kept.") },
        confirmButton = { TextButton({ confirm = false; index.remove(book) }) { Text("Remove") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}
