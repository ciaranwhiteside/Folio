import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import folio.*
import java.awt.FileDialog
import java.io.File
import java.util.prefs.Preferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal object Desktop : Platform {
    private val prefs = Preferences.userRoot().node("io/folio/reader")
    private val editions = prefs.node("editions")
    private val paths = prefs.node("local")
    private val state = File(System.getProperty("user.home"), ".folio").apply { mkdirs() }

    private val notebook = NotebookStore(state).also {
        try { it.finish() } catch (_: java.io.IOException) { /* Read remaining staged keys directly. */ }
    }
    private val notebookKeys = setOf("saved", "notes", "saved-sources")

    override fun commitNotebook(snapshot: NotebookSnapshot) = notebook.commit(snapshot)

    override fun read(key: String): String? =
        if (key in notebookKeys) notebook.read(key)
        else File(state, key).takeIf { it.isFile }?.readText()

    val positions = PositionSessions(::read, ::writeState)

    override fun write(key: String, value: String) {
        if (key == "track") positions.invalidate { writeState(key, value) }
        else writeState(key, value)
    }

    private fun writeState(key: String, value: String) {
        if (key in notebookKeys) notebook.finish()
        val target = File(state, key)
        val temp = File.createTempFile("state-", ".tmp", state)
        try {
            temp.writeText(value)
            java.nio.file.Files.move(
                temp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            temp.delete()
        }
    }

    override fun positionSaver(key: String): ((String) -> Unit)? {
        val session = positions.open() ?: return null
        return { value -> session.save(key, value) }
    }

    override fun clearReadingPositions() = positions.invalidate {
        state
            .listFiles()
            ?.filter { it.isFile && it.name.startsWith("offset-") }
            ?.forEach { it.delete() }
    }

    override val updates by lazy { CatalogUpdates(this, "Check weekly when Folio opens") }
    override val archives = MutableStateFlow(emptyList<Book>())
    override val notice = MutableStateFlow<String?>(null)

    override fun dismiss() {
        notice.value = null
    }

    private val index = SearchIndex(File(state, "indexes"))

    @Composable
    override fun CollectionTools(book: Book) {
        if (book.id.startsWith("zim-")) IndexPanel(index, File(paths.get(book.id, "")), book)
    }

    @Composable
    override fun SearchCoverage(book: Book) {
        if (book.id.startsWith("zim-")) IndexPanel(index, File(paths.get(book.id, "")), book, search = true)
    }

    override fun searchUpdates(book: Book) = index.updates(book)

    override suspend fun searchSingleDocument(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ) = withContext(Dispatchers.IO) {
        findDocument(File(paths.get(book.id, "")), book, query, early, LIBRARY_LIMIT + 1)
    }

    override suspend fun fullTextPage(book: Book, query: String, offset: Int) =
        withContext(Dispatchers.IO) {
            index.search(File(paths.get(book.id, "")), book, query, TEXT_PAGE_SIZE + 1, offset)
                .map { (page, snippet) -> page.copy(matchText = snippet) }
        }

    override suspend fun searchArchive(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val file = File(paths.get(book.id, ""))
        val titles = LocalZim(file).use { it.search(query, LIBRARY_LIMIT + 1) { ensureActive() } }
        ensureActive()
        if (titles.isNotEmpty()) early(titles)
        ensureActive()
        index.search(file, book, query, LIBRARY_LIMIT + 1).map { (page, snippet) ->
            page.copy(matchText = snippet)
        }
    }

    override suspend fun searchInStages(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ): List<Page> {
        val titles =
            withContext(Dispatchers.IO) { findDocument(File(paths.get(book.id, "")), book, query, early) }
        if (!book.id.startsWith("zim-")) return titles
        if (titles.isNotEmpty()) early(titles)
        return withContext(Dispatchers.IO) {
            index.search(File(paths.get(book.id, "")), book, query)
                .map { it.first.copy(matchText = it.second) }
        }
    }

    override suspend fun remove(book: Book): Boolean {
        try {
            withContext(Dispatchers.IO) { positions.remove(book.id, state) }
        } catch (_: java.io.IOException) {
            notice.value = "Could not clear reading positions. Check disk access and retry."
            return false
        }
        index.remove(book)
        paths.remove(book.id)
        editions.remove(book.id)
        unavailable.update { it - book.id }
        archives.update { it - book }
        return true
    }

    suspend fun add(file: File, edition: String = ""): Boolean {
        try {
            val book =
                withContext(Dispatchers.IO) { describeFile(file) }.copy(editionFile = edition)
            if (edition.isEmpty()) editions.remove(book.id) else editions.put(book.id, edition)
            paths.put(book.id, file.absolutePath)
            if (edition.isNotEmpty()) {
                editions.flush()
                paths.flush()
            }
            archives.update { rows -> listOf(book) + rows.filterNot { it.id == book.id } }
            unavailable.update { it - book.id }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice.value = "Cannot open ${file.name}. Choose a single-file ZIM, PDF or EPUB."
            return false
        }
    }

    suspend fun restore() {
        withContext(Dispatchers.IO) {
            try {
                desktopReaderSession.recover()
            } catch (_: Exception) {
                notice.value = "Unable to check temporary reader files."
            }
            recoverFiles(paths.keys().toList())
            val last = updates.restore()
            if (updates.automatic.value && System.currentTimeMillis() - last >= 604800000L)
                updates.refresh()
        }
    }

    private val unavailable = MutableStateFlow(emptyList<String>())
    private val recovering = MutableStateFlow(false)

    private suspend fun recoverFiles(ids: List<String>) = withContext(Dispatchers.IO) {
        if (!recovering.compareAndSet(false, true)) return@withContext
        try {
            unavailable.value = restoreLibraryFiles(ids, { paths.get(it, null) }, { editions.get(it, "") }, archives)
        } finally {
            recovering.value = false
        }
    }

    @Composable
    override fun LibraryRecovery(scope: CoroutineScope) {
        val absent by unavailable.collectAsState()
        if (absent.isEmpty()) return
        val books by archives.collectAsState()
        val remaining = remember(absent, books) { absent - books.map { it.id }.toSet() }
        if (remaining.isEmpty()) return
        val busy by recovering.collectAsState()
        val count = remaining.size
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.large,
            modifier = androidx.compose.ui.Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            Column(androidx.compose.ui.Modifier.padding(16.dp)) {
                Text(if (count == 1) "1 collection unavailable" else "$count collections unavailable",
                    style = MaterialTheme.typography.titleMedium)
                Text("Reconnect the drive and try again. If a file moved, open it from its new location.",
                    style = MaterialTheme.typography.bodyMedium)
                Button(
                    onClick = {
                        scope.launch {
                            recoverFiles(remaining)
                            if (unavailable.value == remaining) notice.value = "Files still unavailable. Check the drive or file permissions."
                        }
                    },
                    enabled = !busy,
                ) { Text(if (busy) "Checking files…" else "Check again") }
            }
        }
    }

    @Composable
    override fun ShareCollection(book: Book) {
        val file = File(paths.get(book.id, ""))
        if (file.isFile && file.kind == "zim") ShareButton(
            book, file, library = archives.collectAsState().value,
            resolve = { File(paths.get(it.id, "")) },
            textSearch = index::nearbyTextSearch,
        )
    }

    private var narration by mutableStateOf<Narration?>(null)

    @Composable
    override fun ReaderBar(page: Page, documentText: DocumentText?) {
        DisposableEffect(page, documentText) {
            onDispose { narration = null }
        }
        narration?.let { session ->
            NarrationBar(session, { narration = null })
        }
    }

    @Composable
    override fun ReaderActions(page: Page, documentText: DocumentText?) {
        val source = documentText ?: remember(page) {
            page.body.takeIf { it.isNotBlank() }?.let { body -> DocumentText(page.title, null) { body } }
        } ?: return
        if (voiceAvailable && source.unavailable == null) {
            val current = narration
            if (current == null) {
                FilledTonalButton({ narration = Narration(source) }) { Text("Read aloud") }
            } else {
                NarrationControls(current) { narration = null }
            }
        }
        key(source) {
            val save = rememberTextSaver("reader text", "Folio-reading.txt")
            DesktopText(source, { text ->
                val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                clipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
            }, { text -> save { it.append(text) } })
        }
    }

    @Composable
    override fun rememberNotebookSaver(format: NotebookFormat): (NotebookWriter) -> Unit =
        rememberTextSaver(format.label, format.filename)

    @Composable
    override fun rememberEpubSaver(): (GuideBook) -> Unit =
        rememberFileSaver("EPUB", NotebookFormat.Epub.filename) { file, book ->
            java.nio.file.Files.newOutputStream(file.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW)
                .use { book.writeEpub(it) }
        }

    @Composable
    private fun rememberTextSaver(label: String, filename: String): (NotebookWriter) -> Unit =
        rememberFileSaver(label, filename, ::writeNewText)

    @Composable
    private fun <T> rememberFileSaver(label: String, filename: String, output: (java.io.File, T) -> Unit): (T) -> Unit {
        val scope = rememberCoroutineScope()
        return { write ->
            val dialog = FileDialog(null as java.awt.Frame?, "Save $label", FileDialog.SAVE)
            val file =
                try {
                    dialog.file = filename
                    dialog.isVisible = true
                    dialog.files.firstOrNull()
                } finally {
                    dialog.dispose()
                }
            if (file != null)
                scope.launch(Dispatchers.IO) {
                    notice.value =
                        try {
                            output(file, write)
                            "$label saved"
                        } catch (_: java.nio.file.FileAlreadyExistsException) {
                            "Choose a new filename to keep the existing file."
                        } catch (_: Exception) {
                            "Could not save $label. Check available space and try again."
                        }
                }
        }
    }

    @Composable
    override fun NotebookTools(
        saved: List<Page>,
        notes: List<Page>,
        sources: Map<String, String>,
        merge: NotebookMerge,
    ) {
        DesktopNotebook(saved, notes, sources, merge)
    }

    override suspend fun storage() =
        withContext(Dispatchers.IO) {
            val dir = File(state, "downloads")
            val copies =
                archives.value
                    .mapNotNull { book ->
                        val f = File(paths.get(book.id, ""))
                        if (f.parentFile == dir) book.id to f.length() else null
                    }
                    .toMap()
            StorageSnapshot(
                state.usableSpace,
                copies,
                dir.listFiles().orEmpty().filter { it.extension == "part" }.sumOf { it.length() },
            ).withIndexSizes(File(state, "indexes"), archives.value) { book ->
                if (book.id.startsWith("zim-")) index.db(book) else null
            }
        }

    override suspend fun removeSearchIndex(book: Book) = withContext(Dispatchers.IO) {
        index.remove(book)?.join() ?: return@withContext false
        indexFootprint(index.db(book)) == 0L
    }

    override val supportsDownloads = true
    override val transfers = DesktopTransfers(File(state, "downloads"))

    override suspend fun random(book: Book) =
        withContext(Dispatchers.IO) {
            val file = File(paths.get(book.id, ""))
            runCatching {
                    when (file.kind) {
                        "pdf" ->
                            org.apache.pdfbox.Loader.loadPDF(file).use {
                                val n = (1..it.numberOfPages).random()
                                Page(book.id, "$n", "Page $n")
                            }
                        "epub" ->
                            io.folio.reader.EpubSource.open(file).use {
                                val (p, title) = it.chapters.random()
                                Page(book.id, p, title)
                            }
                        else -> LocalZim(file).use { it.random() }
                    }
                }
                .getOrNull()
        }

    override val offlineCatalog: OfflineCatalog by lazy {
        CatalogFile(File(state, "catalog-v1.json"))
    }

    private fun snapshotKey(topic: String, language: String) =
        "browse-" + java.util.UUID.nameUUIDFromBytes("$topic:$language".encodeToByteArray())

    override suspend fun browseSnapshot(topic: String, language: String) =
        withContext(Dispatchers.IO) {
            runCatching { snapshotListings(read(snapshotKey(topic, language)).orEmpty()) }
                .getOrDefault(emptyList())
        }

    override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) {
        withContext(Dispatchers.IO) {
            try {
                write(snapshotKey(topic, language), snapshotJson(items))
            } catch (_: java.io.IOException) {
                notice.value = "Unable to save this catalog for offline use."
            }
        }
    }

    override suspend fun catalog(query: String, language: String, start: Int) =
        withContext(Dispatchers.IO) {
            val url =
                "https://library.kiwix.org/catalog/v2/entries?count=30&start=$start" +
                    (if (language.isBlank()) ""
                    else "&lang=" + java.net.URLEncoder.encode(language, "UTF-8")) +
                    (if (query.isBlank()) ""
                    else "&q=" + java.net.URLEncoder.encode(query, "UTF-8"))
            io.folio.reader.https(url).inputStream.buffered().use { parseCatalog(it) }
        }

    override suspend fun nearbyTitles(book: Book, query: String) =
        withContext(Dispatchers.IO) {
            if (!book.id.startsWith("zim-")) return@withContext emptyList()
            LocalZim(File(paths.get(book.id, ""))).use { it.nearbyTitles(book.id, query) }
        }

    override suspend fun search(book: Book, query: String) =
        withContext(Dispatchers.IO) {
            runCatching { findDocument(File(paths.get(book.id, "")), book, query) }
                .getOrDefault(emptyList())
        }

    @Composable
    override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
        key(page.book, page.path) {
            DocumentView(File(paths.get(page.book, "")), page, zoom, navigate)
        }
    }
}

