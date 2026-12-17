package io.folio.reader

import folio.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val documentSpaces = Regex("[\\s\\p{Z}]+")

internal fun documentTerm(value: String) = value.trim().replace(documentSpaces, " ")

internal fun pdfExcerpt(raw: String, query: String): String? {
    val term = documentTerm(folio.pdfSearchText(query))
    return if (term.isEmpty()) null else documentExcerpt(folio.pdfSearchText(raw), term)
}

internal fun documentExcerpt(raw: String, query: String): String? {
    val text = if (' ' in query) raw.replace(documentSpaces, " ") else raw
    val i = text.indexOf(query, ignoreCase = true)
    if (i < 0) return null
    val start = maxOf(0, i - 45)
    val end = minOf(text.length, i + query.length + 95)
    return (if (start > 0) "…" else "") +
        text.substring(start, end).replace(documentSpaces, " ").trim() +
        (if (end < text.length) "…" else "")
}

internal fun EpubSource.chapterExcerpt(path: String, query: String): String? {
    val body = org.jsoup.Jsoup.parse(resource(path).second.decodeToString()).body()
    body.select("script,style,nav,[hidden]").remove()
    return documentExcerpt(body.text(), query)
}

// Flush all usable hits before signalling a partial scan to the library's source picker.
internal suspend fun EpubSource.searchChapters(
    bookId: String,
    term: String,
    early: (suspend (List<Page>) -> Unit)?,
    limit: Int = folio.DOCUMENT_PREVIEW,
): List<Page> {
    val pending = mutableListOf<Page>()
    var total = 0
    var failure: Exception? = null
    for ((path, title) in chapters) {
        currentCoroutineContext().ensureActive()
        val excerpt = try {
            chapterExcerpt(path, term)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
            continue
        }
        if (excerpt == null && !title.contains(term, true)) continue
        pending.add(Page(bookId, path, title, matchText = excerpt.orEmpty(),
            findPassage = if (excerpt == null) "" else term))
        total++
        if (early != null && (total == 1 || pending.size == 8)) {
            early(pending.toList())
            pending.clear()
        }
        if (total == limit) break
    }
    currentCoroutineContext().ensureActive()
    if (failure != null && early != null) {
        if (pending.isNotEmpty()) early(pending.toList())
        throw failure
    }
    return pending
}
