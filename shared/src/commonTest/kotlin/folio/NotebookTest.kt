package folio

import kotlin.test.*

class NotebookTest {
    @Test
    fun markdownOnlyContainsSelectedTitlesCollectionsAndNotes() {
        val entries =
            listOf(
                Clip(
                    Page("id", "/private/file", "Birds\n## Spring", "article body"),
                    "Field guide",
                    "Dawn #鳥\r\n\r\n![image](https://example.org)\n<script>",
                ),
                Clip(Page("id", "2", "Another"), "Field guide", "Private #winter"),
            )
        val selected = entries.filter { it.matches("dawn", "#鳥") }
        val result = buildString { selected.writeMarkdown(this) }
        assertTrue(result.startsWith("# Folio notebook\n\n1 saved page\n\n## Birds \\#\\# Spring"))
        assertTrue(result.contains("**Collection** · Field guide"))
        assertTrue(result.contains("> Dawn \\#鳥  \n>   \n> \\!\\[image\\]"))
        assertTrue(result.contains("\\<script\\>"))
        for (secret in
            listOf("Private", "Another", "/private/file", "article body", "\r")) assertFalse(
            result.contains(secret)
        )
    }

    @Test
    fun bookmarksWithoutNotesRetainTheirOrder() {
        val clips = listOf("First", "Second").map { Clip(Page("book", it, it), "Guide", "") }
        val result = buildString { clips.writeMarkdown(this) }
        assertTrue(result.contains("2 saved pages"))
        assertTrue(result.indexOf("## First") in 0 until result.indexOf("## Second"))
        assertFalse(result.contains("> "))
    }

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
