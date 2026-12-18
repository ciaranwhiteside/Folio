package folio

import kotlin.test.*

class WorkspaceTest {
    @Test
    fun restoreTabs() {
        val p = Page("book", "a:b", "🌗")
        val stacks =
            listOf(listOf(p, p.copy(title = "Other")), listOf(guides.first().pages.first()))
        assertEquals(stacks, unpackTabs(packTabs(stacks)))
        assertEquals(24, unpackTabs(packTabs(List(50) { listOf(p) })).size)
        assertEquals(32, unpackTabs(packTabs(listOf(List(60) { p }))).first().size)
    }

    @Test
    fun duplicateTabsKeepDifferentPathsAndHistory() {
        val p = Page("guide", "planet", "Mars")
        val current = listOf(p)
        val alternate = listOf(p.copy(anchor = "surface"))
        val history = listOf(p.copy(path = "orbit"), p)
        val stacks = listOf(current, alternate, history, alternate, current)
        assertEquals(listOf(alternate, history), distinctTabs(current, stacks))
        assertEquals(listOf(current, alternate, history), distinctTabs(emptyList(), stacks))
    }

    @Test
    fun tabFilterPreservesOriginalIndices() {
        val tabs = listOf(Page("a", "1", "Mars"), Page("b", "2", "Venus"), Page("c", "3", "Mars"))
            .map { listOf(it) }
        val books = mapOf("b" to Book("b", "The solar system", ""))
        assertEquals(listOf(0, 2), matchingTabs(tabs, books, " MARS "))
        assertEquals(listOf(1), matchingTabs(tabs, books, "solar"))
        assertTrue(matchingTabs(tabs, books, "unknown").isEmpty())
    }

    @Test
    fun restoreBatchesInReverseOrderWithoutLosingOverflow() {
        val tabs = List(24) { listOf(Page("atlas", "$it", "Map $it")) }
        val one = listOf(listOf(Page("sky", "stars", "Stars")))
        val closed = ClosedTabs().push(tabs).push(one)
        assertEquals(one, closed.latest)
        val older = closed.consume(1)
        assertEquals(tabs.take(23), older.latest)
        assertEquals(tabs.subList(5, 23), older.consume(5).latest)
        assertTrue(older.consume(23).latest.isEmpty())
        assertEquals(one, closed.latest)
    }

    @Test
    fun malformedSession() {
        for (raw in listOf("4:ab", "-2:", "not a tab", "2:xx", "1".repeat(61001))) assertTrue(
            unpackTabs(raw).isEmpty()
        )
    }
}
