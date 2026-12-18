package io.folio.reader

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.createBitmap
import folio.*
import java.io.*
import kotlin.math.sqrt
import kotlinx.coroutines.*

internal interface LinkedDocumentSource : ArticleSource {
    fun asset(): android.content.res.AssetFileDescriptor
}

internal suspend fun ArticleSource.stageDocument(path: String, file: File, stream: InputStream? = null) {
    val maxSize =
        minOf(
            512L * 1024 * 1024,
            (android.os.StatFs(file.absolutePath).availableBytes - 32_000_000).coerceAtLeast(0),
        )
    val ctx = currentCoroutineContext()
    file.outputStream().buffered().use { out ->
        val zim = runCatching { openStreamSource() }.getOrNull()
        if (zim != null) {
            zim.use { it.copyEntry(path, out, maxSize) { ctx.ensureActive() } }
            return
        }
        (stream ?: documentStream(path)).use { input ->
            val buffer = ByteArray(65536)
            var size = 0L
            while (true) {
                ctx.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                size += n
                if (size > maxSize) throw EOFException("limit")
                out.write(buffer, 0, n)
            }
        }
    }
}

internal suspend fun ArticleSource.openPdf(path: String, cache: File, purpose: StagedContent): PdfBook {
    fun direct(input: FileInputStream): PdfBook {
        try {
            return PdfBook(input)
        } catch (error: Throwable) {
            input.close()
            throw error
        }
    }
    suspend fun staged(stream: InputStream?): PdfBook {
        val file = readerCache.create(cache, purpose)
        try {
            stageDocument(path, file, stream)
            return direct(file.inputStream())
        } finally { file.delete() }
    }
    if (this !is LinkedDocumentSource) return staged(null)
    val asset = asset()
    val whole = try {
        val size = asset.parcelFileDescriptor.statSize
        asset.startOffset == 0L && size > 0 &&
            (asset.declaredLength == -1L || asset.declaredLength == size) &&
            runCatching { android.system.Os.lseek(asset.fileDescriptor, 0, android.system.OsConstants.SEEK_SET) == 0L }.getOrDefault(false)
    } catch (e: Exception) {
        asset.close()
        throw e
    }
    if (whole) {
        val descriptor = asset.use { ParcelFileDescriptor.dup(it.fileDescriptor) }
        return direct(ParcelFileDescriptor.AutoCloseInputStream(descriptor))
    }
    // Pipes and slices must retain the provider's stream boundaries.
    return asset.use { it.createInputStream().use { input -> staged(input) } }
}

internal class PdfBook(private val input: FileInputStream) : Closeable {
    suspend fun sections() = pdfBookmarks(input.channel, count)
    private val pdf = ParcelFileDescriptor.dup(input.fd).let {
        try { PdfRenderer(it) } catch (t: Throwable) {
            it.close()
            throw t
        }
    }
    val count = pdf.pageCount

