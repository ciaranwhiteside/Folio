package io.folio.reader

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.core.content.edit
import androidx.core.net.toUri
import folio.*
import java.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.kiwix.libkiwix.JNIKiwix
import org.kiwix.libzim.*

class WorkspaceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val library = (application as FolioApp).store
        val id = intent.getStringExtra("book")
        val destination =
            Destination(
                showTabs = intent.getBooleanExtra("tabs", false),
                tab = intent.getIntExtra("tab", 0),
                search = intent.getBooleanExtra("search", false),
                preferences = intent.getBooleanExtra("preferences", false),
                page = intent.getStringExtra("page")?.decode(guides)?.firstOrNull(),
                book =
                    id?.let { key ->
                        guides.find { it.id == key }
                            ?: Book(
                                key,
                                intent.getStringExtra("title").orEmpty(),
                                intent.getStringExtra("info").orEmpty(),
                            )
                    },
            )
        setContent {
            CompositionLocalProvider(
                LocalDisplay provides FontFamily(Font(R.font.display)),
                LocalInterface provides
                    FontFamily(Font(R.font.dm_regular), Font(R.font.dm_bold, FontWeight.SemiBold)),
                LocalCover provides
                    { theme, modifier, wide ->
                        val id =
                            when (theme) {
                                "wikipedia" ->
                                    if (wide) R.drawable.topic_wikipedia_wide
                                    else R.drawable.topic_wikipedia
                                "gutenberg" ->
                                    if (wide) R.drawable.topic_gutenberg_wide
                                    else R.drawable.topic_gutenberg
                                "ted" ->
                                    if (wide) R.drawable.topic_ted_wide else R.drawable.topic_ted
                                "wiktionary" ->
                                    if (wide) R.drawable.topic_wiktionary_wide
                                    else R.drawable.topic_wiktionary
                                "wikivoyage" ->
                                    if (wide) R.drawable.topic_wikivoyage_wide
                                    else R.drawable.topic_wikivoyage
                                "library" ->
                                    if (wide) R.drawable.topic_library_wide
                                    else R.drawable.topic_library
                                "earth" -> if (wide) R.drawable.atlas else R.drawable.cover_earth
                                "sea" ->
                                    if (wide) R.drawable.cover_sea_wide else R.drawable.cover_sea
                                "past" ->
                                    if (wide) R.drawable.cover_past_wide else R.drawable.cover_past
                                else ->
                                    if (wide) R.drawable.cover_sky_wide else R.drawable.cover_sky
                            }
                        Image(
                            painterResource(id),
                            null,
                            modifier,
                            contentScale =
                                if (theme in listOf("earth", "past", "sea", "sky"))
                                    ContentScale.FillBounds
                                else ContentScale.Crop,
                            alignment = androidx.compose.ui.Alignment.CenterEnd,
                        )
                    },
            ) {
                Folio(
                    library,
                    initial = destination,
                    home = ::finish,
                    notices =
                        remember {
                            mapOf(
                                    "Library versions" to "runtime",
                                    "Kiwix · GPL v3" to "GPL-3.0",
                                    "AndroidX & Kotlin · Apache 2.0" to "Apache-2.0",
                                    "jsoup · MIT" to "jsoup",
                                    "ZXing · Apache 2.0" to "Apache-2.0",
                                    "XZ for Java · 0BSD" to "xz",
                                    "Zstandard JNI · BSD" to "zstd-jni",
                                    "Fraunces · OFL" to "fraunces",
                                    "DM Sans · OFL" to "dmsans",
                                )
                                .mapValues { (_, name) ->
                                    suspend {
                                        withContext(Dispatchers.IO) {
                                            assets.open("notices/$name.txt").bufferedReader().use {
                                                it.readText()
                                            }
                                        }
                                    }
                                }
                        },
                ) { enabled, back ->
                    BackHandler(enabled, back)
                }
            }
        }
    }
}

class FolioApp : Application(), androidx.work.Configuration.Provider {
    override val workManagerConfiguration by lazy { androidx.work.Configuration.Builder().build() }
    val store by lazy { Library(this) }
}

class Library(private val app: Application, private val directory: String = "archives") : Platform {
    override val supportsDownloads = true
    override val supportsPdfSearch = android.os.Build.VERSION.SDK_INT >= 35
    private val prefs = app.getSharedPreferences("folio", 0)

