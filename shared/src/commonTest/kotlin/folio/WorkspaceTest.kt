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
    fun malformedSession() {
        for (raw in listOf("4:ab", "-2:", "not a tab", "2:xx", "1".repeat(61001))) assertTrue(
            unpackTabs(raw).isEmpty()
        )
    }
}
