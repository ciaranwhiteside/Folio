import kotlin.test.*

class PositionSessionsTest {
    private val data = mutableMapOf("offset-a" to "42")
    private val sessions = PositionSessions(data::get) { key, value -> data[key] = value }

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
