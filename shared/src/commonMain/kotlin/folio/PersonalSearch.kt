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
    val q = query.trim()
    if (q.isBlank()) return emptyList()
    return saved
        .mapNotNull { p ->
            if (p.book !in available || (source != null && p.book != source)) return@mapNotNull null
            val note = notes[p.book to p.path]?.title
            val hit = note?.indexOf(q, ignoreCase = true) ?: -1
            if (hit < 0 && !p.title.contains(q, true)) return@mapNotNull null
            val snippet =
                if (note == null || hit < 0) null
                else {
                    val start = maxOf(0, hit - 36)
                    val end = minOf(note.length, hit + q.length + 96)
                    (if (start > 0) "…" else "") +
                        note.substring(start, end).replace('\n', ' ') +
                        (if (end < note.length) "…" else "")
                }
            PersonalHit(p, snippet)
        }
        .sortedByDescending { it.excerpt != null }
}
