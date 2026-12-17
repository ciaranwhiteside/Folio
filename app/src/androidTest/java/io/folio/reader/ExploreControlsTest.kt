package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.*

class ExploreControlsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private fun find(by: BySelector) =
        requireNotNull(device.wait(Until.findObject(by), 12000)) { "Missing $by" }

    private fun option(name: String, checked: Boolean) =
        find(By.checkable(true).checked(checked).hasDescendant(By.text(name)))

    // Opt in on a clean test device. Run the two phases in separate processes.
    @Test
    fun liveCatalog() {
        val phase = InstrumentationRegistry.getArguments().getString("liveCatalog")
        Assume.assumeTrue(phase == "save" || phase == "restart")
        val library = (context.applicationContext as FolioApp).store
        val file = context.filesDir.resolve("catalog-v1.json")
        if (phase == "save") {
            Assert.assertFalse(file.exists())
            Assert.assertNull(library.read("offline-catalog"))
        } else {
            val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
            Assert.assertNull(cm.activeNetwork)
            Assert.assertEquals("yes", library.read("offline-catalog"))
        }
        context.startActivity(
            Intent(context, WorkspaceActivity::class.java)
                .putExtra("tab", 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        if (phase == "save") {
            find(By.desc("Offline catalog")).click()
            find(By.text("Save catalog")).click()
            val status =
                device.wait(
                    Until.findObject(
                        By.text(
                            java.util.regex.Pattern.compile(
                                "Offline catalog · .*|Couldn.t save the catalog.*"
                            )
                        )
                    ),
                    120000,
                )
            Assert.assertTrue(
                "Catalog save status: ${status?.text}",
                status?.text?.startsWith("Offline catalog") == true,
            )
        }
        find(By.textStartsWith("Offline catalog ·"))
        val copy =
            kotlinx.coroutines.runBlocking { requireNotNull(library.offlineCatalog.readCatalog()) }
        Assert.assertTrue(copy.items.size > 3000)
        if (phase == "restart") {
            find(By.text("All sources")).click()
            find(By.desc("Find a source"))
            device.waitForIdle()
            find(By.clazz("android.widget.EditText")).text = "devdocs"
            find(By.text("devdocs"))
            find(By.text("DevDocs")).click()
            find(By.text("DevDocs"))
            device.waitForIdle()
            find(By.clazz("android.widget.EditText")).text = "Kotlin"
            find(By.text("Kotlin"))
            find(By.text("Kotlin Docs"))
            find(By.text("Results"))
            device.waitForIdle()
            device.takeScreenshot(context.cacheDir.resolve("catalog-devdocs.png"))
            find(By.text("DevDocs")).click()
            find(By.text("All sources")).click()
        }
        find(By.clazz("android.widget.EditText")).text = "bhutan"
        find(By.text("Bhutan"))
        device.waitForIdle()
        device.takeScreenshot(context.cacheDir.resolve("catalog-$phase.png"))
        println("Catalog $phase: ${copy.items.size} listings, ${file.length()} bytes")
    }

    @Test
    fun offlineSearch() {
        Assume.assumeTrue(
            InstrumentationRegistry.getArguments().getString("catalogReplay") == "yes"
        )
        val library = (context.applicationContext as FolioApp).store
        val file = context.filesDir.resolve("catalog-v1.json")
        Assume.assumeTrue(!file.exists() && library.read("offline-catalog") == null)
        try {
            val replay =
                folio.CatalogFile(file) { offset ->
                    context.cacheDir.resolve("catalog-replay20/$offset.xml").readText()
                }
            val copy = kotlinx.coroutines.runBlocking { replay.refreshCatalog {} }
            Assert.assertTrue(copy.items.size > 3000)
            library.write("offline-catalog", "yes")
            context.startActivity(
                Intent(context, WorkspaceActivity::class.java)
                    .putExtra("tab", 1)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            find(By.textStartsWith("Offline catalog ·"))
            find(By.clazz("android.widget.EditText")).text = "bhutan"
            find(By.text("Bhutan"))
            option("Under 1 GB", false).click()
            option("Under 1 GB", true)
            find(By.text("Bhutan"))
            device.waitForIdle()
            device.takeScreenshot(context.cacheDir.resolve("offline-catalog.png"))
            find(By.desc("Offline catalog")).click()
            find(By.textStartsWith("${copy.items.size} editions"))
            find(By.text("Switch to online search")).click()
            find(By.desc("Search Kiwix catalog"))
            Assert.assertFalse(device.hasObject(By.text("bhutan")))
            find(By.desc("Offline catalog")).click()
            find(By.text("Search saved catalog")).click()
            find(By.text("bhutan"))
            find(By.text("Bhutan"))
            find(By.desc("Offline catalog")).click()
            find(By.text("Remove saved catalog")).click()
            find(By.text("Remove")).click()
            find(By.desc("Search Kiwix catalog"))
            Assert.assertFalse(file.exists())
        } finally {
            context.getSharedPreferences("folio", 0).edit().remove("offline-catalog").commit()
            file.delete()
        }
    }

    @Test
    fun filtersAreIndependentlySelectable() {
        context.startActivity(
            Intent(context, WorkspaceActivity::class.java)
                .putExtra("tab", 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        val size = "Under 1 GB"
        val images = "With images"
        option(images, false)
        device.waitForIdle()
        for (name in listOf(size, images)) {
            val bounds = option(name, false).visibleBounds
            Assert.assertTrue(
                "$name has bounds $bounds at density ${context.resources.displayMetrics.density}",
                bounds.width() >= 48 * context.resources.displayMetrics.density &&
                    bounds.height() >= 48 * context.resources.displayMetrics.density,
            )
        }
        option(images, false).click()
        option(images, true)
        option(size, false).click()
        option(size, true)
        option(images, true).click()
        option(images, false)
        option(size, true)
        find(By.text("Saved")).click()
        Assert.assertTrue(
            "Saved navigation did not complete",
            device.wait(Until.gone(By.text(size)), 8000),
        )
        find(By.text("Explore")).click()
        option(size, true)
        device.waitForIdle()
        device.takeScreenshot(java.io.File(context.cacheDir, "filters16.png"))
        find(By.text("Clear filters")).click()
        option(size, false)
        option(images, false)
    }
}
