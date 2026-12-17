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
    return saved
        .mapNotNull { p ->
            checkActive()
            if (p.book !in available || (source != null && p.book != source)) return@mapNotNull null
            val note = notes[p.book to p.path]?.title
            val title = p.notebookTitle()
            if (!q.matches(title, titles[p.book].orEmpty(), note.orEmpty())) return@mapNotNull null
            PersonalHit(p, note?.let(q::excerpt), title)
        }
        .sortedByDescending { it.excerpt != null }
}
