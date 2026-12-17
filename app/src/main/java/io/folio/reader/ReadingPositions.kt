package io.folio.reader

import android.content.SharedPreferences
import androidx.core.content.edit

internal class ReadingPositions(
    private val prefs: SharedPreferences,
    private val positions: SharedPreferences,
) {
    private val enabled
        get() = prefs.getString("track", null) != "false"

    fun restore(key: String) = if (enabled) positions.getInt(key, 0) else 0

    // Check at the point of use, including delayed WebView checkpoints.
    fun save(key: String, y: Int, range: Int = 0) {
        if (enabled)
            positions.edit {
                putInt(key, y)
                if (range > 0)
                    putInt("progress:$key", (y.toLong() * 100 / range).toInt().coerceIn(0, 100))
            }
    }

    fun clear() {
        positions.edit { clear() }
        prefs.edit { prefs.all.keys.filter { it.startsWith("offset-") }.forEach { remove(it) } }
    }
}
