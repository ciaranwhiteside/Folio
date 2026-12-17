import folio.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assume.assumeTrue

class DesktopRecoveryTest {
    private val source = File("../build/climate.zim")
    private val item =
        Listing("Climate", "https://example.invalid/climate.zim", source.length(), "")

    @Test
    fun completedPartialResumesWithLegacyOrNewRecord() =
        runBlocking<Unit> {
            assumeTrue(source.isFile)
            for (legacy in listOf(false, true)) {
                val dir = java.nio.file.Files.createTempDirectory("folio-move").toFile()
                try {
                    val name =
                        java.util.UUID.nameUUIDFromBytes(item.url.encodeToByteArray()).toString()
                    val part = source.copyTo(dir.resolve("$name.part"))
                    val digest = io.folio.reader.Staging(part).verify { _, _ -> }
                    java.io.DataOutputStream(dir.resolve("$name.part.queue").outputStream()).use {
                        it.writeUTF(item.url)
                        it.writeUTF(item.title)
                        it.writeLong(item.bytes)
                        if (!legacy) it.writeUTF(digest)
                    }
                    val installed = CompletableDeferred<File>()
                    val queue =
                        DesktopTransfers(dir, { file, _ -> installed.complete(file) }) {
                            stage,
                            _,
                            report ->
                            stage.fetchFrom({ error("Unexpected network connection") }, report)
                        }
                    assertEquals(item.bytes, queue.tasks.value.single().retained)
                    queue.resume(item.url)
                    withTimeout(20000) { queue.tasks.first { it.isEmpty() } }
                    assertEquals(dir.resolve("$digest.zim"), installed.await())
                    assertEquals(1, dir.listFiles()!!.size)
                } finally {
                    dir.deleteRecursively()
                }
            }
        }

    @Test
    fun registrationFailureSurvivesRestartWithoutNetwork() =
        runBlocking<Unit> {
            assumeTrue(source.isFile)
            val dir = java.nio.file.Files.createTempDirectory("folio-recovery").toFile()
            try {
                val downloads = AtomicInteger()
                val first =
                    DesktopTransfers(dir, { _, _ -> false }) { stage, _, _ ->
                        downloads.incrementAndGet()
                        source.copyTo(stage.part)
                    }
                first.enqueue(item, false)
                val paused =
                    withTimeout(20000) {
                        first.tasks.first { it.singleOrNull()?.paused == true }.single()
                    }
                assertEquals(source.length(), paused.retained)
                assertContains(paused.status, "Retry adding")
                val archive = dir.listFiles()!!.single { it.extension == "zim" }
                val installed = CompletableDeferred<Pair<File, String>>()
                val restarted =
                    DesktopTransfers(dir, { file, name -> installed.complete(file to name) }) {
                        _,
                        _,
                        _ ->
                        downloads.incrementAndGet()
                        error("Unexpected network call")
                    }
                assertEquals("Downloaded · Ready to add", restarted.tasks.value.single().status)
                restarted.resume(item.url)
                withTimeout(20000) { restarted.tasks.first { it.isEmpty() } }
                assertEquals(archive to "climate.zim", installed.await())
                assertEquals(1, downloads.get())
                assertEquals(listOf(archive), dir.listFiles()!!.toList())
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun changedDestinationIsNeitherRegisteredNorDeleted() =
        runBlocking<Unit> {
            val other = File("../build/gutenberg17.zim")
            assumeTrue(source.isFile && other.isFile)
            val dir = java.nio.file.Files.createTempDirectory("folio-changed").toFile()
            try {
                val initial =
                    DesktopTransfers(dir, { _, _ -> false }) { stage, _, _ ->
                        source.copyTo(stage.part)
                    }
                initial.enqueue(item, false)
                withTimeout(20000) { initial.tasks.first { it.singleOrNull()?.paused == true } }
                val dest = dir.listFiles()!!.single { it.extension == "zim" }
                other.copyTo(dest, overwrite = true)
                val restart =
                    DesktopTransfers(dir, { _, _ -> error("Wrong archive registered") }) { _, _, _
                        ->
                        error("Unexpected download")
                    }
                restart.resume(item.url)
                val failed =
                    withTimeout(20000) {
                        restart.tasks.first { it.singleOrNull()?.paused == true }.single()
                    }
                assertContains(failed.status, "Saved file changed")
                restart.cancel(item.url)
                withTimeout(20000) { restart.tasks.first { it.isEmpty() } }
                assertContentEquals(other.readBytes(), dest.readBytes())
            } finally {
                dir.deleteRecursively()
            }
        }
}
