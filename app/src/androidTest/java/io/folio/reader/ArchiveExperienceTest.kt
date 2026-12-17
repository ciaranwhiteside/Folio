package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.Listing
import kotlinx.coroutines.runBlocking
import org.junit.*

class ArchiveExperienceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private fun find(selector: BySelector) =
        requireNotNull(device.wait(Until.findObject(selector), 15000)) { "Missing $selector" }

    @Test
    fun snapshotKeepsEditionCapabilities() = runBlocking {
        val store = (context.applicationContext as FolioApp).store
        val item =
            Listing(
                "Test",
                "https://example.invalid/item.zim",
                4000,
                "Test",
                "mini",
                "eng",
                "2026-10",
                20,
                false,
                true,
            )
        val data = listOf(item, item.copy(indexed = null, pictures = null))
        try {
            store.storeSnapshot("fixture", "eng", data)
            Assert.assertEquals(data, store.browseSnapshot("fixture", "eng"))
            Assert.assertTrue(store.browseSnapshot("fixture", "fra").isEmpty())
        } finally {
            context.getSharedPreferences("browse", 0).edit().remove("fixture:eng").apply()
        }
    }

    @Test
    fun largeLibraryNavigation() = runBlocking {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("metadata") == "yes")
        val store = (context.applicationContext as FolioApp).store
        store.ready.await()
        val previous = store.archives.value
        try {
            store.archives.value =
                (1..50000).map { folio.Book("link-test-$it", "Gazetteer $it", "English") }
            context.startActivity(
                Intent(context, WorkspaceActivity::class.java)
                    .putExtra("tab", folio.STORAGE_TAB)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            find(By.desc("Last collection")).click()
            find(By.text("Gazetteer 50000"))
            device.waitForIdle()
            device.takeScreenshot(java.io.File(context.cacheDir, "scale8.png"))
            find(By.desc("Back to filters")).click()
            find(By.desc("Filter by title or details")).click()
            find(By.clazz("android.widget.EditText")).text = "49999"
            device.waitForIdle()
            if (device.hasObject(By.pkg("com.google.android.inputmethod.latin"))) device.pressBack()
            try {
                find(By.text("Gazetteer 49999"))
            } finally {
                device.takeScreenshot(java.io.File(context.cacheDir, "filtered17.png"))
            }
            Assert.assertTrue(device.wait(Until.gone(By.desc("Last collection")), 5000))
        } finally {
            store.archives.value = previous
        }
    }

    @Test
    fun londonGallery() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("images") == "yes")
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        find(By.text("Search your library")).click()
        find(By.clazz("android.widget.EditText")).text = "london"
        // The local excerpt and cover arrive asynchronously and replace the result node.
        val result = By.text("London")
        find(result)
        device.waitForIdle()
        try {
            find(result).click()
        } catch (_: StaleObjectException) {
            find(result).click()
        }
        find(By.desc(java.util.regex.Pattern.compile("View [0-9]+ images"))).click()
        find(By.desc("Zoom in")).click()
        find(By.desc("Reset zoom")).click()
        find(By.desc("Next image")).click()
        find(By.textStartsWith("Image 2 of"))
        find(By.desc("Previous image")).click()
        find(By.textStartsWith("Image 1 of"))
        find(By.desc("Close images")).click()
        find(By.text("Contents"))
    }

    @Test
    fun sourceBeyondDisplayLimit() {
        val library = (context.applicationContext as FolioApp).store
        runBlocking { library.ready.await() }
        Assume.assumeTrue(library.archives.value.isEmpty())
        val books =
            (1..1001).map { i ->
                val id = "fixture-$i"
                folio.Book(
                    id,
                    "Field guide $i",
                    "Test collection",
                    listOf(folio.Page(id, "one", "Quartz specimen $i")),
                )
            }
        try {
            library.archives.value = books
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            find(By.text("Search your library")).click()
            find(By.clazz("android.widget.EditText")).text = "Quartz"
            find(By.text("Sources · 1001")).click()
            find(By.text("Matches · 1001")).click()
            find(By.clazz("android.widget.EditText")).text = "1001"
            find(By.text("Field guide 1001")).click()
            find(By.text("Quartz specimen 1001"))
            find(By.text("1 match"))
        } finally {
            library.archives.value =
                library.archives.value.filterNot { it.id.startsWith("fixture-") }
        }
    }

    @Test
    fun realGlacierArticle() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("climate") == "yes")
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        find(By.text("Search your library")).click()
        find(By.clazz("android.widget.EditText")).text = "glacier"
        find(By.textStartsWith("Source")).click()
        find(By.text("Climate change by Wikipedia")).click()
        find(By.text("Glacier")).click()
        find(By.text("Contents")).click()
        find(By.text("Find a section"))
        find(By.clazz("android.widget.EditText")).text = "motion"
        find(By.text("Motion")).click()
        find(By.text("Find")).click()
        find(By.clazz("android.widget.EditText")).text = "ice"
        find(By.textStartsWith("1/"))
        find(By.desc("Next match")).click()
        find(By.textStartsWith("2/"))
        find(By.desc("Close find")).click()
        find(By.desc("Jump to position")).click()
        find(By.text("Start")).click()
        find(By.text("Jump")).click()
        find(By.text("0%"))
        find(By.desc("Back")).click()
        find(By.desc("Preview Glacier flow")).click()
        find(By.textStartsWith("Glaciers move downhill"))
        find(By.text("Glacier flow")).click()
        find(By.text(java.util.regex.Pattern.compile("[1-9][0-9]?%")))
        find(By.desc("Back")).click()
        find(By.desc("Preview Glacier flow"))
    }
}
