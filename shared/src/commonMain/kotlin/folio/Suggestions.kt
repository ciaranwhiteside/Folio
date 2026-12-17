package folio

import kotlin.math.abs
import kotlinx.coroutines.*

internal data class Suggestion(val book: Book, val page: Page?, val score: Int) {
    val title
        get() = page?.title ?: book.title
}

// Banded optimal string alignment with adjacent transpositions. Reuse three
// rows across candidates, including when scanning a very large collection list.
internal class TitleMatcher(query: String) {
    private val term = query.trim().lowercase().replace('_', ' ')
    private val edits = if (term.length < 7) 1 else 2
    private val rows = Array(3) { IntArray(term.length + 1) }

    fun score(value: String): Int? {
        if (term.length !in 3..80 || value.length > 256) return null
        val v = value.trim().lowercase().replace('_', ' ')
        if (v.isEmpty()) return null
        val stop =
            if (v.length <= term.length + edits) v.length
            else
                (term.length - edits..term.length + edits).firstOrNull {
                    it < v.length && v[it].isWhitespace()
                } ?: return null
        if (abs(stop - term.length) > edits) return null
        val inf = edits + 1
        for (j in term.indices) rows[0][j] = j
        rows[0][term.length] = term.length
        for (i in 1..stop) {
            val r = rows[i % 3]
            val prev = rows[(i + 2) % 3]
            val lo = maxOf(1, i - edits)
            val hi = minOf(term.length, i + edits)
            r[lo - 1] = if (lo == 1) i else inf
            if (hi < term.length) r[hi + 1] = inf
            var best = inf
            for (j in lo..hi) {
                var cost =
                    minOf(
                        r[j - 1] + 1,
                        prev[j] + 1,
                        prev[j - 1] + if (v[i - 1] == term[j - 1]) 0 else 1,
                    )
                if (i >= 2 && j >= 2 && v[i - 1] == term[j - 2] && v[i - 2] == term[j - 1])
                    cost = minOf(cost, rows[(i + 1) % 3][j - 2] + 1)
                r[j] = cost
                best = minOf(best, cost)
            }
            if (best > edits) return null
        }
        val distance = rows[stop % 3][term.length]
        return if (distance > edits) null else distance * 1000 + v.length - stop
    }
}

internal suspend fun suggestTitles(
    books: List<Book>,
    saved: List<Page>,
    query: String,
    collectionsOnly: Boolean,
    lookup: suspend (Book, String) -> List<Page>,
): List<Suggestion> {
    val q = query.trim()
    if (q.length !in 3..80 || q.none { it.isLetter() }) return emptyList()
    val matcher = TitleMatcher(q)
    val best = mutableListOf<Suggestion>()
    fun consider(book: Book, page: Page?) {
        val score = matcher.score(page?.title ?: book.title) ?: return
        if (best.size == 6 && score >= best.last().score) return
        if (best.any { it.book.id == book.id && it.page?.path == page?.path }) return
        best.add(Suggestion(book, page, score))
        best.sortBy { it.score }
        if (best.size > 6) best.removeAt(6)
    }
    val context = currentCoroutineContext()
    val marks = if (collectionsOnly) emptyMap() else saved.groupBy { it.book }
    for (book in books) {
        context.ensureActive()
        if (collectionsOnly || books.size > 1) consider(book, null)
        if (!collectionsOnly) {
            for (p in book.pages) consider(book, p)
            for (p in marks[book.id].orEmpty()) consider(book, p)
        }
    }
    if (!collectionsOnly) {
        for (book in books.asSequence().filter { it.pages.isEmpty() }.take(12)) {
            context.ensureActive()
            try {
                for (p in lookup(book, q)) if (p.book == book.id) consider(book, p)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                context.ensureActive()
            }
        }
    }
    return best
}
