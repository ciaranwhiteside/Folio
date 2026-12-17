@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import java.io.File
import kotlin.test.*

class DocumentSearchTest {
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
