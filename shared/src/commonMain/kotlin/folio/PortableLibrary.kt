package folio

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The host owns file access. Each preferences mutation must be atomic. */
interface ReaderStore {
    fun value(key: String): String?
    fun persist(entries: Map<String, String>): Boolean
    fun clearOffsets(): Boolean
    fun discard(identifier: String): Boolean
    fun choosePdf()
}

class PortableLibrary(val store: ReaderStore) : Platform {
    override val archives = MutableStateFlow(emptyList<Book>())
    override val notice = MutableStateFlow<String?>(null)
    override fun dismiss() { notice.value = null }
    override fun read(key: String) = store.value(key)
    override fun write(key: String, value: String) {
        if (!store.persist(mapOf(key to value))) notice.value = "Couldn’t save changes."
    }
    override suspend fun savePreference(key: String, value: String) {
        check(store.persist(mapOf(key to value)))
    }
    override fun commitNotebook(snapshot: NotebookSnapshot) {
        check(store.persist(snapshot.entries))
    }
    override fun clearReadingPositions() {
        if (!store.clearOffsets()) notice.value = "Couldn’t clear reading positions."
    }
    override val openFileLabel get() = "Import PDF text"
    override fun removalDescription(book: Book) = "Remove the imported text from Folio? The original PDF stays in Files."
    override suspend fun remove(book: Book): Boolean {
        if (archives.value.none { it.id == book.id } || !store.discard(book.id)) {
            notice.value = "Couldn’t remove this document."
            return false
        }
        archives.update { books -> books.filterNot { it.id == book.id } }
        return true
    }

    // Keep the PDF page numbers even when some pages contain only images.
    fun register(identifier: String, title: String, pages: List<String>): Boolean {
        if (!identifier.matches(Regex("doc-[a-f0-9]{64}")) || pages.size !in 1..500 ||
            pages.all { it.isBlank() } || pages.any { it.length > 65536 } ||
            pages.sumOf { it.length.toLong() } > 2_000_000) return false
        val name = title.trim().take(200).ifEmpty { "PDF" }
        val book = Book(identifier, name, "PDF · ${pages.size} pages · Text only",
            pages.mapIndexed { index, text ->
                Page(identifier, (index + 1).toString(), "Page ${index + 1}",
                    text.trim().ifEmpty { "This page has no extractable text." })
            })
        archives.update { books -> listOf(book) + books.filterNot { it.id == identifier } }
        return true
    }

    fun resolve(page: Page): Page? = archives.value.firstOrNull { it.id == page.book }
        ?.pages?.firstOrNull { it.path == page.path }
    override suspend fun excerpt(page: Page) = (resolve(page) ?: page).body.take(480)
    override suspend fun search(book: Book, query: String) = book.pages.filter {
        it.body.contains(query, true) || it.title.contains(query, true)
    }
    override suspend fun catalog(query: String, language: String, start: Int) = emptyList<Listing>()

    @Composable
    override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
        val restored = resolve(page)
        if (restored != null) Reader(restored, zoom, this, navigate)
        else Text("Import the original PDF again to open this page.")
    }
}
