import folio.Book
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

// Run on IO. Publish early results without rebuilding a huge library after every file.
internal suspend fun restoreLibraryFiles(
    ids: List<String>,
    path: (String) -> String?,
    edition: (String) -> String,
    archives: MutableStateFlow<List<Book>>,
    identify: suspend (File, String) -> Book = { file, _ -> describeFile(file) },
): List<String> {
    val missing = mutableListOf<String>()
    val pending = mutableListOf<Pair<String, Book>>()
    var batch = 1
    var lastPublished = System.nanoTime()
    suspend fun publish() {
        currentCoroutineContext().ensureActive()
        if (pending.isEmpty()) return
        archives.update { existing ->
            val found = pending.mapNotNull { (source, book) ->
                book.takeIf { path(it.id) == source }
            }
            (existing + found).distinctBy { it.id }
        }
        pending.clear()
        lastPublished = System.nanoTime()
        batch = (batch * 2).coerceIn(32, 2048)
    }
    for (id in ids) {
        currentCoroutineContext().ensureActive()
        val source = path(id) ?: continue
        val book = try {
            identify(File(source), id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (book == null || book.id != id) {
            missing.add(id)
        } else {
            pending.add(source to book.copy(editionFile = edition(id)))
        }
        // A slow document or disconnected drive must not hide earlier verified rows.
        if (pending.size >= batch || (pending.isNotEmpty() &&
                System.nanoTime() - lastPublished >= 150_000_000L)) publish()
    }
    publish()
    val visible = archives.value.mapTo(hashSetOf()) { it.id }
    return missing.filter { it !in visible && path(it) != null }
}
