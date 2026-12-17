import kotlin.test.*

class PositionSessionsTest {
    private val data = mutableMapOf("offset-a" to "42")
    private val sessions = PositionSessions(data::get) { key, value -> data[key] = value }

    @Test fun removalIsScopedAndSurvivesRestart() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            fun sessions() = PositionSessions(
                { key -> dir.resolve(key).takeIf { it.exists() }?.readText() },
                { key, value -> dir.resolve(key).writeText(value) },
            )
            val store = sessions()
            val a = assertNotNull(store.open("a"))
            val b = assertNotNull(store.open("ab"))
            dir.resolve("offset-zim-old").writeText("30")
            assertEquals("30", a.restore("offset-zim-old"))
            a.save("offset-av-1", "4000")
            b.save("offset-pdf-2", "5")
            store.remove("a", dir)
            a.save("offset-av-1", "5000")
            b.save("offset-pdf-2", "6")
            val restarted = sessions()
            val fresh = assertNotNull(restarted.open("a"))
            assertNull(fresh.restore("offset-zim-old"))
            assertNull(fresh.restore("offset-av-1"))
            assertEquals("6", restarted.open("ab")?.restore("offset-pdf-2"))
            fresh.save("offset-zim-old", "12")
            assertEquals("12", fresh.restore("offset-zim-old"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun privateIntervalRevokesOpenReaders() {
        val old = assertNotNull(sessions.open())
        assertEquals("42", old.restore("offset-a"))
        sessions.invalidate { data["track"] = "false" }
        assertNull(sessions.open())
        sessions.invalidate { data["track"] = "true" }
        val fresh = assertNotNull(sessions.open())
        fresh.save("offset-a", "80")
        old.save("offset-a", "20")
        assertNull(old.restore("offset-a"))
        assertEquals("80", fresh.restore("offset-a"))
    }

    @Test fun delayedWritesCannotRecreateClearedHistory() {
        val open = List(3) { assertNotNull(sessions.open()) }
        sessions.invalidate { data.clear() }
        open.forEachIndexed { index, reader -> reader.save("offset-$index", "15") }
        assertTrue(data.isEmpty())
    }
}
