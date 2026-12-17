package folio

import kotlin.test.*

class ReadingDesignTest {
    @Test
    fun preferenceRoundTrip() {
        for (paper in Paper.entries) for (spacing in 0..2) for (margin in 0..2) {
            val d = ReadingDesign(paper, spacing, margin)
            assertEquals(d, ReadingDesign.read(d.encode()))
        }
        assertEquals(ReadingDesign(), ReadingDesign.read(null))
        assertEquals(ReadingDesign(), ReadingDesign.read("bad,6,-42"))
        assertEquals(Paper.Night, Paper.Auto.resolve(true))
        assertEquals(Paper.Warm, Paper.Warm.resolve(true))
    }
}
