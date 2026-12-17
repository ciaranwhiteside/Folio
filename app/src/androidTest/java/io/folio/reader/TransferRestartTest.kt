package io.folio.reader

import android.content.Intent
import android.net.ConnectivityManager
import androidx.test.uiautomator.*
import folio.DOWNLOADS_TAB
import android.system.Os
import androidx.test.platform.app.InstrumentationRegistry
import folio.Listing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Force-stop between phases on an offline disposable emulator.
class TransferRestartTest {
    @Test
    fun controlsSurviveRestart() {
        val phase = InstrumentationRegistry.getArguments().getString("restartPhase")
        assumeTrue(phase in listOf("seed", "failure", "policy", "resume", "cancel", "empty"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertNull(context.getSystemService(ConnectivityManager::class.java).activeNetwork)
        val library = (context.applicationContext as FolioApp).store
        val queue = library.transfers
        val url = "https://example.invalid/folio-restart.zim"
        val prefs = context.getSharedPreferences("queue", 0)
        runBlocking {
            withTimeout(30000) {
                if (phase == "empty" || phase == "seed") {
                    assertTrue(queue.tasks.value.isEmpty())
                    assertTrue(prefs.all.isEmpty())
                    if (phase == "empty") return@withTimeout
                    queue.enqueue(Listing("Restart", url, 100, ""), false)
                }
                val task = queue.tasks.value.single()
                val id = task.id
                assertEquals(url, Ticket.decode(id, prefs.getString(id, null)!!).source)
                when (phase) {
                    "seed" -> {
                        queue.pause(id)
                        queue.tasks.first { it.single().paused }
                    }
                    "failure" -> {
                        // Only the seeded, paused synthetic ticket on a disposable emulator.
                        require(android.os.Build.FINGERPRINT.contains("generic") ||
                            android.os.Build.MODEL.contains("sdk_gphone"))
                        require(task.paused && !task.unmetered && prefs.all.size == 1)
                        val folder = context.dataDir.resolve("shared_prefs").absolutePath
                        val mode = Os.stat(folder).st_mode and 511
                        val original = prefs.getString(id, null)
                        suspend fun rejected(action: () -> Unit) {
                            library.dismiss()
                            action()
                            library.notice.first { it?.startsWith("Could not save transfer") == true }
                            assertEquals(original, prefs.getString(id, null))
                            assertTrue(queue.tasks.value.single().paused)
                        }
                        try {
                            Os.chmod(folder, 320) // owner read and execute only
                            rejected { queue.setUnmetered(id, true) }
                            val pending = queue.tasks.first { it.single().networkSavePending }.single()
                            assertTrue(pending.unmetered)
                            rejected { queue.resume(id) }
                            rejected { queue.cancel(id) }
                            assertTrue(queue.tasks.value.single().networkSavePending)
                        } finally {
                            Os.chmod(folder, mode)
                        }
                        library.dismiss()
                        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                        context.startActivity(
                            Intent(context, WorkspaceActivity::class.java)
                                .putExtra("tab", DOWNLOADS_TAB)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        )
                        val warning = By.textStartsWith("Unmetered only couldn")
                        assertTrue(device.wait(Until.hasObject(warning), 12000))
                        assertTrue(device.hasObject(By.text("Wait for an unmetered connection")))
                        device.takeScreenshot(context.cacheDir.resolve("pending-network.png"))
                        device.findObject(By.text("Resume")).click()
                        assertTrue(device.wait(Until.gone(warning), 5000))
                        val resumed = queue.tasks.first { !it.single().paused }.single()
                        assertTrue(resumed.unmetered)
                        assertFalse(resumed.networkSavePending)
                    }
                    "policy" -> {
                        assertTrue(task.paused && !task.unmetered)
                        queue.setUnmetered(id, true)
                        queue.tasks.first { it.single().unmetered }
                    }
                    "resume" -> {
                        assertTrue(task.paused && task.unmetered)
                        queue.setUnmetered(id, false)
                        queue.setUnmetered(id, true)
                        queue.resume(id)
                        assertTrue(queue.tasks.first { !it.single().paused }.single().unmetered)
                    }
                    "cancel" -> {
                        assertTrue(!task.paused && task.unmetered)
                        queue.cancel(id)
                        queue.tasks.first { it.isEmpty() }
                    }
                }
            }
        }
    }
}
