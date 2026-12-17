package folio

import kotlin.test.*

class NotebookTest {
    @Test
    fun notesGroupAcrossLanguages() {
        assertEquals(
            setOf("#birds", "#été", "#鳥", "#star_map"),
            tagsIn("#Birds, #birds #Été\n#鳥 #Star_map. https://example.org/#anchor C# # --"),
        )
    }

    @Test
    fun filterCombinesWithSearch() {
        val clip = Clip(Page("sky", "1", "Meteors"), "Night Sky", "Watch before dawn #summer")
        assertTrue(clip.matches("SKY", "notes"))
        assertTrue(clip.matches("meteor", "#summer"))
        assertTrue(clip.matches("dawn", ""))
        assertFalse(clip.matches("dawn", "#sum"))
        assertFalse(clip.copy(note = "").matches("", "notes"))
        assertFalse(clip.matches("winter", "#summer"))
    }
}
