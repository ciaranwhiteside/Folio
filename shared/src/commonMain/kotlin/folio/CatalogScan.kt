package folio

import kotlinx.coroutines.*

// The feed can include entries without a usable ZIM. They still occupy server offsets.
class CatalogPage(private val listings: List<Listing>, val entryCount: Int) : AbstractList<Listing>() {
    override val size get() = listings.size
    override fun get(index: Int) = listings[index]
}

internal val List<Listing>.hasNextCatalogPage: Boolean
    get() = ((this as? CatalogPage)?.entryCount ?: size) >= 30

internal data class CatalogProgress(
    val items: List<Listing>,
    val next: Int,
    val more: Boolean,
    val pages: Int,
    val matches: Int,
    val repeated: Boolean = false,
)

internal enum class ScanMode(val pages: Int, val target: Int) {
    FirstMatch(2, 1),
    More(10, 12),
}

// Advance by the server page size even when adjacent pages share entries.
// Publish complete pages so Stop and Retry never discard a successful request.
internal suspend fun scanCatalog(
    loaded: List<Listing>, start: Int,
    matches: (Listing) -> Boolean,
    fetch: suspend (Int) -> List<Listing>,
    resume: CatalogProgress? = null,
    mode: ScanMode = ScanMode.More,
    publish: (CatalogProgress) -> Unit,
) {
    val seen = loaded.mapTo(hashSetOf()) { it.url }
    var items = loaded
    var found = resume?.matches ?: 0
    var duplicates = 0
    var offset = start
    for (page in (resume?.pages ?: 0) + 1..mode.pages) {
        currentCoroutineContext().ensureActive()
        val batch = fetch(offset)
        currentCoroutineContext().ensureActive()
        val fresh = batch.filter { seen.add(it.url) }
        items = items + fresh
        found += fresh.count(matches)
        offset += 30
        val more = batch.hasNextCatalogPage
        duplicates = if (more && batch.isNotEmpty() && fresh.isEmpty()) duplicates + 1 else 0
        publish(CatalogProgress(items, offset, more, page, found, duplicates >= 2))
        if (!more || duplicates >= 2 || found >= mode.target) return
        yield()
    }
}
