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
    // Run on a fresh emulator with tools/test-live-reconnect.ps1.
    @Test
    fun liveReconnect() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("liveReconnect")
        assumeTrue(phase == "seed" || phase == "verify")
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertNull(context.getSystemService(ConnectivityManager::class.java).activeNetwork)
        val library = (context.applicationContext as FolioApp).store
        library.ready.await()
        val queue = library.transfers
        check(queue.tasks.value.isEmpty())
        val edition = "wikipedia_en_climate-change_mini_2026-10.zim"
        val size = 12_143_778L
        if (phase == "seed") {
            check(library.archives.value.isEmpty())
            val prefix = context.cacheDir.resolve("climate-prefix")
            assertEquals(2_000_000L, prefix.length())
            queue.enqueue(Listing("Climate", "https://lb.download.kiwix.org/zim/wikipedia/$edition", size, ""), false)
            val id = queue.tasks.value.single().id
            prefix.copyTo(queue.stage(id).part)
            check(prefix.delete())
        } else {
            val book = library.archives.value.single()
            assertEquals(edition, book.editionFile)
            val installed = context.filesDir.resolve("archives/${book.id}.zim")
            assertEquals(size, installed.length())
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(installed.readBytes())
            assertEquals("dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67",
                hash.joinToString("") { "%02x".format(it) })
        }
    }

    @Test
    fun changedEdition() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("changedEdition") == "yes")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertNull(context.getSystemService(ConnectivityManager::class.java).activeNetwork)
        val library = (context.applicationContext as FolioApp).store
        library.ready.await()
        val queue = library.transfers
        val mode = InstrumentationRegistry.getArguments().getString("checkpoint")
        val url = "https://example.invalid/replaced.zim"
        if (mode == "restore" || mode == "unchanged") {
            val restored = withTimeout(5000) { queue.tasks.first { it.singleOrNull()?.retained == 4096L }.single() }
            val part = queue.stage(restored.id).part
            assertEquals(mode == "unchanged", restored.canRestart)
            assertTrue(restored.paused && restored.unmetered)
            val expected = if (mode == "unchanged") 0 else 42
            assertTrue(part.readBytes().all { it.toInt() == expected })
            queue.cancel(restored.id)
            withTimeout(5000) { queue.tasks.first { it.isEmpty() } }
            return@runBlocking
        }
        check(queue.tasks.value.isEmpty())
        queue.enqueue(Listing("Polar skies", url, 50000000, ""), true)
        val id = queue.tasks.value.single().id
        val ticket = Ticket.decode(id, context.getSharedPreferences("queue", 0).getString(id, null)!!)
        val file = queue.stage(id).part
        val validator = java.io.File(file.path + ".validator")
        file.writeBytes(ByteArray(4096))
        validator.writeText("old")
        queue.progress(ticket, "Stopping", done = file.length())
        queue.fail(ticket, EditionChanged.LEGACY)
        val failed = queue.tasks.value.single()
        assertTrue(failed.canRestart)
        if (mode == "seed") return@runBlocking
        if (mode == "change" || mode == "stale") {
            val modified = file.lastModified()
            file.writeBytes(ByteArray(4096) { 42 })
            assertTrue(file.setLastModified(modified))
            if (mode == "change") return@runBlocking
            queue.restart(failed)
            val current = withTimeout(5000) { queue.tasks.first { !it.single().canRestart }.single() }
            assertTrue(current.paused && current.unmetered)
            assertTrue(file.readBytes().all { it == 42.toByte() })
            assertEquals("old", validator.readText())
            queue.cancel(id)
            withTimeout(5000) { queue.tasks.first { it.isEmpty() } }
            return@runBlocking
        }
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun tap(label: String) {
            requireNotNull(device.wait(Until.findObject(By.text(label)), 7000)) { label }.click()
            device.waitForIdle()
        }
        context.startActivity(Intent(context, WorkspaceActivity::class.java).putExtra("tab", DOWNLOADS_TAB)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        tap("Start over")
        tap("Keep saved bytes")
        assertEquals(4096L, file.length())
        assertEquals("old", validator.readText())
        tap("Start over")
        // A different transfer may own the I/O gate for hours.
        queue.gate.lock()
        val fresh = try {
            tap("Restart download")
            withTimeout(5000) { queue.tasks.first { !it.single().paused }.single() }
        } finally { queue.gate.unlock() }
        assertTrue(fresh.unmetered)
        assertEquals(id, fresh.id)
        assertEquals(url, fresh.catalogUrl)
        assertEquals(0L, fresh.retained)
        assertFalse(file.exists() || validator.exists())
        queue.cancel(id)
        withTimeout(5000) { queue.tasks.first { it.isEmpty() } }
    }

    @Test
    fun controlsSurviveRestart() {
        val phase = InstrumentationRegistry.getArguments().getString("restartPhase")
        assumeTrue(phase in listOf("backoff", "restoreBackoff", "seed", "alerts", "explore", "failure", "policy", "resume", "network", "cancel", "blocked", "retry", "empty"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertNull(context.getSystemService(ConnectivityManager::class.java).activeNetwork)
        val library = (context.applicationContext as FolioApp).store
        val queue = library.transfers
        val url = "https://example.invalid/folio-restart.zim"
        val prefs = context.getSharedPreferences("queue", 0)
        runBlocking {
            withTimeout(30000) {
                if (phase == "backoff" || phase == "restoreBackoff") {
                    check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
                    val manager = androidx.work.WorkManager.getInstance(context)
                    val next = "https://example.invalid/next.zim"
                    suspend fun scheduled(id: String) =
                        manager.getWorkInfosForUniqueWorkFlow(id).first { jobs ->
                            jobs.any { !it.state.isFinished }
                        }.single { !it.state.isFinished }
                    if (phase == "backoff") {
                        check(queue.tasks.value.isEmpty() && prefs.all.isEmpty())
                        queue.enqueue(Listing("First", url, 50000000, ""), false)
                        queue.enqueue(Listing("Next", next, 50000000, ""), false)
                        val id = queue.tasks.value.first { it.catalogUrl == url }.id
                        scheduled(id)
                        val ticket = Ticket.decode(id, prefs.getString(id, null)!!)
                        queue.stage(id).part.writeText("saved prefix")
                        queue.retry(ticket, "Server busy", 12, 300)
                        scheduled(queue.tasks.value.single { it.catalogUrl == next }.id)
                        // Simulate missing scheduler state while the queue record survives.
                        manager.cancelUniqueWork(id).result.get(5, java.util.concurrent.TimeUnit.SECONDS)
                    } else {
                        val rows = queue.tasks.first { it.size == 2 }
                        val id = rows.single { it.catalogUrl == url }.id
                        val other = rows.single { it.catalogUrl == next }.id
                        val retry = scheduled(id)
                        check(retry.nextScheduleTimeMillis > System.currentTimeMillis() + 60000)
                        check(scheduled(other).nextScheduleTimeMillis <= System.currentTimeMillis())
                        check(queue.stage(id).part.readText() == "saved prefix")
                        queue.cancel(id)
                        queue.tasks.first { it.size == 1 }
                        queue.cancel(other)
                        queue.tasks.first { it.isEmpty() }
                    }
                    return@withTimeout
                }
                if (phase == "empty" || phase == "seed") {
                    assertTrue(queue.tasks.value.isEmpty())
                    assertTrue(prefs.all.isEmpty())
                    if (phase == "empty") return@withTimeout
                    queue.enqueue(Listing("Restart", url, 50_000_000, ""), false)
                }
                val task = queue.tasks.value.single()
                val id = task.id
                assertEquals(url, task.catalogUrl)
                assertEquals(url, Ticket.decode(id, prefs.getString(id, null)!!).source)
                when (phase) {
                    "seed" -> {
                        queue.tasks.first { it.single().status == "Waiting for a connection" }
                        queue.pause(id)
                        queue.tasks.first { it.single().paused }
                    }
                    "alerts" -> {
                        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
                        check(task.paused && library.read("asked") == null)
                        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                        fun screen(activity: Class<*>) {
                            context.startActivity(Intent(context, activity).putExtra("tab", DOWNLOADS_TAB)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                            device.waitForIdle()
                        }
                        screen(MainActivity::class.java)
                        check(device.wait(Until.hasObject(By.text("Search your library")), 10000))
                        check(library.read("asked") == null)
                        screen(WorkspaceActivity::class.java)
                        val enable = requireNotNull(device.wait(Until.findObject(By.text("Enable")), 10000))
                        check(library.read("asked") == null)
                        enable.click()
                        val deny = By.res("com.android.permissioncontroller", "permission_deny_button")
                        requireNotNull(device.wait(Until.findObject(deny), 5000)).click()
                        check(device.wait(Until.hasObject(By.textContains("Follow progress here")), 5000))
                        check(queue.tasks.value.single().paused)
                        check(library.read("asked") == "1")
                    }
                    "explore", "retry" -> {
                        check(task.paused && task.removing == (phase == "retry"))
                        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
                        val file = context.filesDir.resolve("catalog-v1.json")
                        check(!file.exists() && library.read("offline-catalog") == null)
                        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                        fun control(label: String): UiObject2 =
                            requireNotNull(device.wait(Until.findObject(By.textContains(label)), 7500)) {
                                device.takeScreenshot(context.cacheDir.resolve("edition-restart.png"))
                                "Missing $label"
                            }
                        fun tap(label: String) {
                            control(label)
                            device.waitForIdle()
                            control(label).click()
                        }
                        try {
                            val mini = Listing("Restart", "https://example.invalid/folio-restart_mini.zim", 100, "", "mini", "eng")
                            val full = mini.copy(url = url,
                                bytes = 50_000_000, flavour = "maxi")
                            file.writeText(folio.snapshotJson(listOf(mini, full)))
                            library.write("offline-catalog", "yes")
                            context.startActivity(Intent(context, WorkspaceActivity::class.java)
                                .putExtra("tab", 1)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                            control("Offline catalog ·")
                            device.waitForIdle()
                            if (!device.hasObject(By.textContains("From 100 B"))) {
                                val x = device.displayWidth / 2
                                device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 3, 36)
                            }
                            control(if (task.removing) "Removal interrupted" else "In downloads")
                            tap("From 100 B")
                            control("Choose an edition")
                            if (task.removing) {
                                check(!task.canChangeNetwork)
                                val blocker = java.io.File(queue.stage(id).part.path + ".validator")
                                val sentinel = blocker.resolve("keep")
                                control("Retry removal")
                                device.waitForIdle()
                                device.takeScreenshot(context.cacheDir.resolve("retry-picker.png"))
                                assertFalse(device.hasObject(By.text("Resume")))
                                check(sentinel.readText() == "untouched" && sentinel.delete() && blocker.delete())
                                tap("Retry removal")
                                queue.tasks.first { it.isEmpty() }
                                assertTrue(prefs.all.isEmpty())
                                control("free after download")
                                return@withTimeout
                            }
                            control("Resume")
                            tap("Mini · 100 B")
                            control("free after download")
                            assertFalse(device.hasObject(By.text("Resume")))
                            tap("Full · 50.0 MB")
                            tap("May use mobile data when resumed")
                            queue.tasks.first { it.single().unmetered }
                            tap("Resume")
                            val resumed = queue.tasks.first { !it.single().paused }.single()
                            assertTrue(resumed.unmetered)
                            assertEquals(id, resumed.id)
                            assertEquals(url, resumed.catalogUrl)
                            control("Waiting for a connection")
                            requireNotNull(device.wait(Until.findObject(By.text("Pause")), 5000)).click()
                            val paused = queue.tasks.first { it.single().paused }.single()
                            assertEquals(id, paused.id)
                            assertEquals(url, paused.catalogUrl)
                            assertEquals(1, prefs.all.size)
                            val stored = Ticket.decode(id, prefs.getString(id, null)!!)
                            assertEquals("Paused", stored.reason)
                            assertTrue(stored.wifi)
                        } finally {
                            context.getSharedPreferences("folio", 0).edit().remove("offline-catalog").commit()
                            file.delete()
                        }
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
                    "network" -> {
                        assertTrue(!task.paused && task.unmetered)
                        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                        context.startActivity(
                            Intent(context, WorkspaceActivity::class.java)
                                .putExtra("tab", DOWNLOADS_TAB)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        )
                        val offline = By.textStartsWith("Waiting for a connection")
                        assertTrue(device.wait(Until.hasObject(offline), 10000))
                        // Explicit opt-in on a disposable emulator only, with both radios off.
                        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
                        check(InstrumentationRegistry.getArguments().getString("toggleData") == "yes")
                        val metered = By.textStartsWith("Waiting for an unmetered connection")
                        try {
                            device.executeShellCommand("svc data enable")
                            assertTrue(device.wait(Until.hasObject(metered), 12000))
                        } finally {
                            device.executeShellCommand("svc data disable")
                        }
                        val restored = device.wait(Until.hasObject(offline), 12000)
                        assertTrue(queue.tasks.value.single().status, restored)
                        assertTrue(queue.tasks.value.single().unmetered)
                    }
                    "blocked" -> {
                        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
                        val part = queue.stage(id).part
                        val blocker = java.io.File(part.path + ".validator")
                        val sentinel = blocker.resolve("keep")
                        check(!task.paused && !part.exists() && blocker.mkdirs())
                        sentinel.writeText("untouched")
                        part.writeText("partial")
                        queue.cancel(id)
                        queue.tasks.first { it.single().let { item -> item.removing && item.paused } }
                        assertFalse(part.exists())
                        assertTrue(Ticket.decode(id, prefs.getString(id, null)!!).removing)
                        assertEquals("untouched", sentinel.readText())
                    }
                    "cancel" -> {
                        assertTrue(!task.paused && task.unmetered)
                        queue.tasks.first { it.single().status == "Waiting for a connection" }
                        queue.cancel(id)
                        queue.tasks.first { it.isEmpty() }
                    }
                }
            }
        }
    }
}
