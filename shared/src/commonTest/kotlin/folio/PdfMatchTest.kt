package folio

import kotlin.test.*

class PdfMatchTest {
    @Test fun quoteSelectedMatchWithoutCuttingUnicode() {
        val text = "Polar night at sea. " + "🌌".repeat(151) + " Inland POLAR\n   Night " + "🌌".repeat(151)
        val range = pdfMatches(text, "polar night").last()
        assertEquals("POLAR Night", pdfQuote(text, range, false))
        val excerpt = pdfQuote(text, range, true)
        assertContains(excerpt, "Inland POLAR Night")
        assertFalse("at sea" in excerpt)
        assertTrue(excerpt.startsWith("…") && excerpt.endsWith("…"))
        assertEquals(excerpt, excerpt.encodeToByteArray().decodeToString())
        assertEquals("Sky", pdfQuote("Sky", 0..2, true))
    }

    @Test fun originalOffsetsAcrossWrappedLines() {
        val text = "🌙  Polar\r\n  NIGHT\nPolar night"
        val matches = pdfMatches(text, "polar night")
        assertEquals(listOf("Polar\r\n  NIGHT", "Polar night"), matches.map { text.substring(it) })
        assertEquals(2, pdfMatches(text, "night").size)
        assertTrue(pdfMatches(text, "  ").isEmpty())
        assertEquals(listOf(1..3), pdfMatches("a[x]b", "[x]"))
    }
}
