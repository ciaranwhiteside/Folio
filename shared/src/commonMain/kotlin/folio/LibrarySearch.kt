package folio

import kotlin.time.TimeSource
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

const val DOCUMENT_PREVIEW = 30
const val LIBRARY_LIMIT = 960
const val TEXT_PAGE_SIZE = 120

internal suspend fun textPage(
    book: Book, query: String, offset: Int,
    search: suspend (Book, String, Int) -> List<Page>,
): Batch {
    require(offset >= 0)
    return try {
        val rows = search(book, query.trim(), offset)
        Batch(rows.take(TEXT_PAGE_SIZE), 1, rows.size > TEXT_PAGE_SIZE)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        Batch(emptyList(), 1, false, failures = 1, incomplete = setOf(book.id))
    }
}

// Keep title order and attach excerpts from overlapping full-text results.
fun mergeArchiveHits(titles: List<Page>, indexed: List<Page>): List<Page> {
    val pages = linkedMapOf<String, Page>()
    for (page in titles + indexed) {
        val previous = pages[page.path]
        if (previous == null) pages[page.path] = page
        else if (previous.matchText.isBlank() && page.matchText.isNotBlank())
            pages[page.path] = previous.copy(matchText = page.matchText)
    }
    return pages.values.toList()
}

internal fun isDocumentId(id: String) = id.startsWith("link-doc-") || id.startsWith("doc-")

// Carry literal archive matches into the reader only when a result is opened.
// Index stemming, prefix matches and disjoint terms may have no literal passage.
fun Page.openSearchResult(query: String, preview: String = matchText): Page {
    val term = query.trim()
    val request = when {
        findPassage.isNotEmpty() -> findPassage
        anchor != null || isDocumentId(book) || term.isEmpty() || term.length > 512 -> ""
        preview.contains(term, ignoreCase = true) -> term
        else -> excerptPassage(preview, term)
    }
    return copy(matchText = "", findPassage = request)
}

data class Batch(
    val pages: List<Page>,
    val scanned: Int,
    val more: Boolean,
    val failures: Int = 0,
    val matchesByBook: Map<String, Int> = emptyMap(),
    val incomplete: Set<String> = emptySet(),
    internal val retained: List<Page> = emptyList(),
    internal val hasFullText: Boolean = false,
)

// Pages are ranked within each collection. Keep bounded lanes for title and body matches.
// Each worker owns at most one native search, even for libraries with thousands of books.
fun searchLibrary(
    books: List<Book>,
    query: String,
    limit: Int = 120,
    search: suspend (Book, String) -> List<Page>,
) = searchProgressively(books, query, limit) { book, q, _ -> search(book, q) }

// A collection's first hit precedes every second hit in the same relevance tier.
// Break ties by library order so completion timing cannot decide the final ranking.
private class RankedHit(var page: Page)

private class Lane(private val limit: Int, size: Int) {
    private val ordinals = IntArray(size)
    private val ranked = ArrayList<Pair<Long, RankedHit>>()

    fun add(source: Int, hit: RankedHit) {
        val key = (ordinals[source]++.toLong() shl 32) + source
        if (ranked.size == limit && key >= ranked.last().first) return
        val index = ranked.binarySearchBy(key) { it.first }.inv()
        if (ranked.size == limit) ranked.removeAt(limit - 1)
        ranked.add(index, key to hit)
    }

    fun pages() = ranked.asSequence().map { it.second.page }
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
) = searchSources(books, query, limit, null, search)

private enum class Match { Exact, Folded, LeadingPhrase, Phrase, Prefix, Fragment, Body }

private fun Page.tier(q: String): Int {
    if (title == q) return Match.Exact.ordinal
    if (title.equals(q, true)) return Match.Folded.ordinal
    var at = title.indexOf(q, ignoreCase = true)
    if (at < 0) return Match.Body.ordinal
    val prefix = at == 0
    while (at >= 0) {
        val end = at + q.length
        if ((at == 0 || !title[at - 1].isLetterOrDigit()) &&
            (end == title.length || !title[end].isLetterOrDigit())) {
            return if (at == 0) Match.LeadingPhrase.ordinal else Match.Phrase.ordinal
        }
        at = title.indexOf(q, at + 1, ignoreCase = true)
    }
    return if (prefix) Match.Prefix.ordinal else Match.Fragment.ordinal
}

