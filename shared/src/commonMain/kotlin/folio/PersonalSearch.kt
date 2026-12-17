package folio

internal data class PersonalHit(val page: Page, val excerpt: String?)

// Note text lives in the annotation title. Keep that separate from the page
// passed to navigation so it never becomes a history or tab title.
internal fun personalMatches(
    saved: List<Page>,
    notes: Map<Pair<String, String>, Page>,
    available: Set<String>,
    source: String?,
    query: String,
): List<PersonalHit> {
    val q = NotebookQuery(query)
    if (q.empty) return emptyList()
    return saved
        .mapNotNull { p ->
            if (p.book !in available || (source != null && p.book != source)) return@mapNotNull null
            val note = notes[p.book to p.path]?.title
            if (!q.matches(p.title, "", note.orEmpty())) return@mapNotNull null
            PersonalHit(p, note?.let(q::excerpt))
        }
        .sortedByDescending { it.excerpt != null }
}
