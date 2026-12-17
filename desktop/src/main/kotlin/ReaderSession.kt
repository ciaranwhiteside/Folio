import java.io.Closeable
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID

/** An OS lock outlives every extracted document in this process, including media handoffs. */
internal class ReaderSession(private val root: Path) : Closeable {
    private val directory: Path
    private val channel: FileChannel
    private val id = "[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}"
    private val sessionName = Regex("session-$id")
    private val fileName = Regex("entry-$id[.][a-z0-9]{2,5}")

    init {
        Files.createDirectories(root)
        require(Files.isDirectory(root, NOFOLLOW_LINKS))
        val path = root.resolve("session-${UUID.randomUUID()}")
        directory = if (root.fileSystem.supportedFileAttributeViews().contains("posix")) {
            val permissions = java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")
            Files.createDirectory(path, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(permissions))
        } else Files.createDirectory(path)
        channel = FileChannel.open(directory.resolve("active.lock"), CREATE_NEW, WRITE, NOFOLLOW_LINKS)
        try {
            checkNotNull(channel.tryLock())
            // Publish only after locking so another startup cannot reclaim a new session.
            channel.write(java.nio.ByteBuffer.wrap(byteArrayOf(1)))
        } catch (e: Exception) {
            channel.close()
            throw e
        }
    }

    @Synchronized
    fun create(extension: String): File {
        require(extension.matches(Regex("[a-z0-9]{2,5}")))
        check(channel.isOpen && Files.isDirectory(directory, NOFOLLOW_LINKS))
        return Files.createFile(directory.resolve("entry-${UUID.randomUUID()}.$extension")).toFile()
    }

    fun recover() {
        Files.newDirectoryStream(root).use { dirs ->
            for (dir in dirs) {
                if (dir != directory && sessionName.matches(dir.fileName.toString()))
                    runCatching { reclaim(dir) }
            }
        }
    }

    private fun reclaim(dir: Path) {
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) return
        val marker = dir.resolve("active.lock")
        if (!Files.isRegularFile(marker, NOFOLLOW_LINKS)) return
        FileChannel.open(marker, WRITE, NOFOLLOW_LINKS).use { handle ->
            if (handle.size() != 1L) return
            val lock = handle.tryLock() ?: return
            lock.use {
                Files.newDirectoryStream(dir).use { entries ->
                    for (entry in entries) {
                        if (entry == marker) continue
                        if (!fileName.matches(entry.fileName.toString()) ||
                            !Files.isRegularFile(entry, NOFOLLOW_LINKS)) continue
                        Files.deleteIfExists(entry)
                    }
                }
            }
        }
        // Keep the marker if an external player still holds a file or an unknown entry exists.
        if (Files.newDirectoryStream(dir).use { it.any { entry -> entry != marker } }) return
        Files.deleteIfExists(marker)
        Files.deleteIfExists(dir)
    }

    @Synchronized
    override fun close() {
        if (!channel.isOpen) return
        channel.close()
        runCatching { reclaim(directory) }
    }
}

internal val desktopReaderSession by lazy {
    val root = Path.of(System.getProperty("user.home"), ".folio", "reader-cache")
    ReaderSession(root).also { session ->
        Runtime.getRuntime().addShutdownHook(Thread { session.close() })
    }
}
