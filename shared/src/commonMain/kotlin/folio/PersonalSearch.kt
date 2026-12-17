package folio

internal data class PersonalHit(val page: Page, val excerpt: String?, val displayTitle: String)

// Note text lives in the annotation title. Keep that separate from the page
// passed to navigation so it never becomes a history or tab title.
internal fun personalMatches(
    saved: List<Page>,
    notes: Map<Pair<String, String>, Page>,
    available: Set<String>,
    source: String?,
    query: String,
    titles: Map<String, String> = emptyMap(),
    checkActive: () -> Unit = {},
): List<PersonalHit> {
    val q = NotebookQuery(query)
    if (q.empty) return emptyList()
    // Stable buckets preserve save order within each tier and hold only existing page references.
    val annotated = mutableListOf<Page>()
    val exact = mutableListOf<Page>()
    val related = mutableListOf<Page>()
    val collection = mutableListOf<Page>()
    for (page in saved) {
        checkActive()
        if (page.book !in available || (source != null && page.book != source)) continue
        val note = notes[page.book to page.path]?.title.orEmpty()
        val title = page.notebookTitle()
        if (!q.matches(title, titles[page.book].orEmpty(), note)) continue
        when {
            q.matchesNote(note) -> annotated
            q.exactTitle(title) -> exact
            q.matchesTitle(title) -> related
            else -> collection
        }.add(page)
    }

    val groups = listOf(annotated, exact, related, collection)
    return object : AbstractList<PersonalHit>() {
        override val size = groups.sumOf { it.size }

        override fun get(index: Int): PersonalHit {
            var offset = index
            for (group in groups) {
                if (offset < group.size) {
                    val page = group[offset]
                    val excerpt = if (group === annotated)
                        notes[page.book to page.path]?.title?.let(q::excerpt) else null
                    return PersonalHit(page, excerpt, page.notebookTitle())
                }
                offset -= group.size
            }
            throw IndexOutOfBoundsException("No notebook result at $index")
        }
    }
}
