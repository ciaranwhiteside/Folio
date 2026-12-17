package io.folio.reader

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

internal enum class StagedContent { READER, SEARCH, MEDIA }

// All three consumers run in one Android process. Serialize the first sweep with creation
// so a reader launched before Library.ready cannot lose a live file.
internal class ReaderCache {
    private val prepared = mutableSetOf<File>()
    private val owned = Regex("""folio-(reader|search|media)--?[0-9]+\.tmp""")

    @Synchronized
    fun recover(directory: File) {
        val root = directory.canonicalFile
        if (root in prepared) return
        val entries = root.listFiles() ?: return
        for (entry in entries) {
            if (owned.matches(entry.name) &&
                Files.isRegularFile(entry.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                entry.delete()
            }
        }
        prepared.add(root)
    }

    @Synchronized
    fun create(directory: File, kind: StagedContent): File {
        recover(directory)
        // If listing was unavailable but creation works, never sweep this process's files.
        prepared.add(directory.canonicalFile)
        return File.createTempFile("folio-${kind.name.lowercase()}-", ".tmp", directory)
    }
}

internal val readerCache = ReaderCache()
