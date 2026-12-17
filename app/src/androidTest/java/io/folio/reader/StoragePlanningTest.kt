package io.folio.reader

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*

class StoragePlanningTest {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val context = run.targetContext
    private val device = UiDevice.getInstance(run)

    private fun text(part: String) =
        requireNotNull(device.wait(Until.findObject(By.textContains(part)), 10000)) {
            device.takeScreenshot(context.cacheDir.resolve("storage-failure.png"))
            "Missing $part"
        }

    @Test
    fun smallerEditionAndFinalSpaceCheck() = explore(false)

    @Test
    fun recoverCombinedFilters() = explore(true)

    private fun explore(filters: Boolean) {
        val small = Listing(if (filters) "Polar Atlas and Field Guide" else "Polar Atlas", "https://example.invalid/polar_mini.zim",
            40000000, "An illustrated field guide", "mini", "eng")
        val large = small.copy(url = "https://example.invalid/polar_maxi.zim",
            bytes = 200000000, flavour = "maxi")
        val free = java.util.concurrent.atomic.AtomicLong(300000000)
        val added = java.util.concurrent.LinkedBlockingQueue<Pair<Listing, Boolean>>()
        val queue = object : Transfers {
            override val tasks = MutableStateFlow(listOf(
                Transfer("1", "Existing", "Downloading", total = 210000000, retained = 60000000),
                Transfer("2", "Later", "Paused", paused = true, total = 100000000),
            ))
            override fun available() = free.get()
            override suspend fun enqueue(item: Listing, unmetered: Boolean) { added.add(item to unmetered) }
            override fun pause(id: String) = error("Unexpected pause")
            override fun resume(id: String) = error("Unexpected resume")
            override fun cancel(id: String) = error("Unexpected cancel")
        }
        val library = (context.applicationContext as FolioApp).store
        val platform = object : Platform by library {
            override val transfers = queue
            override val offlineCatalog: OfflineCatalog? = null
            override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
            override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) {}
            override suspend fun catalog(query: String, language: String, start: Int) = listOf(small, large)
        }
        val activity = run.startActivitySync(Intent(context, WorkspaceActivity::class.java)
            .putExtra("tab", 2)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as WorkspaceActivity
        try {
            run.runOnMainSync {
                activity.setContent {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalCover provides { _, modifier, wide ->
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(
                                    if (wide) R.drawable.topic_wikipedia_wide else R.drawable.topic_wikipedia
                                ), null, modifier,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                alignment = androidx.compose.ui.Alignment.CenterEnd,
                            )
                        }
                    ) {
                        Folio(platform, initial = Destination(tab = 1))
                    }
                }
            }
            if (filters) {
                fun reveal(label: String, down: Boolean = true): UiObject2 {
                    val x = device.displayWidth / 2
                    val top = device.displayHeight * 2 / 5
                    val bottom = device.displayHeight * 3 / 4
                    repeat(6) {
                        device.waitForIdle()
                        // A cold hosted emulator can show a system-only ANR over the activity.
                        if (device.hasObject(By.res("android", "alertTitle").text("System UI isn't responding"))) {
                            device.findObject(By.res("android", "aerr_wait"))?.click()
                            device.waitForIdle()
                        }
                        val node = device.wait(Until.findObject(By.textContains(label)), 500)
                        if (node != null && node.visibleBounds.height() >= 40 && node.visibleCenter.y < device.displayHeight * 9 / 10) return node
                        if (down) device.swipe(x, bottom, x, top, 24)
                        else device.swipe(x, top, x, bottom, 24)
                    }
                    return text(label)
                }
                reveal("With images").click()
                reveal("Full-text index").click()
                val choice = reveal("Images optional + Index optional · 2")
                device.takeScreenshot(context.cacheDir.resolve("choice.png"))
                choice.click()
                device.waitForIdle()
                device.takeScreenshot(context.cacheDir.resolve("chosen.png"))
                reveal("2 editions loaded", down = false)
                val card = reveal("Polar Atlas and Field Guide")
                device.takeScreenshot(context.cacheDir.resolve("card.png"))
                card.click()
                text("Choose an edition")
                Assert.assertTrue(added.isEmpty())
                return
            }
            text("Polar Atlas").click()
            text("Choose an edition")
            text("160.0 MB larger")
            text("200.0 MB").click()
            text("160.0 MB smaller")
            text("Free 66.1 MB")
            text("150.0 MB available after active downloads")
            text("100.0 MB paused")
            device.takeScreenshot(context.cacheDir.resolve("storage-low.png"))
            text("Select smaller edition").click()
            text("110.0 MB free after download")
            free.set(180000000)
            text("Download").click()
            text("30.0 MB available after active downloads")
            Assert.assertTrue(added.isEmpty())
            free.set(300000000)
            text("110.0 MB free after download")
            text("Download").click()
            Assert.assertEquals(small to true, added.poll(5, java.util.concurrent.TimeUnit.SECONDS))
            Assert.assertTrue(added.isEmpty())
        } finally {
            run.runOnMainSync { activity.finish() }
        }
    }
}
