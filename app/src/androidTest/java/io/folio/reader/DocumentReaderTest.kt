package io.folio.reader

import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.last
import org.json.JSONObject
import org.junit.*

class DocumentReaderTest {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val context = run.targetContext
    private val device = UiDevice.getInstance(run)

    private fun see(label: String) =
        requireNotNull(device.wait(Until.findObject(By.textContains(label)), 10000)) {
            "Missing $label"
        }

    private fun pdfPosition(number: Int) =
        documentPosition("Page $number of 3", "Page $number of 3. Go to page")

    private fun documentPosition(label: String, description: String): androidx.test.uiautomator.UiObject2 {
        // The compact control displays a fraction and announces the full page label.
        val deadline = android.os.SystemClock.elapsedRealtime() + 10000
        do {
            device.findObject(By.textEndsWith(label))?.let { return it }
            device.findObject(By.descStartsWith(description))?.let { return it }
            android.os.SystemClock.sleep(100)
        } while (android.os.SystemClock.elapsedRealtime() < deadline)
        error("Missing $label")
    }

    private fun press(label: String) =
        requireNotNull(device.wait(Until.findObject(By.desc(label)), 5000)) { "Missing $label" }
            .click()

    private fun shot(label: String) {
        device.waitForIdle()
        device.takeScreenshot(File(context.cacheDir, "$label.png"))
    }

