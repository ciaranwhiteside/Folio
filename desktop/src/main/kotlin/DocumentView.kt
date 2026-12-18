import androidx.compose.foundation.*
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.ui.semantics.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import folio.*
import io.folio.reader.*
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun DocumentView(file: File, page: Page, zoom: Int, navigate: (Page) -> Unit) {
    when (file.kind) {
        "pdf" -> key(file, page.book, page.path) { PdfView(file, page, zoom) }
        "epub" -> ChapterView(file, page, zoom, navigate)
        else -> {
            val route = remember(page.path) { DocumentRoute.parse(page.path) }
            val path = route?.entry ?: page.path
            var region by remember(file, path) { mutableStateOf<MapRegion?>(null) }
            var media by remember(file, path) { mutableStateOf<String?>(null) }
            var resolved by remember(file, path) { mutableStateOf<File?>(null) }
            var error by remember(file, path) { mutableStateOf(false) }
            LaunchedEffect(file, path) {
                withContext(Dispatchers.IO) {
                    var temp: File? = null
                    try {
                        val kind =
                            LocalZim(file)
                                .use {
                                    region = it.mapRegion(it.canonical(path))
                                    it.mime(path)
                                }
                                .substringBefore(';')
                        if (kind in mediaExtensions) media = kind
                        val ext =
                            when (kind) {
                                "application/pdf" -> "pdf"
                                "application/epub+zip" -> "epub"
                                else -> null
                            }
                        if (route != null) require(route.format == ext)
                        if (ext != null) temp = extractDocument(file, path, ext)
                        resolved = temp ?: file
                        awaitCancellation()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = true
                    } finally {
                        temp?.delete()
                    }
                }
            }
            val doc = resolved
            when {
                error ->
                    Text(
                        "Unable to open this entry. Check the archive and available space.",
                        Modifier.padding(24.dp),
                    )
                doc == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                region != null ->
                    key(file, path) { MapViewer(region!!, platform = Desktop) { LocalZim(file) } }
                media != null -> androidx.compose.runtime.key(file, page.book, page.path, media) {
                    IntegratedMedia(file, page, media!!)
                }
                doc == file -> DesktopArticle(file, page, zoom, navigate)
                else -> {
                    val prefix = DocumentRoute.prefix(doc.kind, path)
                    val inner = page.copy(path = route?.location.orEmpty())
                    CompositionLocalProvider(LocalDocumentPrefix provides prefix) {
                        if (doc.kind == "pdf") key(doc, page.book, page.path) { PdfView(doc, inner, zoom) }
                        else ChapterView(doc, inner, zoom) {
                            navigate(it.copy(path = prefix + it.path))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterView(file: File, page: Page, zoom: Int, navigate: (Page) -> Unit) {
    val chapters by
        produceState<EpubContents?>(null, file) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching { EpubSource.open(file).use { it.contents } }
                        .getOrDefault(EpubContents(emptyList(), emptyMap()))
                }
        }
    val contents = chapters
    if (contents == null) {
        LinearProgressIndicator()
        return
    }
    val list = contents.chapters
    if (list.isEmpty()) {
        Text("This EPUB has no accessible chapters.", Modifier.padding(24.dp))
        return
    }
    val prefix = LocalDocumentPrefix.current
    val tracking = LocalDesktopTracking.current != false
    val positions = if (tracking) LocalDesktopPositions.current else null
    val session = remember(page.book, prefix) { positions?.open(page.book) }
    val ref = remember(prefix) {
        "offset-epub-" + java.util.UUID.nameUUIDFromBytes(prefix.encodeToByteArray())
    }
    val index = remember(contents, page.path, session) {
        contents.resume(page.path, session?.restore(ref).orEmpty())
    }
    val chapter = list[index].first
    LaunchedEffect(session, tracking, chapter) {
        if (tracking && session != null) withContext(Dispatchers.IO) {
            try {
                session.save(ref, chapter)
            } catch (_: java.io.IOException) {
                Desktop.notice.value = "Could not save your chapter. Check available disk space."
            }
        }
    }
    ReportDocumentLocation(page, list[index].first, list[index].second)
    var finding by remember { mutableStateOf(false) }
    var term by remember(page) { mutableStateOf(page.findPassage) }
    var request by remember(page) { mutableIntStateOf(0) }
    if (finding) DocumentSearch(file, term, { finding = false }) { hit, query ->
        finding = false
        val target = hit.copy(book = page.book, matchText = "", findPassage = query)
        if (hit.path == list[index].first) {
            term = query
            request++
        } else navigate(target)
    }
    var show by remember { mutableStateOf(false) }
    fun open(i: Int) {
        show = false
        navigate(Page(page.book, list[i].first, list[i].second))
    }
    Column(Modifier.fillMaxSize()) {
        if (!LocalReadingFocus.current)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton({ open(index - 1) }, enabled = index > 0) { Text("Previous") }
                FilledTonalButton({ show = true }, Modifier.weight(1f)) {
                    Text(
                        "${index+1} / ${list.size}   ·   ${list[index].second}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton({ open(index + 1) }, enabled = index < list.lastIndex) { Text("Next") }
            }
        key(request, file, index) {
            val follow = referenceNavigation(navigate) { path, fragment ->
                withContext(Dispatchers.IO) {
                    EpubSource.open(file, probeHeadings = false).use { it.reference(path, fragment) }
                }
            }
            DesktopArticle(
                file,
                page.copy(path = list[index].first, title = list[index].second, findPassage = term),
                zoom,
                follow,
            ) {
                TextButton({ finding = true }) { Text("Find in book") }
            }
        }
    }
    if (show) ChapterPicker(list, index, { show = false }, ::open, cover = {
        EpubSource.open(file, probeHeadings = false).use { epub ->
            epub.coverPath?.let { path ->
                org.jetbrains.skia.Image.makeFromEncoded(epub.resource(path).second).use { image ->
                    require(image.width.toLong() * image.height <= 16_000_000)
                    image.toComposeImageBitmap()
                }
            }
        }
    })
}

@Composable
internal fun PdfView(
    file: File,
    page: Page,
    textSize: Int,
    tracking: Boolean = LocalDesktopTracking.current != false,
) {
    var textMode by remember { mutableStateOf(page.findPassage.isNotBlank()) }
    var finding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(page.findPassage) }
    val prefix = LocalDocumentPrefix.current
    val ref =
        remember(page, prefix) {
            "offset-pdf-" +
                java.util.UUID.nameUUIDFromBytes((prefix + listOf(page).encode()).encodeToByteArray())
        }
    val session = remember(ref) { if (tracking) Desktop.positions.open(page.book) else null }
    val allowed by rememberUpdatedState(tracking)
    var index by remember(ref) {
        mutableIntStateOf(
            (page.path.toIntOrNull()?.minus(1)
                    ?: session?.restore(ref)?.toIntOrNull() ?: 0)
                .coerceAtLeast(0)
        )
    }
    var count by remember { mutableIntStateOf(0) }
    if (index in 0 until count) {
        val current = index
        ReportDocumentLocation(page, (current + 1).toString(), "Page ${current + 1}")
        ReportDocumentText(file, current.toString(), "Page ${current + 1} of $count") {
            withContext(Dispatchers.IO) { pdfPageText(file, current) }
        }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var jump by remember { mutableStateOf(false) }
    var failed by remember(index) { mutableStateOf(false) }
    DisposableEffect(ref) {
        onDispose { if (allowed && count > 0) session?.save(ref, index.toString()) }
    }
    val keys = LocalArticleKeys.current
    val steps = remember { kotlinx.coroutines.flow.MutableSharedFlow<Int>(extraBufferCapacity = 8) }
    LaunchedEffect(keys) {
        keys.collect { command ->
            if (!finding && !jump) {
                if (command == "find" || !textMode || query.isEmpty()) finding = true
                else steps.tryEmit(if (command == "previous") -1 else 1)
            }
        }
    }
    if (finding) DocumentSearch(file, query, { finding = false }) { hit, term ->
        finding = false
        query = term
        index = hit.path.toInt() - 1
        textMode = true
    }
    Column(Modifier.fillMaxSize()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton({ index-- }, enabled = index > 0) { Text("Previous") }
            FilledTonalButton({ jump = true }, enabled = count > 0, modifier = Modifier.semantics {
                contentDescription = "Go to page"
            }) {
                Text("${index+1} / " + if (count > 0) "$count" else "…")
            }
            TextButton({ index++ }, enabled = index + 1 < count) { Text("Next") }
            TextButton({ textMode = !textMode }, enabled = textMode || count > 0) {
                Text(if (textMode) "Original page" else "Text view")
            }
            TextButton({ finding = true }, enabled = count > 0) { Text("Find in PDF") }
            if (!textMode) {
                IconButton({ zoom -= .25f }, enabled = zoom > .5f) { Icon(Icons.Outlined.ZoomOut, "Zoom out") }
                TextButton({ zoom = 1f }, Modifier.semantics { contentDescription = "Reset zoom" }) {
                    Text("${(zoom*100).toInt()}%")
                }
                IconButton({ zoom += .25f }, enabled = zoom < 3f) { Icon(Icons.Outlined.ZoomIn, "Zoom in") }
            }
        }
        if (textMode) key(index) {
            val result by produceState<Result<String>?>(null, file, index) {
                val loaded = withContext(Dispatchers.IO) { runCatching { readPdfText(file, index) } }
                loaded.onSuccess { count = it.first }
                value = loaded.map { it.second }
            }
            val loaded = result
            if (loaded == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                val error = when (loaded.exceptionOrNull()) {
                    null -> null
                    is SecurityException -> "This PDF restricts text extraction."
                    else -> "Couldn’t read text on this page."
                }
                PdfTextPanel(loaded.getOrNull().orEmpty(), index, textSize, query, error, { query = "" }, steps) {
                    textMode = false
                }
            }
        } else BoxWithConstraints(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.TopCenter,
        ) {
            val w = (maxWidth - 24.dp).coerceAtLeast(1.dp) * zoom
            val pixels =
                with(androidx.compose.ui.platform.LocalDensity.current) { w.roundToPx() } / 128 *
                    128
            key(index) {
                var attempt by remember { mutableIntStateOf(0) }
                val bitmap by
                    produceState<ImageBitmap?>(null, file, index, pixels, attempt) {
                        failed = false
                        delay(75)
                        try {
                            val (total, image) =
                                withContext(Dispatchers.IO) {
                                    val result = renderPdf(file, index, pixels)
                                    result.first to result.second.toComposeImageBitmap()
                                }
                            count = total
                            index = index.coerceAtMost(count - 1)
                            value = image
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed = true
                            // A broken image or crop box need not prevent reading the text layer.
                            if (count == 0) {
                                count = withContext(Dispatchers.IO) {
                                    runCatching { org.apache.pdfbox.Loader.loadPDF(file).use { it.numberOfPages } }
                                        .getOrDefault(0)
                                }
                                if (count > 0) index = index.coerceAtMost(count - 1)
                            }
                        }
                    }
                val img = bitmap
                if (failed) {
                    Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (count > 0) "Page ${index+1} couldn’t be drawn. Try reading its text instead."
                            else "Couldn’t open this PDF. Check whether it’s damaged or password protected.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        FlowRow(horizontalArrangement = Arrangement.Center) {
                            if (count > 0) FilledTonalButton({ textMode = true }) { Text("Read text") }
                            TextButton({ attempt++ }) { Text("Retry") }
                        }
                    }
                } else if (img != null) {
                    val x = rememberScrollState()
                    val y = rememberScrollState()
                    var previous by remember { mutableFloatStateOf(zoom) }
                    var focus by remember { mutableStateOf<Offset?>(null) }
                    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.toPx() }
                    val viewport = constraints
                    // Capture before a smaller layout clamps the old scroll offsets.
                    val before = remember(zoom) { Offset(x.value.toFloat(), y.value.toFloat()) }
                    LaunchedEffect(zoom) {
                        if (previous == zoom) {
                            focus = null
                            return@LaunchedEffect
                        }
                        // ScrollState clamps to the measured range, which changes after composition.
                        withFrameNanos { }
                        val ratio = zoom / previous
                        val anchor = focus
                        val midX = viewport.maxWidth / 2f
                        val midY = viewport.maxHeight / 2f
                        val sourceX = anchor?.x ?: if (previous <= 1f) (midX - margin) * previous
                            else before.x + midX - margin
                        val sourceY = anchor?.y ?: (before.y + midY - margin)
                        previous = zoom
                        focus = null
                        x.scrollTo((sourceX * ratio + margin - midX).roundToInt())
                        y.scrollTo((sourceY * ratio + margin - midY).roundToInt())
                    }
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.align(Alignment.TopCenter)
                                .horizontalScroll(x)
                                .verticalScroll(y)
                                .padding(12.dp)
                        ) {
                            Image(
                                img,
                                "Page ${index+1}",
                                Modifier.width(w).aspectRatio(img.width.toFloat() / img.height)
                                    .pointerInput(Unit) {
                                        detectTapGestures(onDoubleTap = {
                                            focus = it
                                            zoom = if (zoom > 1f) 1f else 2f
                                        })
                                    },
                            )
                        }
                        if (x.maxValue > 0)
                            HorizontalScrollbar(rememberScrollbarAdapter(x),
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(end = 12.dp))
                        if (y.maxValue > 0)
                            VerticalScrollbar(rememberScrollbarAdapter(y),
                                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = 12.dp))
                    }
                } else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
    if (jump) {
        val browser = remember(file) { PdfBrowser(file) }
        LaunchedEffect(browser) {
            try { awaitCancellation() } finally { browser.close() }
        }
        PdfNavigator(index, count, { jump = false }, { index = it }, browser::sections) { i ->
            withContext(Dispatchers.Default) { browser.thumbnail(i).toComposeImageBitmap() }
        }
    }
}
