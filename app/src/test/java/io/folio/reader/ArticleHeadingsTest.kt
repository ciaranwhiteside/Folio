package io.folio.reader

import folio.*
import org.junit.Assert.*
import org.junit.Test

class ArticleHeadingsTest {
    @Test fun headingsBeyondTheFirst250KeepTheirDestination() {
        val html = buildString {
            append("<nav><h2>Menu</h2></nav><h1>Index</h1>")
            repeat(500) { append("<h2 id='area$it'>Area $it</h2><h6>Weather</h6>") }
            append("<aside><h2>Other articles</h2></aside>")
        }
        val rows = articleHeadings(html)
        val parents = rows.sectionParents()
        assertEquals(1001, rows.size)
        assertEquals("area499", rows[999].anchor)
        val search = SectionSearch("weather 499")
        assertEquals(listOf(1000), rows.indices.filter { search.matches(rows[it].title, parents[it]) })
        assertEquals("", rows.last().anchor)
    }

    @Test fun prefersRealAnchorsAndFallsBackForDuplicateOrMissingTargets() {
        val rows = articleHeadings("""
            <section id="group"><h2>Group</h2><h3>Unlinked</h3>
            <h4><span id="old">Old markup</span></h4><h5 id="old">Duplicate</h5>
            <h2 hidden>Hidden</h2><h3 aria-hidden="true">Invisible</h3></section>
        """)
        assertEquals(listOf("group", "", "old", ""), rows.map { it.anchor })
    }
}
