package folio

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

data class Batch(val pages: List<Page>, val scanned: Int, val more: Boolean, val failures: Int = 0)

// Pages are ranked within each collection. Keep bounded lanes for exact, prefix and other matches.
// Each worker owns at most one native search, even for libraries with thousands of books.
fun searchLibrary(
    books: List<Book>,
    query: String,
    limit: Int = 120,
    search: suspend (Book, String) -> List<Page>,
) = searchProgressively(books, query, limit) { book, q, _ -> search(book, q) }

private data class Hits(val pages: List<Page>, val complete: Boolean, val failed: Boolean = false)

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
            val buckets = List(4) { mutableListOf<Page>() }
            var count = 0
            var scanned = 0
            var failures = 0
            coroutineScope {
                val tasks = Channel<Book>(3)
                val completed = Channel<Hits>(3)
                launch {
                    for (book in books) tasks.send(book)
                    tasks.close()
                }
                repeat(minOf(books.size, 3)) {
                    launch {
                        for (book in tasks) {
                            ensureActive()
                            val pages =
                                if (book.pages.isEmpty())
                                    try {
                                        search(book, q) { early ->
                                            completed.send(Hits(early, false))
                                        }
                                    } catch (_: Exception) {
                                        ensureActive()
                                        completed.send(Hits(emptyList(), true, true))
                                        continue
                                    }
                                else
                                    book.pages.filter {
                                        it.title.contains(q, true) || it.body.contains(q, true)
                                    }
                            completed.send(Hits(pages, true))
                        }
                    }
                }
                while (scanned < books.size) {
                    val found = completed.receive()
                    for (p in found.pages) {
                        val i =
                            when {
                                p.title == q -> 0
                                p.title.equals(q, true) -> 1
                                p.title.startsWith(q, true) -> 2
                                else -> 3
                            }
                        if (buckets[i].size < limit) buckets[i].add(p)
                        count++
                    }
                    if (found.failed) failures++
                    if (found.complete) scanned++
                    if (scanned <= 3 || scanned % 16 == 0 || scanned == books.size) {
                        emit(
                            Batch(
                                buckets.asSequence().flatten().take(limit).toList(),
                                scanned,
                                count > limit,
                                failures,
                            )
                        )
                    }
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .buffer(1)