// Expanded searches can return the same path first as a title, then with an excerpt.
// The callback can run on a platform IO dispatcher, so publish through a channel.
internal fun expandedArchiveSearch(
    book: Book, query: String, limit: Int,
    search: suspend (Book, String, suspend (List<Page>) -> Unit) -> List<Page>,
) = kotlinx.coroutines.flow.channelFlow {
    val q = query.trim()
    require(limit > 0)
    if (q.isEmpty()) return@channelFlow
    val hits = linkedMapOf<String, Page>()
    suspend fun publish(batch: List<Page>, done: Boolean, failed: Boolean = false) {
        var changed = false
        for (page in batch) {
            val prior = hits[page.path]
            if (prior == null) {
                hits[page.path] = page
                changed = true
            } else if (prior.matchText.isBlank() && page.matchText.isNotBlank()) {
                hits[page.path] = prior.copy(matchText = page.matchText)
                changed = true
            }
        }
        if (!changed && !done) return
        val tiers = List(Match.entries.size) { mutableListOf<Page>() }
        for (page in hits.values) tiers[page.tier(q)].add(page)
        send(Batch(tiers.asSequence().flatten().take(limit).toList(), if (done) 1 else 0,
            hits.size > limit, if (failed) 1 else 0,
            if (done && hits.isNotEmpty()) mapOf(book.id to hits.size) else emptyMap(),
            if (failed) setOf(book.id) else emptySet(),
            hasFullText = done && hits.values.any { it.matchText.isNotBlank() }))
    }
    val final = try {
        search(book, q) { publish(it, false) }
    } catch (e: Exception) {
        ensureActive()
        publish(emptyList(), true, true)
        return@channelFlow
    }
    publish(final, true)
}.flowOn(Dispatchers.Default).buffer(1)

// A retry belongs to the same query, ordered library and result limit.
@OptIn(ExperimentalCoroutinesApi::class)
internal fun searchSources(
    books: List<Book>,
    query: String,
    limit: Int,
    previous: Batch?,
    search: suspend (Book, String, suspend (List<Page>) -> Unit) -> List<Page>,
) =
    flow {
            require(limit > 0)
            val q = query.trim()
            if (q.isEmpty()) return@flow
            val buckets = List(Match.entries.size) { Lane(limit, books.size) }
            // Partial hits can displace successful hits before their source fails.
            // Keep a second bounded ranking for completed sources only.
            val successful = List(Match.entries.size) { Lane(limit, books.size) }
            val pending = mutableMapOf<Int, LinkedHashMap<String, RankedHit>>()
            fun List<Lane>.top() = asSequence().flatMap { it.pages() }.take(limit).toList()
            val matches = IntArray(books.size)
            val incomplete = mutableSetOf<String>()
            var published = TimeSource.Monotonic.markNow()
            var count = 0
            var scanned = 0
            var failures = 0
            if (previous != null) {
                val indices = books.indices.associateBy { books[it].id }
                for ((index, book) in books.withIndex()) {
                    if (book.id in previous.incomplete) continue
                    scanned++
                    matches[index] = previous.matchesByBook[book.id] ?: 0
                    count += matches[index]
                }
                for (page in previous.retained) {
                    val source = indices.getValue(page.book)
                    val tier = page.tier(q)
                    val hit = RankedHit(page)
                    buckets[tier].add(source, hit)
                    successful[tier].add(source, hit)
                }
                emit(Batch(previous.retained, scanned, count > limit))
            }
            coroutineScope {
                val tasks = Channel<IndexedValue<Book>>(3)
                val completed = Channel<Hits>(3)
                launch {
                    for (task in books.withIndex()) {
                        if (previous == null || task.value.id in previous.incomplete) tasks.send(task)
                    }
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
                var unpublished = false
                while (scanned < books.size) {
                    // A slow full-text stage can leave every worker busy after a
                    // title arrives. Flush the batch even if no further hit arrives.
                    val found = if (!unpublished) completed.receive()
                    else completed.tryReceive().getOrNull() ?: select<Hits?> {
                        completed.onReceive { it }
                        onTimeout((100 - published.elapsedNow().inWholeMilliseconds).coerceAtLeast(0)) { null }
                    }
                    if (found == null) {
                        published = TimeSource.Monotonic.markNow()
                        unpublished = false
                        emit(Batch(buckets.top(), scanned, count > limit, failures))
                        continue
                    }
                    unpublished = true
                    val firstHit = count == 0 && found.pages.isNotEmpty()
                    // A full-text match can enrich a title already in a bounded lane.
                    // Published batches hold immutable Pages, never these mutable slots.
                    val staged = if (found.complete) pending.remove(found.source)
                        else pending.getOrPut(found.source) { linkedMapOf() }
                    val retain = found.complete && !found.failed
                    val before = count
                    for (p in found.pages) {
                        val prior = staged?.get(p.path)
                        if (prior != null) {
                            if (prior.page.matchText.isBlank() && p.matchText.isNotBlank())
                                prior.page = prior.page.copy(matchText = p.matchText)
                            continue
                        }
                        val hit = RankedHit(p)
                        staged?.put(p.path, hit)
                        val tier = p.tier(q)
                        buckets[tier].add(found.source, hit)
                        if (retain && staged == null) successful[tier].add(found.source, hit)
                        count++
                    }
                    matches[found.source] += count - before
                    if (retain) staged?.values?.forEach { hit ->
                        successful[hit.page.tier(q)].add(found.source, hit)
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
                            (!found.complete && (before < limit || books.size - scanned <= 3)) ||
                            scanned <= 3 ||
                            (found.complete && scanned % step == 0) ||
                            done ||
                            published.elapsedNow().inWholeMilliseconds >= 100
                    ) {
                        unpublished = false
                        published = TimeSource.Monotonic.markNow()
                        emit(
                            Batch(
                                buckets.top(),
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
                                if (done && failures > 0) successful.top() else emptyList(),
                            )
                        )
                    }
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .buffer(1)
