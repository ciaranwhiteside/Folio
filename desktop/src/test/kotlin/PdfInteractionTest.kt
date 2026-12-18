@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import folio.Page
import folio.LocalDocumentLocation
import folio.decode
import java.io.File
import kotlin.test.*

class PdfInteractionTest {
    @Test fun androidBookmarksMatchPdfBox() = kotlinx.coroutines.runBlocking<Unit> {
        for (compressed in listOf(false, true)) {
            val file = File.createTempFile("folio-sections", ".pdf")
            val browser = PdfBrowser(file)
            try {
                org.apache.pdfbox.pdmodel.PDDocument().use { pdf ->
                    repeat(50) { pdf.addPage(org.apache.pdfbox.pdmodel.PDPage()) }
                    val root = org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline()
                    pdf.documentCatalog.documentOutline = root
                    fun section(name: String, i: Int) =
                        org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem().apply {
                            title = name
                            setDestination(pdf.getPage(i))
                        }
                    root.addLast(section("Climate (2026)", 0).apply { addLast(section("海と氷", 39)) })
                    root.addLast(section("Last", 49))
                    val names = org.apache.pdfbox.pdmodel.PDDocumentNameDictionary(pdf.documentCatalog)
                    val destinations = org.apache.pdfbox.pdmodel.PDDestinationNameTreeNode()
                    val named = org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination()
                    named.page = pdf.getPage(17)
                    destinations.names = mapOf("sample" to named)
                    names.dests = destinations
                    pdf.documentCatalog.names = names
                    root.addLast(section("Named", 17).apply {
                        destination = org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination("sample")
                    })
                    if (compressed) pdf.save(file)
                    else pdf.save(file, org.apache.pdfbox.pdfwriter.compress.CompressParameters.NO_COMPRESSION)
                }
                val expected = browser.sections()
                assertEquals(4, expected.size)
                assertEquals(expected, io.folio.reader.pdfBookmarks(file, 50), "compressed=$compressed")
                assertTrue(io.folio.reader.pdfBookmarks(file, 49).isEmpty())
                browser.close()
                file.writeText("%PDF-1.7\nxref\n0 999999999\nstartxref\n9\n%%EOF")
                assertTrue(io.folio.reader.pdfBookmarks(file, 1).isEmpty())
            } finally { browser.close(); file.delete() }
        }
    }

    @Test fun predictedCrossReferenceTable() = kotlinx.coroutines.runBlocking<Unit> {
        val file = File.createTempFile("folio-predictor", ".pdf")
        try {
            val body = StringBuilder("%PDF-1.7\n")
            val offsets = mutableListOf(0)
            for (dict in listOf(
                "/Type /Catalog /Pages 2 0 R /Outlines 4 0 R",
                "/Type /Pages /Kids [3 0 R] /Count 1",
                "/Type /Page /Parent 2 0 R /MediaBox [0 0 100 100]",
                "/Type /Outlines /First 5 0 R /Last 5 0 R /Count 1",
                "/Title (Start) /Parent 4 0 R /Dest [3 0 R /Fit]"
            )) {
                offsets.add(body.length)
                body.append("${offsets.lastIndex} 0 obj\n<< $dict >>\nendobj\n")
            }
            offsets.add(body.length)
            for (filter in listOf(0, 1, 2, 3, 4, 9)) {
                val buffer = java.io.ByteArrayOutputStream()
                java.util.zip.DeflaterOutputStream(buffer).use { stream ->
                    var previous = IntArray(5)
                    offsets.forEachIndexed { index, offset ->
                        val row = if (index == 0) intArrayOf(0, 0, 0, 255, 255)
                            else intArrayOf(1, offset shr 8, offset and 255, 0, 0)
                        stream.write(filter)
                        row.indices.forEach { i ->
                            val left = row.getOrNull(i - 1) ?: 0
                            val above = previous[i]
                            val target = left + above - (previous.getOrNull(i - 1) ?: 0)
                            val base = when (filter) {
                                1 -> left
                                2 -> above
                                3 -> (left + above) / 2
                                4 -> listOf(left, above, previous.getOrNull(i - 1) ?: 0)
                                    .minBy { kotlin.math.abs(it - target) }
                                else -> 0
                            }
                            stream.write(row[i] - base)
                        }
                        previous = row
                    }
                }
                file.outputStream().use {
                    it.write(("$body" + "6 0 obj\n<< /Type /XRef /Size 7 /Root 1 0 R /W [1 2 2] " +
                        "/Filter [/FlateDecode] /DecodeParms [<< /Predictor 15 /Columns 5 >>] " +
                        "/Length ${buffer.size()} >>\nstream\n").toByteArray())
                    buffer.writeTo(it)
                    it.write("\nendstream\nendobj\nstartxref\n${body.length}\n%%EOF\n".toByteArray())
                }
                val actual = io.folio.reader.pdfBookmarks(file, 1)
                if (filter in 0..4) {
                    val browser = PdfBrowser(file)
                    try {
                        assertEquals(1, actual.size)
                        assertEquals(browser.sections(), actual)
                    } finally { browser.close() }
                } else assertTrue(actual.isEmpty())
            }
        } finally { file.delete() }
    }

