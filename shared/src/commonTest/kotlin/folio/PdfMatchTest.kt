package folio

import kotlin.test.*

class PdfMatchTest {
    @Test fun originalOffsetsAcrossWrappedLines() {
        val text = "🌙  Polar\r\n  NIGHT\nPolar night"
        val matches = pdfMatches(text, "polar night")
        assertEquals(listOf("Polar\r\n  NIGHT", "Polar night"), matches.map { text.substring(it) })
        assertEquals(2, pdfMatches(text, "night").size)
        assertTrue(pdfMatches(text, "  ").isEmpty())
        assertEquals(listOf(1..3), pdfMatches("a[x]b", "[x]"))
    }
}
