package io.folio.reader

import folio.Page
import kotlinx.coroutines.*

// A missing body index is normal. A failed lookup on an existing index is
// incomplete. Publish usable hits before reporting that failure to the shelf.
internal suspend fun archiveResults(
    exact: Page?,
    early: (suspend (List<Page>) -> Unit)?,
    suggestions: () -> List<Page>,
    hasBody: () -> Boolean,
    body: () -> List<Page>,
    expand: Boolean = false,
): List<Page> {
    var failure: Exception? = null
    fun <T> attempt(fallback: T, read: () -> T): T =
        try {
            read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (failure == null) failure = e
            fallback
        }

    val seen = hashSetOf<String>()
    val titles = (listOfNotNull(exact) + attempt(emptyList(), suggestions)).filter { seen.add(it.path) }
    currentCoroutineContext().ensureActive()
    val indexed = attempt(false, hasBody)
    if (expand) {
        if (indexed && titles.isNotEmpty()) early?.invoke(titles)
        currentCoroutineContext().ensureActive()
        val merged = folio.mergeArchiveHits(titles, if (indexed) attempt(emptyList(), body) else emptyList())
        if (early != null) failure?.let {
            if (merged.isNotEmpty()) early(merged)
            throw it
        }
        return merged
    }
    if (early != null && titles.isNotEmpty() && (indexed || failure != null)) {
        early(titles)
        // Allow a superseded query to stop before entering native full-text search.
        if (indexed) delay(100)
    }
    val extra = if (indexed) attempt(emptyList(), body).distinctBy { it.path } else emptyList()
    currentCoroutineContext().ensureActive()
    if (early == null) return folio.mergeArchiveHits(titles, extra)
    failure?.let {
        if (extra.isNotEmpty()) early(extra)
        throw it
    }
    return if (indexed) extra.filter { it.path !in seen || it.matchText.isNotBlank() } else titles
}
