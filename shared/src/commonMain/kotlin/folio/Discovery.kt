package folio

// Store preferences, never a stale free-space estimate or the user's search terms.
internal data class CatalogDefaults(
    val order: CatalogOrder = CatalogOrder.Relevant,
    val small: Boolean = false,
    val images: Boolean = false,
    val indexed: Boolean = false,
    val fits: Boolean = false,
) {
    fun encode() = listOf(order.name, small, images, indexed, fits).joinToString("|")

    companion object {
        fun read(raw: String?): CatalogDefaults {
            val fields = raw?.split('|') ?: return CatalogDefaults()
            if (fields.size != 5) return CatalogDefaults()
            val order = CatalogOrder.entries.find { it.name == fields.first() } ?: return CatalogDefaults()
            val flags = fields.drop(1).map { it.toBooleanStrictOrNull() ?: return CatalogDefaults() }
            return CatalogDefaults(order, flags[0], flags[1], flags[2], flags[3])
        }
    }
}

internal fun topSources(books: List<Book>, hits: Map<String, Int>): List<Pair<Book, Int>> {
    val best = mutableListOf<Pair<Book, Int>>()
    for (book in books) {
        val count = hits[book.id] ?: continue
        if (count <= 0) continue
        val index = best.indexOfFirst { it.second < count }
        if (index >= 0) best.add(index, book to count)
        else if (best.size < 6) best.add(book to count)
        if (best.size > 6) best.removeAt(6)
    }
    return best
}
