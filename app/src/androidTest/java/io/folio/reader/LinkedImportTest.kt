package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import java.util.regex.Pattern
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Fresh English emulator only. Force-stop Folio between phases to drop temporary grants.
class LinkedImportTest {
    @Test
    fun sharedGrant() {
        val phase = InstrumentationRegistry.getArguments().getString("grantPhase")
        assumeTrue(phase in listOf("link", "pause", "copy"))
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val library = (context.applicationContext as FolioApp).store
        val queue = library.transfers
        val resolver = context.contentResolver
        fun find(by: BySelector) =
            requireNotNull(device.wait(Until.findObject(by), 15000)) { "Missing $by" }
        // DocumentsUI refreshes its roots and rows asynchronously while the drawer opens.
        fun tapPicker(selector: BySelector) {
            repeat(3) {
                try {
                    find(selector).click()
                    return
                } catch (_: StaleObjectException) {
                    device.waitForIdle()
                }
            }
            error("Picker kept replacing $selector")
        }
        runBlocking {
            withTimeout(90000) {
                library.ready.await()
                fun pickFixture() {
                    context.startActivity(
                        Intent(context, MainActivity::class.java).addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        )
                    )
                    find(By.desc("Add ZIM, PDF or EPUB")).click()
                    val file = By.textStartsWith("FolioGrantFixture")
                    if (!device.wait(Until.hasObject(file), 3000)) {
                        tapPicker(By.desc("Show roots"))
                        device.waitForIdle()
                        tapPicker(By.text("Downloads"))
                    }
                    device.waitForIdle()
                    tapPicker(file)
                }
                if (phase == "link") {
                    assertTrue(library.archives.value.isEmpty() && queue.tasks.value.isEmpty())
                    assertTrue(resolver.persistedUriPermissions.isEmpty())
                    pickFixture()
                    find(By.text(Pattern.compile("(?i)open in place"))).click()
                    val book = library.archives.first { it.isNotEmpty() }.single()
                    assertTrue(book.id.startsWith("link-zim-"))
                    val granted = resolver.persistedUriPermissions.single()
                    assertTrue(granted.isReadPermission)
                    assertTrue(library.linked.hasGrant(book.id))
                    // The temporary picker grant lasts until force-stop. Reacquire persistence
                    // from it and check the same archive is still usable in the next process.
                    resolver.releasePersistableUriPermission(granted.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    assertFalse(library.linked.hasGrant(book.id))
                    library.linked.reconnect(book.id, granted.uri)
                    assertTrue(library.linked.hasGrant(book.id))
                    assertEquals(book.id, library.linked.books().single().id)
                    return@withTimeout
                }
                val permission = resolver.persistedUriPermissions.single()
                assertTrue(permission.isReadPermission)
                val name = android.provider.OpenableColumns.DISPLAY_NAME
                resolver.query(permission.uri, arrayOf(name), null, null, null)!!.use {
                    assertTrue(it.moveToFirst())
                    assertEquals("FolioGrantFixture.zim", it.getString(0))
                }
                if (phase == "pause") {
                    val book = library.archives.value.single()
                    library.linked.open(book.id).use { it.canonical("") }
                    queue.gate.withLock {
                        queue.importFile(permission.uri)
                        val ticket = queue.tasks.first { it.isNotEmpty() }.single()
                        queue.pause(ticket.id)
                        queue.tasks.first { it.singleOrNull()?.paused == true }
                        assertTrue(library.remove(book))
                        assertEquals(permission.uri, resolver.persistedUriPermissions.single().uri)
                    }
                    return@withTimeout
                }
                assertTrue(library.archives.value.isEmpty())
                val ticket = queue.tasks.value.single()
                assertTrue(ticket.paused)
                resolver.releasePersistableUriPermission(permission.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                assertTrue(resolver.persistedUriPermissions.isEmpty())
                queue.gate.withLock {
                    pickFixture()
                    find(By.text(Pattern.compile("(?i)copy into folio"))).click()
                    val resumed = queue.tasks.first { it.singleOrNull()?.paused == false }.single()
                    assertEquals(ticket.id, resumed.id)
                    assertEquals("FolioGrantFixture.zim", resumed.label)
                    assertEquals(permission.uri, resolver.persistedUriPermissions.single().uri)
                }
                val copy = library.archives.first { it.isNotEmpty() }.single()
                assertFalse(copy.id.startsWith("link-"))
                queue.tasks.first { it.isEmpty() }
                assertTrue(resolver.persistedUriPermissions.isEmpty())
                assertNotNull(library.random(copy))
            }
        }
    }
}
