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
    fun smallerEditionAndFinalSpaceCheck() {
        val small = Listing("Polar Atlas", "https://example.invalid/polar_mini.zim",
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
                            )
                        }
                    ) {
                        Folio(platform, initial = Destination(tab = 1))
                    }
                }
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
