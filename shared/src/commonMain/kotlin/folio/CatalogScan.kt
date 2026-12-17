package folio

import kotlinx.coroutines.*

internal data class CatalogProgress(
    val items: List<Listing>,
    val next: Int,
    val more: Boolean,
    val pages: Int,
    val matches: Int,
)

// Advance by the server page size even when adjacent pages share entries.
// Publish complete pages so Stop and Retry never discard a successful request.
internal suspend fun scanCatalog(
    loaded: List<Listing>, start: Int,
    matches: (Listing) -> Boolean,
    fetch: suspend (Int) -> List<Listing>,
    publish: (CatalogProgress) -> Unit,
) {
    val seen = loaded.mapTo(hashSetOf()) { it.url }
    var items = loaded
    var found = 0
    var offset = start
    for (page in 1..10) {
        currentCoroutineContext().ensureActive()
        val batch = fetch(offset)
        currentCoroutineContext().ensureActive()
        val fresh = batch.filter { seen.add(it.url) }
        items = items + fresh
        found += fresh.count(matches)
        offset += 30
        val more = batch.size >= 30 && fresh.isNotEmpty()
        publish(CatalogProgress(items, offset, more, page, found))
        if (!more || found >= 12) return
        yield()
    }
}
