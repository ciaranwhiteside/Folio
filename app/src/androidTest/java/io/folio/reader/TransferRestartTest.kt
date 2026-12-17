package io.folio.reader

import android.net.ConnectivityManager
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
        assumeTrue(phase in listOf("seed", "policy", "resume", "cancel", "empty"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertNull(context.getSystemService(ConnectivityManager::class.java).activeNetwork)
        val queue = (context.applicationContext as FolioApp).store.transfers
        val url = "https://example.invalid/folio-restart.zim"
        val prefs = context.getSharedPreferences("queue", 0)
        runBlocking {
            withTimeout(15000) {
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
