import java.io.File
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.*

object SessionProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        val session = ReaderSession(Path.of(args.single()))
        val file = session.create("epub")
        file.writeText("still reading")
        println(file.absolutePath)
        readlnOrNull()
        // Exit without closing the session, leaving cleanup to another process.
        check(file.exists())
    }
}

class ReaderSessionTest {
    @Test fun liveProcessProtectedThenReclaimed() {
        val root = createTempDirectory()
        val cp = listOf(SessionProbe::class.java, ReaderSession::class.java, Unit::class.java)
            .map { File(it.protectionDomain.codeSource.location.toURI()).path }
            .distinct().joinToString(File.pathSeparator)
        val child = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path,
            "-cp", cp, SessionProbe::class.java.name, root.toString())
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            val file = File(checkNotNull(child.inputStream.bufferedReader().readLine()))
            assertTrue(file.toPath().startsWith(root))
            ReaderSession(root).use { peer ->
                peer.recover()
                assertEquals("still reading", file.readText())
                child.outputStream.close()
                assertTrue(child.waitFor(10, TimeUnit.SECONDS))
                assertEquals(0, child.exitValue())
                peer.recover()
                assertFalse(file.parentFile.exists())
            }
        } finally {
            if (child.isAlive) child.destroyForcibly()
            root.toFile().deleteRecursively()
        }
    }

    @Test fun leavesUnknownFilesAndDirectoriesAlone() {
        val root = createTempDirectory()
        try {
            val session = ReaderSession(root)
            val file = session.create("pdf")
            val other = File(file.parentFile, "original.pdf").apply { writeText("keep") }
            val nested = File(file.parentFile, "folder").apply { mkdir() }
            val copy = file.copyTo(File(nested, file.name))
            session.close()
            ReaderSession(root).use { it.recover() }
            assertFalse(file.exists())
            assertEquals("keep", other.readText())
            assertTrue(copy.exists())
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