    private fun open(page: Page) {
        context.startActivity(
            Intent(context, WorkspaceActivity::class.java)
                .putExtra("page", listOf(page).encode())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }

    @Test
    fun findSavedQuote() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("savedQuote") == "yes")
        val library = (context.applicationContext as FolioApp).store
        runBlocking { library.ready.await() }
        val keys = listOf("saved", "notes", "saved-sources", "history")
        Assume.assumeTrue(keys.all { library.read(it).isNullOrEmpty() })
        val (page, excerpt) = LocalZim(File(context.filesDir, "archives/paper61.zim")).use { zim ->
            val article = zim.search("Climate change").first()
            val blocks = readingBlocks(article.path, zim.resource(article.path).second)
            article.copy(book = "paper61") to runBlocking { matchingPassages(blocks, "carbon dioxide").rows[1].text }
        }
        val quote = excerpt.removePrefix("…").removeSuffix("…")
        val note = page.copy(title = "Private observation #fieldwork\n\n“warming”\n\n“$excerpt”")
        try {
            library.write("saved", listOf(page).encode())
            library.write("notes", listOf(note).encode())
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            see("Search your library")
            see("Saved").click()
            see("Find a quote · 2").click()
            requireNotNull(device.wait(Until.findObject(By.text(quote)), 5000)).click()
            Assert.assertTrue("The quoted passage did not open Find", device.wait(
                Until.hasObject(By.desc("Close find")), 10000))
            Assert.assertTrue("The selected excerpt was not located uniquely", device.wait(
                Until.hasObject(By.text("1/1")), 10000))
            val query = device.findObject(By.clazz("android.widget.EditText")).text
            Assert.assertTrue(query.length >= 30 && quote.contains(query))
            device.findObject(By.clazz("android.widget.EditText")).text = "$query altered ending"
            see("Find beginning").click()
            Assert.assertTrue(device.wait(Until.hasObject(By.text("1/1")), 10000))
            val shorter = device.findObject(By.clazz("android.widget.EditText")).text
            Assert.assertTrue(shorter.length in 24..48 && query.startsWith(shorter))
            Assert.assertEquals(listOf(note).encode(), library.read("notes"))
            Assert.assertEquals(listOf(page).encode(), library.read("history"))
        } finally {
            keys.forEach { key ->
                val rows = library.read(key).orEmpty().decode(emptyList())
                if (rows.any { it.book == page.book })
                    library.write(key, rows.filterNot { it.book == page.book }.encode())
            }
        }
    }

    @Test
    fun passageNoteRotation() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("passageNotes") == "yes")
        val library = (context.applicationContext as FolioApp).store
        runBlocking { library.ready.await() }
        val keys = listOf("saved", "notes", "saved-sources")
        Assume.assumeTrue(keys.all { library.read(it).orEmpty().isEmpty() })
        val (page, selections) = LocalZim(File(context.filesDir, "archives/paper61.zim")).use { zim ->
            val article = zim.search("Climate change").first()
            val blocks = readingBlocks(article.path, zim.resource(article.path).second)
            article.copy(book = "paper61") to runBlocking { keyPassages(blocks) }
        }
        val original = "Watching the sea #climate"
        val expected = "$original\n\n“${selections.first().text}”"
        fun stored() = library.read("notes").orEmpty().decode(emptyList()).single().title
        fun passages() {
            see("Contents").click()
            see("Key passages").click()
            see("Selected offline")
            device.waitForIdle()
        }
        fun checkDraft() {
            see("Save note")
            val field = requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000))
            Assert.assertEquals(expected, field.text)
            Assert.assertEquals(original, stored())
        }
        try {
            library.write("saved", listOf(page).encode())
            library.write("notes", listOf(page.copy(title = original)).encode())
            open(page)
            passages()
            see("Add to note").click()
            shot("draft66")
            checkDraft()
            device.setOrientationLeft()
            val deadline = android.os.SystemClock.elapsedRealtime() + 5000
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                val bounds = device.findObject(By.text("Save note"))?.visibleBounds
                if (bounds != null && bounds.height() > 0 && bounds.bottom <= device.displayHeight &&
                    device.displayWidth > device.displayHeight) break
                android.os.SystemClock.sleep(100)
            }
            checkDraft()
            Assert.assertTrue(see("Save note").visibleBounds.height() > 0)
            shot("landscape66")
            Assert.assertTrue(device.displayWidth > device.displayHeight)
            device.setOrientationNatural()
            device.waitForIdle()
            see("Cancel").click()
            see("Discard changes?")
            requireNotNull(device.findObject(By.text("Discard"))).click()
            Assert.assertEquals(original, stored())
            passages()
            see("Add to note").click()
            checkDraft()
            see("Save note").click()
            device.waitForIdle()
            Assert.assertEquals(expected, stored())
            passages()
            see("View in note")
        } finally {
            device.unfreezeRotation()
            keys.forEach { key ->
                val rows = library.read(key).orEmpty().decode(emptyList())
                if (rows.any { it.book == page.book })
                    library.write(key, rows.filterNot { it.book == page.book }.encode())
            }
        }
    }

    @Test
    fun articleSpeechControls() {
        val mode = InstrumentationRegistry.getArguments().getString("speechMode")
        Assume.assumeTrue(mode == "voice" || mode == "unavailable")
        val article = guides.flatMap { it.pages }.first { it.title == "Meteor showers" }
        open(article)
        press("Reading preferences")
        see("Read aloud").click()
        try {
            if (mode == "unavailable") {
                see("Install an offline voice")
            } else {
                val first = see("Passage 1 of").text
                Assert.assertTrue("Voice never advanced past the opening passage",
                    device.wait(Until.gone(By.text(first)), 15000))
                see("Pause").click()
                see("Resume")
                val current = see("Passage ").text
                android.os.SystemClock.sleep(3500)
                Assert.assertTrue("Paused voice advanced", device.hasObject(By.text(current)))
                see("1.25×").click()
                see("Resume")
                see("Next").click()
                Assert.assertTrue(device.wait(Until.gone(By.text(current)), 3000))
                see("Previous").click()
                see(current)
                see("Resume").click()
                see("Pause")
            }
        } finally {
            shot("speech-controls")
        }
        see("Stop").click()
        see("Read aloud")
    }

    @Test
    fun nestedSectionNavigation() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sections") == "yes")
        val (page, headings) = LocalZim(File(context.filesDir, "archives/paper61.zim")).use { zim ->
            val article = zim.search("Climate change").first()
            article.copy(book = "paper61") to articleHeadings(zim.resource(article.path).second.decodeToString())
        }
        val parents = headings.sectionParents()
        val target = headings.indices.first { i ->
            val h = headings[i]
            i >= 6 && h.level >= 3 && h.anchor.isNotBlank() && parents[i].isNotBlank() &&
                h.title.length in 8..38 && headings.count { it.title == h.title } == 1
        }
        val heading = headings[target]
        val parent = parents[target]
        val query = heading.title.substringBefore(" ") + " " + parent.substringAfterLast(" › ").substringAfterLast(" ")
        println("Searching ${headings.size} sections for $query")
        open(page)
        see("Contents").click()
        see("Top of page").click()
        device.waitForIdle()
        Assert.assertFalse(device.hasObject(By.text(heading.title)))
        see("Contents").click()
        val field = By.clazz("android.widget.EditText")
        requireNotNull(device.wait(Until.findObject(field), 10000)).click()
        device.waitForIdle()
        requireNotNull(device.findObject(field)).text = "zxnomatch"
        see("No matching sections")
        press("Clear section search")
        see("Key passages")
        requireNotNull(device.findObject(field)).text = query
        try {
            see("1 matching section")
            see(parent)
            shot("nested-results")
            requireNotNull(device.wait(Until.findObject(By.text(heading.title)), 5000)).click()
            Assert.assertTrue(device.wait(Until.gone(By.desc("Clear section search")), 5000))
            val web = requireNotNull(device.wait(Until.findObject(By.clazz("android.webkit.WebView")), 5000))
            val hit = requireNotNull(device.wait(Until.findObject(By.text(heading.title)), 5000)) {
                "Missing heading ${heading.title}"
            }
            val bounds = web.visibleBounds
            Assert.assertTrue("Expected heading near top of article, got ${hit.visibleBounds} in $bounds",
                hit.visibleBounds.centerY() in bounds.top..(bounds.top + bounds.height() / 3))
        } finally {
            shot("nested-destination")
        }
    }

    @Test
    fun repeatedPhraseNavigation() = checkPassage(false)

    @Test
    fun nearbyWordNavigation() = checkPassage(true)

    private fun checkPassage(nearby: Boolean) {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("passages") == "yes")
        if (nearby) {
            check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
            val library = (context.applicationContext as FolioApp).store
            runBlocking { library.ready.await() }
            check(listOf("notes", "saved").all { library.read(it).isNullOrEmpty() })
        }
        val term = if (nearby) "dioxide carbon" else "carbon dioxide"
        val (page, rows) = LocalZim(File(context.filesDir, "archives/paper61.zim")).use { zim ->
            val article = zim.search("Climate change").first()
            val blocks = readingBlocks(article.path, zim.resource(article.path).second)
            article.copy(book = "paper61") to runBlocking { matchingPassages(blocks, term, nearby).rows }
        }
        Assert.assertTrue(rows.size >= 2)
        val target = rows[1]
        Assert.assertTrue(target.contextPhrase.contains("carbon dioxide", true))
        Assert.assertFalse(rows.first().text.contains(target.contextPhrase, true))
        open(page)
        see("Contents").click()
        see("Key passages").click()
        see("Find passages").click()
        requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)).text = term
        if (nearby) see("Nearby words").click()
        see("${rows.size} matching paragraphs")
        device.waitForIdle()
        if (device.hasObject(By.pkg("com.google.android.inputmethod.latin"))) device.pressBack()
        if (nearby) {
            shot("nearby-results")
            see("Add to note").click()
            see("Save note")
            val field = requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
            Assert.assertEquals("“${rows.first().text}”", field.text)
            see("Save note").click()
            device.waitForIdle()
            val library = (context.applicationContext as FolioApp).store
            Assert.assertEquals("“${rows.first().text}”", library.read("notes")!!.decode(emptyList()).single().title)
            see("Contents").click()
            see("Key passages").click()
            see("Find passages").click()
            see("Nearby words").click()
            requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)).text = term
            see("${rows.size} matching paragraphs")
        }
        val label = By.text(target.text)
        for (step in 1..8) {
            device.waitForIdle()
            val box = device.findObject(label)?.visibleBounds
            if (box != null && box.height() > 100 && box.centerY() < device.displayHeight * 3 / 4) break
            val x = device.displayWidth / 2
            device.swipe(x, device.displayHeight * 3 / 5, x, device.displayHeight * 2 / 5, 60)
        }
        for (attempt in 1..4) {
            device.waitForIdle()
            val box = requireNotNull(device.findObject(label)).visibleBounds
            device.click(box.centerX(), box.centerY().coerceAtMost(device.displayHeight * 3 / 4))
            if (device.wait(Until.gone(By.text("Nearby words")), 900)) break
        }
        if (!device.wait(Until.hasObject(
                By.clazz("android.widget.EditText").text(target.contextPhrase)), 5000)) {
            shot("passage-nav-failure")
            Assert.fail("Expected the selected paragraph’s context in Find")
        }
        Assert.assertTrue(device.wait(Until.hasObject(By.text("1/1")), 5000))
        press("Close find")
    }

    @Test
    fun keyPassageNavigation() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("passages") == "yes")
        val (page, selections) = LocalZim(File(context.filesDir, "archives/paper61.zim")).use { zim ->
            val article = zim.search("Climate change").first()
            val blocks = readingBlocks(article.path, zim.resource(article.path).second)
            article.copy(book = "paper61") to runBlocking { keyPassages(blocks) }
        }
        Assert.assertEquals(5, selections.size)
        open(page)
        for ((n, selection) in selections.withIndex()) {
            see("Contents").click()
            see("Key passages").click()
            see("Selected offline")
            device.waitForIdle()
            if (n == 0) shot("passages")
            val label = By.text(selection.text)
            for (step in 1..10) {
                val item = device.findObject(label)
                if (item != null && item.visibleBounds.centerY() < device.displayHeight * 3 / 4 &&
                    item.visibleBounds.height() > 100) break
                val x = device.displayWidth / 2
                device.swipe(x, device.displayHeight * 3 / 5, x, device.displayHeight * 2 / 5, 60)
                device.waitForIdle()
            }
            // Wait for fling and lazy row placement before using the current bounds.
            for (attempt in 1..4) {
                device.waitForIdle()
                val box = requireNotNull(device.findObject(label)) { "Missing excerpt $n" }.visibleBounds
                device.click(box.centerX(), box.centerY().coerceAtMost(device.displayHeight * 3 / 4))
                if (device.wait(Until.gone(By.text("Key passages")), 900)) break
            }
            try {
                Assert.assertTrue("Missing passage query $n", device.wait(
                    Until.hasObject(By.clazz("android.widget.EditText").text(selection.phrase)), 5000))
                Assert.assertTrue("No unique match for passage $n",
                    device.wait(Until.hasObject(By.text("1/1")), 5000))
            } finally {
                shot("passage-$n")
            }
            press("Close find")
        }
    }

    @Test
    fun mapTools() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("maps") == "yes")
        open(Page("map18", "", "Bhutan"))
        see("Find a place")
        val x = device.displayWidth / 2
        val y = device.displayHeight / 2
        device.swipe(x, y, x, y, 150)
        see("Dropped pin")
        press("Save pin")
        val input =
            requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
        input.text = "Folio test pin"
        see("Save place").click()
        see("Folio test pin")
        press("Clear pin")
        see("Find a place").click()
        see("Saved (").click()
        see("Folio test pin").click()
        press("Measure distance")
        device.click(x + 80, y + 32)
        see("2 points")
        press("Undo last point")
        see("Tap another point")
        press("Finish measuring")
        press("Edit saved place")
        see("Remove place").click()
        requireNotNull(device.wait(Until.findObject(By.text("Remove")), 5000)).click()
        see("Find a place")
    }

    @Test
    fun offlineMap() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("maps") == "yes")
        Assert.assertTrue(
            (context.applicationContext as FolioApp)
                .store
                .describe(File(context.filesDir, "archives/map18.zim"))
                .info
                .startsWith("Offline map")
        )
        open(Page("map18", "", "Bhutan"))
        see("Find a place")
        Thread.sleep(1600)
        shot("bhutan")
        press("Zoom in on map")
        press("Fit map to region")
        see("Find a place").click()
        val input =
            requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
        input.text = "thim"
        see("Thimphu Dzongkhag").click()
        press("Zoom in on map")
        Thread.sleep(1800)
        shot("thimphu")
        see("Thimphu Dzongkhag").click()
        requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
            .text = "27.472, 89.638"
        see("Show coordinates").click()
        Thread.sleep(2300)
        shot("street")
        press("Fit map to region")
        see("Find a place")
        open(Page("map18", "search/Baksa", "Baksa"))
        see("Baksa")
        press("Zoom in on map")
    }

    private fun libraryMatch(id: String, term: String, expectedPassage: String = term) {
        val library = (context.applicationContext as FolioApp).store
        val book = library.linked.books().single { it.id == id }
        val previous = library.archives.value
        try {
            library.archives.value = listOf(book)
            val result = runBlocking {
                searchProgressively(listOf(book), term, 120, library::searchInStages).last()
            }
            Assert.assertEquals(0, result.failures)
            Assert.assertTrue(result.pages.isNotEmpty())
            Assert.assertEquals(expectedPassage, result.pages.first().findPassage)
            Assert.assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("folio-search-") })
            context.startActivity(
                Intent(context, WorkspaceActivity::class.java)
                    .putExtra("search", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 15000))
                .text = term
            see("Search linked documents").click()
            see("Up to 30 matches")
            shot("library-${book.title.replace(' ', '_')}")
            see(result.pages.first().title).click()
        } finally {
            library.archives.value = previous
        }
    }

    private fun checkDocumentSpeech(name: String, expected: String? = null) {
        press("Reading preferences")
        see("Read aloud").click()
        try {
            see("Passage 1 of")
            see("Pause").click()
            see("Resume")
            if (expected != null) see(expected)
        } finally {
            shot("speech-$name")
        }
        see("Stop").click()
        see("Share text").click()
        see("Review shared text")
        if (expected != null) see(expected)
        if (name == "embedded-epub") see("Excerpt only") else see("Full text")
        shot("share-$name")
        see("Cancel").click()
        see("Done").click()
        device.waitForIdle()
    }

    @Test
    fun deepPdf() = deepSearch("pdf")

    @Test
    fun wideTable() {
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        val file = File.createTempFile("ports", ".epub", context.cacheDir)
        try {
            java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, text: String) {
                    zip.putNextEntry(java.util.zip.ZipEntry(path))
                    zip.write(text.encodeToByteArray())
                    zip.closeEntry()
                }
                entry("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                entry("book.opf", """<package><manifest>
                    <item id="c" href="index.xhtml" media-type="application/xhtml+xml"/>
                    </manifest><spine><itemref idref="c"/></spine></package>""")
                entry("index.xhtml", """<html><body><h1>Ports of call</h1>
                    <table><tr><th>Port</th><th>Arrival</th><th>Berth</th><th>Day</th><th>Departure</th></tr>
                    <tr><td>Dublin</td><td>08:30</td><td>East</td><td>Friday</td><td>12:45</td></tr>
                    <tr><td>Cork</td><td>11:20</td><td>North</td><td>Sunday</td><td>16:50</td></tr>
                    </table></body></html>""")
            }
            prefs.edit().putString(id, JSONObject().put("uri", android.net.Uri.fromFile(file).toString())
                .put("format", "epub").put("info", "Linked · EPUB").put("title", "Ports").toString()).commit()
            open(Page(id, "index.xhtml", "Ports"))
            see("Dublin")
            device.waitForIdle()
            val start = see("Dublin").visibleBounds
            val width = device.displayWidth
            shot("ports-before")
            repeat(4) {
                device.swipe(width * 8 / 10, start.centerY(), width / 4, start.centerY(), 16)
                device.waitForIdle()
            }
            shot("ports-after")
            val end = see("12:45").visibleBounds
            Assert.assertEquals(start, see("Dublin").visibleBounds)
            Assert.assertTrue("Overlapping cells: $start and $end", end.left > start.right && end.right <= width)
        } finally {
            prefs.edit().remove(id).commit()
            file.delete()
        }
    }

    @Test
    fun illustratedGallery() {
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        val file = File.createTempFile("images", ".epub", context.cacheDir)
        try {
            java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, text: String) {
                    zip.putNextEntry(java.util.zip.ZipEntry(path))
                    zip.write(text.encodeToByteArray())
                    zip.closeEntry()
                }
                entry("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                val manifest = (1..120).joinToString("") { """<item id="i$it" href="$it.png" media-type="image/png"/>""" }
                entry("book.opf", """<package><manifest>$manifest
                    <item id="c" href="index.xhtml" media-type="application/xhtml+xml"/>
                    </manifest><spine><itemref idref="c"/></spine></package>""")
                val figures = (1..120).joinToString("") {
                    val caption = if (it == 120) "Northern lights" else "Chart $it"
                    """<figure><img src="$it.png" width="400" height="200"/><figcaption>$caption</figcaption></figure>"""
                }
                entry("index.xhtml", "<html><body><h1>Atlas</h1>$figures</body></html>")
                val bitmap = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
                for (i in 1..120) {
                    bitmap.eraseColor(Color.rgb(i * 2, 90, 65))
                    Canvas(bitmap).drawText("Chart $i", 20f, 100f, Paint().apply { textSize = 36f })
                    zip.putNextEntry(java.util.zip.ZipEntry("$i.png"))
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip)
                    zip.closeEntry()
                }
                bitmap.recycle()
            }
            prefs.edit().putString(id, JSONObject().put("uri", android.net.Uri.fromFile(file).toString())
                .put("format", "epub").put("info", "Linked · EPUB").put("title", "Atlas").toString()).commit()
            open(Page(id, "index.xhtml", "Atlas"))
            see("Chart 1")
            press("View 120 images")
            see("Image 1 of 120")
            press("Browse images")
            val input = By.clazz("android.widget.EditText")
            requireNotNull(device.wait(Until.findObject(input), 5000)).text = "no results"
            see("No matching images")
            device.findObject(input).text = "lights northern"
            see("Northern lights").click()
            see("Image 120 of 120")
            press("Zoom in")
            press("Reset zoom")
            press("Previous image")
            see("Image 119 of 120")
            press("Browse images")
            see("Chart 119")
            device.pressBack()
            see("Image 119 of 120")
            press("Close images")
            see("Chart 1")
        } finally {
            prefs.edit().remove(id).commit()
            file.delete()
        }
    }

    @Test
    fun chapterNotes() {
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        val file = File.createTempFile("citations", ".epub", context.cacheDir)
        try {
            java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, text: String) {
                    zip.putNextEntry(java.util.zip.ZipEntry(path))
                    zip.write(text.encodeToByteArray())
                    zip.closeEntry()
                }
                entry("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                entry("book.opf", """<package><manifest>
                    <item id="one" href="text/start.xhtml" media-type="application/xhtml+xml"/>
                    <item id="two" href="text/end.xhtml" media-type="application/xhtml+xml"/>
                    <item id="notes" href="notes.xhtml" media-type="application/xhtml+xml"/>
                    </manifest><spine><itemref idref="one"/><itemref idref="two"/></spine></package>""")
                entry("text/start.xhtml", """<html><body><h1>Tides</h1>
                    <p><a href="../notes.xhtml#lunar" epub:type="noteref">Source note</a></p>
                    <p><a href="end.xhtml#spring">Continue reading</a></p></body></html>""")
                val filler = "<p>Ocean currents and coastal winds</p>".repeat(50)
                entry("text/end.xhtml", """<html><body><h1>Ocean currents</h1>$filler
                    <h2 id="spring">Spring tides</h2>$filler</body></html>""")
                entry("notes.xhtml", """<html><body><aside id="lunar" epub:type="endnote">
                    Lunar observations <a role="doc-backlink" href="text/start.xhtml">Return</a>
                    </aside></body></html>""")
            }
            val row = JSONObject().put("uri", android.net.Uri.fromFile(file).toString())
                .put("format", "epub").put("info", "Linked · EPUB").put("title", "Tides")
            prefs.edit().putString(id, row.toString()).commit()
            open(Page(id, "text/start.xhtml", "Tides"))
            see("Source note")
            device.waitForIdle()
            val before = see("Source note").visibleBounds
            see("Source note").click()
            see("Back to reading")
            Assert.assertTrue(device.hasObject(By.text("Lunar observations")))
            device.pressBack()
            Assert.assertTrue(device.wait(Until.gone(By.text("Back to reading")), 4000))
            Assert.assertEquals(before, see("Source note").visibleBounds)
            see("Source note").click()
            see("Add to note").click()
            see("Save note")
            Assert.assertTrue(device.wait(Until.hasObject(
                By.clazz("android.widget.EditText").text("“Lunar observations”")), 5000))
            see("Cancel").click()
            see("Discard changes?")
            requireNotNull(device.wait(Until.findObject(By.text("Discard")), 5000)).click()
            see("Continue reading").click()
            see("2/2")
            val heading = see("Spring tides")
            device.waitForIdle()
            val bounds = device.findObject(By.clazz("android.webkit.WebView")).visibleBounds
            Assert.assertTrue(heading.visibleBounds.centerY() in bounds.top..(bounds.top + bounds.height() / 3))
        } finally {
            prefs.edit().remove(id).commit()
            file.delete()
        }
    }

    @Test
    fun deepEpub() = deepSearch("epub")

    @Test
    fun formattedEpubMatch() = deepSearch("epub", formatted = true)

    private fun deepSearch(format: String, formatted: Boolean = false) {
        val pdf = format == "pdf"
        Assume.assumeTrue(!pdf || android.os.Build.VERSION.SDK_INT >= 35)
        val library = (context.applicationContext as FolioApp).store
        runBlocking { library.ready.await() }
        val previous = library.archives.value
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        val file = File.createTempFile("deep", ".$format", context.cacheDir)
        try {
            if (pdf) {
                val doc = PdfDocument()
                try {
                    for (i in 1..35) {
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(400, 560, i).create())
                        page.canvas.drawText("Aurora passage $i", 30f, 100f, Paint().apply { textSize = 20f })
                        doc.finishPage(page)
                    }
                    file.outputStream().use { doc.writeTo(it) }
                } finally { doc.close() }
            } else {
                java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
                    fun entry(path: String, text: String) {
                        zip.putNextEntry(java.util.zip.ZipEntry(path))
                        zip.write(text.toByteArray(Charsets.UTF_16))
                        zip.closeEntry()
                    }
                    entry("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                    val items = (1..35).joinToString("") {
                        """<item id="c$it" href="$it.xhtml" media-type="application/xhtml+xml"/>"""
                    }
                    val spine = (1..35).joinToString("") { """<itemref idref="c$it"/>""" }
                    entry("book.opf", "<package><manifest>$items</manifest><spine>$spine</spine></package>")
                    for (i in 1..35) {
                        val body = if (formatted && i == 17) "Polar o<em>ﬃ</em>ce co&shy;operate"
                            else "Aurora passage $i"
                        entry("$i.xhtml", "<html><body><p>$body</p></body></html>")
                    }
                }
            }
            val row = JSONObject().put("uri", android.net.Uri.fromFile(file).toString())
                .put("format", format).put("info", "Linked · " + format.uppercase())
                .put("title", "Polar skies")
            prefs.edit().putString(id, row.toString()).commit()
            val book = library.linked.books().single { it.id == id }
            library.archives.value = listOf(book)
            if (formatted) {
                libraryMatch(id, "office cooperate", "oﬃce cooperate")
                documentPosition("17/35", "Chapter 17 of 35.")
                see("1/1")
                press("Close find")
                press("Previous chapter")
                documentPosition("16/35", "Chapter 16 of 35.")
                see("Aurora passage 16")
                press("Search document")
                val field = By.clazz("android.widget.EditText")
                requireNotNull(device.wait(Until.findObject(field), 5000)).text = ""
                Assert.assertTrue(device.wait(Until.gone(By.textContains("Polar oﬃce cooperate")), 5000))
                device.waitForIdle()
                requireNotNull(device.findObject(field)).text = "office cooperate"
                see("Polar oﬃce cooperate").click()
                documentPosition("17/35", "Chapter 17 of 35.")
                see("1/1")
                return
            }
            if (InstrumentationRegistry.getArguments().getString("docSpeech") == "yes") {
                open(Page(id, if (pdf) "33" else "33.xhtml", book.title))
                see(if (pdf) "Page 33 of 35" else "33/35")
                press(if (pdf) "Next page" else "Next chapter")
                see(if (pdf) "Page 34 of 35" else "34/35")
                device.waitForIdle()
                checkDocumentSpeech(format, "Aurora passage 34")
                return
            }
            runBlocking {
                val preview = searchProgressively(listOf(book), "Aurora", 120, library::searchInStages).last()
                Assert.assertEquals(30, preview.pages.size)
                val full = searchProgressively(listOf(book), "Aurora", 120, library::searchSingleDocument).last()
                Assert.assertEquals(35, full.pages.size)
                Assert.assertEquals("Aurora passage 35", full.pages.last().matchText.trim())
            }
            context.startActivity(Intent(context, WorkspaceActivity::class.java)
                .putExtra("search", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000))
                .text = "Aurora"
            see("Search linked documents").click()
            Assert.assertTrue(device.wait(Until.gone(By.pkg("com.google.android.inputmethod.latin")), 5000))
            see("First 30 per document").click()
            see("Polar skies").click()
            device.waitForIdle()
            see("Search linked documents").click()
            see("Up to 960 matching")
            see("35 matches")
            Assert.assertTrue(device.wait(Until.gone(By.pkg("com.google.android.inputmethod.latin")), 5000))
            val label = if (pdf) "Page 35" else "Chapter 35"
            for (i in 1..16) {
                if (device.hasObject(By.text(label))) break
                val x = device.displayWidth / 2
                device.swipe(x, device.displayHeight * 4 / 5, x, device.displayHeight / 3, 12)
                device.waitForIdle()
            }
            see(label).click()
            if (pdf) see("Page 35 of 35") else see("35/35")
            see("Aurora passage 35")
            shot("deep-$format")
            press(if (pdf) "Previous page" else "Previous chapter")
            see("Aurora passage 34")
            device.waitForIdle()
            press("Save")
            requireNotNull(device.wait(Until.findObject(By.desc("Unsave")), 5000))
            val path = if (pdf) "34" else "34.xhtml"
            val saved = library.read("saved").orEmpty().decode(emptyList()).single { it.book == id }
            Assert.assertEquals(path, saved.path)
            press(if (pdf) "Next page" else "Next chapter")
            see("Aurora passage 35")
            requireNotNull(device.wait(Until.findObject(By.desc("Save")), 5000))
            open(saved)
            if (pdf) {
                see("Page 34 of 35")
                see("Text view").click()
            }
            see("Aurora passage 34")
            press("Article note")
            see(if (pdf) "Page 34" else "Chapter 34")
            see("Cancel").click()
            press("Unsave")
            requireNotNull(device.wait(Until.findObject(By.desc("Save")), 5000))
            if (!pdf) {
                val positions = context.getSharedPreferences("positions", 0)
                val key = "$id:document.epub:document"
                Assert.assertEquals("34.xhtml", positions.getString("chapter:$key", null))
                // Older builds only stored the zero-based chapter number.
                positions.edit().remove("chapter:$key").putInt(key, 16).commit()
                open(Page(id, "", book.title))
                see("Aurora passage 17")
                device.waitForIdle()
                Assert.assertEquals("17.xhtml", positions.getString("chapter:$key", null))
                // The stable path wins if a later import changes chapter numbering.
                device.pressHome()
                Assert.assertTrue(device.wait(Until.gone(By.textContains("Aurora passage 17")), 5000))
                positions.edit().putInt(key, 4).commit()
                open(Page(id, "", book.title))
                see("Aurora passage 17")
                device.waitForIdle()
                Assert.assertEquals(16, positions.getInt(key, -1))
            }
        } finally {
            val remaining = library.read("saved").orEmpty().decode(emptyList())
            if (remaining.any { it.book == id })
                library.write("saved", remaining.filterNot { it.book == id }.encode())
            library.archives.value = previous
            prefs.edit().remove(id).commit()
            file.delete()
        }
    }

    @Test
    fun wikipediaCitation() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("glacier") == "yes")
        val library = (context.applicationContext as FolioApp).store
        runBlocking { library.ready.await() }
        val file = File(context.filesDir, "archives/glacier.zim")
        val notes = mutableListOf<String>()
        val html = folio.LocalZim(file).use {
            readingCopy(it.resource("Glacier").second, "Glacier", references = notes)
        }
        val links = org.jsoup.Jsoup.parse(html.decodeToString()).select("a[aria-label^=Read reference]")
        Assert.assertTrue(notes.isNotEmpty())
        open(Page("glacier", "Glacier", "Glacier"))
        val web = requireNotNull(device.wait(Until.findObject(By.clazz("android.webkit.WebView")), 12000))
        val marker = By.descStartsWith("Read reference ")
        device.wait(Until.hasObject(marker), 3000)
        for (step in 0..8) {
            device.waitForIdle()
            if (device.hasObject(marker)) break
            web.scroll(Direction.DOWN, 0.55f)
        }
        val hit = requireNotNull(device.findObject(marker))
        val label = hit.contentDescription
        val index = links.first { it.attr("aria-label") == label }.attr("href").substringAfterLast('/').toInt()
        val before = hit.visibleBounds
        device.click(before.centerX(), before.centerY())
        see("Back to reading")
        see(notes[index])
        see("Back to reading").click()
        device.waitForIdle()
        Assert.assertEquals(before, requireNotNull(device.findObject(By.desc(label))).visibleBounds)
    }

    @Test
    fun pdfContents() {
        val file = File.createTempFile("contents", ".pdf", context.cacheDir)
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        try {
            val body = StringBuilder("%PDF-1.7\n")
            val offsets = mutableListOf(0)
            for (dict in listOf(
                "/Type /Catalog /Pages 2 0 R /Outlines 5 0 R",
                "/Type /Pages /Kids [3 0 R 4 0 R] /Count 2 /MediaBox [0 0 400 560]",
                "/Type /Page /Parent 2 0 R",
                "/Type /Page /Parent 2 0 R",
                "/Type /Outlines /First 6 0 R /Last 7 0 R /Count 2",
                "/Title (Introduction) /Parent 5 0 R /Dest [3 0 R /Fit] /Next 7 0 R",
                "/Title (Highland trails) /Parent 5 0 R /Prev 6 0 R /A << /S /GoTo /D [4 0 R /Fit] >>",
            )) {
                offsets.add(body.length)
                body.append("${offsets.lastIndex} 0 obj\n<< $dict >>\nendobj\n")
            }
            offsets.add(body.length)
            val data = java.io.ByteArrayOutputStream()
            java.util.zip.DeflaterOutputStream(data).use { zip ->
                var previous = IntArray(5)
                offsets.forEachIndexed { i, offset ->
                    val row = if (i == 0) intArrayOf(0, 0, 0, 255, 255)
                        else intArrayOf(1, offset shr 8, offset and 255, 0, 0)
                    zip.write(2)
                    row.indices.forEach { zip.write(row[it] - previous[it]) }
                    previous = row
                }
            }
            file.outputStream().use {
                it.write(("${body}8 0 obj\n<< /Type /XRef /Size 9 /Root 1 0 R /W [1 2 2] " +
                    "/Filter /FlateDecode /DecodeParms << /Predictor 12 /Columns 5 >> " +
                    "/Length ${data.size()} >>\nstream\n").toByteArray())
                data.writeTo(it)
                it.write("\nendstream\nendobj\nstartxref\n${body.length}\n%%EOF\n".toByteArray())
            }
            prefs.edit().putString(id, JSONObject()
                .put("uri", android.net.Uri.fromFile(file).toString())
                .put("format", "pdf").put("info", "Linked · PDF")
                .put("title", "Trail guide").toString()).commit()
            open(Page(id, "", "Trail guide"))
            see("Page 1 of 2").click()
            see("Contents · 2").click()
            see("Introduction")
            val search = requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
            search.text = "missing"
            see("No matching sections")
            search.text = "TRAIL"
            see("Highland trails").click()
            see("Page 2 of 2")
        } finally {
            prefs.edit().remove(id).commit()
            file.delete()
        }
    }

    @Test
    fun longPdfFinder() {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 35)
        val file = File.createTempFile("finder", ".pdf", context.cacheDir)
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        try {
            val pdf = PdfDocument()
            try {
                val paint = Paint().apply { textSize = 18f }
                for (n in 1..125) {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(400, 560, n).create())
                    page.canvas.drawText("Aurora station $n", 24f, 100f, paint)
                    pdf.finishPage(page)
                }
                file.outputStream().use { pdf.writeTo(it) }
            } finally { pdf.close() }
            prefs.edit().putString(id, JSONObject().put("uri", android.net.Uri.fromFile(file).toString())
                .put("format", "pdf").put("info", "Linked · PDF").put("title", "Stations").toString()).commit()
            open(Page(id, "", "Stations"))
            press("Search document")
            fun enter(text: String) {
                requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)).text = text
            }
            enter("Aurora")
            see("125 matches")
            see("Last").click()
            see("Aurora station 125")
            shot("finder125")
            see("First").click()
            see("Aurora station 1")
            enter("station 125")
            see("1 match")
            see("Aurora station 125").click()
            documentPosition("Page 125 of 125", "Page 125 of 125. Go to page")
            see("Aurora station 125")
            shot("finder125selected")
        } finally {
            prefs.edit().remove(id).commit()
            file.delete()
        }
    }

    @Test
    fun pdfPaging() {
        val f = File(context.cacheDir, "pages.pdf")
        val pdf = PdfDocument()
        try {
            for (i in 1..3) {
                val sheet = pdf.startPage(PdfDocument.PageInfo.Builder(400, 560, i).create())
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                sheet.canvas.drawColor(Color.rgb(246, 241, 226))
                paint.color = Color.rgb(11, 69, 57)
                paint.textSize = 13f
                if (i != 3) sheet.canvas.drawText(
                    "F O L I O    /    F I E L D   N O T E S                                      0$i",
                    30f,
                    50f,
                    paint,
                )
                paint.typeface = Typeface.create("serif", Typeface.BOLD)
                paint.textSize = 36f
                if (i != 3) sheet.canvas.drawText(
                    listOf("The coast", "The highlands", "The forest")[i - 1],
                    30f,
                    144f,
                    paint,
                )
                for (j in 0..7) {
                    paint.color = Color.rgb(10 + j * 8, 78 + j * 12, 64 + j * 10)
                    sheet.canvas.drawCircle(
                        90f + 34f * j,
                        345f + 28f * kotlin.math.sin(j.toFloat()),
                        59f,
                        paint,
                    )
                }
                if (i == 2) {
                    paint.color = Color.BLACK
                    paint.textSize = 10f
                    for (line in 1..32) {
                        val label = if (line == 32) "Highlands at sunset" else "Field observation number $line"
                        sheet.canvas.drawText(label, 30f, 150f + line * 12f, paint)
                    }
                }
                pdf.finishPage(sheet)
            }
            f.outputStream().use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        prefs
            .edit()
            .putString(
                id,
                JSONObject()
                    .put("uri", android.net.Uri.fromFile(f).toString())
                    .put("format", "pdf")
                    .put("info", "Linked · PDF")
                    .put("title", "Field notes")
                    .toString(),
            )
            .commit()
        try {
            open(Page(id, "", "Field notes"))
            pdfPosition(1)
            press("Next page")
            pdfPosition(2)
            shot("pdf14")
            press("Zoom in")
            see("150%")
            pdfPosition(2).click()
            requireNotNull(device.wait(Until.findObject(By.desc("Preview page 2")), 5000))
            shot("pages14")
            requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
                .text = "3"
            device.findObject(By.text("Go")).click()
            pdfPosition(3)
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                press("Search document")
                requireNotNull(
                        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)
                    )
                    .text = "highlands"
                val match = see("The highlands")
                shot("pdfSearch20")
                match.click()
                pdfPosition(2)
                see("1 of 2").click()
                see("Matches on page 2")
                see("Match 2").click()
                see("2 of 2")
                press("Previous match on page")
                see("1 of 2")
                press("Next match on page")
                see("2 of 2")
                shot("pdfMatch39")
                press("Quote this match")
                see("Quote from page 2")
                see("Highlands at sunset")
                see("Include surrounding text").click()
                see("Add to note").click()
                see("Save note")
                Assert.assertTrue(device.wait(Until.hasObject(
                    By.clazz("android.widget.EditText").text("“Highlands”")), 5000))
                see("Cancel").click()
                see("Discard changes?")
                requireNotNull(device.wait(Until.findObject(By.text("Discard")), 5000)).click()
                see("2 of 2")
                press("Previous match on page")
                see("1 of 2")
                press("Clear PDF search")
                see("The highlands")
                shot("pdfText37")
                press("Previous page")
                see("The coast")
                press("Next page")
                see("The highlands")
                press("Next page")
                see("No selectable text")
                shot("pdfEmpty37")
                see("Show original page").click()
                see("Text view")
                pdfPosition(3)
                libraryMatch(id, "highlands")
                pdfPosition(2)
                see("1 of 2")
                shot("libraryPdf43")
            }
        } finally {
            prefs.edit().remove(id).commit()
        }
    }

    @Test
    fun linkedGutenberg() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sources") == "yes")
        val file = File(context.cacheDir, "linked-gutenberg.epub")
        val prefs = context.getSharedPreferences("linked-zim", 0)
        val id = "link-doc-test-" + java.util.UUID.randomUUID()
        try {
            LocalZim(File(context.filesDir, "archives/book13.zim")).use { archive ->
                file.outputStream().use {
                    archive.copyEntry("Libahunt: Draama wiies vaatuses.44217.epub", it, 8000000) {}
                }
            }
            val record = JSONObject()
                .put("uri", android.net.Uri.fromFile(file).toString())
                .put("format", "epub")
                .put("info", "Linked · EPUB")
                .put("title", "Gutenberg")
            prefs.edit().putString(id, record.toString()).commit()
            libraryMatch(id, "Kitzberg")
            see("2/3")
            see("1/3")
            press("Next match")
            Assert.assertTrue(device.wait(Until.gone(By.text("1/3")), 5000))
            device.waitForIdle()
            Assert.assertTrue(device.findObjects(By.textContains("2/3")).size >= 2)
            shot("libraryEpub43")
        } finally {
            prefs.edit().remove(id).commit()
            file.delete()
        }
    }

    @Test
    fun embeddedPdfBookmark() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("embeddedPdf") == "yes")
        val library = (context.applicationContext as FolioApp).store
        val entry = "_assets_/0c70a452f799bfe840676ee341124611/Hemispherical_photography-methodological_paper.pdf"
        Assert.assertTrue(library.read("saved").isNullOrEmpty())
        open(Page("paper61", entry, "Study"))
        if (InstrumentationRegistry.getArguments().getString("resumeDocs") != "yes") {
            see("Page 1 of")
            press("Next page")
        }
        see("Page 2 of")
        device.waitForIdle()
        if (InstrumentationRegistry.getArguments().getString("docSpeech") == "yes") {
            checkDocumentSpeech("embedded-pdf")
            return
        }
        press("Save")
        requireNotNull(device.wait(Until.findObject(By.desc("Unsave")), 5000))
        val mark = library.read("saved").orEmpty().decode(emptyList()).single()
        Assert.assertEquals(DocumentRoute("pdf", entry, "2"), DocumentRoute.parse(mark.path))
        press("Previous page")
        see("Page 1 of")
        device.waitForIdle()
        open(mark)
        see("Page 2 of")
        press("Unsave")
        requireNotNull(device.wait(Until.findObject(By.desc("Save")), 5000))
    }

    @Test
    fun embeddedBookmark() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sources") == "yes")
        val library = (context.applicationContext as FolioApp).store
        val entry = "Libahunt: Draama wiies vaatuses.44217.epub"
        Assume.assumeTrue(library.read("saved").isNullOrEmpty())
        open(Page("book13", entry, "Libahunt"))
        if (InstrumentationRegistry.getArguments().getString("resumeDocs") != "yes") {
            see("1/")
            press("Next chapter")
        }
        see("2/")
        if (InstrumentationRegistry.getArguments().getString("docSpeech") == "yes") {
            checkDocumentSpeech("embedded-epub")
            return
        }
        press("Save")
        requireNotNull(device.wait(Until.findObject(By.desc("Unsave")), 5000))
        val mark = library.read("saved").orEmpty().decode(emptyList()).single()
        val route = requireNotNull(DocumentRoute.parse(mark.path))
        Assert.assertEquals(entry, route.entry)
        press("Previous chapter")
        see("1/")
        requireNotNull(device.wait(Until.findObject(By.desc("Save")), 5000))
        open(mark)
        see("2/")
        press("Unsave")
        requireNotNull(device.wait(Until.findObject(By.desc("Save")), 5000))
    }

    @Test
    fun insideGutenberg() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sources") == "yes")
        open(Page("book13", "Libahunt: Draama wiies vaatuses.44217", "Libahunt"))
        see("Read EPUB").click()
        try {
            if (device.wait(Until.hasObject(By.textContains("2/")), 1200)) press("Previous chapter")
            see("1/")
            press("Next chapter")
            see("2/")
            press("Previous chapter")
            see("1/")
            press("Search document")
            requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
                .text = "Gutenberg"
            see("Project Gutenberg").click()
            fun match(n: Int) {
                requireNotNull(device.wait(Until.findObject(By.text("$n/4")), 10000)) {
                    "Missing occurrence $n in the Gutenberg introduction"
                }
            }
            match(1)
            shot("epubFirst41")
            press("Next match")
            match(2)
            shot("epubNext41")
            press("Previous match")
            match(1)
            press("Previous match")
            match(4)
            shot("epubLast41")
            press("Close find")
            press("Search document")
            val search = requireNotNull(
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)
            )
            Assert.assertEquals("Gutenberg", search.text)
            see("Project Gutenberg").click()
            match(1)
            press("Close find")
        } finally {
            shot("epub14")
        }
    }

    @Test
    fun interactive() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sources") == "yes")
        open(Page("book13", "", "Gutenberg"))
        see("Open interactive view").click()
        see("Open once").click()
        try {
            see("Libahunt")
        } finally {
            shot("js14")
        }
        device.findObject(By.text("Close")).click()
        see("Open interactive view")
    }
}
