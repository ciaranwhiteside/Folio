@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import java.io.File
import kotlin.test.*

class DocumentSearchTest {
    @Test fun retryAndRestoreAcrossRealPdfPages() {
        val file = File.createTempFile("retry", ".pdf")
        val dispatcher = FrameDispatcher()
        val original = "aurora   orbit"
        var selected = ""
        val scene = ImageComposeScene(width = 320, height = 760, density = Density(1f, 1.5f),
            coroutineContext = dispatcher) {
            MaterialTheme {
                DocumentSearch(file, original, {}) { page, term -> selected = "${page.path}/$term" }
            }
        }
        try {
            DocumentsTest().pdf(file, listOf("Aurora over Norway", "Earth in orbit"))
            with(ReaderControls(scene, dispatcher::drain)) {
                click("Find “aurora”")
                await("Page 1")
                val alternate = await("Find “orbit”")
                assertTrue(alternate.boundsInRoot.width >= alternate.size.width - 1f)
                click("Find “orbit”")
                await("Page 2")
                click("Restore phrase")
                await("Find “aurora”")
                assertEquals(original, await("input").config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
                click("Find “orbit”")
                await("1 match")
                click("Page 2")
                assertEquals("2/orbit", selected)
            }
        } finally {
            scene.close()
            file.delete()
        }
    }

    @Test fun findPastThirtyAndReplaceResultsWhenQueryChanges() {
        val file = File.createTempFile("find", ".pdf")
        val dispatcher = FrameDispatcher()
        var selected = ""
        val scene = ImageComposeScene(width = 520, height = 840, density = Density(1f),
            coroutineContext = dispatcher) {
            MaterialTheme {
                DocumentSearch(file, "aurora", {}) { page, _ -> selected = page.path }
            }
        }
        try {
            DocumentsTest().pdf(file, (1..35).map { "Aurora passage $it" })
            with(ReaderControls(scene, dispatcher::drain)) {
                await("35 matches")
                await("Page 1")
                assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString("passage 35")))
                await("1 match")
                click("Page 35")
                assertEquals("35", selected)
            }
        } finally {
            scene.close()
            file.delete()
        }
    }
}
