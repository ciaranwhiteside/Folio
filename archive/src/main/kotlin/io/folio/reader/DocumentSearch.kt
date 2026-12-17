package io.folio.reader

import folio.Page
import folio.hasPresentationGlyphs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val documentSpaces = Regex("[\\s\\p{Z}]+")

internal fun documentTerm(value: String) = value.trim().replace(documentSpaces, " ")

internal fun pdfExcerpt(raw: String, query: String): String? {
    val term = documentTerm(folio.documentSearchText(query))
    return if (term.isEmpty()) null else documentExcerpt(folio.documentSearchText(raw), term)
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

internal data class DocumentHit(val preview: String, val passage: String)

internal fun EpubSource.chapterExcerpt(path: String, query: String) = chapterHit(path, query)?.preview

internal fun EpubSource.chapterHit(path: String, query: String): DocumentHit? {
    val body = org.jsoup.Jsoup.parse(resource(path).second.decodeToString()).body()
    body.select("script,style,nav,[hidden]").remove()
    val text = body.text()
    documentExcerpt(text, query)?.let { return DocumentHit(it, query) }
    // WebView Find needs the source glyphs even when the user typed expanded letters.
    if (!query.hasPresentationGlyphs() && !text.hasPresentationGlyphs()) return null
    val range = folio.documentRanges(text, query).firstOrNull() ?: return null
    val source = text.substring(range)
    return documentExcerpt(text, source)?.let { DocumentHit(it, source) }
}

internal fun incompleteChapterMessage(count: Int) =
    if (count == 1) "Couldn’t search 1 chapter." else "Couldn’t search $count chapters."

internal class IncompleteEpubSearch(val unavailable: Int) :
    java.io.IOException(incompleteChapterMessage(unavailable))

// Flush all usable hits before signalling a partial scan to the library's source picker.
internal suspend fun EpubSource.searchChapters(
    bookId: String,
    term: String,
    early: (suspend (List<Page>) -> Unit)?,
    limit: Int = folio.DOCUMENT_PREVIEW,
): List<Page> {
    val pending = mutableListOf<Page>()
    var total = 0
    var unavailable = unavailableChapters
    for ((path, title) in chapters) {
        currentCoroutineContext().ensureActive()
        val excerpt = try {
            chapterHit(path, term)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unavailable++
            continue
        }
        if (excerpt == null && !title.contains(term, true)) continue
        pending.add(Page(bookId, path, title, matchText = excerpt?.preview.orEmpty(),
            findPassage = excerpt?.passage.orEmpty()))
        total++
        if (early != null && (total == 1 || pending.size == 8)) {
            early(pending.toList())
            pending.clear()
        }
        if (total == limit) break
    }
    currentCoroutineContext().ensureActive()
    if (unavailable > 0 && early != null) {
        if (pending.isNotEmpty()) early(pending.toList())
        throw IncompleteEpubSearch(unavailable)
    }
    return pending
}
