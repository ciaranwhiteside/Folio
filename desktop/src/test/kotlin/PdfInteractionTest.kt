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
import java.io.File
import kotlin.test.*

class PdfInteractionTest {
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
                click("Prev")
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
        val keys = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val pdf = File.createTempFile("folio-pointer", ".pdf")
        DocumentsTest().pdf(pdf, listOf("Beginning", "Aurora over the bay, aurora inland", ""))
        val scene = ImageComposeScene(width = width, height = 640, density = Density(1f)) {
            MaterialTheme {
                CompositionLocalProvider(LocalArticleKeys provides keys) {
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
                click("+")
                await("225%")
                repeat(4) { scene.render().close() }
                val adjusted = await("Page 1")
                val offset = adjusted.layoutInfo.coordinates.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                assertEquals(width / 2f, offset.x + adjusted.size.width * .72f, 3f)
                assertEquals(midY, offset.y + adjusted.size.height * .5f, 3f)
                click("−")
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
            click("Clear PDF search")
            click("Next")
            await("No selectable text on this page")
            click("Show original page")
            await("Page 3")
            click("Prev")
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
