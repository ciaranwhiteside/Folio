@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import java.nio.file.*
import kotlin.test.*

class DesktopTextTest {
    @Test fun lateMatchFitsCompactPreview() {
        val term = "greenhouse gases"
        val excerpt = "Earlier words ".repeat(48) + "more $term remain " + "afterwards ".repeat(30)
        for (scale in listOf(1f, 1.5f, 2f)) {
            var layout: androidx.compose.ui.text.TextLayoutResult? = null
            val scene = ImageComposeScene(width = 280, height = 160, density = Density(1f, scale)) {
                MaterialTheme {
                    Text(
                        rememberSearchExcerpt(excerpt, term),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        onTextLayout = { layout = it },
                    )
                }
            }
            try {
                scene.render().close()
                val result = requireNotNull(layout)
                val text = result.layoutInput.text
                val match = text.spanStyles.single()
                assertEquals(term, text.text.substring(match.start, match.end))
                assertTrue(match.end <= result.getLineEnd(result.lineCount - 1, visibleEnd = true),
                    "Phrase clipped at scale $scale")
            } finally { scene.close() }
        }
    }

    @Test fun opensWikipediaPassage() {
        val file = File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        val article = LocalZim(file).use { it.search("Climate change").first() }
        val phrase = "Future global temperatures"
        val request = article.copy(matchText = "… $phrase …").openSearchResult(phrase)
        // Serialize the asynchronous article load and initial scroll with frame rendering.
        val events = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        val dispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                events.add(block)
            }
        }
        val scene = ImageComposeScene(width = 900, height = 720, density = Density(1f),
            coroutineContext = dispatcher) {
            MaterialTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalDesktopTracking provides false) {
                    Surface { DesktopArticle(file, request, 100, {}) }
                }
            }
        }
        try {
            with(ReaderControls(scene) { while (true) (events.poll() ?: break).run() }) {
                await("Clear highlights")
                await(phrase, heading = true)
                click("Clear highlights")
                scene.render().close()
                assertTrue(scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                    .none { "Clear highlights" in labels(it) })
            }
        } finally { scene.close() }
    }

    @Test fun wikipediaPreview() {
        val file = File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        val article = LocalZim(file).use { it.search("Climate change").first() }
        val source = androidx.compose.runtime.mutableStateOf<DocumentText?>(null)
        var copied = ""
        val scene = ImageComposeScene(width = 640, height = 720, density = Density(1f)) {
            MaterialTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalDesktopTracking provides false, LocalDocumentText provides source
                ) {
                    Surface {
                        androidx.compose.foundation.layout.Column {
                            source.value?.let { DesktopText(it, { value -> copied = value }, {}) }
                            DesktopArticle(file, article, 100, {})
                        }
                    }
                }
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Copy or save text")
                await("Copy all")
                scene.render().use { File("build/wiki-export.png").writeBytes(it.encodeToData()!!.bytes) }
                click("Copy all")
                await("Copied to clipboard")
                assertContains(copied, "Future global temperatures")
                assertContains(copied, "World Meteorological Organization")
            }
        } finally {
            scene.close()
        }
    }

    @Test fun completeUnicodeExport() {
        val text = "a".repeat(2047) + "🌊 海\n".repeat(15000)
        val chunks = previewChunks(text)
        assertTrue(chunks.none { it.last().isHighSurrogate() || it.first().isLowSurrogate() })
        assertEquals(text, chunks.joinToString(""))
        val folder = Files.createTempDirectory("folio-text").toFile()
        val file = folder.resolve("reading.txt")
        var copied = ""
        val doc = DocumentText("Chapter 4", null) { text }
        val scene = ImageComposeScene(width = 470, height = 750, density = Density(1f, 1.4f)) {
            MaterialTheme {
                DesktopText(doc, { copied = it }, { value -> writeNewText(file) { it.append(value) } })
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Copy or save text")
                await("${text.length} characters")
                assertTrue(copied.isEmpty())
                assertFalse(file.exists())
                click("Copy all")
                await("Copied to clipboard")
                assertEquals(text, copied)
                click("Save TXT")
                assertEquals(text, file.readText())
                assertFailsWith<java.nio.file.FileAlreadyExistsException> { writeNewText(file) { it.append("other") } }
                assertEquals(text, file.readText())
                click("Close")
            }
        } finally {
            scene.close()
            folder.deleteRecursively()
        }
    }

    @Test fun respectsRestrictedDocuments() {
        val doc = DocumentText("Restricted", null) { throw SecurityException() }
        val scene = ImageComposeScene(width = 500, height = 600, density = Density(1f)) {
            MaterialTheme { DesktopText(doc, { error("copy") }, { error("save") }) }
        }
        try {
            with(ReaderControls(scene)) {
                click("Copy or save text")
                await("This document restricts text extraction.")
                click("Close")
            }
        } finally {
            scene.close()
        }
    }
}
