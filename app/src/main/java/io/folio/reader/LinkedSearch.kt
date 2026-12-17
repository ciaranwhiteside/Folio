package io.folio.reader

import folio.Book
import folio.Page
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// The caller serializes staging so a broad search needs space for only one document.
internal suspend fun searchLinkedDocument(
    cache: File,
    source: ArticleSource,
    book: Book,
    query: String,
    early: (suspend (List<Page>) -> Unit)?,
    limit: Int = folio.DOCUMENT_PREVIEW,
): List<Page> {
    val term = documentTerm(query)
    if (term.isEmpty()) return emptyList()
    val path = source.canonical("")
    val pdf = path.endsWith(".pdf")
    if (pdf && android.os.Build.VERSION.SDK_INT < 35)
        throw UnsupportedOperationException("PDF text requires Android 15")
    val hits = mutableListOf<Page>()
    var total = 0
    suspend fun hit(key: String, title: String, excerpt: String) {
        hits.add(Page(book.id, key, title, matchText = excerpt,
            findPassage = if (excerpt.isBlank()) "" else term))
        total++
        if (early != null && (total == 1 || hits.size == 8)) {
            early(hits.toList())
            hits.clear()
        }
    }
    if (pdf) {
        source.openPdf(path, cache, StagedContent.SEARCH).use { doc ->
            for (i in 0 until doc.count) {
                currentCoroutineContext().ensureActive()
                val text = doc.excerpt(i, term) ?: continue
                hit((i + 1).toString(), "Page ${i + 1}", text)
                if (total >= limit) break
            }
        }
        return hits
    }
    val file = readerCache.create(cache, StagedContent.SEARCH)
    try {
        source.stageDocument(path, file)
        EpubSource.open(file).use { doc ->
            file.delete()
            return doc.searchChapters(book.id, term, early, limit)
        }
    } finally {
        file.delete()
    }
}
