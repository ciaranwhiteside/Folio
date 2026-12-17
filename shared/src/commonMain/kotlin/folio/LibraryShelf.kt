package folio

enum class ShelfKind(val label: String) {
    All("All"), Pinned("Pinned"), Archive("ZIM"), Pdf("PDF"), Epub("EPUB"), Map("Maps"), Guide("Guides")
}

class LibraryShelf(
    val books: List<Book>,
    val ids: Set<String>,
    val counts: Map<ShelfKind, Int>,
    val selected: ShelfKind,
)

internal fun Book.shelfKind() = when {
    pages.isNotEmpty() -> ShelfKind.Guide
    isDocumentId(id) && (info.startsWith("PDF ·") || info == "Linked · PDF") -> ShelfKind.Pdf
    isDocumentId(id) && (info.startsWith("EPUB ·") || info == "Linked · EPUB") -> ShelfKind.Epub
    isOfflineMap -> ShelfKind.Map
    else -> ShelfKind.Archive
}

// Keep the complete ID set for history and pin cleanup, even while filtering.
fun libraryShelf(all: List<Book>, pins: Set<String>, requested: ShelfKind, check: () -> Unit = {}): LibraryShelf {
    val ids = HashSet<String>(all.size)
    val totals = IntArray(ShelfKind.entries.size)
    val matches = if (requested == ShelfKind.All) null else mutableListOf<Book>()
    for ((index, book) in all.withIndex()) {
        if (index % 256 == 0) check()
        ids.add(book.id)
        val kind = book.shelfKind()
        totals[kind.ordinal]++
        val pinned = book.id in pins
        if (pinned) totals[ShelfKind.Pinned.ordinal]++
        if (kind == requested || (pinned && requested == ShelfKind.Pinned)) matches?.add(book)
    }
    val counts = linkedMapOf(ShelfKind.All to all.size)
    ShelfKind.entries.forEach { kind ->
        val total = totals[kind.ordinal]
        if (total in 1 until all.size) counts[kind] = total
    }
    val selected = requested.takeIf { it in counts } ?: ShelfKind.All
    val visible = if (selected == ShelfKind.All) all else requireNotNull(matches)
    val sorted = if (pins.isEmpty() || selected == ShelfKind.Pinned) visible else {
        val (first, rest) = visible.partition { it.id in pins }
        first + rest
    }
    return LibraryShelf(sorted, ids, counts, selected)
}
