package folio

internal data class LibraryResults(val books: List<Book>, val bytes: Long, val allPinned: Boolean, val indexBytes: Long) {
    fun updatePins(pins: Set<String>): Set<String> {
        val ids = books.mapTo(hashSetOf()) { it.id }
        return if (allPinned) pins - ids else pins + ids
    }
}

internal fun libraryResults(
    archives: List<Book>,
    copies: Map<String, Long>,
    query: String,
    filter: Int,
    order: Int,
    pins: Set<String>,
    indexSizes: Map<String, Long> = emptyMap(),
): LibraryResults {
    val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val books =
        archives
            .filter { book ->
                (when (filter) {
                    1 -> book.id in copies
                    2 -> book.id !in copies
                    4 -> book.id in indexSizes
                    3 -> book.id in pins
                    else -> true
                }) && terms.all { book.title.contains(it, true) || book.info.contains(it, true) }
            }
            .toMutableList()
    when (order) {
        0 -> books.sortByDescending { if (filter == 4) indexSizes[it.id] else copies[it.id] ?: -1L }
        2 -> books.sortWith { a, b -> a.title.compareTo(b.title, true) }
    }
    return LibraryResults(
        books,
        books.sumOf { copies[it.id] ?: 0L },
        books.isNotEmpty() && books.all { it.id in pins },
        books.sumOf { indexSizes[it.id] ?: 0L },
    )
}
