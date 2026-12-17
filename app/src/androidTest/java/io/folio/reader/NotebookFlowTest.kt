package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import org.junit.*
import org.junit.Assume.assumeTrue

class NotebookFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    private fun get(by: BySelector) =
        requireNotNull(device.wait(Until.findObject(by), 12000)) { "Missing $by" }

    @Test fun exportSelectedCitations() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("exportCsl") == "yes")
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = instrumentation.targetContext
        val library = (context.applicationContext as FolioApp).store
        kotlinx.coroutines.runBlocking { library.ready.await() }
        val pages = listOf(
            Page("qa", DocumentRoute.prefix("pdf", "private/Atlas.pdf?token=secret") + "41", "Page 41"),
            Page("qa", "private/2", "Omitted page"),
        )
        val notes = listOf(pages.first().copy(title = "Confidential #private\n\n“Sea ice reflects sunlight.”"))
        val snapshot = NotebookSnapshot(pages, notes, mapOf("qa" to "Climate archive"))
        for ((key, value) in snapshot.entries) {
            val prior = library.read(key).orEmpty()
            check(prior.isEmpty() || prior == value)
        }
        val path = "/sdcard/Download/Folio-references.json"
        check(device.executeShellCommand("if test -e $path; then echo exists; fi").isBlank())
        library.commitNotebook(snapshot)
        context.startActivity(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        get(By.text("Saved")).click()
        get(By.text("Export")).click()
        get(By.text("References (RIS)")).click()
        get(By.text("Review references")).click()
        get(By.text("PDF page 41"))
        get(By.desc("Include reference 2")).click()
        get(By.text("1 of 2 selected"))
        get(By.text("Back")).click()
        get(By.text("References (CSL JSON)")).click()
        get(By.text("Review references")).click()
        get(By.text("1 of 2 selected"))
        get(By.text("Choose file")).click()
        get(By.clazz("android.widget.EditText").textContains("Folio-references"))
        get(By.text(java.util.regex.Pattern.compile("(?i)save"))).click()
        get(By.text("CSL JSON saved"))
        val records = org.json.JSONArray(device.executeShellCommand("cat $path"))
        Assert.assertEquals(1, records.length())
        val row = records.getJSONObject(0)
        Assert.assertEquals(5, row.length())
        Assert.assertTrue(row.getString("id").matches(Regex("folio-[0-9a-f]+-[0-9a-f]+")))
        Assert.assertEquals("chapter", row.getString("type"))
        Assert.assertEquals("Page 41 · Atlas", row.getString("title"))
        Assert.assertEquals("Climate archive", row.getString("container-title"))
        Assert.assertEquals("41", row.getString("page"))
    }

    @Test fun exportEpubGuide() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("exportGuide") == "yes")
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = instrumentation.targetContext
        val library = (context.applicationContext as FolioApp).store
        val pages = listOf(Page("qa", "private/1", "Ocean & ice"), Page("qa", "private/2", "Omitted page"))
        val notes = listOf(pages.first().copy(title = "Confidential #private\n\n“Sea ice reflects sunlight.”"))
        for ((key, text) in NotebookSnapshot(pages, notes, mapOf("qa" to "Climate atlas")).entries) {
            val prior = library.read(key).orEmpty()
            check(prior.isEmpty() || prior == text)
        }
        library.commitNotebook(NotebookSnapshot(pages, notes, mapOf("qa" to "Climate atlas")))
        context.startActivity(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        get(By.text("Saved")).click()
        get(By.text("Export")).click()
        get(By.text("Reading guide (EPUB)")).click()
        get(By.text("Review guide")).click()
        get(By.text("Titles, collections and standalone quotes"))
        get(By.desc("Include page 2 in guide")).click()
        get(By.text("1 of 2 selected"))
        get(By.text("Choose file")).click()
        get(By.clazz("android.widget.EditText").textContains("Folio-guide"))
        get(By.text(java.util.regex.Pattern.compile("(?i)save"))).click()
        get(By.text("EPUB saved"))
    }

    @Test
    fun offlineNotebook() {
        val context = instrumentation.targetContext
        val store = (context.applicationContext as FolioApp).store
        val keys = listOf("saved", "notes", "saved-sources")
        assumeTrue(keys.all { store.read(it).isNullOrEmpty() })
        val book =
            Book("link-zim-" + java.util.UUID.randomUUID(), "Temporary field guide", "Linked")
        val bookmark = Page(book.id, "A/Sky", "Observations")
        val note = bookmark.copy(title = "Twilight #sky")
        try {
            store.write("saved", listOf(bookmark).encode())
            store.write("notes", listOf(note).encode())
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            get(By.text("Search your library"))
            fun remove(erase: Boolean) {
                store.archives.value = listOf(book) + store.archives.value
                get(By.text(book.title)).click()
                get(By.desc("Remove archive")).click()
                get(By.textContains("Keep 1 saved page"))
                if (erase) {
                    get(By.text("Also delete bookmarks and notes")).click()
                    get(By.textContains("Permanently delete"))
                }
                get(By.text("Remove")).click()
                get(By.text("Search your library"))
            }
            remove(false)
            get(By.text("Saved")).click()
            get(By.text("Unavailable · 1")).click()
            get(By.text(book.title))
            get(By.text(note.title)).click()
            get(By.clazz("android.widget.EditText")).text = "Evening #sky"
            get(By.text("Save note")).click()
            get(By.text("Evening #sky"))
            get(By.text("Library")).click()
            remove(true)
            get(By.text("Saved")).click()
            get(By.text("Keep a field notebook"))
            Assert.assertTrue(keys.all { store.read(it).isNullOrEmpty() })
        } finally {
            store.archives.value = store.archives.value.filterNot { it.id == book.id }
            for (key in keys) {
                val pages = store.read(key).orEmpty().decode(emptyList())
                if (pages.any { it.book == book.id })
                    store.write(key, pages.filterNot { it.book == book.id }.encode())
            }
        }
    }

    @Test
    fun saveFilterAndUndo() {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("folio", 0)
        // Keep any existing user annotations intact.
        assumeTrue(
            prefs.getString("notes", null).isNullOrEmpty() &&
                prefs.getString("saved", null).isNullOrEmpty()
        )
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        get(By.text("Search your library")).click()
        get(By.clazz("android.widget.EditText")).text = "meteor"
        get(By.desc("Clear search"))
        device.waitForIdle()
        get(By.text("Meteor showers")).click()
        get(By.desc("Article note")).click()
        get(By.clazz("android.widget.EditText")).text = "August nights #sky"
        get(By.text("Save note")).click()
        get(By.desc("Back")).click()
        get(By.desc("Clear search"))
        get(By.clazz("android.widget.EditText")).text = "August nights"
        get(By.textContains("From your notebook"))
        get(By.text("August nights #sky")).click()
        get(By.text("Save note"))
        get(By.clazz("android.widget.EditText").text("August nights #sky")).text = "August nights revised #sky"
        get(By.text("Save note")).click()
        get(By.text("August nights revised #sky"))
        if (InstrumentationRegistry.getArguments().getString("stopAfterEdit") == "true") return
        get(By.desc("Back")).click()
        exportAndUndo()
    }

    // Run separately after force-stopping the disposable app between instrumentation calls.
    @Test fun resumeEditedNotebook() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("resumeEdited") == "true")
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("folio", 0)
        val saved = prefs.getString("saved", null).orEmpty().decode(emptyList()).single()
        val note = prefs.getString("notes", null).orEmpty().decode(emptyList()).single()
        check(saved.title == "Meteor showers" && saved.copy(title = "August nights revised #sky") == note)
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        get(By.text("Search your library"))
        exportAndUndo()
    }

    private fun exportAndUndo() {
        get(By.text("Saved")).click()
        get(By.text("#sky")).click()
        get(By.text("Export")).click()
        get(By.textContains("1 private note"))
        get(By.text("References (RIS)")).click()
        get(By.textContains("Private notes and tags stay in Folio"))
        if (InstrumentationRegistry.getArguments().getString("saveReferences") == "true") {
            get(By.text("Review references")).click()
            get(By.text("Choose file")).click()
            get(By.clazz("android.widget.EditText").textContains("Folio-references"))
            get(By.text(java.util.regex.Pattern.compile("(?i)save"))).click()
            get(By.text("RIS saved"))
        } else get(By.text("Cancel")).click()
        if (InstrumentationRegistry.getArguments().getString("saveBibTeX") == "true") {
            get(By.text("Export")).click()
            get(By.text("References (BibTeX)")).click()
            get(By.text("Review references")).click()
            get(By.text("Choose file")).click()
            get(By.clazz("android.widget.EditText").textContains("Folio-references"))
            get(By.text(java.util.regex.Pattern.compile("(?i)save"))).click()
            get(By.text("BibTeX saved"))
        }
        if (InstrumentationRegistry.getArguments().getString("saveMarkdown") == "true") {
            get(By.text("Export")).click()
            get(By.text("Choose file")).click()
            // Wait for DocumentsUI so a slow transition cannot edit Folio's search field.
            get(By.clazz("android.widget.EditText").textContains("Folio-notebook"))
            get(By.text(java.util.regex.Pattern.compile("(?i)save"))).click()
            get(By.text("Markdown saved"))
        }
        get(By.text("August nights revised #sky")).click()
        get(By.text("Delete note")).click()
        get(By.text("Undo")).click()
        get(By.text("August nights revised #sky")).click()
        get(By.text("Delete note")).click()
        get(By.desc("Unsave Meteor showers")).click()
        get(By.text("Keep a field notebook"))
        get(By.text("Browse library")).click()
        get(By.text("Search your library"))
    }
}
