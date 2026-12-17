/** Serializes privacy changes with deferred position writes from open readers. */
internal class PositionSessions(
    private val read: (String) -> String?,
    private val write: (String, String) -> Unit,
) {
    private var generation = 0L
    private val active = java.util.WeakHashMap<Session, Unit>()

    private fun prefix(book: String) =
        "offset-book-" + java.util.UUID.nameUUIDFromBytes(book.encodeToByteArray()) + "-"

    @Synchronized
    fun remove(book: String, state: java.io.File) {
        active.keys.removeAll { it.book == book }
        val prefix = prefix(book)
        val files = state.listFiles() ?: throw java.io.IOException("Cannot list reading positions")
        // Older filenames hash the entire page, so their owner cannot be inferred.
        // Suppress legacy fallback for this book even after a restart.
        if (files.any { it.name.startsWith("offset-zim-") || it.name.startsWith("offset-pdf-") ||
                it.name.startsWith("offset-av-") }) write(prefix + "removed", "1")
        for (file in files) {
            if (file.name.startsWith(prefix) && file.name != prefix + "removed")
                java.nio.file.Files.deleteIfExists(file.toPath())
        }
    }

    @Synchronized
    fun invalidate(change: () -> Unit) {
        generation++
        change()
    }

    @Synchronized
    fun open(book: String? = null): Session? =
        if (read("track") == "false") null
        else Session(generation, book).also { active[it] = Unit }

    inner class Session internal constructor(private val opened: Long, val book: String?) {
        private val scope = book?.let { prefix(it) }.orEmpty()
        private fun valid() = opened == generation && active.containsKey(this)

        fun restore(key: String): String? = synchronized(this@PositionSessions) {
            if (!valid()) null
            else read(scope + key) ?: if (book != null && read(scope + "removed") == null) read(key) else null
        }

        fun save(key: String, value: String) = synchronized(this@PositionSessions) {
            if (valid() && read("track") != "false") write(scope + key, value)
        }
    }
}