    @Test fun outlineAndThumbnailNavigation() {
        val file = File.createTempFile("folio-outline", ".pdf")
        val browser = PdfBrowser(file)
        try {
            org.apache.pdfbox.pdmodel.PDDocument().use { pdf ->
                repeat(4) { pdf.addPage(org.apache.pdfbox.pdmodel.PDPage()) }
                val root = org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline()
                pdf.documentCatalog.documentOutline = root
                fun section(name: String, i: Int) =
                    org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem().apply {
                        title = name
                        setDestination(pdf.getPage(i))
                    }
                root.addLast(section("Climate", 0).apply { addLast(section("Seasonal ice", 3)) })
                pdf.save(file)
            }
            var opened = -1
            val scene = ImageComposeScene(width = 400, height = 840, density = Density(1f)) {
                MaterialTheme {
                    folio.PdfNavigator(0, 4, {}, { opened = it }, browser::sections) {
                        val image = browser.thumbnail(it)
                        assertTrue(image.width <= 320 && image.height <= 420)
                        androidx.compose.ui.graphics.ImageBitmap(image.width, image.height)
                    }
                }
            }
            try {
                with(ReaderControls(scene)) {
                    click("Preview page 2")
                    assertEquals(1, opened)
                    click("Contents · 2")
                    await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("ice"))
                    click("Seasonal ice")
                    assertEquals(3, opened)
                }
            } finally { scene.close() }
        } finally {
            kotlinx.coroutines.runBlocking { browser.close() }
            assertTrue(file.delete())
        }
    }

    @Test fun resumeAndFilterLargeOutline() {
        var opened = -1
        val sections = List(10_000) { folio.PdfSection("Chapter $it", it * 5, it % 4) }
        val scene = ImageComposeScene(width = 340, height = 560, density = Density(1f, 1.5f)) {
            MaterialTheme {
                folio.PdfNavigator(45003, 50000, {}, { opened = it }, { sections }) { null }
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Contents · 10000")
                val chapter = await("Chapter 9000")
                assertTrue(chapter.boundsInRoot.height > 0)
                assertTrue(generateSequence(chapter) { it.parent }
                    .any { it.config.getOrNull(SemanticsProperties.Selected) == true })
                await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("Chapter 12"))
                await("Chapter 12")
                click("Clear")
                click("Chapter 9000")
                assertEquals(45000, opened)
            }
        } finally { scene.close() }
    }

    @Test fun jumpAcrossLargePdf() {
        var opened = -1
        val scene = ImageComposeScene(width = 380, height = 780, density = Density(1f)) {
            MaterialTheme {
                folio.PdfNavigator(0, 50000, {}, { opened = it }) { androidx.compose.ui.graphics.ImageBitmap(60, 80) }
            }
        }
        try {
            with(ReaderControls(scene)) {
                await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("50000"))
                await("Preview page 50000")
                click("Go")
                assertEquals(49999, opened)
            }
        } finally { scene.close() }
    }

    @Test fun saveQuoteAfterChangingPage() {
        val file = File.createTempFile("quote-page", ".pdf")
        try {
            DocumentsTest().pdf(file, listOf("Aurora at dawn", "Aurora at dusk"))
            val book = describeFile(file)
            val prefs = java.util.concurrent.ConcurrentHashMap<String, String>()
            val platform = object : folio.Platform by Desktop {
                override fun read(key: String) = prefs[key]
                override fun write(key: String, value: String) { prefs[key] = value }
                override fun commitNotebook(snapshot: folio.NotebookSnapshot) { prefs.putAll(snapshot.entries) }
                override val archives = kotlinx.coroutines.flow.MutableStateFlow(listOf(book))
                @androidx.compose.runtime.Composable
                override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
                    PdfView(file, page, zoom, tracking = false)
                }
            }
            val page = Page(book.id, "1", "Page 1", findPassage = "aurora")
            val scene = ImageComposeScene(width = 520, height = 780, density = Density(1f)) {
                folio.Folio(platform, initial = folio.Destination(page = page))
            }
            try {
                with(ReaderControls(scene)) {
                    await("Aurora at dawn")
                    click("Next")
                    await("Aurora at dusk")
                    click("Quote this match")
                    await("Quote from page 2")
                    click("Add to note")
                    val input = await("input")
                    assertEquals("“Aurora at dusk”", input.config[SemanticsProperties.EditableText].text)
                    assertTrue(prefs["notes"].isNullOrEmpty())
                    click("Save note")
                    await("Unsave")
                    assertEquals(Page(book.id, "2", "Page 2"), prefs.getValue("saved").decode(emptyList()).single())
                    assertEquals(Page(book.id, "2", "“Aurora at dusk”"), prefs.getValue("notes").decode(emptyList()).single())
                    click("Back")
                    click("Saved")
                    click("Find quote")
                    await("Page 2  ·  Extracted text")
                    await("1 of 1")
                    assertFalse(prefs["history"].orEmpty().contains("Aurora at dusk"))
                }
            } finally {
                scene.close()
            }
        } finally {
            file.delete()
        }
    }

    @Test fun embeddedPdfReopensSavedPage() {
        val archive = File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue(archive.isFile)
        val path = "_assets_/0c70a452f799bfe840676ee341124611/Hemispherical_photography-methodological_paper.pdf"
        var page by androidx.compose.runtime.mutableStateOf(Page("fixture", path, "Study"))
        var bookmark: Page? = null
        val source = androidx.compose.runtime.mutableStateOf<folio.DocumentText?>(null)
        val scene = ImageComposeScene(width = 760, height = 680, density = Density(1f)) {
            MaterialTheme {
                CompositionLocalProvider(LocalDesktopTracking provides false, folio.LocalDocumentText provides source, LocalDocumentLocation provides { bookmark = it }) {
                    androidx.compose.runtime.key(page) { DocumentView(archive, page, 100) {} }
                }
            }
        }
        try {
            with(ReaderControls(scene)) {
                await("Page 1")
                click("Next")
                await("Page 2")
                val active = requireNotNull(source.value)
                assertEquals("Page 2 of 4", active.label)
                val original = kotlinx.coroutines.runBlocking { extractDocument(archive, path, "pdf") }
                try {
                    val text = kotlinx.coroutines.runBlocking { active.load() }
                    assertTrue(text.isNotBlank())
                    assertEquals(pdfPageText(original, 1), text)
                    assertNotEquals(pdfPageText(original, 0), text)
                } finally {
                    original.delete()
                }
                val saved = requireNotNull(bookmark)
                assertEquals(folio.DocumentRoute.prefix("pdf", path) + "2", saved.path)
                click("Previous")
                await("Page 1")
                page = saved
                await("Page 2")
            }
        } finally {
            scene.close()
        }
    }

    @Test fun openLibraryMatchDirectly() {
        val file = File.createTempFile("library-hit", ".pdf")
        try {
            DocumentsTest().pdf(file, listOf("Sky", "Aurora and aurora", "End"))
            val hit = kotlinx.coroutines.runBlocking {
                findDocument(file, describeFile(file), "aurora").single()
            }.copy(matchText = "")
            var bookmark: Page? = null
            val source = androidx.compose.runtime.mutableStateOf<folio.DocumentText?>(null)
            val scene = ImageComposeScene(width = 600, height = 500, density = Density(1f)) {
                CompositionLocalProvider(folio.LocalDocumentText provides source, LocalDocumentLocation provides { bookmark = it }) {
                    MaterialTheme { Surface { PdfView(file, hit, 100, tracking = false) } }
                }
            }
            try {
                with(ReaderControls(scene)) {
                    await("1 of 2")
                    await("2 / 3")
                    click("1 of 2")
                    await("Matches on page 2")
                    click("Match 2")
                    await("2 of 2")
                    assertEquals(Page(hit.book, "2", "Page 2"), bookmark)
                    assertEquals("Aurora and aurora", kotlinx.coroutines.runBlocking { source.value!!.load() })
                    click("Next")
                    await("Page 3  ·  Extracted text")
                    await("No match")
                    assertEquals(Page(hit.book, "3", "Page 3"), bookmark)
                    assertEquals("End", kotlinx.coroutines.runBlocking { source.value!!.load() })
                    click("Original page")
                    await("Page 3")
                }
            } finally {
                scene.close()
            }
        } finally {
            file.delete()
        }
    }

    @Test fun navigateMatchesAndOriginal() = navigate(760)
    @Test fun keyboardNavigationAtPhoneWidth() = navigate(350)

    @Test fun zoomRetainsDetail() {
        navigate(350, zoomOnly = true)
        navigate(760, zoomOnly = true)
    }

    private fun navigate(width: Int, zoomOnly: Boolean = false) {
        var draft = ""
        val notes = folio.PassageNotes("Field notes") { draft = it }
        val keys = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val pdf = File.createTempFile("folio-pointer", ".pdf")
        DocumentsTest().pdf(pdf, listOf("Beginning", "Aurora over the bay, aurora inland", ""))
        val scene = ImageComposeScene(width = width, height = 640, density = Density(1f)) {
            MaterialTheme {
                CompositionLocalProvider(LocalArticleKeys provides keys, folio.LocalPassageNotes provides notes) {
                    val root = remember { FocusRequester() }
                    LaunchedEffect(root) { root.requestFocus() }
                    Surface(Modifier.focusRequester(root).onPreviewKeyEvent { event ->
                        pdfOrArticleCommand(event)?.let { keys.tryEmit(it) } ?: false
                    }.focusable()) { PdfView(pdf, Page("test", "", "Field notes"), 110, tracking = false) }
                }
            }
        }
        val controls = ReaderControls(scene)
        fun await(label: String) = controls.await(label)
        fun click(label: String) = controls.click(label)
        fun shortcut(key: Key, shift: Boolean = false) {
            assertTrue(scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown,
                isCtrlPressed = key == Key.F, isShiftPressed = shift)))
        }
        try {
            await("1 / 3")
            if (zoomOnly) {
                val original = await("Page 1")
                val midY = (original.boundsInRoot.top - 12f + 640f) / 2f
                val point = original.boundsInRoot.topLeft + androidx.compose.ui.geometry.Offset(
                    original.size.width * .72f, original.size.height * .5f)
                repeat(2) {
                    scene.sendPointerEvent(PointerEventType.Press, point)
                    scene.sendPointerEvent(PointerEventType.Release, point)
                    scene.render().close()
                    Thread.sleep(65)
                }
                await("200%")
                repeat(4) { scene.render().close() }
                val enlarged = await("Page 1")
                assertTrue(enlarged.size.width > width * 1.7f)
                val left = enlarged.layoutInfo.coordinates.localToRoot(androidx.compose.ui.geometry.Offset.Zero).x
                val center = left + enlarged.size.width * .72f
                assertEquals(width / 2f, center, 3f)
                click("Zoom in")
                await("225%")
                repeat(4) { scene.render().close() }
                val adjusted = await("Page 1")
                val offset = adjusted.layoutInfo.coordinates.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                assertEquals(width / 2f, offset.x + adjusted.size.width * .72f, 3f)
                assertEquals(midY, offset.y + adjusted.size.height * .5f, 3f)
                click("Zoom out")
                await("200%")
                repeat(4) { scene.render().close() }
                val reduced = await("Page 1")
                val origin = reduced.layoutInfo.coordinates.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                assertEquals(width / 2f, origin.x + reduced.size.width * .72f, 3f)
                assertEquals(midY, origin.y + reduced.size.height * .5f, 3f)
                click("200%")
                await("100%")
                return
            }
            if (width == 350) shortcut(Key.F) else click("Find in PDF")
            val input = await("input")
            assertTrue(input.config[SemanticsActions.SetText].action!!(AnnotatedString("aurora")))
            if (width == 350) {
                await("Aurora over the bay, aurora inland")
                assertTrue(scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyDown)))
            } else click("Aurora over the bay, aurora inland")
            await("1 of 2")
            if (width == 350) shortcut(Key.F3) else click("Next match on page")
            await("2 of 2")
            click("Next match on page")
            await("1 of 2")
            if (width == 350) shortcut(Key.F3, shift = true) else click("Previous match on page")
            await("2 of 2")
            click("Quote this match")
            await("Quote from page 2")
            await("Aurora over the bay, aurora inland")
            click("Include surrounding text")
            click("Add to note")
            assertEquals("Field notes\n\n“aurora”", draft)
            await("2 of 2")
            click("Clear PDF search")
            click("Next")
            await("No selectable text on this page")
            click("Show original page")
            await("Page 3")
            click("Previous")
            await("Page 2")
            click("Text view")
            await("Page 2  ·  Extracted text")
            click("Original page")
            await("Page 2")
        } finally {
            scene.close()
            pdf.delete()
        }
    }
}

internal class ReaderControls(private val scene: ImageComposeScene, private val beforeFrame: () -> Unit = {}) {
    fun nodes(n: SemanticsNode): List<SemanticsNode> =
        listOf(n) + n.children.flatMap { nodes(it) }
    fun labels(n: SemanticsNode) =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    fun await(label: String, heading: Boolean = false): SemanticsNode {
        var all = emptyList<SemanticsNode>()
        repeat(150) {
            beforeFrame()
            scene.render().close()
            all = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
            all.firstOrNull {
                if (label == "input") it.config.contains(SemanticsActions.SetText)
                else label in labels(it) && (!heading || it.config.contains(SemanticsProperties.Heading))
            }?.let { return it }
            Thread.sleep(20)
        }
        error("Missing $label among ${all.flatMap(::labels)}")
    }
    fun click(label: String) {
        val center = await(label).boundsInRoot.center
        scene.sendPointerEvent(PointerEventType.Press, center)
        scene.sendPointerEvent(PointerEventType.Release, center)
    }
}