    override fun commitNotebook(snapshot: NotebookSnapshot) = commitStrings(snapshot.entries)

    override suspend fun savePreference(key: String, value: String) = withContext(Dispatchers.IO) {
        commitStrings(mapOf(key to value))
    }

    @Synchronized
    private fun commitStrings(entries: Map<String, String>) {
        val before = entries.keys.associateWith { prefs.getString(it, null) }
        val editor = prefs.edit()
        entries.forEach { (key, text) -> editor.putString(key, text) }
        if (!editor.commit()) {
            // A failed commit can still change the in-memory preferences.
            prefs.edit { before.forEach { (key, text) -> putString(key, text) } }
            error("Could not save changes")
        }
    }

    override fun read(key: String): String? = prefs.getString(key, null)

    @Synchronized
    override fun write(key: String, value: String) {
        if (key == "track") ReadingPositions.setTracking(prefs, value)
        else prefs.edit { putString(key, value) }
    }

    override fun positionSaver(key: String) =
        ReadingPositions(prefs, app.getSharedPreferences("positions", 0)).guideSaver(key)

    override fun clearReadingPositions() {
        ReadingPositions(prefs, app.getSharedPreferences("positions", 0)).clear()
    }

    internal val editionChecks by lazy {
        CatalogUpdates(this, "Weekly on unmetered networks") { scheduleEditions(app, it) }
    }
    override val updates: UpdateChecks
        get() = editionChecks

    override val archives = MutableStateFlow(emptyList<Book>())

    override val notice = MutableStateFlow<String?>(null)

