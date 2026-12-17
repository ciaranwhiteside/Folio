package io.folio.reader

import android.content.Intent
import android.net.ConnectivityManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Opt-in test on an empty disposable device. Leave the installed ZIMs for inspection.
class QueueNetworkTest {
    @Test
    fun meteredQueue() {
        val phase = InstrumentationRegistry.getArguments().getString("queuePhase")
        assumeTrue(phase == "offline" || phase == "metered")
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val library = (context.applicationContext as FolioApp).store
        runBlocking { library.ready.await() }
        val network = context.getSystemService(ConnectivityManager::class.java)
        val queue = library.transfers
        fun find(by: BySelector) =
            requireNotNull(device.wait(Until.findObject(by), 20000)) { "Missing $by" }
        if (phase == "offline") {
            assertNull(network.activeNetwork)
            assertTrue(queue.tasks.value.isEmpty() && library.archives.value.isEmpty())
            val base = "https://lb.download.kiwix.org/zim/devdocs/"
            runBlocking {
                queue.enqueue(
                    Listing("Leaflet Docs", base + "devdocs_en_leaflet_2026-05.zim", 413696, ""),
                    true,
                )
                queue.enqueue(
                    Listing("Vulkan Docs", base + "devdocs_en_vulkan_2026-10.zim", 546816, ""),
                    false,
                )
            }
            assertEquals(2, queue.tasks.value.size)
            return
        }
        assertTrue(network.isActiveNetworkMetered)
        assertNotNull(network.activeNetwork)
        context.startActivity(
            Intent(context, WorkspaceActivity::class.java)
                .putExtra("tab", DOWNLOADS_TAB)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        assertTrue(device.wait(Until.hasObject(By.text("Vulkan Docs")), 90000))
        runBlocking {
            kotlinx.coroutines.withTimeout(90000) {
                while (library.archives.value.none { it.title == "Vulkan Docs" }) kotlinx.coroutines
                    .delay(300)
            }
        }
        assertTrue(queue.tasks.value.single().unmetered)
        find(By.text("Pause")).click()
        find(By.text("Unmetered only")).click()
        find(By.text("May use mobile data when resumed"))
        assertTrue(queue.tasks.value.single().paused)
        assertFalse(queue.tasks.value.single().unmetered)
        device.takeScreenshot(context.cacheDir.resolve("network-choice.png"))
        find(By.text("Resume")).click()
        assertTrue(device.wait(Until.hasObject(By.text("Queue empty")), 90000))
        assertEquals(
            setOf("Leaflet Docs", "Vulkan Docs"),
            library.archives.value.map { it.title }.toSet(),
        )
    }
}