    @Synchronized
    fun render(i: Int, width: Int) =
        pdf.openPage(i).use { page ->
            val factor =
                minOf(
                    width.toDouble() / page.width,
                    sqrt(3200000.0 / page.width / page.height),
                    4096.0 / maxOf(page.width, page.height),
                )
            val bitmap =
                createBitmap(
                    (page.width * factor).toInt().coerceAtLeast(1),
                    (page.height * factor).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap.asImageBitmap()
        }

    @Synchronized
    fun excerpt(index: Int, q: String): String? {
        if (android.os.Build.VERSION.SDK_INT < 35) return null
        return pdfExcerpt(readablePage(index), q)
    }

    @Synchronized
    fun readablePage(index: Int): String {
        if (android.os.Build.VERSION.SDK_INT < 35) return ""
        return pdf.openPage(index).use { page ->
            page.textContents.joinToString("\n\n") { it.text.trim() }.trim()
        }
    }

    @Synchronized override fun close() {
        try { pdf.close() } finally { input.close() }
    }
}

@Composable
internal fun DocumentReader(
    source: ArticleSource,
    path: String,
    page: Page,
    format: String,
    zoom: Int,
    dark: Boolean,
    positions: ReadingPositions,
    message: (String) -> Unit,
) {
    val context = LocalContext.current
    var book by remember { mutableStateOf<Closeable?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val key = page.book + ":" + path + ":document"
    LaunchedEffect(retry) {
        problem = null
        var temp: File? = null
        var opened: Closeable? = null
        try {
            withContext(Dispatchers.IO) {
                if (format == "pdf") {
                    opened = source.openPdf(path, context.cacheDir, StagedContent.READER)
                    return@withContext
                }
                val f = readerCache.create(context.cacheDir, StagedContent.READER)
                temp = f
                source.stageDocument(path, f)
                opened = EpubSource.open(f)
                f.delete()
            }
            book = opened
            if (source is LinkedDocumentSource && page.book.startsWith("link-doc-")) {
                launch(Dispatchers.IO) {
                    try {
                        val links = (context.applicationContext as FolioApp).store.linked
                        links.rememberDocumentIdentity(page.book) { ensureActive() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Recovery metadata is optional. Retry on the next successful open.
                    }
                }
            }
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem =
                if (e is EOFException && e.message == "limit")
                    "This file needs more temporary space or exceeds the 512 MB limit."
                else
                    "Check that the file is available and isn’t damaged, encrypted or protected by a password."
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { opened?.close() }
                temp?.delete()
            }
        }
    }
    when (val doc = book) {
        is PdfBook -> PdfPages(doc, key, positions, zoom, page)
        is EpubSource -> EpubPages(doc, key, page, positions, zoom, dark, message)
        else ->
            if (problem == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Text(
                        "Can’t open this " + format.uppercase(),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(problem.orEmpty(), Modifier.padding(vertical = 12.dp))
                    if (source is LinkedDocumentSource && page.book.startsWith("link-doc-")) {
                        val library = (context.applicationContext as FolioApp).store
                        ReconnectFile(page.book, library.linked) { retry++ }
                    }
                    Button({ retry++ }) { Text("Try again") }
                }
    }
}

@Composable
private fun PageControls(
    index: Int,
    count: Int,
    chapters: List<Pair<String, String>>? = null,
    pdf: PdfBook? = null,
    epub: EpubSource? = null,
    search: String = "",
    selectMatch: ((Int, String) -> Unit)? = null,
    go: (Int) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    if (finding)
        DocumentFinder(count, pdf, epub, search, { finding = false }) { i, term ->
            finding = false
            if (selectMatch != null) selectMatch(i, term) else go(i)
        }
    val title = chapters?.get(index)?.second
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ go(index - 1) }, enabled = index > 0) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                if (title == null) "Previous page" else "Previous chapter",
            )
        }
        FilledTonalButton(
            { menu = true },
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale < 148
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    if (!compact) {
                        Icon(Icons.AutoMirrored.Outlined.List, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        if (title != null)
                            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val position = "${index+1}/$count"
                    Text(
                        if (compact) position else if (title == null) "Page ${index+1} of $count" else "  $position",
                        modifier = if (compact) Modifier.clearAndSetSemantics {
                            contentDescription = if (title == null) "Page ${index+1} of $count. Go to page"
                                else "Chapter ${index+1} of $count. $title. Show chapters"
                        } else Modifier,
                        maxLines = 1,
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(10.sp, 14.sp),
                    )
                }
            }
        }
        if (epub != null || (pdf != null && android.os.Build.VERSION.SDK_INT >= 35))
            IconButton({ finding = true }) { Icon(Icons.Outlined.Search, "Search document") }
        IconButton({ go(index + 1) }, enabled = index + 1 < count) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                if (title == null) "Next page" else "Next chapter",
            )
        }
    }
    if (menu && chapters != null) {
        ChapterPicker(chapters, index, { menu = false }, {
            menu = false
            go(it)
        }, cover = {
            epub?.let { source ->
                source.coverPath?.let { decodePhoto(source, ArchivePhoto(it, ""), preview = true) }
            }
        })
    } else if (menu && pdf != null) {
        PdfNavigator(index, count, { menu = false }, go, pdf::sections) { i ->
            withContext(Dispatchers.IO) { pdf.render(i, 240) }
        }
    }
}