fun main(args: Array<String>) {
    if (args.contentEquals(arrayOf("--verify-runtime"))) {
        verifyRuntime()
        return
    }
    launchFolio()
}

internal fun pdfOrArticleCommand(event: KeyEvent): String? =
    when {
        event.type != KeyEventType.KeyDown -> null
        event.key == Key.F3 -> if (event.isShiftPressed) "previous" else "next"
        (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.F -> "find"
        else -> null
    }

private fun launchFolio() = application {
    val articleKeys = remember { MutableSharedFlow<String>(extraBufferCapacity = 4) }
    val keys = remember { MutableSharedFlow<WorkspaceCommand>(extraBufferCapacity = 8) }
    Window(
        onPreviewKeyEvent = { event ->
            val cmd =
                if (event.type != KeyEventType.KeyDown) null
                else if (event.isCtrlPressed || event.isMetaPressed)
                    when (event.key) {
                        Key.K -> WorkspaceCommand.Search
                        Key.O -> WorkspaceCommand.Open
                        Key.T -> WorkspaceCommand.NewTab
                        Key.D -> WorkspaceCommand.Save
                        Key.Comma -> WorkspaceCommand.Preferences
                        Key.Tab -> WorkspaceCommand.Tabs
                        else -> null
                    }
                else if (event.isAltPressed && event.key == Key.DirectionLeft) WorkspaceCommand.Back
                else if (event.key == Key.F11) WorkspaceCommand.Focus else null
            val article = pdfOrArticleCommand(event)
            if (article != null && articleKeys.subscriptionCount.value > 0)
                articleKeys.tryEmit(article)
            else cmd != null && keys.tryEmit(cmd)
        },
        onCloseRequest = ::exitApplication,
        title = "Folio",
        state = rememberWindowState(width = 1120.dp, height = 850.dp),
    ) {
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { Desktop.restore() }
        CompositionLocalProvider(LocalArticleKeys provides articleKeys) {
            Folio(
                Desktop,
                commands = keys,
                notices = desktopNotices,
                pick = {
                    val dialog = FileDialog(window, "Open ZIM, PDF or EPUB", FileDialog.LOAD)
                    dialog.isMultipleMode = true
                    dialog.isVisible = true
                    val files = dialog.files
                    scope.launch { files.forEach { Desktop.add(it) } }
                    dialog.dispose()
                },
            )
        }
    }
}
