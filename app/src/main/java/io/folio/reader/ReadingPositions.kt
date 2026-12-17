package io.folio.reader

import android.content.SharedPreferences
import androidx.core.content.edit

internal class ReadingPositions(
    private val prefs: SharedPreferences,
    private val positions: SharedPreferences,
    private val book: String? = null,
) {
    // Keep revocation in memory. No callback can survive a process restart.
    companion object {
        private val generations = java.util.WeakHashMap<SharedPreferences, Any>()

        private val readers = java.util.WeakHashMap<ReadingPositions, Unit>()

        fun setTracking(prefs: SharedPreferences, value: String) = synchronized(generations) {
            if (prefs.getString("track", null) != value) generations.remove(prefs)
            prefs.edit { putString("track", value) }
        }
    }

    private val session = synchronized(generations) {
        readers[this] = Unit
        if (prefs.getString("track", null) == "false") null
        else generations.getOrPut(prefs) { Any() }
    }

    private fun active() = session != null && readers.containsKey(this) && generations[prefs] === session &&
        prefs.getString("track", null) != "false"

    fun restore(key: String) = synchronized(generations) {
        if (active()) positions.getInt(key, 0) else 0
    }

    fun restoreArticle(key: String, range: Int) = synchronized(generations) {
        if (!active()) return@synchronized 0
        val y = positions.getInt(key, 0)
        val previous = positions.getInt("extent:$key", 0)
        // Legacy entries have only a pixel offset. Keep their exact location on first use.
        if (previous <= 0 || range <= 0) y.coerceAtLeast(0)
        else ((y.coerceIn(0, previous).toLong() * range + previous / 2) / previous).toInt()
    }

    fun saveArticle(key: String, y: Int, range: Int) = synchronized(generations) {
        if (active() && range > 0) {
            val offset = y.coerceIn(0, range)
            positions.edit {
                putInt(key, offset)
                putInt("extent:$key", range)
                putInt("progress:$key", (offset.toLong() * 100 / range).toInt())
            }
        }
    }

    fun restoreChapter(key: String) = synchronized(generations) {
        if (active()) positions.getString("chapter:$key", null).orEmpty() else ""
    }

    fun guideSaver(key: String): ((String) -> Unit)? {
        if (session == null) return null
        return { value ->
            synchronized(generations) {
                if (active()) prefs.edit { putString(key, value) }
            }
        }
    }

    fun save(key: String, y: Int, range: Int = 0, chapter: String? = null) = synchronized(generations) {
        if (active())
            positions.edit {
                putInt(key, y)
                if (chapter != null) putString("chapter:$key", chapter)
                if (range > 0)
                    putInt("progress:$key", (y.toLong() * 100 / range).toInt().coerceIn(0, 100))
            }
    }

    fun removeArchive(id: String) = synchronized(generations) {
        readers.keys.removeAll { it.positions === positions && it.book == id }
        positions.edit {
            positions.all.keys
                .filter { it.startsWith("$id:") || it.startsWith("progress:$id:") ||
                    it.startsWith("chapter:$id:") || it.startsWith("extent:$id:") }
                .forEach { remove(it) }
        }
    }

    fun clear() = synchronized(generations) {
        generations.remove(prefs)
        positions.edit { clear() }
        prefs.edit { prefs.all.keys.filter { it.startsWith("offset-") }.forEach { remove(it) } }
    }
}