@Composable
private fun DocumentFinder(
    count: Int,
    pdf: PdfBook?,
    epub: EpubSource?,
    initial: String,
    close: () -> Unit,
    go: (Int, String) -> Unit,
) {
    var query by remember { mutableStateOf(initial) }
    val q = documentTerm(query)
    val hits = remember(q) { mutableStateListOf<Pair<Int, DocumentHit>>() }
    var scanned by remember(q) { mutableIntStateOf(0) }
    var failed by remember(q) { mutableIntStateOf(0) }
    var truncated by remember(q) { mutableStateOf(false) }
    val results = remember(q) { LazyListState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(q) {
        if (q.isBlank()) return@LaunchedEffect
        delay(230)
        withContext(Dispatchers.IO) {
            var errors = 0
            var found = 0
            val pending = mutableListOf<Pair<Int, DocumentHit>>()
            var last = System.nanoTime()
            for (i in 0 until count) {
                ensureActive()
                val excerpt =
                    try {
                        if (epub == null) pdf?.excerpt(i, q)?.let { DocumentHit(it, q) }
                        else {
                            val (path, title) = epub.chapters[i]
                            epub.chapterHit(path, q) ?: title.takeIf { it.contains(q, true) }?.let { DocumentHit(it, "") }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        errors++
                        null
                    }
                if (excerpt != null) {
                    if (++found > LIBRARY_LIMIT) {
                        withContext(Dispatchers.Main.immediate) {
                            hits.addAll(pending)
                            scanned = i + 1
                            failed = errors
                            truncated = true
                        }
                        break
                    }
                    pending.add(i to excerpt)
                }
                if ((found == 1 && excerpt != null) || pending.size == 16 || i == count - 1 ||
                    System.nanoTime() - last >= 100_000_000L) {
                    withContext(Dispatchers.Main.immediate) {
                        hits.addAll(pending)
                        scanned = i + 1
                        failed = errors
                    }
                    pending.clear()
                    last = System.nanoTime()
                }
            }
        }
    }
    AlertDialog(
        close,
        title = { Text("Search document") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    query,
                    { query = it.take(160) },
                    singleLine = true,
                    label = {
                        Text(if (epub == null) "Search all pages" else "Search all chapters")
                    },
                )
                if (q.isNotEmpty()) {
                    val focus = androidx.compose.ui.platform.LocalFocusManager.current
                    val unavailable = failed + (epub?.unavailableChapters ?: 0)
                    val working = !truncated && scanned < count
                    if (working) LinearProgressIndicator(
                        progress = { scanned.toFloat() / count.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (hits.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when {
                                    truncated -> "First $LIBRARY_LIMIT matches"
                                    hits.size == 1 -> "1 match"
                                    else -> "${hits.size} matches"
                                },
                                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                            )
                            if (hits.size > 3) {
                                TextButton({
                                    focus.clearFocus()
                                    scope.launch { results.scrollToItem(0) }
                                }) { Text("First") }
                                TextButton({
                                    focus.clearFocus()
                                    scope.launch { results.scrollToItem(hits.lastIndex) }
                                }) { Text("Last") }
                            }
                        }
                    } else if (!working && failed < count) {
                        Text(if (epub == null) "No matches in selectable text"
                            else if (unavailable > 0) "No matches in readable chapters" else "No matches in this book")
                    }
                    folio.ShorterPassageSearch(query, hits.isEmpty() && !working && failed < count) { query = it }
                    if (epub != null && unavailable > 0) Text(incompleteChapterMessage(unavailable))
                    else if (failed > 0) Text("Couldn’t read $failed of $scanned sections")
                    LazyColumn(Modifier.heightIn(max = 330.dp), state = results) {
                        items(hits) { (i, hit) ->
                            val s = hit.preview
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable { go(i, hit.passage) }
                                    .padding(vertical = 12.dp)
                            ) {
                                Text(
                                    epub?.chapters?.get(i)?.second ?: "Page ${i+1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    folio.rememberSearchExcerpt(s, q, before = 32),
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Close") } },
    )
}

@Composable
private fun PdfTextPage(doc: PdfBook, index: Int, zoom: Int, query: String, clear: () -> Unit, original: () -> Unit) {
    val content by produceState<Result<String>?>(null, doc, index) {
        value = withContext(Dispatchers.IO) { runCatching { doc.readablePage(index) } }
    }
    val text = content?.getOrNull()
    val palette = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().background(palette.surface),
        contentAlignment = Alignment.TopCenter,
    ) {
        when {
            content == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            text.isNullOrBlank() -> Column(
                Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (content?.isFailure == true) "Couldn’t read text on this page"
                    else "No selectable text on this page",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(original) { Text("Show original page") }
            }
            else -> PdfPassages(text, index + 1, zoom, query, clear)
        }
    }
}

@Composable
private fun PdfPages(doc: PdfBook, key: String, positions: ReadingPositions, zoom: Int, page: Page) {
    var query by remember(key) { mutableStateOf(page.findPassage) }
    var textMode by rememberSaveable(key) {
        mutableStateOf(query.isNotBlank() && android.os.Build.VERSION.SDK_INT >= 35)
    }
    val target = page.path.toIntOrNull()?.takeIf { it > 0 }
    val state = rememberPagerState(
        ((target?.minus(1)) ?: positions.restore(key)).coerceIn(0, doc.count - 1)
    ) { doc.count }
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var pageBounds by remember { mutableStateOf<ReaderZoom?>(null) }
    fun zoomBy(delta: Float) {
        val next = (scale + delta).coerceIn(1f, 5f)
        pan = pageBounds?.offset(pan, scale, next) ?: Offset.Zero
        scale = next
    }
    val pageNumber = state.settledPage + 1
    ReportDocumentLocation(page, pageNumber.toString(), "Page $pageNumber")
    ReportDocumentText(
        doc, pageNumber.toString(), "Page $pageNumber of ${doc.count}",
        if (android.os.Build.VERSION.SDK_INT < 35)
            "Reading and sharing PDF text requires Android 15 or later." else null,
    ) {
        withContext(Dispatchers.IO) { doc.readablePage(pageNumber - 1) }
    }
    LaunchedEffect(state.settledPage) {
        positions.save(key, state.settledPage, doc.count - 1)
        scale = 1f
        pan = Offset.Zero
    }
    Column(Modifier.fillMaxSize()) {
        HorizontalPager(
            state,
            Modifier.fillMaxWidth().weight(1f).clipToBounds().background(Color(0xff293732)),
            userScrollEnabled = textMode || scale == 1f,
        ) { i ->
            if (textMode) {
                val visible = !state.isScrollInProgress && state.settledPage == i
                Box(if (visible) Modifier else Modifier.clearAndSetSemantics {}) {
                    PdfTextPage(doc, i, zoom, query, { query = "" }) { textMode = false }
                }
                return@HorizontalPager
            }
            val width = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
            var retry by remember(i) { mutableIntStateOf(0) }
            val image by
                produceState<Result<ImageBitmap>?>(null, i, width, retry) {
                    if (value?.isFailure == true) value = null
                    value = withContext(Dispatchers.IO) { runCatching { doc.render(i, width * 2) } }
                }
            BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
                val bitmap = image?.getOrNull()
                if (bitmap == null) {
                    if (image == null) CircularProgressIndicator(color = Color.White)
                    else Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Couldn’t display page ${i + 1}.", color = Color.White)
                        FlowRow(horizontalArrangement = Arrangement.Center) {
                            if (android.os.Build.VERSION.SDK_INT >= 35)
                                FilledTonalButton({ textMode = true }) { Text("Read text") }
                            Button({ retry++ }) { Text("Retry") }
                        }
                    }
                } else {
                    val bounds = ReaderZoom(constraints.maxWidth, constraints.maxHeight, bitmap.width, bitmap.height)
                    val active = state.currentPage == i
                    LaunchedEffect(constraints, active, bitmap) {
                        if (active) {
                            pageBounds = bounds
                            pan = bounds.offset(pan, scale, scale)
                        }
                    }
                    Image(
                        bitmap,
                        "Page ${i+1}",
                        Modifier.fillMaxSize()
                            .pointerInput(i, constraints, bitmap) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        val next = if (scale > 1f) 1f else 2f
                                        pan = bounds.offset(pan, scale, next, it)
                                        scale = next
                                    }
                                )
                            }
                            .transformable(
                                rememberTransformableState { focus, z, shift, _ ->
                                    val next = (scale * z).coerceIn(1f, 5f)
                                    pan = bounds.offset(pan, scale, next, focus, shift)
                                    scale = next
                                },
                                canPan = { scale > 1f },
                            )
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = pan.x
                                translationY = pan.y
                            },
                    )
                }
            }
        }
        if (!LocalReadingFocus.current) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (android.os.Build.VERSION.SDK_INT >= 35) {
                    TextButton({ textMode = !textMode }) {
                        Icon(if (textMode) Icons.Outlined.Image else Icons.AutoMirrored.Outlined.Subject, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (textMode) "Original page" else "Text view")
                    }
                }
                if (!textMode) {
                    IconButton({ zoomBy(-.5f) }, enabled = scale > 1f) {
                        Icon(Icons.Outlined.ZoomOut, "Zoom out")
                    }
                    TextButton({
                        scale = 1f
                        pan = Offset.Zero
                    }, Modifier.semantics { contentDescription = "Reset zoom" }) {
                        Text("${(scale*100).toInt()}%")
                    }
                    IconButton({ zoomBy(.5f) }, enabled = scale < 5f) {
                        Icon(Icons.Outlined.ZoomIn, "Zoom in")
                    }
                }
            }
            PageControls(
                state.currentPage, doc.count, pdf = doc, search = query,
                selectMatch = { i, term ->
                    query = term
                    textMode = true
                    scope.launch { state.scrollToPage(i) }
                },
            ) {
                scope.launch { state.animateScrollToPage(it) }
            }
        }
    }
}

