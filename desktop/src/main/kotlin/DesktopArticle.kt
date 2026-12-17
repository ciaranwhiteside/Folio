import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import kotlinx.coroutines.*

internal val LocalDesktopPositions = staticCompositionLocalOf { Desktop.positions }
internal val LocalDesktopTracking = staticCompositionLocalOf<Boolean?> { null }

@Composable
internal fun DesktopArticle(
    file: File, page: Page, zoom: Int, navigate: (Page) -> Unit,
    tools: @Composable () -> Unit = {},
) {
    key(file, page.book, page.path) { ArticleBody(file, page, zoom, navigate, tools) }
}

internal fun articlePositionKey(page: Page, prefix: String = "") =
    "offset-zim-" +
        java.util.UUID.nameUUIDFromBytes(listOf(page.copy(title = "", path = prefix + page.path)).encode().encodeToByteArray())

internal fun restoreArticlePosition(raw: String?, size: Int): Pair<Int, Int> {
    val parts = raw.orEmpty().split(':', limit = 3)
    val index = parts.first().toIntOrNull()?.takeIf { it in 0 until size } ?: return 0 to 0
    return index to (parts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0)
}

@Composable
private fun ArticleBody(file: File, page: Page, zoom: Int, navigate: (Page) -> Unit, tools: @Composable () -> Unit) {
    val content by
        produceState<List<ArticleBlock>?>(null, file, page.path) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching {
                            file.source {
                                val path = it.canonical(page.path)
                                val (mime, data) = it.resource(path)
                                when {
                                    mime.startsWith("image/") ->
                                        listOf(ArticleBlock("img", emptyList(), path))
                                    mime.contains("html") ->
                                        resolvedBlocks(path, data, null) { dest ->
                                            val canonical = it.canonical(dest)
                                            canonical to it.resource(canonical).second
                                        }
                                    else -> emptyList()
                                }
                            }
                        }
                        .getOrDefault(emptyList())
                }
        }
    val blocks = content
    if (blocks == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (blocks.isEmpty()) {
        Column(Modifier.padding(24.dp)) {
            tools()
            Text("No readable text on this page.", style = MaterialTheme.typography.titleMedium)
            if (file.kind == "zim") {
                Text("Browse the archive’s title index to open an article directly.")
                ArchiveIndex(file, page, navigate)
                InteractiveButton(file, page)
            }
        }
        return
    }
    ReportDocumentText(blocks, page.path, page.title) {
        withContext(Dispatchers.Default) {
            blocks.asSequence().map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        }
    }
    val design = LocalReadingDesign.current
    val tracking = LocalDesktopTracking.current != false
    val prefix = LocalDocumentPrefix.current
    val ref = remember(page, prefix) { articlePositionKey(page, prefix) }
    val positions = if (tracking) LocalDesktopPositions.current else null
    val session = remember(ref) { positions?.open(page.book) }
    val saved = remember(ref) {
        val legacy = "offset-zim-" + java.util.UUID.nameUUIDFromBytes(listOf(page).encode().encodeToByteArray())
        // Chapter paths such as "index.xhtml" recur across books in a ZIM.
        session?.restore(ref) ?: if (prefix.isEmpty()) session?.restore(legacy) else null
    }
    val start = remember(saved) { restoreArticlePosition(saved, blocks.size) }
    val anchor = saved?.takeIf { page.anchor.isNullOrBlank() && page.findPassage.isBlank() && it.count { c -> c == ':' } == 2 }
    val state = rememberLazyListState(start.first, if (anchor != null) 0 else start.second)
    val scope = rememberCoroutineScope()
    val viewport = remember(state) { ArticleViewport(state, anchor, scope) }
    if (tracking) SaveArticlePosition(viewport, session, ref)
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.roundToPx() }
    var reference by remember(page) { mutableStateOf<String?>(null) }
    reference?.let { ReferenceDialog(it) { reference = null } }
    fun jump(anchor: String?) {
        if (anchor.isNullOrBlank()) return
        val target = blocks.indexOfFirst { it.anchor == anchor }
        if (target >= 0) scope.launch { state.animateScrollToItem(target) }
    }
    LaunchedEffect(page.anchor, blocks) { jump(page.anchor) }
    var find by remember(blocks, page.findPassage) { mutableStateOf(page.findPassage) }
    val pictures = remember(blocks) { blocks.filter { it.image != null }.distinctBy { it.image } }
    var photo by remember(blocks) { mutableIntStateOf(-1) }
    if (photo in pictures.indices) ArticlePhoto(file, pictures, photo, { photo = it }, { photo = -1 })
    val primary = MaterialTheme.colorScheme.primary
    val phrase = remember(find) { DesktopPhrase(find) }
    val scrolls = remember(blocks) { mutableMapOf<Int, ScrollState>() }
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        DesktopOutline(blocks, state, find, { find = it }, page.findPassage) {
            tools()
            if (file.kind == "zim") {
                ArchiveIndex(file, page, navigate)
                InteractiveButton(file, page)
            }
        }
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            state,
            contentPadding = PaddingValues(design.inset.dp),
        ) {
            itemsIndexed(blocks) { index, block ->
                if (index > 0 && (block.row?.index ?: 0) == 0) Spacer(Modifier.height(14.dp))
                val src = block.image
                if (src != null) {
                    val bitmap by
                        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, src) {
                            value = articleImage(file, src, 1600)
                        }
                    bitmap?.let { image ->
                        Image(image, block.text.ifBlank { block.caption.ifBlank { "Article image" } },
                            Modifier.fillMaxWidth().heightIn(max = 440.dp).clickable(onClickLabel = "View full image") {
                                photo = pictures.indexOfFirst { it.image == src }
                            })
                    }
                        ?: Text(block.text, style = MaterialTheme.typography.bodySmall)
                } else {
                    val heading = block.tag in listOf("h1", "h2", "h3", "h4", "h5", "h6")
                    val size =
                        zoom *
                            when (block.tag) {
                                "h1" -> .34f
                                "h2" -> .26f
                                "figcaption",
                                "td" -> .15f
                                else -> .19f
                            }
                    val search = find
                    fun annotated(spans: List<ArticleSpan>) = buildAnnotatedString {
                        for (span in spans) {
                            val ref = span.link
                            if (ref == null) append(span.text)
                            else
                                withLink(
                                    LinkAnnotation.Clickable(
                                        ref,
                                        TextLinkStyles(
                                            style =
                                                SpanStyle(
                                                    color = primary,
                                                    textDecoration =
                                                        androidx.compose.ui.text.style
                                                            .TextDecoration
                                                            .Underline,
                                                )
                                        ),
                                    ) {
                                        val dest = ref.substringBefore('#')
                                        val anchor = ref.substringAfter('#', "").ifBlank { null }
                                        if (span.reference != null) reference = span.reference
                                        else if (dest == page.path && anchor != null) jump(anchor)
                                        else
                                            navigate(
                                                Page(page.book, dest, span.text, anchor = anchor)
                                            )
                                    }
                                ) {
                                    append(span.text)
                                }
                        }
                        if (search.isNotBlank()) {
                            for (range in phrase.ranges(spans.joinToString("") { it.text })) {
                                addStyle(searchMarker, range.first, range.last + 1)
                            }
                        }
                    }
                    val row = block.row
                    if (row != null) {
                        ArticleTableRow(
                            row,
                            scrolls.getOrPut(row.table) { ScrollState(0) },
                            zoom,
                            ::annotated,
                        )
                    } else {
                        val content = annotated(block.spans)
                        SelectionContainer {
                            Text(
                                content,
                                onTextLayout = { viewport.layout(index, it, if (index > 0) gap else 0) },
                                modifier =
                                    if (heading) Modifier.semantics { heading() } else Modifier,
                                fontFamily =
                                    when {
                                        heading -> FontFamily.SansSerif
                                        block.tag == "pre" -> FontFamily.Monospace
                                        else ->
                                            if (LocalUseSerif.current) FontFamily.Serif
                                            else FontFamily.SansSerif
                                    },
                                fontWeight = if (heading) FontWeight.Bold else FontWeight.Normal,
                                fontSize = size.sp,
                                lineHeight = (size * if (heading) 1.22f else design.leading).sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
