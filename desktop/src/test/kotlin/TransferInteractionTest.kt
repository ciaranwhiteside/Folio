@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow

class TransferInteractionTest {
    @Test fun retryRemovalDoesNotResume() {
        val queue = object : Transfers {
            override val tasks = MutableStateFlow(listOf(
                Transfer("ticket", "Atlas", "Removal interrupted", paused = true, removing = true)
            ))
            override fun available() = 5000000000L
            override fun resume(id: String) = error("Unexpected resume")
            override fun pause(id: String) = error("Unexpected pause")
            override fun cancel(id: String) {
                assertEquals("ticket", id)
                tasks.value = emptyList()
            }
            override suspend fun enqueue(item: Listing, unmetered: Boolean) = error("Unexpected download")
        }
        val copies = List(12) { Book("copy-$it", "Archive $it", "English") }
        val scene = ImageComposeScene(width = 360, height = 1500, density = Density(1f)) {
            MaterialTheme { Surface { DownloadCenter(queue, copies, {}, {}) } }
        }
        try {
            ReaderControls(scene).click("Retry removal")
            assertTrue(queue.tasks.value.isEmpty())
            with(ReaderControls(scene)) {
                click("Show all 12 offline copies")
                await("Archive 11")
                click("Show fewer copies")
                await("Show all 12 offline copies")
            }
        } finally {
            scene.close()
        }
    }

    @Test fun filterAndRetryWhileProgressChanges() {
        val rows = List(10000) { Transfer("$it", "Atlas $it", "Queued") } +
            Transfer("old", "Ocean · eng · maxi", "Paused", paused = true) +
            Transfer("target", "Ocean · eng · nopic", "Free at least 32 MB and retry", paused = true)
        val queue = object : Transfers {
            override val tasks = MutableStateFlow(rows)
            override fun available() = 5000000000L
            override fun resume(id: String) {
                assertEquals("target", id)
                tasks.value = rows.dropLast(1) + rows.last().copy(paused = false, status = "Queued")
            }
            override fun pause(id: String) = error("Unexpected pause")
            override fun cancel(id: String) = error("Unexpected cancellation")
            override suspend fun enqueue(item: Listing, unmetered: Boolean) = error("Unexpected download")
        }
        val scene = ImageComposeScene(width = 420, height = 870, density = Density(1f, 1.4f)) {
            MaterialTheme { Surface { DownloadCenter(queue, emptyList(), {}, {}) } }
        }
        try {
            with(ReaderControls(scene)) {
                await("All · 10002")
                await("Paused · 1")
                await("Active · 10000")
                click("Needs attention · 1")
                await("Free at least 32 MB and retry")
                fun search(term: String) {
                    assertTrue(await("input").config[SemanticsActions.SetText].action!!(AnnotatedString(term)))
                }
                search("english ocean")
                await("All · 2")
                search("text only OCEAN")
                await("All · 1")
                queue.tasks.value = rows.toMutableList().apply { this[0] = first().copy(progress = 0.6f) }
                await("English · Text only")
                repeat(15) {
                    Thread.sleep(20)
                    scene.render().close()
                }
                scene.render().use {
                    File("build/transfer-review.png").writeBytes(it.encodeToData()!!.bytes)
                }
                click("Retry")
                await("Needs attention · 0")
                await("No matching transfers")
                click("Show all transfers")
                await("All · 10002")
                await("Atlas 0")
            }
        } finally {
            scene.close()
        }
    }
}
