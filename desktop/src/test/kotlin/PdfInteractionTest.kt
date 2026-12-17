@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import folio.Page
import java.io.File
import kotlin.test.*

class PdfInteractionTest {
    @Test fun openLibraryMatchDirectly() {
        val file = File.createTempFile("library-hit", ".pdf")
        try {
            DocumentsTest().pdf(file, listOf("Sky", "Aurora and aurora", "End"))
            val hit = kotlinx.coroutines.runBlocking {
                findDocument(file, describeFile(file), "aurora").single()
            }.copy(matchText = "")
            val scene = ImageComposeScene(width = 600, height = 500, density = Density(1f)) {
                MaterialTheme { Surface { PdfView(file, hit, 100, tracking = false) } }
            }
            try {
                with(ReaderControls(scene)) {
                    await("1 of 2")
                    await("2 / 3")
                    click("Next")
                    await("Page 3  ·  Extracted text")
                    await("No match")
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

    private fun navigate(width: Int) {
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

internal class ReaderControls(private val scene: ImageComposeScene) {
    fun nodes(n: SemanticsNode): List<SemanticsNode> =
        listOf(n) + n.children.flatMap { nodes(it) }
    fun labels(n: SemanticsNode) =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    fun await(label: String, heading: Boolean = false): SemanticsNode {
        var all = emptyList<SemanticsNode>()
        repeat(150) {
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
