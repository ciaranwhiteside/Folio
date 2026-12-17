import folio.Book
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Existing notebooks reference path-derived IDs. Keep those IDs, binding each to
// the bytes observed on its first successful restore after the upgrade.
internal class DocumentIdentity(
    private val legacy: MutableMap<String, String>,
    private val persist: (String, String?) -> Unit,
) {
    private val owners = legacy.entries.groupByTo(mutableMapOf(), { it.value }, { it.key })

    @Synchronized
    fun forget(id: String) {
        val fingerprint = legacy[id] ?: return
        persist(id, null)
        legacy.remove(id)
        owners[fingerprint]?.remove(id)
    }

    @Synchronized
    private fun resolve(pathId: String, contentId: String, expected: String?): String {
        if (expected != null) {
            if (expected == pathId && expected !in legacy) {
                persist(expected, contentId)
                legacy[expected] = contentId
                owners.getOrPut(contentId) { mutableListOf() }.add(expected)
            }
            require(expected == contentId || legacy[expected] == contentId) { "Document replaced" }
            return expected
        }
        if (legacy[pathId] == contentId) return pathId
        // Multiple old copies can have distinct notebooks. Never guess between them.
        return owners[contentId]?.singleOrNull() ?: contentId
    }

    suspend fun describe(file: File, expected: String? = null): Book {
        if (file.kind != "pdf" && file.kind != "epub") return describeFile(file)
        val length = file.length()
        val modified = file.lastModified()
        val book = describeFile(file)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        file.inputStream().use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        require(file.length() == length && file.lastModified() == modified) { "Document changed while opening" }
        val contentId = "doc-" + digest.digest().toHexString()
        return book.copy(id = resolve(book.id, contentId, expected))
    }
}