@Composable
private fun EpubPages(
    doc: EpubSource,
    id: String,
    page: Page,
    positions: ReadingPositions,
    zoom: Int,
    dark: Boolean,
    message: (String) -> Unit,
) {
    val cache = remember(doc) { ArticleCache() }
    var index by remember(doc, page.path) {
        mutableIntStateOf(doc.contents.resume(page.path, positions.restoreChapter(id), positions.restore(id)))
    }
    var anchor by remember { mutableStateOf<String?>(null) }
    var lastQuery by remember(doc) { mutableStateOf(page.findPassage) }
    var passage by remember(doc) { mutableStateOf(page.findPassage) }
    var searchId by remember(doc) { mutableIntStateOf(0) }
    val chapter = doc.chapters[index]
    LaunchedEffect(doc, index) {
        positions.save(id, index, doc.chapters.lastIndex, chapter.first)
    }
    ReportDocumentLocation(page, chapter.first, chapter.second)
    ReportDocumentText(doc, chapter.first, chapter.second) {
        withContext(Dispatchers.IO) {
            readingBlocks(chapter.first, doc.resource(chapter.first).second)
                .joinToString("\n") { it.text }
        }
    }
    fun select(i: Int, fragment: String? = null) {
        anchor = fragment
        passage = ""
        index = i
    }
    Column(Modifier.fillMaxSize()) {
        if (!LocalReadingFocus.current)
            PageControls(
                index, doc.chapters.size, doc.chapters, epub = doc, search = lastQuery,
                selectMatch = { i, term ->
                    select(i)
                    lastQuery = term
                    passage = term
                    searchId++
                },
            ) { select(it) }
        key(index, anchor, searchId) {
            val follow = referenceNavigation({ target ->
                val i = doc.contents.indexOf(target.path.substringBefore('?'))
                if (i < 0) message("This link is outside the book’s chapter list.")
                else select(i, target.anchor)
            }) { path, fragment ->
                withContext(Dispatchers.IO) { doc.reference(path, fragment) }
            }
            ArchiveView(
                Page(
                    id,
                    chapter.first,
                    if (doc.chapters.size == 1) page.title else chapter.second,
                    anchor = anchor,
                ),
                zoom,
                dark,
                { doc },
                cache,
                follow,
                initialFind = passage,
                message = message,
            )
        }
    }
}
