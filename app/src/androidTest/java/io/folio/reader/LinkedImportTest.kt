package io.folio.reader

import android.content.Intent
import folio.Page
import folio.encode
import folio.decode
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
        assumeTrue(phase in listOf("link", "pause", "copy", "reconnect", "document", "legacy", "move", "reopen"))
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
                fun launchLibrary() {
                    context.startActivity(
                        Intent(context, MainActivity::class.java).addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        )
                    )
                }
                fun choose(name: String) {
                    val file = By.textStartsWith(name)
                    if (!device.wait(Until.hasObject(file), 3000)) {
                        tapPicker(By.desc("Show roots"))
                        val drawer = By.text("Open from")
                        find(drawer)
                        repeat(3) {
                            if (device.hasObject(drawer)) {
                                device.waitForIdle()
                                tapPicker(By.text("Downloads"))
                                device.wait(Until.gone(drawer), 2000)
                            }
                        }
                    }
                    device.waitForIdle()
                    tapPicker(file)
                }
                fun pickFixture() {
                    launchLibrary()
                    find(By.desc("Add ZIM, PDF or EPUB")).click()
                    choose("FolioGrantFixture")
                }
                if (phase in listOf("document", "legacy", "move", "reopen")) {
                    val format = requireNotNull(InstrumentationRegistry.getArguments().getString("format"))
                    require(format == "pdf" || format == "epub")
                    if (phase == "document") {
                        assertTrue(library.archives.value.isEmpty() && resolver.persistedUriPermissions.isEmpty())
                        pickFixture()
                        library.archives.first { it.isNotEmpty() }
                    }
                    val doc = library.archives.value.single()
                    assertTrue(doc.id.startsWith("link-doc-"))
                    val linked = library.linked
                    val path = "document.$format"
                    val key = doc.id + ":" + path + ":document"
                    val note = listOf(Page(doc.id, path, "Keep this note")).encode()
                    val annotated = InstrumentationRegistry.getArguments().getString("annotated") == "yes"
                    fun checkAnnotation() {
                        val saved = library.read("saved").orEmpty().decode(emptyList()).single()
                        val annotation = library.read("notes").orEmpty().decode(emptyList()).single()
                        assertEquals(doc.id, saved.book)
                        assertEquals(doc.id, annotation.book)
                        assertEquals(saved.path, annotation.path)
                        assertEquals("Legacy reader annotation", annotation.title)
                    }
                    val prefs = context.getSharedPreferences("folio", 0)
                    val positions = context.getSharedPreferences("positions", 0)
                    val reader = ReadingPositions(prefs, positions, doc.id)
                    if (phase == "legacy") {
                        if (annotated) {
                            checkAnnotation()
                            assertEquals(1, reader.restore(key))
                        } else {
                            library.write("notes", note)
                            reader.save(key, 1, 3)
                            assertTrue(positions.edit().commit() && prefs.edit().commit())
                        }
                        assertFalse(linked.canMoveDocument(doc.id))
                        val grant = resolver.persistedUriPermissions.single().uri
                        launchLibrary()
                        val title = By.text(doc.title)
                        repeat(4) {
                            if (!device.wait(Until.hasObject(title), 1200))
                                device.swipe(500, 1500, 500, 850, 30)
                        }
                        find(title).click()
                        withTimeout(15000) { while (!linked.canMoveDocument(doc.id)) delay(100) }
                        assertEquals(grant, resolver.persistedUriPermissions.single().uri)
                        assertEquals(doc.id, linked.books().single().id)
                        return@withTimeout
                    }
                    assertTrue(linked.canMoveDocument(doc.id))
                    if (phase == "document") {
                        library.write("notes", note)
                        reader.save(key, 1, 3)
                        assertTrue(positions.edit().commit() && prefs.edit().commit())
                        return@withTimeout
                    }
                    if (phase == "move") {
                        val old = resolver.persistedUriPermissions.single().uri
                        resolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        launchLibrary()
                        val title = By.text(doc.title)
                        repeat(4) {
                            if (!device.wait(Until.hasObject(title), 1200))
                                device.swipe(500, 1500, 500, 850, 30)
                        }
                        find(title).click()
                        find(By.text("File access lost"))
                        val reconnect = By.text(Pattern.compile("(?i)reconnect file"))
                        find(reconnect).click()
                        choose("WrongBook")
                        find(By.textStartsWith("That file doesn"))
                        assertTrue(resolver.persistedUriPermissions.isEmpty())
                        find(reconnect).click()
                        choose("MovedBook")
                        while (!linked.hasGrant(doc.id)) delay(100)
                        assertNotEquals(old, resolver.persistedUriPermissions.single().uri)
                        find(if (format == "pdf") By.textStartsWith("Page 2 of") else By.textContains("2/2"))
                        if (annotated) {
                            find(By.desc("Unsave"))
                            find(By.desc("Article note")).click()
                            find(By.text("Legacy reader annotation"))
                        }
                    }
                    assertEquals(doc.id, linked.books().single().id)
                    assertTrue(linked.hasGrant(doc.id))
                    if (annotated) checkAnnotation() else assertEquals(note, library.read("notes"))
                    assertEquals(1, reader.restore(key))
                    val source = linked.document(doc.id)
                    if (format == "pdf") {
                        source.openPdf(path, context.cacheDir, StagedContent.READER).use { assertTrue(it.count > 1) }
                    } else {
                        val temp = java.io.File.createTempFile("moved", ".epub", context.cacheDir)
                        try {
                            source.stageDocument(path, temp)
                            EpubSource.open(temp).use { assertTrue(it.chapters.isNotEmpty()) }
                        } finally { temp.delete() }
                    }
                    return@withTimeout
                }
                if (phase == "reconnect") {
                    val book = library.archives.value.single()
                    val old = resolver.persistedUriPermissions.single().uri
                    resolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    launchLibrary()
                    val title = By.text(book.title)
                    repeat(4) {
                        if (!device.wait(Until.hasObject(title), 1200))
                            device.swipe(500, 1500, 500, 850, 30)
                    }
                    find(title).click()
                    find(By.text("File access lost"))
                    val reconnect = By.text(Pattern.compile("(?i)reconnect file"))
                    find(reconnect).click()
                    choose("WrongBook")
                    find(By.textStartsWith("That file doesn"))
                    assertTrue(resolver.persistedUriPermissions.isEmpty())
                    find(reconnect).click()
                    choose("MovedBook")
                    while (!library.linked.hasGrant(book.id)) delay(100)
                    assertNotEquals(old, resolver.persistedUriPermissions.single().uri)
                    library.linked.open(book.id).use { it.canonical("") }
                    assertEquals(book.id, library.linked.books().single().id)
                    return@withTimeout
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
