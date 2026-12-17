package folio

import kotlin.test.*

class MotionTest {
    private val explore = ScreenPosition(1, null, false, 0)

    @Test
    fun reverseNavigationMirrorsForwardNavigation() {
        val saved = explore.copy(tab = 2)
        val search = saved.copy(search = true)
        val article = search.copy(depth = 1)
        val linked = article.copy(depth = 2)
        listOf(explore, saved, search, article, linked).zipWithNext { from, to ->
            assertEquals(1, to.directionFrom(from))
            assertEquals(-1, from.directionFrom(to))
        }
    }

    @Test
    fun sameScreenDoesNotAnimateOnRecomposition() {
        assertEquals(0, explore.copy().directionFrom(explore))
    }
}
