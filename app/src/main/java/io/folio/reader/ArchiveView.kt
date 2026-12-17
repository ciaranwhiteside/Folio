package io.folio.reader

import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import folio.SectionHeading
import folio.SectionSearch
import folio.sectionParents
import folio.LocalZim
import folio.MapRegion
import folio.MapViewer
import folio.Page
import folio.DocumentRoute
import folio.mapRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kiwix.libzim.Archive

internal class DocumentSource(val open: () -> LocalZim) : ArticleSource {
    override fun titles(start: Int) = open().use { it.titles(start) }

    override fun openStreamSource() = open()

    override fun mime(path: String) = open().use { it.mime(path) }

    override fun canonical(path: String) = open().use { it.canonical(path) }

    override fun resource(path: String) = open().use { it.resource(path) }
}

internal class NativeSource(val archive: Archive, val opener: (() -> LocalZim)? = null) :
    ArticleSource {
    override fun openStreamSource() = opener?.invoke()

    override fun titles(start: Int): Pair<Int, List<Pair<String, String>>> {
        val total = archive.articleCount
        require(start in 0..total)
        return total to
            (start until start + minOf(48, total - start)).map { i ->
                val entry = archive.getEntryByTitle(i)
                entry.path to entry.title.ifBlank { entry.path.replace('_', ' ') }
            }
    }

    override fun mime(path: String) = archive.getEntryByPath(path).getItem(true).mimetype

    override fun canonical(path: String): String {
        val entry = if (path.isEmpty()) archive.mainEntry else archive.getEntryByPath(path)
        return entry.getItem(true).path
    }

    override fun resource(path: String): Pair<String, ByteArray> {
        val item = archive.getEntryByPath(path).getItem(true)
        require(item.size in 0..24_000_000L)
        val blob = item.data
        return try {
            item.mimetype to blob.data
        } finally {
            blob.dispose()
        }
    }
}

// display.ttf is a binary font (never an XML family). Stream that same packaged
// file to WebView so the reader uses the native display face without a second copy.
@android.annotation.SuppressLint("ResourceType")
private fun displayFont(resources: android.content.res.Resources) =
    resources.openRawResource(R.font.display)

// Only Android 8 with Chromium 69 needs software rendering after fragment navigation.
// Keep hardware acceleration when the provider is unknown or being replaced.
internal fun needsSoftwareTiles(sdk: Int, providerVersion: () -> String?): Boolean {
    if (sdk !in 26..27) return false
    return try {
        providerVersion()?.substringBefore('.') == "69"
    } catch (_: RuntimeException) {
        false
    }
}

private class ArticleWebView(context: android.content.Context) : WebView(context) {
    val range
        get() = (computeVerticalScrollRange() - height).coerceAtLeast(0)

    var released = false
    var onExtentChanged: ((Int) -> Unit)? = null
    private var lastExtent = -1
    private var resizeTarget: Float? = null
    private var resizeId = 0L

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Capture the old scroll range before Chromium rewraps the text. Height-only
        // changes (such as opening the keyboard) should leave the top line alone.
        val resizing = w > 0 && oldw > 0 && w != oldw && lastExtent > 0
        if (resizing && resizeTarget == null) {
            resizeTarget = (scrollY.toFloat() / lastExtent).coerceIn(0f, 1f)
        }
        super.onSizeChanged(w, h, oldw, oldh)
        if (!resizing) return
        postVisualStateCallback(++resizeId, object : VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                if (released || requestId != resizeId) return
                val fraction = resizeTarget ?: return
                resizeTarget = null
                scrollTo(0, (range * fraction).toInt())
            }
        })
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) resizeTarget = null
        return super.dispatchTouchEvent(event)
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        // WebView can lay out images and fonts without scrolling or resizing the view.
        val extent = range
        if (extent != lastExtent) {
            lastExtent = extent
            onExtentChanged?.invoke(extent)
        }
    }
}

private const val ORIGIN = "https://folio.invalid/"

internal fun Uri.entryPath() = localPath() + encodedQuery?.let { "?$it" }.orEmpty()

private fun Uri.localPath() = path.orEmpty().removePrefix("/")

private fun Uri.local() = scheme == "https" && authority == "folio.invalid"

