package folio

import kotlin.time.TimeSource
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

const val DOCUMENT_PREVIEW = 30
const val LIBRARY_LIMIT = 960

internal fun isDocumentId(id: String) = id.startsWith("link-doc-") || id.startsWith("doc-")

data class Batch(
    val pages: List<Page>,
    val scanned: Int,
    val more: Boolean,
    val failures: Int = 0,
    val matchesByBook: Map<String, Int> = emptyMap(),
    val incomplete: Set<String> = emptySet(),
)

// Pages are ranked within each collection. Keep bounded lanes for exact, prefix and other matches.
// Each worker owns at most one native search, even for libraries with thousands of books.
fun searchLibrary(
    books: List<Book>,
    query: String,
    limit: Int = 120,
    search: suspend (Book, String) -> List<Page>,
) = searchProgressively(books, query, limit) { book, q, _ -> search(book, q) }

// A collection's first hit precedes every second hit in the same relevance tier.
// Break ties by library order so completion timing cannot decide the final ranking.
private class Lane(private val limit: Int, size: Int) {
    private val ordinals = IntArray(size)
    private val ranked = ArrayList<Pair<Long, Page>>()

    fun add(source: Int, page: Page) {
        val key = (ordinals[source]++.toLong() shl 32) + source
        if (ranked.size == limit && key >= ranked.last().first) return
        val index = ranked.binarySearchBy(key) { it.first }.inv()
        if (ranked.size == limit) ranked.removeAt(limit - 1)
        ranked.add(index, key to page)
    }

    fun pages() = ranked.asSequence().map { it.second }
}

private data class Hits(
    val source: Int,
    val pages: List<Page>,
    val complete: Boolean,
    val failed: Boolean = false,
)

fun searchProgressively(
    books: List<Book>,
    query: String,
    limit: Int,
    search: suspend (Book, String, suspend (List<Page>) -> Unit) -> List<Page>,
) =
    flow {
            require(limit > 0)
            val q = query.trim()
            if (q.isEmpty()) return@flow
            val buckets = List(4) { Lane(limit, books.size) }
            val matches = IntArray(books.size)
            val incomplete = mutableSetOf<String>()
            var published = TimeSource.Monotonic.markNow()
            var count = 0
            var scanned = 0
            var failures = 0
            coroutineScope {
                val tasks = Channel<IndexedValue<Book>>(3)
                val completed = Channel<Hits>(3)
                launch {
                    for (task in books.withIndex()) tasks.send(task)
                    tasks.close()
                }
                repeat(minOf(books.size, 3)) {
                    launch {
                        for ((index, book) in tasks) {
                            ensureActive()
                            val pages =
                                if (book.pages.isEmpty())
                                    try {
                                        search(book, q) { early ->
                                            completed.send(Hits(index, early, false))
                                        }
                                    } catch (_: Exception) {
                                        ensureActive()
                                        completed.send(Hits(index, emptyList(), true, true))
                                        continue
                                    }
                                else
                                    book.pages.filter {
                                        it.title.contains(q, true) || it.body.contains(q, true)
                                    }
                            completed.send(Hits(index, pages, true))
                        }
                    }
                }
                while (scanned < books.size) {
                    val found = completed.receive()
                    val firstHit = count == 0 && found.pages.isNotEmpty()
                    matches[found.source] += found.pages.size
                    for (p in found.pages) {
                        val i =
                            when {
                                p.title == q -> 0
                                p.title.equals(q, true) -> 1
                                p.title.startsWith(q, true) -> 2
                                else -> 3
                            }
                        buckets[i].add(found.source, p)
                        count++
                    }
                    if (found.failed) {
                        failures++
                        incomplete += books[found.source].id
                    }
                    if (found.complete) scanned++
                    val done = scanned == books.size
                    val step = if (scanned < 256) 16 else 256
                    if (
                        firstHit ||
                            scanned <= 3 ||
                            (found.complete && scanned % step == 0) ||
                            done ||
                            published.elapsedNow().inWholeMilliseconds >= 100
                    ) {
                        published = TimeSource.Monotonic.markNow()
                        emit(
                            Batch(
                                buckets.asSequence().flatMap { it.pages() }.take(limit).toList(),
                                scanned,
                                count > limit,
                                failures,
                                if (done)
                                    buildMap {
                                        for (i in matches.indices) if (matches[i] > 0)
                                            put(books[i].id, matches[i])
                                    }
                                else emptyMap(),
                                if (done) incomplete.toSet() else emptySet(),
                            )
                        )
                    }
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .buffer(1)
