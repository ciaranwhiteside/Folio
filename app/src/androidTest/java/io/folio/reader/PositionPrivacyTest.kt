package io.folio.reader

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class PositionPrivacyTest {
    @Test
    fun privateReadingAndClear() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("test-history", 0)
        val positions = context.getSharedPreferences("test-positions", 0)
        val store = ReadingPositions(prefs, positions)
        try {
            prefs
                .edit()
                .clear()
                .putString("saved", "keep")
                .putString("offset-guide-1", "40")
                .apply()
            store.save("one", 200, 400)
            assertEquals(50, positions.getInt("progress:one", 0))
            assertEquals(200, store.restore("one"))
            assertEquals(200, store.restoreArticle("one", 1700))
            store.saveArticle("one", 200, 400)
            assertEquals(850, store.restoreArticle("one", 1700))
            store.saveArticle("one", 0, 0)
            assertEquals(200, store.restoreArticle("one", 400))
            prefs.edit().putString("track", "false").apply()
            assertEquals(0, store.restore("one"))
            assertEquals(0, store.restoreArticle("one", 400))
            store.saveArticle("one", 333, 500)
            store.save("one", 450)
            store.save("private", 12, 20)
            assertFalse(positions.contains("progress:private"))
            assertFalse(positions.contains("private"))
            assertEquals(200, positions.getInt("one", 0))
            ReadingPositions.setTracking(prefs, "false")
            val privateReader = ReadingPositions(prefs, positions)
            ReadingPositions.setTracking(prefs, "true")
            privateReader.save("private", 55)
            store.save("one", 55)
            assertEquals(200, positions.getInt("one", 0))
            assertFalse(positions.contains("private"))
            val current = ReadingPositions(prefs, positions)
            val guide = requireNotNull(current.guideSaver("offset-guide-1"))
            guide("60")
            assertEquals("60", prefs.getString("offset-guide-1", null))
            current.save("pdf", 7, 14)
            assertEquals(50, positions.getInt("progress:pdf", 0))
            val removed = ReadingPositions(prefs, positions, "a")
            val retained = ReadingPositions(prefs, positions, "ab")
            removed.save("a:page", 3, 10, "three.xhtml")
            assertEquals("three.xhtml", removed.restoreChapter("a:page"))
            assertEquals("", privateReader.restoreChapter("a:page"))
            retained.save("ab:page", 4, 10)
            removed.saveArticle("a:article", 300, 400)
            current.removeArchive("a")
            removed.saveArticle("a:article", 20, 40)
            assertFalse(positions.contains("extent:a:article"))
            removed.save("a:page", 5, 10, "five.xhtml")
            assertFalse(positions.contains("chapter:a:page"))
            retained.save("ab:page", 6, 10)
            assertFalse(positions.contains("a:page"))
            assertFalse(positions.contains("progress:a:page"))
            assertEquals(6, retained.restore("ab:page"))
            ReadingPositions(prefs, positions).clear()
            current.save("pdf", 10, 14)
            guide("80")
            assertTrue(positions.all.isEmpty())
            assertEquals(setOf("saved", "track"), prefs.all.keys)
        } finally {
            prefs.edit().clear().apply()
            positions.edit().clear().apply()
        }
    }
}
