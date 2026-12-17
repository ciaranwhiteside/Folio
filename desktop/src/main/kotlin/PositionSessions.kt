/** Serializes privacy changes with deferred position writes from open readers. */
internal class PositionSessions(
    private val read: (String) -> String?,
    private val write: (String, String) -> Unit,
) {
    private var generation = 0L

    @Synchronized
    fun invalidate(change: () -> Unit) {
        generation++
        change()
    }

    @Synchronized
    fun open(): Session? = if (read("track") == "false") null else Session(generation)

    inner class Session internal constructor(private val opened: Long) {
        fun restore(key: String): String? = synchronized(this@PositionSessions) {
            if (opened == generation) read(key) else null
        }

        fun save(key: String, value: String) = synchronized(this@PositionSessions) {
            if (opened == generation && read("track") != "false") write(key, value)
        }
    }
}