@Composable
internal fun ArchiveView(
    page: Page,
    zoom: Int,
    dark: Boolean,
    load: (String) -> ArticleSource,
    prepared: ArticleCache,
    navigate: (Page) -> Unit,
    initialFind: String = page.findPassage,
    message: (String) -> Unit,
) {
    val route = remember(page) { DocumentRoute.parse(page.path) }
    var reload by remember { mutableIntStateOf(0) }
    var region by remember(page) { mutableStateOf<MapRegion?>(null) }
    var format by remember { mutableStateOf<String?>(null) }
    var location by remember { mutableStateOf<Pair<ArticleSource, String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(page, reload) {
        failed = false
        location =
            withContext(Dispatchers.IO) {
                runCatching {
                        val a = load(page.book)
                        val path = a.resolveLocal(if (a is EpubSource) page.path else route?.entry ?: page.path)
                        if (path == "index.html" || path.startsWith("search/"))
                            region =
                                runCatching { a.openStreamSource()?.use { it.mapRegion(path) } }
                                    .getOrNull()
                        val type = runCatching { a.mime(path) }.getOrNull()?.substringBefore(';')
                        format =
                            when (type) {
                                "application/pdf" -> "pdf"
                                "application/epub+zip" -> "epub"
                                null,
                                "application/octet-stream" ->
                                    path.substringAfterLast('.', "").lowercase().takeIf {
                                        it == "pdf" || it == "epub"
                                    }
                                else -> null
                            }
                        if (route != null && a !is EpubSource) require(route.format == format)
                        a to path
                    }
                    .getOrNull()
            }
        failed = location == null
    }
    val (archive, originalPath) =
        location
            ?: run {
                if (failed) ReaderProblem(page, { reload++ }, navigate)
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                return
            }
    region?.let {
        key(page) {
            MapViewer(
                it,
                rememberMapGps(),
                (androidx.compose.ui.platform.LocalContext.current.applicationContext as FolioApp)
                    .store,
            ) {
                requireNotNull(archive.openStreamSource())
            }
        }
        return
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val positions =
        remember(context, page.book, originalPath) {
            ReadingPositions(
                context.getSharedPreferences("folio", 0),
                context.getSharedPreferences("positions", 0),
                page.book,
            )
        }
    if (format != null && archive !is EpubSource) {
        val kind = requireNotNull(format)
        val linked = page.book.startsWith("link-doc-")
        val prefix = if (linked) "" else DocumentRoute.prefix(kind, originalPath)
        CompositionLocalProvider(folio.LocalDocumentPrefix provides prefix) {
            val inner = if (linked) page else page.copy(path = route?.location.orEmpty())
            DocumentReader(archive, originalPath, inner, kind, zoom, dark, positions, message)
        }
        return
    }
    var directory by remember { mutableStateOf<String?>(null) }
    var interactive by remember { mutableStateOf(false) }
    if (interactive) {
        InteractiveReader(archive, originalPath) { interactive = false }
        return
    }
    val kind = directory
    if (kind != null) {
        if (kind == "browse") BackHandler { directory = null }
        ArchiveShelf(
            archive,
            page,
            kind,
            navigate,
            if (kind == "browse") ({ directory = null }) else null,
            { interactive = true },
        )
        return
    }
    var media by remember { mutableStateOf<String?>(null) }
    media?.let {
        OfflinePlayer(archive, it, page.title, positions, page.book + ":media:" + it) {
            media = null
        }
    }
    var section by remember(originalPath) { mutableStateOf<SectionLink?>(null) }
    val path = section?.path ?: originalPath
    val positionKey = page.book + ":" + originalPath
    val url = ORIGIN + Uri.encode(path, "/")
    val scope = rememberCoroutineScope()
    var retry by remember { mutableIntStateOf(0) }
    var unavailable by remember { mutableStateOf(false) }
    if (unavailable) {
        ReaderProblem(
            page,
            {
                unavailable = false
                retry++
            },
            navigate,
        ) {
            directory = "browse"
        }
        return
    }
    var crashed by remember { mutableStateOf(false) }
    if (crashed) {
        Button(
            {
                crashed = false
                retry++
            },
            Modifier.padding(20.dp),
        ) {
            Text("Reload article")
        }
        return
    }
    val serif = folio.LocalUseSerif.current
    val design = folio.LocalReadingDesign.current
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val textScale = (zoom * fontScale).toInt().coerceIn(60, 400)
    val compactBar =
        fontScale > 1.3f ||
            androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width <
                with(androidx.compose.ui.platform.LocalDensity.current) { 360.dp.roundToPx() }
    var reflow by remember { mutableStateOf<Float?>(null) }
    var find by remember(page, initialFind) { mutableStateOf(initialFind.isNotBlank()) }
    var term by remember(page, initialFind) { mutableStateOf(initialFind) }
    var trail by remember(positionKey) { mutableStateOf(floatArrayOf()) }
    key(dark, retry, section, design, textScale, serif) {
        val redirecting = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
        var web by remember { mutableStateOf<ArticleWebView?>(null) }
        var references by remember { mutableStateOf(emptyList<String>()) }
        var reference by remember { mutableStateOf<String?>(null) }
        reference?.let { folio.ReferenceDialog(it) { reference = null } }
        var photos by remember { mutableStateOf(emptyList<ArchivePhoto>()) }
        var photo by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(-1) }
        if (photo in photos.indices)
            PhotoViewer(archive, photos, photo, { photo = it }, { photo = -1 })
        var jump by remember { mutableStateOf(false) }
        var preview by remember { mutableStateOf<Page?>(null) }
        var progress by remember { mutableFloatStateOf(0f) }
        var loaded by remember { mutableStateOf(false) }
        fun depart(target: Float? = null) {
            val view = web ?: return
            if (loaded && !view.released) trail = trail.withDeparture(view.scrollY, view.range, target)
        }
        fun returnTo(index: Int) {
            val view = web ?: return
            if (index !in trail.indices || view.range <= 0 || view.released) return
            val destination = trail[index]
            trail = trail.copyOf(index)
            view.scrollTo(0, destination.readingOffset(view.range))
            jump = false
        }
        var passages by remember { mutableStateOf(false) }
        var toc by remember { mutableStateOf(false) }
        var matches by remember { mutableStateOf("") }
        var fallback by remember { mutableStateOf<String?>(null) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(find) {
            if (!find) fallback = null
            else if (term.isBlank()) focus.requestFocus()
        }
        LaunchedEffect(term, find, loaded) {
            if (!find || term.isBlank()) {
                web?.clearMatches()
                matches = ""
            } else if (loaded) {
                matches = ""
                delay(180)
                web?.findAllAsync(term)
            }
        }
        BackHandler(find) { find = false }
        Column(Modifier.fillMaxSize()) {
            if (find)
                Row(
                    Modifier.padding(start = 16.dp, end = 6.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f)
                            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = term,
                            onValueChange = { fallback = null; term = it },
                            singleLine = true,
                            modifier =
                                Modifier.weight(1f).focusRequester(focus).semantics {
                                    contentDescription = "Find in page"
                                },
                            textStyle =
                                MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { field ->
                                Box {
                                    if (term.isEmpty())
                                        Text(
                                            "Find in page",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    field()
                                }
                            },
                        )
                        if (term.isNotEmpty())
                            Text(
                                matches,
                                Modifier.padding(start = 6.dp).semantics {
                                    liveRegion = LiveRegionMode.Polite
                                },
                                style = MaterialTheme.typography.labelMedium,
                            )
                    }
                    IconButton({ web?.findNext(false) }) {
                        Icon(Icons.Outlined.KeyboardArrowUp, "Previous match")
                    }
                    IconButton({ web?.findNext(true) }) {
                        Icon(Icons.Outlined.KeyboardArrowDown, "Next match")
                    }
                    IconButton({ find = false }) { Icon(Icons.Outlined.Close, "Close find") }
                }
            if (find) {
                folio.ShorterPassageSearch(term, matches == "0") {
                    matches = ""
                    fallback = null
                    term = it
                }
            }
            if (!loaded) LinearProgressIndicator(Modifier.fillMaxWidth())

            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { context ->
                    ArticleWebView(context).apply {
                        if (needsSoftwareTiles(android.os.Build.VERSION.SDK_INT) {
                                WebView.getCurrentWebViewPackage()?.versionName
                            }) {
                            setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                        }
                        setBackgroundColor(design.paper.resolve(dark).bg.toColorInt())
                        settings.apply {
                            allowFileAccess = false
                            allowContentAccess = false
                            javaScriptEnabled = false
                            blockNetworkLoads = true
                            builtInZoomControls = true
                            displayZoomControls = false
                        }
                        web = this
                        setDownloadListener { _, _, _, _, _ -> unavailable = true }
                        setOnLongClickListener {
                            val hit = hitTestResult
                            val link = hit.extra?.let(Uri::parse)
                            if (
                                hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE &&
                                    link != null &&
                                    link.local() &&
                                    !link.localPath().startsWith(".folio/") &&
                                    link.localPath() != path
                            ) {
                                val dest = link.entryPath()
                                preview =
                                    Page(
                                        page.book,
                                        dest,
                                        dest.substringAfterLast('/').replace('_', ' '),
                                    )
                                true
                            } else false
                        }
                        setFindListener { active, count, finished ->
                            if (finished) {
                                val original = fallback
                                fallback = null
                                if (count == 0 && original != null && find) term = original
                                else matches = if (count == 0) "0" else "${active+1}/$count"
                            }
                        }
                        var restored = false
                        fun reportProgress(y: Int, extent: Int) {
                            progress = if (extent > 0) (y.toFloat() / extent).coerceIn(0f, 1f) else 1f
                        }
                        onExtentChanged = { extent ->
                            if (restored) reportProgress(scrollY, extent)
                        }

                        var checkpoint: Job? = null
                        setOnScrollChangeListener { _, _, y, _, _ ->
                            val extent = range
                            if (restored) {
                                reportProgress(y, extent)
                                checkpoint?.cancel()
                                checkpoint =
                                    scope.launch {
                                        delay(500)
                                        if (!released) positions.saveArticle(positionKey, scrollY, range)
                                    }
                            }
                        }
                        webViewClient =
                            object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String) {
                                    if (restored || redirecting.get() || released) return
                                    view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                                        override fun onComplete(requestId: Long) {
                                            if (released || restored || crashed || redirecting.get() || web !== view) return
                                            restored = true
                                            loaded = true
                                            val last = reflow
                                            val y = positions.restoreArticle(positionKey, range)
                                            if (last != null) {
                                                view.scrollTo(0, (range * last).toInt())
                                                reflow = null
                                            } else if (!find && y > 0 && page.anchor == null && section == null)
                                                view.scrollTo(0, y)
                                            reportProgress(view.scrollY, range)
                                        }
                                    })
                                }

                                override fun onRenderProcessGone(
                                    view: WebView,
                                    detail: RenderProcessGoneDetail,
                                ): Boolean {
                                    crashed = true
                                    return true
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    val uri = request.url
                                    if (!uri.local()) {
                                        message("External links are disabled in offline reading")
                                        return true
                                    }
                                    if (uri.entryPath() == path && uri.fragment != null) {
                                        if (request.isForMainFrame && request.hasGesture()) depart()
                                        return false
                                    }
                                    val target = uri.entryPath()
                                    if (
                                        !target.startsWith(".folio/") &&
                                            target.substringAfterLast('.').lowercase() in
                                                setOf(
                                                    "mp4",
                                                    "webm",
                                                    "mp3",
                                                    "ogg",
                                                    "m4a",
                                                    "opus",
                                                    "wav",
                                                    "flac",
                                                )
                                    ) {
                                        scope.launch {
                                            val playable =
                                                withContext(Dispatchers.IO) {
                                                    archive.playable(target)
                                                }
                                            if (playable) media = target
                                            else
                                                navigate(
                                                    Page(
                                                        page.book,
                                                        target,
                                                        target.substringAfterLast('/'),
                                                    )
                                                )
                                        }
                                        return true
                                    }
                                    if (target.startsWith(".folio/play/")) {
                                        media = target.removePrefix(".folio/play/")
                                        return true
                                    }
                                    if (target.startsWith(".folio/reference/")) {
                                        reference = target.substringAfterLast('/').toIntOrNull()?.let { references.getOrNull(it) }
                                        return true
                                    }
                                    if (target.startsWith(".folio/photo/")) {
                                        target
                                            .substringAfterLast('/')
                                            .toIntOrNull()
                                            ?.takeIf { it in photos.indices }
                                            ?.let { photo = it }
                                        return true
                                    }
                                    navigate(
                                        Page(
                                            page.book,
                                            target,
                                            target.substringAfterLast('/').replace('_', ' '),
                                            anchor = uri.fragment,
                                        )
                                    )
                                    return true
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse {
                                    val uri = request.url
                                    return runCatching {
                                            require(uri.local())
                                            if (
                                                !request.isForMainFrame &&
                                                    uri.path == "/.folio/display.ttf"
                                            ) {
                                                return WebResourceResponse(
                                                    "font/ttf",
                                                    null,
                                                    displayFont(context.resources),
                                                )
                                            }
                                            val (mime, bytes) =
                                                if (request.isForMainFrame) {
                                                    val document =
                                                        prepared.get(archive, page.book, path)
                                                    // Keep section aliases on one back-stack entry.
                                                    // Resolve only
                                                    // a single same-archive hop, without enabling
                                                    // scripts or network.
                                                    if (
                                                        section == null &&
                                                            document.mime.substringBefore(';') ==
                                                                "text/html"
                                                    ) {
                                                        val link = sectionLink(path, document.bytes)
                                                        if (link != null) {
                                                            val dest =
                                                                archive.resolveLocal(link.path)
                                                            if (
                                                                dest != path &&
                                                                    redirecting.compareAndSet(
                                                                        false,
                                                                        true,
                                                                    )
                                                            ) {
                                                                scope.launch {
                                                                    section = link.copy(path = dest)
                                                                }
                                                                return WebResourceResponse(
                                                                    "text/html",
                                                                    "UTF-8",
                                                                    "".byteInputStream(),
                                                                )
                                                            }
                                                        }
                                                    }
                                                    view.post {
                                                        if (web === view) {
                                                            references = document.references
                                                            photos = document.photos
                                                            directory = document.shelf
                                                        }
                                                    }
                                                    document.mime to document.bytes
                                                } else {
                                                    archive.mediaResponse(request)?.let {
                                                        return it
                                                    }
                                                    val key = uri.entryPath()
                                                    try {
                                                        archive.resource(key)
                                                    } catch (_: Exception) {
                                                        archive.resource(archive.resolveLocal(key))
                                                    }
                                                }
                                            val type = readerMime(mime)
                                            val content =
                                                if (type == "text/html" && request.isForMainFrame) {
                                                    styledArticle(bytes, readerStyle(dark, design))
                                                } else bytes.inputStream()
                                            WebResourceResponse(type, "UTF-8", content).apply {
                                                responseHeaders =
                                                    mapOf(
                                                        "Content-Security-Policy" to
                                                            "default-src 'none'; base-uri 'self'; form-action 'none'; media-src 'self'; img-src 'self' data:; style-src 'nonce-Rm9saW9SZWFkZXI='; font-src 'self' data:"
                                                    )
                                            }
                                        }
                                        .getOrElse {
                                            if (request.isForMainFrame)
                                                view.post { if (web === view) unavailable = true }
                                            WebResourceResponse(
                                                "text/plain",
                                                "UTF-8",
                                                404,
                                                "Missing",
                                                emptyMap(),
                                                "Unavailable offline".byteInputStream(),
                                            )
                                        }
                                }
                            }
                        loadUrl(
                            url +
                                (section?.anchor ?: page.anchor)
                                    ?.let { "#" + Uri.encode(it) }
                                    .orEmpty()
                        )
                    }
                },
                onRelease = {
                    it.released = true
                    it.onExtentChanged = null
                    if (loaded && !crashed) {
                        if (it.range > 0)
                            reflow = (it.scrollY.toFloat() / it.range).coerceIn(0f, 1f)
                        positions.saveArticle(positionKey, it.scrollY, it.range)
                    }
                    it.setOnScrollChangeListener(null as android.view.View.OnScrollChangeListener?)
                    it.destroy()
                },
                update = {
                    it.settings.serifFontFamily = if (serif) "serif" else "sans-serif"
                    it.settings.textZoom = textScale
                    if (android.os.Build.VERSION.SDK_INT >= 33)
                        it.settings.isAlgorithmicDarkeningAllowed = false
                },
            )
            if (loaded && !folio.LocalReadingFocus.current) folio.ReadingProgress { progress }
            if (!find && !folio.LocalReadingFocus.current) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (trail.isNotEmpty()) {
                        IconButton({ returnTo(trail.lastIndex) }, enabled = loaded) {
                            Icon(Icons.AutoMirrored.Outlined.Undo, "Return to previous position",
                                Modifier.semantics { stateDescription = "${(trail.lastOrNull() ?: 0f).readingOffset(100)}%" })
                        }
                    }
                    if (archive !is EpubSource)
                        IconButton({ directory = "browse" }) {
                            Icon(Icons.Outlined.LibraryBooks, "Browse collection")
                        }
                    if (compactBar || trail.isNotEmpty())
                        IconButton({ toc = true }) {
                            Icon(Icons.AutoMirrored.Outlined.List, "Contents")
                        }
                    else
                        TextButton({ toc = true }) {
                            Icon(Icons.AutoMirrored.Outlined.List, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Contents")
                        }
                    FilledTonalButton(
                        { jump = true },
                        Modifier.semantics {
                            contentDescription = "Jump to position"
                            stateDescription = "${(progress*100).toInt()}%"
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Text("${(progress*100).toInt()}%")
                    }
                    if (photos.isNotEmpty())
                        IconButton({ photo = 0 }) {
                            Icon(Icons.Outlined.PhotoLibrary, "View ${photos.size} images")
                        }
                    if (compactBar || photos.isNotEmpty() || trail.isNotEmpty())
                        IconButton({ find = true }) { Icon(Icons.Outlined.Search, "Find") }
                    else
                        TextButton({ find = true }) {
                            Icon(Icons.Outlined.Search, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Find")
                        }
                }
            }
            if (jump) {
                var fraction by remember { mutableFloatStateOf(progress) }
                AlertDialog(
                    { jump = false },
                    title = { Text("Jump to ${(fraction*100).toInt()}%") },
                    text = {
                        Column {
                            Slider(
                                fraction,
                                { fraction = it },
                                modifier =
                                    Modifier.semantics { contentDescription = "Reading position" },
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton({ fraction = 0f }) { Text("Start") }
                                TextButton({ fraction = 1f }) { Text("End") }
                            }
                            if (trail.isNotEmpty()) {
                                HorizontalDivider()
                                Text("Previous positions", Modifier.padding(top = 12.dp),
                                    style = MaterialTheme.typography.labelLarge)
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    trail.indices.reversed().forEach { index ->
                                        val percent = trail[index].readingOffset(100)
                                        TextButton({ returnTo(index) }) { Text("↶ $percent%") }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton({
                            depart(fraction)
                            web?.let { it.scrollTo(0, fraction.readingOffset(it.range)) }
                            jump = false
                        }) {
                            Text("Jump")
                        }
                    },
                    dismissButton = { TextButton({ jump = false }) { Text("Cancel") } },
                )
            }
            val openTab = folio.LocalNewTab.current
            preview?.let { target ->
                val snippet by
                    produceState<String?>(null, target) {
                        value =
                            withContext(Dispatchers.IO) {
                                runCatching {
                                        val dest = archive.canonical(target.path)
                                        prepared.preview(archive, page.book, dest)
                                    }
                                    .getOrDefault("")
                            }
                    }
                AlertDialog(
                    { preview = null },
                    title = { Text(target.title, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                    text = {
                        val body = snippet
                        if (body == null) LinearProgressIndicator()
                        else
                            Text(
                                body.ifBlank { "No preview available." },
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                            )
                    },
                    confirmButton = {
                        TextButton({
                            preview = null
                            navigate(target)
                        }) {
                            Text("Open article")
                        }
                    },
                    dismissButton = {
                        if (openTab != null)
                            TextButton({
                                preview = null
                                openTab(target)
                            }) {
                                Text("New tab")
                            }
                        else TextButton({ preview = null }) { Text("Close") }
                    },
                )
            }
            if (passages) {
                folio.PassageDialog(
                    load = {
                        val bytes = withContext(Dispatchers.IO) {
                            prepared.get(archive, page.book, path).bytes
                        }
                        folio.readingBlocks(path, bytes)
                    },
                    close = { passages = false },
                ) {
                    passages = false
                    depart()
                    term = it.contextPhrase
                    fallback = it.match.takeIf { value -> value.isNotEmpty() && value != term }
                    find = true
                }
            }
            if (toc) {
                var filter by androidx.compose.runtime.saveable.rememberSaveable(path) { mutableStateOf("") }
                val headings by
                    produceState<List<SectionHeading>?>(null, path) {
                        value =
                            withContext(Dispatchers.IO) {
                                runCatching {
                                        val data = prepared.get(archive, page.book, path).bytes
                                        require(data.size <= 6_000_000)
                                        articleHeadings(data.decodeToString())
                                    }
                                    .getOrDefault(emptyList())
                            }
                    }
                val rows = headings.orEmpty()
                val parents = remember(rows) { rows.sectionParents() }
                val query = remember(filter) { SectionSearch(filter) }
                val filtered by key(rows, query) {
                    produceState<List<Int>?>(null) {
                        value = withContext(Dispatchers.Default) {
                            rows.indices.filter { query.matches(rows[it].title, parents[it]) }
                        }
                    }
                }
                val sections = filtered.orEmpty()
                val outlineState = rememberLazyListState()
                LaunchedEffect(filter) { outlineState.scrollToItem(0) }
                AlertDialog(
                    { toc = false },
                    title = {
                        Column {
                            Text("Contents")
                            if (headings.orEmpty().size > 5)
                                OutlinedTextField(
                                    filter,
                                    { filter = it },
                                    singleLine = true,
                                    label = { Text("Find a section") },
                                    textStyle = MaterialTheme.typography.bodyLarge,
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                        imeAction = androidx.compose.ui.text.input.ImeAction.Done
                                    ),
                                    trailingIcon = if (filter.isEmpty()) null else {
                                        {
                                            IconButton({ filter = "" }) {
                                                Icon(Icons.Outlined.Close, "Clear section search")
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                    shape = RoundedCornerShape(18.dp),
                                )
                        }
                    },
                    text = {
                        LazyColumn(state = outlineState) {
                            if (filter.isBlank()) item {
                                TextButton({
                                    depart(0f)
                                    web?.scrollTo(0, 0)
                                    toc = false
                                }) {
                                    Text("Top of page")
                                }
                                TextButton({ toc = false; passages = true }) { Text("Key passages") }
                            }
                            if (headings == null || filtered == null) item { LinearProgressIndicator() }
                            if (headings?.isEmpty() == true)
                                item {
                                    Text(
                                        "No section links in this article. Use Find to jump to a phrase."
                                    )
                                }
                            if (filter.isNotBlank() && filtered != null) item {
                                Text(
                                    when (sections.size) {
                                        0 -> "No matching sections"
                                        1 -> "1 matching section"
                                        else -> "${sections.size} matching sections"
                                    },
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            items(sections) { index ->
                                val (title, level, anchor) = rows[index]
                                val major = level <= 2
                                Column(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            depart()
                                            if (anchor.isBlank()) {
                                                term = title
                                                find = true
                                            } else web?.loadUrl(url + "#" + Uri.encode(anchor))
                                            toc = false
                                        }
                                        .heightIn(min = 50.dp)
                                        .padding(
                                            start = if (filter.isNotBlank()) 0.dp else ((level - 2).coerceAtLeast(0) * 10).dp,
                                            top = 10.dp,
                                            bottom = 10.dp,
                                        ),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    if (filter.isNotBlank() && parents[index].isNotEmpty())
                                        Text(query.marked(parents[index]), style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        query.marked(title),
                                        color =
                                            if (major) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface,
                                        fontWeight =
                                            if (major) FontWeight.SemiBold else FontWeight.Normal,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    if (anchor.isBlank()) Text("Find heading text", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton({ toc = false }) { Text("Close") } },
                )
            }
        }
    }
}

// Only our reader stylesheet is enabled. Desktop sidebars and fixed widths otherwise
// leave some ZIM collections with just a few characters of usable width on phones.
private fun readerStyle(dark: Boolean, design: folio.ReadingDesign) =
    """
<style nonce="Rm9saW9SZWFkZXI=">
@font-face {font-family:FolioDisplay;src:url("https://folio.invalid/.folio/display.ttf") format("truetype");font-weight:650;font-display:swap;}
html { color-scheme:${if(dark) "dark" else "light"}; }
body { max-width:42rem; padding:0 ${design.inset}px 4rem; margin:auto; line-height:${design.leading};
       overflow-wrap:anywhere; font-family:serif; font-size:1.12rem;
       background:${design.paper.resolve(dark).bg}; color:${design.paper.resolve(dark).ink}; }
a { color:${if(dark) "#8ee2bd" else "#075a48"}; text-decoration:underline; text-underline-offset:.15em; }
h1,h2,h3 { font-family:FolioDisplay,serif; font-weight:650; line-height:1.16; margin:1.25em 0 .45em; scroll-margin-top:1rem; }
h1 { font-size:1.98em; margin:.75em 0 .55em; letter-spacing:-.025em; }
h2 { font-size:1.52em; border-top:1px solid #76988b66; padding-top:.85em; }
p { margin:.95em 0; }
sup.reference { font: .68em sans-serif; vertical-align:super; }
sup.reference a { text-decoration:none; }
blockquote { border-inline-start:3px solid #619988; padding-inline-start:1em; }
.mw-empty-elt, .mw-kartographer-map, .mw-indicators { display:none; }
details.folio-captions {font: .9rem/1.5 sans-serif; margin:.7rem 0; color:${if(dark) "#8ee2bd" else "#075a48"};}
details.folio-captions summary { cursor:pointer; padding:.8rem 1rem; background:#51977719;border-radius:14px;font-weight:bold; }
details.folio-captions figure { padding:0 .75rem; }
details.folio-facts { font: .93rem/1.5 sans-serif; margin:1.1rem auto; background:#51977724; border-radius:14px; }
details.folio-facts > summary { color:${if(dark) "#8ee2bd" else "#075a48"}; padding:.9rem 1rem; font-weight:bold; cursor:pointer; }
details.folio-facts > table { padding:0 .7em .7em; }
figure,blockquote { margin:1em 0; }
.folio-lead {display:block;position:relative;overflow:hidden;border-radius:18px;background:#5197771a}
.folio-lead img {width:100%;height:11rem;display:block;object-fit:cover}
.folio-lead span {position:absolute;right:12px;bottom:12px;color:white;background:#0d201ee6;font:600 .85rem/1.5 sans-serif;padding:.4em .9em;border-radius:24px}
figure.folio-plate {margin:1.5rem auto;float:none;width:auto;max-width:100%}
figure.folio-plate img {display:block;margin:auto;border-radius:14px}
.folio-photo {position:relative;display:inline-block;max-width:100%;vertical-align:middle}
figure.folio-plate .folio-photo {display:block;width:fit-content;margin:auto}
.folio-photo::after {content:"⤢";position:absolute;bottom:8px;right:8px;color:white;background:#0d201ed9;border-radius:50%;font:20px/36px sans-serif;text-align:center;width:36px}
figure.folio-plate figcaption {padding:.75em .3em;border-bottom:1px solid #76988b55}
figcaption { font: .86rem/1.45 sans-serif; opacity:.8; }
img,video,svg { max-width:100%; height:auto; }
pre,table { display:block; max-width:100%; overflow-x:auto; font-size:.9em; }
table { border-collapse:collapse; }
td,th { border:1px solid #8886; padding:.35em; }
ul,ol { padding-left:1.4em; }
.preview-warning,.mw-editsection,.noprint,.navbox,.metadata,.zim_info,.zim_up {display:none}
.zim_epub a {display:inline-block; font:600 .92rem/1.5 sans-serif; text-decoration:none; background:#51977720; padding:.65rem 1rem; border-radius:2rem; margin-top:1rem}
audio,video {display:block; width:100%; border-radius:16px; margin:1rem auto; background:#102e29}
video {aspect-ratio:16/9; object-fit:contain}
#speaker_img {max-width:7rem;border-radius:100%}
.folio-player {background:#102e29;border-radius:18px;display:block;position:relative;overflow:hidden;margin:1.25rem 0;min-height:5rem}
.folio-player img {width:100%;display:block;aspect-ratio:16/9;object-fit:cover}
.folio-player span {position:absolute;bottom:14px;left:14px;background:#ffda98;color:#102e29;font:600 1rem/1.6 sans-serif;padding:.65rem 1.15rem;border-radius:3rem}
.folio-player span::before {content:"▶ ";font-size:.85em}
.folio-credit {font:600 1rem/1.4 sans-serif; color:${if(dark) "#8ee2bd" else "#075a48"};margin:1.4rem 0 .3rem}
.folio-credit + h1 {margin-top:.2em}
.folio-languages summary {cursor:pointer;padding:1rem;border-radius:14px;background:#51977721;font:600 .95rem sans-serif}
.folio-qa #question-header h1 a {color:inherit;text-decoration:none}
.folio-qa #question-header + div {font:.86rem/1.5 sans-serif; opacity:.82; margin-bottom:1rem}
.folio-qa .js-vote-count {display:inline-block;background:#51977721;padding:.3em .8em;border-radius:20px}
.folio-transcript p {margin:1.25em 0}
pre:empty {display:none}
pre {box-sizing:border-box; padding:1rem; border-radius:14px; background:#0e302c; color:#effbf0; line-height:1.55; tab-size:3}
:not(pre)>code,kbd {font-size:.89em; background:#51977721; border-radius:.35em; padding:.1em .22em}
pre code {background:none; padding:0; color:inherit}
dt {font-weight:650; margin-top:1em} dd {margin:.45em 0 1em 1em}
table {font: .94rem/1.5 sans-serif; margin-block:1em} th {background:#51977724; text-align:start}
tr:nth-child(even) {background:#5197770e}
table.folio-data {border-collapse:separate; border-spacing:0}
.folio-data tr > * {min-width:7em; box-sizing:border-box}
.folio-data tr > th:not(:first-child) {overflow-wrap:break-word; word-break:normal}
@media (min-width: 320px) {
 .folio-data tr > :first-child {position:sticky; inset-inline-start:0; z-index:1;
    min-width:min(27vw, 10em); max-width:min(36vw, 14em); white-space:normal; font-weight:600;
    background:${design.paper.resolve(dark).bg}; border-inline-end:2px solid #619988}
}
.folio-qa .answer,.folio-qa .s-post-summary {border-top:1px solid #76988b66;margin-top:1.25em;padding-top:.4em}
.folio-qa .accepted-answer {border-inline-start:4px solid #399375; padding-inline:1rem; background:#51977712; border-radius:8px}
.folio-qa .answer h3 {margin-top:.5rem}
.folio-qa .post-signature,.folio-qa .comments,.folio-qa .js-vote-count {font:.9rem/1.55 sans-serif}
.folio-qa .js-vote-count::after {content:" votes"}
.folio-qa .post-tag {display:inline-block; font:.85rem/1.5 sans-serif; background:#51977720; padding:.25em .6em; border-radius:.5em; margin:.2em}
.folio-qa .comments {border-inline-start:2px solid #76988b55; padding-inline-start:.8rem}
.folio-qa .comments:empty,.folio-qa .svg-icon {display:none}
.folio-qa .s-post-summary--content-title {font-size:1.12em}
a:focus-visible,summary:focus-visible {outline:3px solid #d79039; outline-offset:3px}
:target {background-color:#dfae4840;scroll-margin-top:1rem}
</style>
"""