    override fun dismiss() {
        notice.value = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val files = File(app.filesDir, directory).apply { mkdirs() }
    internal val linked = LinkedArchives(app)

    fun linkBatch(uris: List<Uri>) {
        scope.launch {
            ready.await()
            val added = linkedMapOf<String, Book>()
            var failed = 0
            val inputs = uris.distinct()
            for (uri in inputs) {
                ensureActive()
                try {
                    val name =
                        app.contentResolver
                            .query(
                                uri,
                                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                                null,
                                null,
                                null,
                            )
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                            ?: uri.lastPathSegment.orEmpty()
                    val format =
                        when (app.contentResolver.getType(uri)) {
                            "application/pdf" -> "pdf"
                            "application/epub+zip" -> "epub"
                            else -> name.substringAfterLast('.', "").lowercase()
                        }
                    val book =
                        if (format == "pdf" || format == "epub")
                            linked.addDocument(uri, name, format)
                        else linked.add(uri)
                    opened.remove(book.id)
                    added[book.id] = book
                } catch (e: Exception) {
                    failed++
                }
            }
            prepared.clear()
            archives.update { added.values.toList() + it.filterNot { b -> b.id in added } }
            notice.value =
                "Added ${added.size} collections" +
                    if (failed == 0) "" else " · $failed could not be opened"
        }
    }

    fun link(uri: Uri, name: String? = null, format: String? = null) {
        scope.launch {
            ready.await()
            try {
                val book = if (format != null) {
                    val feedback = launch {
                        delay(700)
                        notice.value = "Checking ${name.orEmpty().ifBlank { "document" }}…"
                    }
                    try {
                        linked.addDocument(uri, name.orEmpty(), format)
                    } finally {
                        feedback.cancelAndJoin()
                    }
                } else linked.add(uri)
                opened.remove(book.id)
                prepared.clear()
                archives.update { listOf(book) + it.filterNot { b -> b.id == book.id } }
                notice.value = "Linked ${book.title}"
            } catch (_: DocumentMismatch) {
                notice.value = "This file has changed. Save it under a new name to link it separately."
            } catch (e: Exception) {
                notice.value = "Could not link this file. Try copying it into Folio."
            }
        }
    }

    private val opened = object : android.util.LruCache<String, Archive>(5) {}
    private val native by lazy { JNIKiwix(app) }
    private val metadata =
        app.getSharedPreferences(if (directory == "archives") "metadata" else directory, 0)

    private fun cache(book: Book, editor: android.content.SharedPreferences.Editor) {
        val f = file(book.id)
        editor.run {
            putString(
                book.id,
                JSONObject()
                    .put("title", book.title)
                    .put("info", book.info)
                    .put("editionFile", book.editionFile)
                    .put("archiveId", book.archiveId)
                    .put("modified", f.lastModified())
                    .put("size", f.length())
                    .toString(),
            )
        }
    }

    private fun cached(f: File): Book? =
        runCatching {
                val id = f.nameWithoutExtension
                val raw = metadata.getString(id, null) ?: return null
                val entry = JSONObject(raw)
                if (
                    entry.getLong("modified") != f.lastModified() ||
                        entry.getLong("size") != f.length()
                )
                    return null
                Book(
                    id,
                    entry.getString("title"),
                    entry.getString("info"),
                    editionFile = entry.optString("editionFile", ""),
                    archiveId = entry.optString("archiveId", ""),
                )
            }
            .getOrNull()

    internal val ready =
        scope.async {
            scope.launch { readerCache.recover(app.cacheDir) }
            val all =
                files
                    .listFiles()
                    .orEmpty()
                    .filter { it.extension == "zim" }
                    .map { it to it.lastModified() }
                    .sortedByDescending { it.second }
                    .map { it.first }
            val changes = metadata.edit()
            val books =
                all.mapNotNull { f ->
                    cached(f) ?: runCatching { describe(f).also { cache(it, changes) } }.getOrNull()
                }
            changes.apply()
            archives.value = linked.books() + books
            scope.launch { editionChecks.restore() }
            if (books.size != all.size)
                notice.value = "Some collections could not be opened. Check the archive files."
        }

    @Composable
    override fun ReaderActions(page: Page, documentText: DocumentText?) {
        if (documentText != null) {
            val label = documentText.label
            androidx.compose.material3.Text(label, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
            documentText.unavailable?.let {
                androidx.compose.material3.Text(it)
                return
            }
            val title = documentShareTitle(page.notebookTitle(), label)
            key(documentText) { ListenTools(page.copy(title = title), documentText.load) }
            return
        }
        ListenTools(page) {
            if (page.body.isNotBlank()) page.body
            else
                withContext(Dispatchers.IO) {
                    val a = source(page.book)
                    val path = a.canonical(page.path)
                    val (mime, data) = a.resource(path)
                    require(mime.contains("html"))
                    resolvedBlocks(path, data, page.anchor) { dest ->
                            val canonical = a.canonical(dest)
                            canonical to a.resource(canonical).second
                        }
                        .joinToString("\n") { it.text }
                }
        }
    }

    @Composable
    override fun rememberNotebookSaver(format: NotebookFormat): (NotebookWriter) -> Unit =
        rememberFileSaver(format) { stream, write -> stream.bufferedWriter().use { write(it) } }

    @Composable
    override fun rememberEpubSaver(): (GuideBook) -> Unit =
        rememberFileSaver(NotebookFormat.Epub) { stream, book -> book.writeEpub(stream) }

    @Composable
    private fun <T : Any> rememberFileSaver(format: NotebookFormat, output: (java.io.OutputStream, T) -> Unit): (T) -> Unit {
        var pending by remember { mutableStateOf<T?>(null) }
        val picker =
            rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument(
                    format.mime
                )
            ) { uri ->
                val write = pending
                pending = null
                if (uri != null) {
                    if (write == null) notice.value = "Selection expired. Please export again."
                    else
                        scope.launch {
                            notice.value =
                                try {
                                    requireNotNull(app.contentResolver.openOutputStream(uri, "wt"))
                                        .use { output(it, write) }
                                    "${format.label} saved"
                                } catch (_: Exception) {
                                    "Could not save ${format.label}. Check available space and try again."
                                }
                        }
                }
            }
        return { write ->
            pending = write
            picker.launch(format.filename)
        }
    }

    @Composable
    override fun NotebookTools(
        saved: List<Page>,
        notes: List<Page>,
        sources: Map<String, String>,
        merge: NotebookMerge,
    ) =
        NotebookFiles(
            {
                NotebookExchange(
                    archives.value.associate { book ->
                        book.id to
                            when {
                                book.archiveId.isNotEmpty() -> book.archiveId
                                book.id.startsWith("link-zim-") -> book.id.removePrefix("link-")
                                book.id.startsWith("link-doc-") -> book.id
                                else ->
                                    runCatching { LocalZim(file(book.id)).use { it.id } }
                                        .getOrDefault(book.id)
                            }
                    }
                )
            },
            saved,
            notes,
            sources,
            merge,
        )

    @Composable
    override fun ShareCollection(book: Book) {
        if (
            book.id.startsWith("link-") ||
                book.pages.isNotEmpty() ||
                archives.collectAsState().value.none { it.id == book.id } ||
                !file(book.id).isFile
        )
            return
        val context = androidx.compose.ui.platform.LocalContext.current
        var result by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
        val request =
            rememberLauncherForActivityResult(RequestPermission()) {
                result?.invoke(it)
                result = null
            }
        ShareButton(
            book,
            file(book.id),
            library = archives.collectAsState().value,
            resolve = { file(it.id) },
            textSearch = ::nearbyTextSearch,
            permission = { answer ->
                if (android.os.Build.VERSION.SDK_INT >= 37) {
                    result = answer
                    request.launch("android.permission.ACCESS_LOCAL_NETWORK")
                } else answer(true)
            },
        ) {
            androidx.compose.material3.TextButton({
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)
                    )
                }
            }) {
                androidx.compose.material3.Text("Wi-Fi and hotspot settings")
            }
        }
    }

    @Composable override fun VoiceSearch(result: (String) -> Unit) = VoiceButton(result)

    override val transfers by lazy { TransferQueue(app, this) }

    override suspend fun storage(): StorageSnapshot =
        withContext(Dispatchers.IO) {
            ready.await()
            fun File.bytesByExtension(extension: String) =
                listFiles()
                    .orEmpty()
                    .filter { it.extension == extension && it.isFile }
                    .associate { it.nameWithoutExtension to it.length() }
            val copies = files.bytesByExtension("zim")
            val pending = File(app.filesDir, "transfers").bytesByExtension("part").values.sum()
            articleIndex.snapshot(StorageSnapshot(transfers.available(), copies, pending), archives.value)
        }

    override suspend fun removeSearchIndex(book: Book) = withContext(Dispatchers.IO) {
        articleIndex.remove(book).join()
        indexFootprint(articleIndex.file(book)) == 0L
    }

    private fun file(id: String) = File(files, "$id.zim")

    internal fun describe(f: File): Book {
        native
        val a = Archive(f.path)
        try {
            val archiveId = runCatching { LocalZim(f).use { it.id } }.getOrDefault("")
            check(a.hasMainEntry()) { "Missing main page" }
            val title = runCatching { a.getMetadata("Title") }.getOrDefault("ZIM archive")
            if (
                runCatching {
                        a.getMetadata("Name").startsWith("maps_") &&
                            LocalZim(f).use { it.mapRegion(it.canonical("")) != null }
                    }
                    .getOrDefault(false)
            )
                return Book(
                    f.nameWithoutExtension,
                    title,
                    "Offline map · ${f.length().sizeLabel()}",
                    archiveId = archiveId,
                )
            return Book(
                f.nameWithoutExtension,
                title,
                "${java.text.NumberFormat.getIntegerInstance().format(a.articleCount)} ${if(a.articleCount==1) "article" else "articles"} · ${f.length().sizeLabel()}",
                archiveId = archiveId,
            )
        } finally {
            a.dispose()
        }
    }

    fun archive(id: String): Archive =
        synchronized(opened) {
            native
            opened[id] ?: Archive(file(id).path).also { opened.put(id, it) }
        }

    override fun removalDescription(book: Book) =
        if (book.id.startsWith("link-")) "Unlink this collection. The original file stays in place."
        else
            "Delete Folio’s local copy of this collection to free space. Any original file outside Folio stays in place."

    override suspend fun remove(book: Book) = withContext(Dispatchers.IO) { removeStored(book) }

    @Synchronized
    private fun removeStored(book: Book): Boolean {
        if (book.id.startsWith("link-")) {
            if (!linked.remove(book.id)) {
                notice.value = "Could not save the change. Check available storage and try again."
                return false
            }
        } else if (!file(book.id).delete()) {
            notice.value = "Could not remove archive"
            return false
        }
        if (articleIndex.exists(book) || articleIndex.states.value.containsKey(book.id)) articleIndex.remove(book)
        metadata.edit { remove(book.id) }
        opened.remove(book.id)
        prepared.clear()
        archives.update { it.filterNot { b -> b.id == book.id } }
        ReadingPositions(prefs, app.getSharedPreferences("positions", 0)).removeArchive(book.id)
        return true
    }

    @Synchronized
    internal fun install(part: File, book: Book) {
        val dest = file(book.id)
        if (dest.exists()) {
            if (book.editionFile.isNotEmpty()) {
                metadata.edit { cache(book, this) }
                archives.update { rows -> rows.map { if (it.id == book.id) book else it } }
            }
            notice.value = "Already in your library"
            return
        }
        check(part.renameTo(dest)) { "Could not publish" }
        metadata.edit { cache(book, this) }
        archives.update { listOf(book) + it }
        notice.value = "Added ${book.title}"
    }

    override suspend fun random(book: Book): Page? =
        withContext(Dispatchers.IO) {
            if (book.id.startsWith("link-doc-")) return@withContext null
            if (book.id.startsWith("link-"))
                return@withContext runCatching {
                        linked.open(book.id).use { it.random()?.copy(book = book.id) }
                    }
                    .getOrNull()
            runCatching {
                    val entry = archive(book.id).randomEntry
                    Page(book.id, entry.path, entry.title)
                }
                .getOrNull()
        }

    private val prepared = ArticleCache()

    private fun source(id: String): ArticleSource =
        if (id.startsWith("link-doc-")) linked.document(id)
        else if (id.startsWith("link-")) DocumentSource { linked.open(id) }
        else NativeSource(archive(id)) { LocalZim(file(id)) }

    override suspend fun cover(page: Page): androidx.compose.ui.graphics.ImageBitmap? {
        if (page.body.isNotEmpty() || page.book.startsWith("link-doc-")) return null
        return withContext(Dispatchers.IO) {
            try {
                val a = source(page.book)
                val path = a.canonical(page.path)
                ensureActive()
                val first =
                    prepared.get(a, page.book, path).photos.firstOrNull() ?: return@withContext null
                ensureActive()
                decodePhoto(a, first, true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    override suspend fun excerpt(page: Page): String {
        if (page.book.startsWith("link-doc-")) return page.matchText
        if (page.body.isNotEmpty()) return super.excerpt(page)
        return withContext(Dispatchers.IO) {
            try {
                val a = source(page.book)
                val path = a.canonical(page.path)
                ensureActive()
                prepared.preview(a, page.book, path)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
        }
    }

    // Xapian index handles must not serve simultaneous searches. Bound lock state
    // independently of shelf size and allow cancellation before entering JNI.
    internal val articleIndex = ArticleIndex(File(app.noBackupFilesDir, "$directory-indexes")) { book ->
        if (book.id.startsWith("link-")) linked.open(book.id) else LocalZim(file(book.id))
    }

    override fun searchUpdates(book: Book) = articleIndex.updates(book)

    @Composable
    override fun CollectionTools(book: Book) {
        var revision by remember(book.id) { mutableIntStateOf(0) }
        if (book.id.startsWith("link-")) ReconnectFile(book.id, linked) {
            opened.remove(book.id)
            prepared.clear()
            revision++
            notice.value = "Reconnected ${book.title}"
        }
        if (book.pages.isEmpty() && !book.id.startsWith("link-doc-")) key(revision) { SearchCoverage(book) }
    }

    @Composable
    override fun SearchCoverage(book: Book) {
        ArticleIndexPanel(articleIndex, book) {
            native
            fun checkIndex(handle: Archive) = try {
                handle.hasFulltextIndex()
            } finally {
                handle.dispose()
            }
            if (book.id.startsWith("link-")) linked.open(book.id).use { checkIndex(Archive(it.descriptor)) }
            else checkIndex(Archive(file(book.id).path))
        }
    }

    private val indexLocks = Array(64) { Mutex() }
    private val documentGate = Mutex()
    private val searchIO = Dispatchers.IO.limitedParallelism(3)

    override suspend fun nearbyTitles(book: Book, query: String) =
        withContext(searchIO) {
            if (book.id.startsWith("link-doc-")) return@withContext emptyList()
            val zim =
                if (book.id.startsWith("link-")) linked.open(book.id) else LocalZim(file(book.id))
            zim.use { it.nearbyTitles(book.id, query) }
        }

    override suspend fun search(book: Book, query: String) = lookup(book, query, null)

    override suspend fun searchInStages(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ) = lookup(book, query, early)

    // LocalShare invokes this on a transfer thread. Bind the lookup to the selected
    // file and collection, never to an archive identifier supplied by a browser.
    internal fun nearbyTextSearch(book: Book, source: File): SharedTextSearch = { term, offset ->
        native
        val handle = Archive(source.path)
        try {
            when {
                handle.hasFulltextIndex() ->
                    fullText(handle, book.id, term, true, kotlin.coroutines.EmptyCoroutineContext, offset)
                articleIndex.exists(book) -> articleIndex.search(book, term, TEXT_PAGE_SIZE + 1, offset)
                else -> null
            }
        } finally {
            handle.dispose()
        }
    }

    override suspend fun fullTextPage(book: Book, query: String, offset: Int): List<Page> {
        require(offset >= 0)
        return lookup(book, query, null, textOffset = offset)
    }

    override suspend fun searchArchive(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ) = lookup(book, query, early, expanded = true)

    override suspend fun searchSingleDocument(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ) = lookup(book, query, early, folio.LIBRARY_LIMIT + 1)

    private suspend fun lookup(
        book: Book,
        query: String,
        early: (suspend (List<Page>) -> Unit)?,
        documentLimit: Int = folio.DOCUMENT_PREVIEW,
        expanded: Boolean = false,
        textOffset: Int? = null,
    ): List<Page> =
        withContext(searchIO) {
            if (book.id.startsWith("link-doc-")) {
                return@withContext documentGate.withLock {
                    searchLinkedDocument(app.cacheDir, linked.document(book.id), book, query, early, documentLimit)
                }
            }
            indexLocks[book.id.hashCode() and 63].withLock {
                ensureActive()
                var temporary: Archive? = null
                fun page(handle: Archive, offset: Int, context: kotlin.coroutines.CoroutineContext): List<Page> =
                    when {
                        handle.hasFulltextIndex() -> fullText(handle, book.id, query, true, context, offset)
                        articleIndex.exists(book) -> articleIndex.search(book, query, TEXT_PAGE_SIZE + 1, offset)
                        else -> emptyList()
                    }
                try {
                    if (book.id.startsWith("link-")) {
                        return@withLock linked.open(book.id).use { zim ->
                            if (textOffset != null) {
                                native
                                val handle = Archive(zim.descriptor)
                                try {
                                    return@withLock page(handle, textOffset, currentCoroutineContext())
                                } finally {
                                    handle.dispose()
                                }
                            }
                            val prefixes = zim.search(query, if (expanded) folio.LIBRARY_LIMIT + 1 else 30) { ensureActive() }.distinctBy { it.path }.map { it.copy(book = book.id) }
                            if (expanded && early != null) {
                                if (prefixes.isNotEmpty()) early(prefixes)
                                ensureActive()
                                native
                                val handle = Archive(zim.descriptor)
                                try {
                                    return@withLock indexedSearch(handle, book, query, true, early)
                                } finally {
                                    handle.dispose()
                                }
                            }
                            val paths = prefixes.mapTo(hashSetOf()) { it.path }
                            if (early != null && prefixes.isNotEmpty()) early(prefixes)
                            ensureActive()
                            val extra =
                                try {
                                    native
                                    val handle = Archive(zim.descriptor)
                                    try {
                                        indexedSearch(handle, book, query, expanded, early?.let { publish ->
                                            { hits ->
                                                val fresh = hits.filter { it.path !in paths || it.matchText.isNotBlank() }
                                                if (fresh.isNotEmpty()) publish(fresh)
                                            }
                                        })
                                    } finally {
                                        handle.dispose()
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (early != null) throw e
                                    emptyList()
                                }
                            if (early == null) folio.mergeArchiveHits(prefixes, extra)
                            else extra.filter { it.path !in paths || it.matchText.isNotBlank() }
                        }
                    }
                    val a =
                        if (archives.value.size <= opened.maxSize()) archive(book.id)
                        else {
                            native
                            Archive(file(book.id).path).also { temporary = it }
                        }
                    if (textOffset != null) page(a, textOffset, currentCoroutineContext())
                    else indexedSearch(a, book, query, expanded, early)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (early != null || textOffset != null) throw e
                    emptyList()
                } finally {
                    temporary?.dispose()
                }
            }
        }

    private suspend fun indexedSearch(
        a: Archive,
        book: Book,
        query: String,
        expanded: Boolean,
        early: (suspend (List<Page>) -> Unit)?,
    ): List<Page> {
        val context = currentCoroutineContext()
        // A redirect suggested by the title index can outrank the article itself.
        val exact =
            runCatching {
                    if (a.hasEntryByTitle(query)) {
                        val entry = a.getEntryByTitle(query)
                        Page(book.id, entry.path, entry.title)
                    } else null
                }
                .getOrNull()
        var embedded = false
        return archiveResults(
            exact,
            early,
            expand = expanded,
            suggestions = {
                val finder = SuggestionSearcher(a)
                try {
                    val results = finder.suggest(query)
                    try {
                        val it = results.getResults(0, if (expanded) folio.LIBRARY_LIMIT + 1 else 30)
                        try {
                            buildList {
                                while (it.hasNext()) {
                                    context.ensureActive()
                                    val hit = it.next()
                                    add(Page(book.id, hit.path, hit.title))
                                }
                            }
                        } finally {
                            it.dispose()
                        }
                    } finally {
                        results.dispose()
                    }
                } finally {
                    finder.dispose()
                }
            },
            hasBody = {
                embedded = a.hasFulltextIndex()
                embedded || articleIndex.exists(book)
            },
            body = {
                if (embedded) fullText(a, book.id, query, expanded, context)
                else articleIndex.search(book, query, if (expanded) LIBRARY_LIMIT + 1 else 20)
            },
        )
    }

    private fun fullText(a: Archive, id: String, text: String, expanded: Boolean, context: kotlin.coroutines.CoroutineContext, offset: Int? = null): List<Page> {
        val finder = Searcher(a)
        val query = Query(text)
        try {
            val results = finder.search(query)
            try {
                val hits = results.getResults(offset ?: 0, if (offset != null) TEXT_PAGE_SIZE + 1 else if (expanded) folio.LIBRARY_LIMIT + 1 else 20)
                try {
                    return buildList {
                        while (hits.hasNext()) {
                            context.ensureActive()
                            val snippet =
                                runCatching {
                                        org.jsoup.Jsoup.parse(hits.snippet.take(1200)).text()
                                    }
                                    .getOrDefault("")
                            val hit = hits.next()
                            add(Page(id, hit.path, hit.title, matchText = snippet))
                        }
                    }
                } finally {
                    hits.dispose()
                }
            } finally {
                results.dispose()
            }
        } finally {
            query.dispose()
            finder.dispose()
        }
    }

    // Only chosen browse topics are cached, never typed search terms.
    override val offlineCatalog: OfflineCatalog by lazy {
        CatalogFile(File(app.filesDir, "catalog-v1.json"))
    }
    private val catalogCache by lazy { app.getSharedPreferences("browse", 0) }

    override suspend fun browseSnapshot(topic: String, language: String) =
        withContext(Dispatchers.IO) {
            snapshotListings(catalogCache.getString("$topic:$language", "[]").orEmpty())
        }

    override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) {
        withContext(Dispatchers.IO) {
            catalogCache.edit { putString("$topic:$language", snapshotJson(items)) }
        }
    }

    override suspend fun catalog(query: String, language: String, start: Int) =
        withContext(Dispatchers.IO) {
            val url =
                "https://library.kiwix.org/catalog/v2/entries"
                    .toUri()
                    .buildUpon()
                    .appendQueryParameter("count", "30")
                    .appendQueryParameter("start", "$start")
            if (language.isNotBlank()) url.appendQueryParameter("lang", language)
            if (query.isNotBlank()) url.appendQueryParameter("q", query)
            https(url.toString()).inputStream.buffered().use { input -> folio.parseCatalog(input) }
        }

    @Composable
    override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
        ArchiveView(page, zoom, dark, ::source, prepared, navigate) { notice.value = it }
    }
}
