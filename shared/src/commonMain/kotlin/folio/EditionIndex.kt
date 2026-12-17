package folio

private val releaseFile = Regex("""^(.+)_(\d{4}-(?:0[1-9]|1[0-2])[a-z]?)\.zim$""")

class EditionIndex(books: List<Book>) {
    private val exact = mutableSetOf<String>()
    private val newest = mutableMapOf<String, String>()

    init {
        for (book in books) {
            val name = book.editionFile
            if (name.isBlank() || !name.endsWith(".zim")) continue
            exact.add(name)
            val (series, date) = releaseFile.matchEntire(name)?.destructured ?: continue
            if (date > newest[series].orEmpty()) newest[series] = date
        }
    }

    val seriesCount
        get() = newest.size

    fun series(item: Listing) =
        releaseFile.matchEntire(item.url.substringAfterLast('/'))?.groupValues?.get(1)?.takeIf {
            it in newest
        }

    fun installed(item: Listing) = item.url.substringAfterLast('/') in exact

    fun update(item: Listing): Boolean {
        val (series, date) =
            releaseFile.matchEntire(item.url.substringAfterLast('/'))?.destructured ?: return false
        return date > (newest[series] ?: return false)
    }

    fun status(item: Listing): String? {
        if (installed(item)) return "In library"
        val (series, date) =
            releaseFile.matchEntire(item.url.substringAfterLast('/'))?.destructured ?: return null
        val have = newest[series] ?: return null
        return if (date > have) "Update available · You have $have"
        else "You have a newer edition · $have"
    }
}
