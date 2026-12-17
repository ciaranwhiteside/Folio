package io.folio.reader

import android.content.Intent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.platform.app.InstrumentationRegistry
import folio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ArticleIndexTest {
    @Test fun openLoadedPreview() = runBlocking<Unit> {
        val mode = InstrumentationRegistry.getArguments().getString("previewTap")
        assumeTrue(mode in listOf("lead", "expanded", "title"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ctx = instrumentation.targetContext
        val library = (ctx.applicationContext as FolioApp).store
        library.ready.await()
        val book = library.archives.value.single { it.id == "noindex91" }
        check(!library.articleIndex.exists(book))
        val query = "greenhouse"
        val pages = searchProgressively(listOf(book), query, LIBRARY_LIMIT, library::searchArchive).last().pages
        val expanded = mode == "expanded"
        val hit = if (expanded) pages.drop(1).take(6).first { library.excerpt(it).contains(query, true) }
            else pages.first()
        assertTrue(hit.matchText.isBlank())
        val text = library.excerpt(hit)
        assertTrue(text.contains(query, true))
        val device = UiDevice.getInstance(instrumentation)
        fun find(selector: androidx.test.uiautomator.BySelector) =
            requireNotNull(device.wait(Until.findObject(selector), 10000)) { "Missing $selector for ${hit.title}" }
        ctx.startActivity(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        find(By.text("Search your library")).click()
        find(By.clazz("android.widget.EditText")).text = query
        find(By.text(pages.first().title))
        if (device.hasObject(By.pkg("com.google.android.inputmethod.latin"))) device.pressBack()
        device.waitForIdle()
        if (expanded) find(By.desc("Preview " + hit.title)).click()
        val preview = searchExcerpt(text, query, if (expanded) 52 else 24).text
        val selector = By.text(preview)
        find(selector)
        device.waitForIdle()
        find(if (mode == "title") By.text(hit.title) else selector).click()
        if (mode != "title") {
            find(By.clazz("android.widget.EditText").text(query))
            find(By.textStartsWith("1/"))
            find(By.desc("Close find")).click()
        }
        find(By.text("Contents"))
        assertFalse(device.hasObject(By.desc("Close find")))
    }

    @Test fun openIndexedPassage() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("indexPassage") == "yes")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ctx = instrumentation.targetContext
        val library = (ctx.applicationContext as FolioApp).store
        library.ready.await()
        val book = library.archives.value.single { it.id == "noindex91" }
        val index = library.articleIndex
        if (!index.inspect(book).done) {
            index.start(book)
            withTimeout(90000) { index.states.first { it[book.id]?.done == true } }
        }
        val query = "gases greenhouse"
        val result = searchProgressively(listOf(book), query, LIBRARY_LIMIT, library::searchArchive).last()
        val hit = result.pages.first { it.openSearchResult(query).findPassage.equals("greenhouse gases", true) }
        val device = UiDevice.getInstance(instrumentation)
        fun find(selector: androidx.test.uiautomator.BySelector) =
            requireNotNull(device.wait(Until.findObject(selector), 12000)) { "Missing $selector for ${hit.title}" }
        ctx.startActivity(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        find(By.text("Search your library")).click()
        find(By.clazz("android.widget.EditText")).text = query
        find(By.textContains(result.pages.first().title))
        if (device.hasObject(By.pkg("com.google.android.inputmethod.latin"))) device.pressBack()
        device.waitForIdle()
        if (InstrumentationRegistry.getArguments().getString("comparison") == "brief") {
            check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
            val pair = result.pages.filter { it.matchText.isNotBlank() }.take(2)
            assertEquals(2, pair.size)
            find(By.text("Compare passages")).click()
            for (page in pair) {
                val select = By.desc("Select " + page.title)
                for (i in 1..4) {
                    if (device.wait(Until.hasObject(select), 1000)) break
                    val x = device.displayWidth / 2
                    device.swipe(x, device.displayHeight * 4 / 5, x, device.displayHeight / 2, 30)
                }
                find(select).click()
                device.waitForIdle()
            }
            find(By.text("Create research brief")).click()
            find(By.text("[1] " + book.title))
            find(By.text("Copy brief with sources")).click()
            find(By.text("Copied"))
            val clipboard = ctx.getSystemService(android.content.ClipboardManager::class.java)
            val copied = requireNotNull(clipboard.primaryClip).getItemAt(0).text.toString()
            for ((i, page) in pair.withIndex()) {
                assertTrue(copied.contains(page.title + " — " + book.title))
                assertTrue(copied.contains("[${i + 1}]"))
            }
            val quote = copied.substringAfter("“").substringBefore("” [1]")
            assertTrue(pair.any { it.matchText.contains(quote) })
            find(By.text("Open source")).click()
            find(By.clazz("android.widget.EditText").text(quote))
            if (device.wait(Until.hasObject(By.text("Find middle")), 3000)) {
                find(By.text("Find middle")).click()
            }
            find(By.textStartsWith("1/"))
            find(By.desc("Close find")).click()
            find(By.text("Contents"))
            device.pressBack()
            find(By.text("Research brief"))
            find(By.desc("Back to comparison")).click()
            find(By.text("Selected (2)"))
            return@runBlocking
        }
        if (InstrumentationRegistry.getArguments().getString("comparison") == "yes") {
            check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
            check(library.read("saved").orEmpty().isEmpty() && library.read("notes").orEmpty().isEmpty())
            val first = result.pages.first { it.matchText.isNotBlank() }
            find(By.text("Compare passages")).click()
            find(By.desc("Select " + first.title)).click()
            find(By.text("Selected (1)")).click()
            device.waitForIdle()
            find(By.text("Save selected to notebook")).click()
            find(By.text("Saved one passage to your notebook"))
            find(By.text("Save selected to notebook")).click()
            find(By.text("Already in your notebook"))
            find(By.text("Open source")).click()
            find(By.desc("Close find")).click()
            find(By.text("Contents"))
            device.pressBack()
            find(By.desc("Remove " + first.title + " from comparison"))
            find(By.text("Selected (1)"))
            find(By.desc("Close comparison")).click()
            find(By.text("Compare passages"))
            return@runBlocking
        }
        for (attempt in 1..12) {
            if (device.hasObject(By.text(hit.title))) break
            val x = device.displayWidth / 2
            device.swipe(x, device.displayHeight / 2, x, device.displayHeight / 4, 32)
            device.waitForIdle()
        }
        find(By.text(hit.title)).click()
        find(By.clazz("android.widget.EditText").text(hit.openSearchResult(query).findPassage))
        find(By.textStartsWith("1/"))
        find(By.desc("Close find")).click()
        find(By.text("Contents"))
    }

    @Test fun restoreComparison() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("previewTap") == "restore")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ctx = instrumentation.targetContext
        val library = (ctx.applicationContext as FolioApp).store
        library.ready.await()
        val book = library.archives.value.single { it.id == "noindex91" }
        val saved = library.read("saved")!!.decode(emptyList()).single()
        val note = library.read("notes")!!.decode(emptyList()).single()
        assertEquals(book.id, saved.book)
        assertEquals(saved.book to saved.path, note.book to note.path)
        assertEquals(book.title, library.read("saved-sources")!!.decode(emptyList()).single().title)
        assertTrue(note.title.contains("greenhouse", true))
        val device = UiDevice.getInstance(instrumentation)
        fun find(selector: androidx.test.uiautomator.BySelector) =
            requireNotNull(device.wait(Until.findObject(selector), 10000)) { "Missing $selector for ${saved.title}" }
        ctx.startActivity(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        find(By.text("Saved")).click()
        find(By.text(saved.title))
        find(By.text("Find quote")).click()
        if (device.wait(Until.hasObject(By.text("Find middle")), 3500)) {
            find(By.text("Find middle")).click()
        }
        find(By.textStartsWith("1/"))
        assertEquals(note, library.read("notes")!!.decode(emptyList()).single())
        find(By.desc("Close find")).click()
        find(By.text("Contents"))
    }

    @Test fun storagePressure() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("indexSpace") == "yes")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = ctx.filesDir.resolve("archives/noindex91.zim")
        val folder = ctx.noBackupFilesDir.resolve("space-test")
        val book = Book("noindex91", "Climate", "")
        suspend fun runWith(space: () -> Long): IndexProgress {
            val index = ArticleIndex(folder, space) { LocalZim(file) }
            index.start(book)
            return withTimeout(90000) {
                index.states.mapNotNull { it[book.id] }.first { !it.active }
            }
        }
        val reader = ArticleIndex(folder) { LocalZim(file) }
        assertFalse(reader.exists(book))
        val blocked = runWith { INDEX_RESERVE }
        assertTrue(blocked.problem.contains("1 MB"))
        assertFalse(reader.exists(book))
        var samples = 0
        val paused = runWith { if (++samples < 14) 1_000_000_000L else 250_000_000L }
        assertTrue(paused.problem.contains("7 MB"))
        assertTrue(paused.cursor > 0 && !paused.done)
        assertEquals(paused.cursor, reader.inspect(book).cursor)
        assertTrue(indexFootprint(reader.file(book)) > 0)
        val resumed = runWith { 1_000_000_000L }
        assertTrue(resumed.done)
        assertEquals(3701, resumed.articles)
        assertTrue(reader.search(book, "greenhouse gases", 20).isNotEmpty())
        reader.remove(book)
        withTimeout(10000) { reader.states.first { it[book.id] == IndexProgress() } }
        assertEquals(0L, indexFootprint(reader.file(book)))
    }

    @Test fun fullIndex() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fullIndex") == "yes")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (ctx.applicationContext as FolioApp).store
        library.ready.await()
        val book = library.archives.value.single { it.id == "noindex92" }
        val index = library.articleIndex
        assertFalse(index.exists(book))
        val clock = android.os.SystemClock::elapsedRealtime
        val start = clock()
        withTimeout(1200000) {
            index.start(book)
            var report = 0
            val final = index.states.mapNotNull { it[book.id] }.first { state ->
                if (state.articles >= report + 5000 || !state.active) {
                    android.util.Log.i("FullIndex", "$state elapsed=${clock() - start}ms bytes=${index.bytes()}")
                    report = state.articles
                }
                !state.active
            }
            assertEquals(IndexProgress(705601, 705601, 50002), final)
            assertEquals(final, index.inspect(book))
            for (term in listOf("London", "Paris", "Earth")) {
                val rows = index.search(book, term, 120)
                assertTrue(rows.any { it.matchText.contains(term, true) })
                assertEquals(rows.size, rows.distinctBy { it.path }.size)
            }
            index.remove(book)
            index.states.first { it[book.id] == IndexProgress() }
            assertFalse(index.exists(book))
        }
    }

    @Test fun concurrentSearch() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("indexScale") == "yes")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (ctx.applicationContext as FolioApp).store
        library.ready.await()
        val book = library.archives.value.single { it.id == "noindex92" }
        val index = library.articleIndex
        assertFalse(index.exists(book))
        val clock = android.os.SystemClock::elapsedRealtime
        val threshold = InstrumentationRegistry.getArguments().getString("indexAfter")?.toInt() ?: 512
        require(threshold in 512..50000)
        val start = clock()
        val times = mutableListOf<Long>()
        var failures = 0
        var empty = 0
        withTimeout(180000) {
            index.start(book)
            index.states.first { (it[book.id]?.articles ?: 0) >= threshold || it[book.id]?.active == false }
            val first = index.states.value.getValue(book.id)
            repeat(40) {
                assertTrue(index.states.value.getValue(book.id).active)
                val t = clock()
                try {
                    val hits = withContext(Dispatchers.IO) { index.search(book, "the", 20) }
                    if (hits.isEmpty()) empty++
                } catch (_: android.database.sqlite.SQLiteException) {
                    failures++
                }
                times.add(clock() - t)
                delay(75)
            }
            index.pause(book)
            val end = index.states.first { it[book.id]?.active == false }.getValue(book.id)
            times.sort()
            android.util.Log.i("IndexScale", "start=${first.articles} $end elapsed=${clock()-start}ms reads=${times.size} " +
                "median=${times[19]}ms p95=${times[37]}ms max=${times.last()}ms failures=$failures empty=$empty")
            assertEquals(end, index.inspect(book))
            index.remove(book)
            index.states.first { it[book.id] == IndexProgress() }
            assertFalse(index.exists(book))
            assertEquals(0, failures + empty)
            assertTrue("Index stalled during searches", end.cursor > first.cursor)
        }
    }

    @Test fun restart() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("indexPhase")
        assumeTrue(phase in listOf("pause", "resume", "remove"))
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (ctx.applicationContext as FolioApp).store
        library.ready.await()
        val book = library.archives.value.single { it.id == "noindex91" }
        val index = library.articleIndex
        suspend fun bodyHits(): Int {
            val result = searchProgressively(listOf(book), "greenhouse gases", LIBRARY_LIMIT, library::searchArchive).last()
            assertTrue(result.incomplete.isEmpty())
            return result.pages.count { it.matchText.contains("greenhouse gases", true) }
        }
        withTimeout(90000) {
            when (phase) {
                "pause" -> {
                    assertFalse(index.exists(book))
                    assertEquals(0, bodyHits())
                    index.start(book)
                    index.states.first { (it[book.id]?.articles ?: 0) > 10 || it[book.id]?.active == false }
                    index.pause(book)
                    val stopped = index.states.first { it[book.id]?.active == false }.getValue(book.id)
                    assertTrue(stopped.toString(), stopped.articles > 0 && !stopped.done)
                }
                "resume" -> {
                    val before = index.inspect(book)
                    assertTrue(before.articles > 0 && !before.done)
                    index.start(book)
                    val end = index.states.first { it[book.id]?.active == false }.getValue(book.id)
                    assertTrue(end.toString(), end.done && end.articles == 3701)
                    assertTrue(library.storage().indexes > 0)
                    assertTrue(bodyHits() > 0)
                }
                "remove" -> {
                    assertTrue(index.inspect(book).done)
                    assertTrue(bodyHits() > 0)
                    val storage = library.storage()
                    assertEquals(storage.indexes, storage.indexSizes[book.id])
                    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                    ctx.startActivity(Intent(ctx, WorkspaceActivity::class.java)
                        .putExtra("tab", STORAGE_TAB)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    fun click(label: String, description: Boolean = false) {
                        val selector = if (description) By.desc(label) else By.text(label)
                        requireNotNull(device.wait(Until.findObject(selector), 8000)) { "Missing $label" }.click()
                    }
                    click("Indexed")
                    val action = "Remove search index for ${book.title}"
                    click(action, true)
                    click("Cancel")
                    assertTrue(bodyHits() > 0)
                    click(action, true)
                    click("Remove index")
                    assertTrue(device.wait(Until.hasObject(By.text("No local search indexes.")), 8000))
                    assertFalse(index.exists(book))
                    assertEquals(0L, library.storage().indexes)
                    assertEquals(0, bodyHits())
                    assertTrue(library.search(book, "Glacier").isNotEmpty())
                }
            }
        }
    }
}
