package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun tagsIn(text: String): Set<String> = buildSet {
    text.forEachIndexed { i, ch ->
        if (ch == '#' && (i == 0 || text[i - 1].isWhitespace())) {
            var end = i + 1
            while (
                end < text.length &&
                    (text[end].isLetterOrDigit() || text[end] == '_' || text[end] == '-')
            ) end++
            if (end - i in 2..41 && text[i + 1].isLetterOrDigit())
                add(text.substring(i, end).lowercase())
        }
    }
}

private val portableZim = Regex("zim-[a-f0-9]{32}")

// Only reconnect unique UUIDs. Never merge two existing notes for the same path.
internal fun reconnectPages(
    saved: List<Page>,
    books: Map<String, Book>,
): Map<Pair<String, String>, String> {
    val waiting =
        saved.filter { it.book !in books && portableZim.matches(it.book.removePrefix("link-")) }
    if (waiting.isEmpty()) return emptyMap()
    val candidates = books.values.groupBy { it.archiveId.ifEmpty { it.id.removePrefix("link-") } }
    val occupied = saved.mapTo(hashSetOf()) { it.book to it.path }
    return buildMap {
        for (page in waiting) {
            val id = candidates[page.book.removePrefix("link-")]?.singleOrNull()?.id ?: continue
            if (occupied.add(id to page.path)) put(page.book to page.path, id)
        }
    }
}

// A restored external page can share a collection ID with a bundled guide.
// Only a known guide path can be read as one of its pages.
private fun Map<String, Book>.sourceFor(page: Page): Book? {
    val book = this[page.book] ?: return null
    if (book.pages.isNotEmpty() && guides.any { it === book } && book.pages.none { it.path == page.path })
        return null
    return book
}

internal fun savedSources(
    saved: List<Page>,
    books: Map<String, Book>,
    previous: Map<String, String>,
) = buildMap {
    for (page in saved) {
        val book = books.sourceFor(page)
        val title = book?.title ?: previous[page.book] ?: continue
        if (book == null || page.book !in this) put(page.book, title)
    }
}

// An Undo action can outlive the result row that launched the editor.
internal fun undoNoteTarget(
    deleted: Page,
    saved: List<Page>,
    notes: List<Page>,
    editing: Page?,
): Page? {
    if (editing != null) return null
    fun samePage(page: Page) = page.book == deleted.book && page.path == deleted.path
    if (notes.any(::samePage)) return null
    return saved.firstOrNull(::samePage)
}

internal fun notebookEntries(
    pages: List<Page>,
    books: Map<String, Book>,
    previous: Map<String, String>,
    annotations: Map<Pair<String, String>, Page>,
    history: Boolean,
    checkpoint: () -> Unit = {},
): List<Clip> =
    pages.mapIndexedNotNull { index, page ->
        if (index % 128 == 0) checkpoint()
        val book = books.sourceFor(page)
        if (history && book == null) return@mapIndexedNotNull null
        Clip(
            page,
            book?.title ?: previous[page.book] ?: "Unknown collection",
            annotations[page.book to page.path]?.title.orEmpty(),
            book != null,
            linkedPdf = isDocumentId(page.book) && book != null &&
                (book.info.endsWith(" · PDF") || book.info.startsWith("PDF · ") || book.info == "PDF"),
        )
    }

internal data class Clip(
    val page: Page,
    val source: String,
    val note: String,
    val available: Boolean = true,
    val linkedPdf: Boolean = false,
) {
    fun canFindQuote(pdfSearch: Boolean) = available && guides.none { it.id == page.book } &&
        (pdfSearch || (!linkedPdf && DocumentRoute.parse(page.path)?.format != "pdf"))

    val displayTitle = page.notebookTitle()
    val tags = tagsIn(note)

    fun matches(query: String, filter: String) = matches(NotebookQuery(query), filter)

    fun matches(query: NotebookQuery, filter: String): Boolean {
        if (filter == "missing" && available) return false
        if (filter == "notes" && note.isBlank() || filter.startsWith("#") && filter !in tags)
            return false
        return query.matches(displayTitle, source, note, tags)
    }
}

internal class PreparedNotebook(val entries: List<Clip>, checkpoint: () -> Unit = {}) {
    val labels = buildMap {
        val tags = mutableSetOf<String>()
        var notes = 0
        var missing = 0
        this@PreparedNotebook.entries.forEachIndexed { index, clip ->
            if (index % 128 == 0) checkpoint()
            if (clip.note.isNotBlank()) notes++
            if (!clip.available) missing++
            tags.addAll(clip.tags)
        }
        put("", "All · " + this@PreparedNotebook.entries.size)
        if (notes > 0) put("notes", "Notes · $notes")
        if (missing > 0) put("missing", "Unavailable · $missing")
        tags.sorted().forEach { put(it, it) }
    }
    val filters = labels.keys.toList()

    fun results(search: NotebookQuery, selected: String, checkpoint: () -> Unit = {}): List<Clip> {
        if (search.empty && selected.isEmpty()) return entries
        return entries.filterIndexed { index, clip ->
            if (index % 128 == 0) checkpoint()
            clip.matches(search, selected)
        }
    }
}

// Remember page boundaries only. Going back never retains previous result lists.
internal class QuoteCursor(val row: Int = 0, val index: Int = 0, val previous: QuoteCursor? = null) {
    val number: Int = (previous?.number ?: 0) + 1
}
internal data class QuotePage(val hits: List<Pair<Clip, String>>, val next: QuoteCursor?)

internal fun quotePage(entries: List<Clip>, query: String, cursor: QuoteCursor = QuoteCursor(), check: () -> Unit = {}): QuotePage {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()
    val hits = mutableListOf<Pair<Clip, String>>()
    for (i in cursor.row until entries.size) {
        if ((i - cursor.row) % 64 == 0) check()
        val clip = entries[i]
        if ('“' !in clip.note) continue
        val quotes = savedQuotes(clip.note)
        val start = if (i == cursor.row) cursor.index else 0
        for (j in start until quotes.size) {
            val quote = quotes[j]
            if (!words.all { quote.contains(it, true) }) continue
            if (hits.size == 50) return QuotePage(hits, QuoteCursor(i, j, cursor))
            hits.add(clip to quote)
        }
    }
    return QuotePage(hits, null)
}

@Composable
private fun SavedQuotes(rows: List<Clip>, supportsPdf: Boolean, close: () -> Unit, open: (Page) -> Unit) {
    var query by remember { mutableStateOf("") }
    val marker = remember(query) { NotebookQuery(query) }
    var cursor by remember(rows, query) { mutableStateOf(QuoteCursor()) }
    val page = notebookWork(rows.size, rows, query, cursor) { quotePage(rows, query, cursor, it) }
    AlertDialog(
        onDismissRequest = close,
        title = {
            Column {
                Text("Saved quotes")
                if (cursor.previous != null || page?.next != null)
                    Text("Page ${cursor.number}", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        },
        text = {
            Column {
                SearchBox(query, { query = it.take(200) }, Modifier.fillMaxWidth(), hint = "Search quote text")
                if (page == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (page.hits.isEmpty()) Text(
                    if (query.isBlank()) "No standalone quotations in these notes." else "No matching quotes",
                    Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
                else key(query, cursor) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(page.hits) { (clip, quote) ->
                            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(clip.displayTitle, style = MaterialTheme.typography.titleSmall)
                                    Text(clip.source, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    androidx.compose.foundation.text.selection.SelectionContainer {
                                        Text(marker.marked(quote, note = true), Modifier.padding(vertical = 8.dp), fontFamily = LocalDisplay.current,
                                            style = MaterialTheme.typography.bodyLarge)
                                    }
                                    if (clip.available) {
                                        val find = clip.canFindQuote(supportsPdf)
                                        TextButton({
                                            close()
                                            open(if (find) clip.page.copy(findPassage = quote) else clip.page)
                                        }) { Text(if (find) "Find in source" else "Open source") }
                                    } else Text("Source unavailable. Add the original file to your library to open this quote.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Close") } },
        dismissButton = {
            FlowRow {
                cursor.previous?.let { previous -> TextButton({ cursor = previous }) { Text("Previous") } }
                page?.next?.let { next -> TextButton({ cursor = next }) { Text("Next") } }
            }
        },
    )
}

// A fresh state per request keeps a previous query's results out of the export action.
@Composable
private fun <T : Any> notebookWork(size: Int, vararg keys: Any?, work: (() -> Unit) -> T): T? {
    if (size <= 128) return remember(*keys) { work {} }
    var result by remember(*keys) { mutableStateOf<T?>(null, referentialEqualityPolicy()) }
    LaunchedEffect(*keys) {
        result = withContext(Dispatchers.Default) { work { ensureActive() } }
    }
    return result
}

@Composable
internal fun prepareNotebook(
    pages: List<Page>,
    books: Map<String, Book>,
    previous: Map<String, String>,
    annotations: Map<Pair<String, String>, Page>,
    history: Boolean,
) = notebookWork(pages.size, pages, books, previous, annotations, history) { checkpoint ->
    PreparedNotebook(notebookEntries(pages, books, previous, annotations, history, checkpoint), checkpoint)
}

@Composable
internal fun Notebook(
    platform: Platform,
    notebook: PreparedNotebook?,
    history: Boolean,
    tracking: Boolean,
    query: String,
    filter: String,
    change: (String) -> Unit,
    choose: (String) -> Unit,
    scroll: LazyListState,
    open: (Page) -> Unit,
    edit: (Page) -> Unit,
    savedKeys: Set<Pair<String, String>>,
    toggle: (Page) -> Unit,
    browse: () -> Unit,
    preferences: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val save = if (history) null else platform.rememberNotebookSaver(NotebookFormat.Markdown)
    val references = if (history) null else platform.rememberNotebookSaver(NotebookFormat.References)
    val epubSaver = if (history) null else platform.rememberEpubSaver()
    val guideSaver = if (history) null else platform.rememberNotebookSaver(NotebookFormat.Guide)
    val quotesSaver = if (history) null else platform.rememberNotebookSaver(NotebookFormat.Quotes)
    val csl = if (history) null else platform.rememberNotebookSaver(NotebookFormat.Csl)
    val bib = if (history) null else platform.rememberNotebookSaver(NotebookFormat.BibTeX)
    var quoteSource by remember(notebook, query, filter) { mutableStateOf<Clip?>(null) }
    quoteSource?.let { clip ->
        val quotes = remember(clip) { savedQuotes(clip.note) }
        AlertDialog(
            onDismissRequest = { quoteSource = null },
            title = { Text("Find a quote") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Text(clip.displayTitle, style = MaterialTheme.typography.labelLarge, color = c.primary)
                    }
                    items(quotes) { quote ->
                        Surface(
                            onClick = {
                                quoteSource = null
                                open(clip.page.copy(findPassage = quote))
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = c.surfaceContainerHigh,
                        ) {
                            Text(quote, Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ quoteSource = null }) { Text("Cancel") } },
        )
    }
    var selection by remember { mutableStateOf<List<Clip>?>(null) }
    if (notebook == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Loading pages" })
        return
    }
    val entries = notebook.entries
    val labels = notebook.labels
    val selected = filter.takeIf { it in labels }.orEmpty()
    LaunchedEffect(selected, filter) { if (selected != filter) choose(selected) }
    val search = remember(query) { NotebookQuery(query) }
    val matches = if (search.empty && selected.isEmpty()) entries
        else notebookWork(entries.size, notebook, search, selected) { notebook.results(search, selected, it) }
    val rows = matches.orEmpty()
    var browsingQuotes by remember(notebook, query, filter) { mutableStateOf(false) }
    if (browsingQuotes && matches != null)
        SavedQuotes(rows, platform.supportsPdfSearch, { browsingQuotes = false }, open)
    val snapshot = selection
    if (snapshot != null && save != null) {
        var guideTitle by remember { mutableStateOf("") }
        var includeNotes by remember { mutableStateOf(false) }
        var format by remember { mutableStateOf(NotebookFormat.Markdown) }
        val guideSelection = remember { ExportSelection() }
        val citationSelection = remember { ExportSelection() }
        var reviewing by remember { mutableStateOf(false) }
        val guide = format == NotebookFormat.Guide || format == NotebookFormat.Epub
        val citations = format == NotebookFormat.References || format == NotebookFormat.BibTeX || format == NotebookFormat.Csl
        if (reviewing && citations) {
            ExportReview(citationSelection, snapshot, format.label, false, true, { reviewing = false }) { selected ->
                selection = null
                when (format) {
                    NotebookFormat.References -> references?.invoke { selected().writeReferences(it) }
                    NotebookFormat.Csl -> csl?.invoke { selected().writeCsl(it) }
                    NotebookFormat.BibTeX -> bib?.invoke { selected().writeBibTeX(it) }
                    else -> error("Unexpected citation format")
                }
            }
        } else if (reviewing && guide) {
            ExportReview(guideSelection, snapshot, guideTitle, includeNotes, false, { reviewing = false }) { selected ->
                val heading = guideTitle
                val privateNotes = includeNotes
                selection = null
                if (format == NotebookFormat.Epub) epubSaver?.invoke(guideBook(heading, privateNotes, selected))
                else guideSaver?.invoke { out -> selected().writeGuide(out, heading, privateNotes) }
            }
        } else AlertDialog(
            onDismissRequest = { selection = null },
            title = { Text("Export " + clipCount(snapshot.size)) },
            text = {
                val totals = notebookWork(snapshot.size, snapshot) { check ->
                    var count = 0
                    var quotes = 0
                    var pages = 0
                    snapshot.forEachIndexed { index, clip ->
                        if (index % 128 == 0) check()
                        if (clip.note.isNotBlank()) {
                            count++
                            val found = clip.exportQuotes().count()
                            if (found > 0) pages++
                            quotes += found
                        }
                    }
                    Triple(count, quotes, pages)
                }
                val notes = totals?.first
                val detail =
                    when (notes) {
                        null -> " and any private notes"
                        0 -> ""
                        1 -> " plus 1 private note"
                        else -> " plus $notes private notes"
                    }
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    for (option in NotebookFormat.entries) {
                        if (option == NotebookFormat.Epub && epubSaver == null) continue
                        if (option == NotebookFormat.Guide && guideSaver == null) continue
                        if (option == NotebookFormat.Quotes && (quotesSaver == null || totals == null || totals.second == 0)) continue
                        if (option == NotebookFormat.References && references == null) continue
                        if (option == NotebookFormat.Csl && csl == null) continue
                        if (option == NotebookFormat.BibTeX && bib == null) continue
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .selectable(format == option, role = Role.RadioButton) { format = option },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(format == option, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(when (option) {
                                NotebookFormat.Markdown -> "Notebook (Markdown)"
                                NotebookFormat.Guide -> "Reading guide (HTML)"
                                NotebookFormat.Epub -> "Reading guide (EPUB)"
                                NotebookFormat.Quotes -> "Quotes only (Markdown)"
                                else -> "References (${option.label})"
                            })
                        }
                    }
                    if (guide) {
                        OutlinedTextField(
                            guideTitle, { guideTitle = it.take(100).trimEnd { c -> c.isHighSurrogate() } },
                            label = { Text("Guide title (optional)") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(includeNotes, role = Role.Checkbox) { includeNotes = it },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(includeNotes, null)
                            Spacer(Modifier.width(12.dp))
                            Text("Include private notes and tags", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(
                        if (guide) {
                            if (includeNotes) "Anyone with the file can read all selected notes and tags. Full articles are omitted."
                            else "Offline page titles, collections and standalone quotes, including ones you typed. Other notes and full articles are omitted."
                        } else if (format == NotebookFormat.Quotes && totals != null) {
                            val quantity = if (totals.second == 1) "1 quote" else "${totals.second} quotes"
                            "$quantity from ${clipCount(totals.third)} with titles and collections. Includes every standalone line in a single pair of curly double quotes, even those you typed yourself."
                        } else if (format != NotebookFormat.Markdown) "Titles and PDF viewer page numbers when available. Private notes and tags stay in Folio. Check printed page numbers, authors and dates before citing."
                        else "Includes page titles and collection names$detail.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton({
                    if (!guide && !citations) selection = null
                    when (format) {
                        NotebookFormat.Guide, NotebookFormat.Epub -> reviewing = true
                        NotebookFormat.Quotes -> quotesSaver?.invoke { out -> snapshot.writeQuotes(out) }
                        NotebookFormat.Markdown -> save { out -> snapshot.writeMarkdown(out) }
                        NotebookFormat.References, NotebookFormat.Csl, NotebookFormat.BibTeX -> reviewing = true
                    }
                }) {
                    Text(if (guide) "Review guide" else if (citations) "Review references" else "Choose file")
                }
            },
            dismissButton = { TextButton({ selection = null }) { Text("Cancel") } },
        )
    }
    LazyColumn(state = scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
        if (history && !tracking)
            item {
                TextButton(preferences, Modifier.padding(horizontal = 14.dp)) {
                    Text("History paused · Change settings")
                }
            }
        if (entries.isEmpty())
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Landscape(
                        if (history) "sky" else "earth",
                        Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(22.dp)),
                        true,
                    )
                    Text(
                        if (history) "Your reading history" else "Keep a field notebook",
                        Modifier.padding(top = 24.dp),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        if (history)
                            "When history is on, the last 150 articles you visit appear here."
                        else
                            "Bookmark an article or add a private note. Use #tags in notes to group ideas across collections.",
                        Modifier.padding(vertical = 14.dp),
                        color = c.onSurfaceVariant,
                    )
                    Button(browse, Modifier.heightIn(min = 48.dp)) { Text("Browse library") }
                }
            }
        else {
            item(key = "search") {
                SearchBox(
                    query,
                    change,
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    hint = if (history) "Search history" else "Search notes, titles or #tags",
                )
            }
            if (labels.size > 1)
                item(key = "filters") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                    ) {
                        items(notebook.filters, key = { it }) { id ->
                            FilterChip(
                                id == selected,
                                { choose(if (id == selected) "" else id) },
                                { Text(labels.getValue(id), Modifier.widthIn(max = 240.dp), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = CircleShape,
                            )
                        }
                    }
                }
            if (!history && rows.isNotEmpty() && (save != null || "notes" in labels)) {
                item(key = "export") {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            clipCount(rows.size),
                            Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = c.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if ("notes" in labels) TextButton({ browsingQuotes = true }, Modifier.heightIn(min = 48.dp)) {
                                Text("Quotes")
                            }
                            if (save != null) TextButton({ selection = rows }, Modifier.heightIn(min = 48.dp)) {
                                Icon(Icons.Outlined.FileDownload, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export")
                            }
                        }
                    }
                }
            }
            if (matches == null)
                item {
                    LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Filtering pages" })
                }
            else if (rows.isEmpty())
                item {
                    Text(
                        if (selected.isEmpty()) "No matches. Try fewer words or use quotes for a phrase."
                        else "No matches with this filter.",
                        Modifier.padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = c.onSurfaceVariant,
                    )
                }
            if (matches != null && rows.isEmpty() && selected.isNotEmpty())
                item {
                    TextButton({ choose("") }, Modifier.padding(horizontal = 14.dp)) {
                        Text("Clear filter")
                    }
                }
            itemsIndexed(rows, key = { _, entry -> listOf(entry.page).encode() }) { index, entry ->
                val p = entry.page
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    if (index > 0) HorizontalDivider(color = c.outlineVariant)
                    Row(
                        Modifier.padding(top = 14.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier.weight(1f)
                                .clickable(
                                    enabled = entry.available,
                                    onClickLabel = "Open page",
                                ) {
                                    open(p)
                                }
                                .heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Landscape(
                                coverFor(p.book, entry.source),
                                Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)),
                                false,
                            )
                            Column(Modifier.padding(start = 14.dp)) {
                                Text(
                                    search.marked(entry.source),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    search.marked(entry.displayTitle),
                                    style = MaterialTheme.typography.titleLarge,
                                    lineHeight = 26.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        val marked = (p.book to p.path) in savedKeys
                        IconButton({ toggle(p) }) {
                            Icon(
                                if (marked) Icons.Rounded.Bookmark
                                else Icons.Outlined.BookmarkBorder,
                                if (entry.note.isNotBlank()) "Manage bookmark for " + entry.displayTitle
                                else (if (marked) "Unsave " else "Save ") + entry.displayTitle,
                                tint = if (marked) c.primary else c.onSurfaceVariant,
                            )
                        }
                    }
                    if (!entry.available) {
                        Text(
                            "Collection unavailable. Add the original file to your library to reopen this page.",
                            Modifier.padding(bottom = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant,
                        )
                    }
                    if (entry.note.isNotBlank()) {
                        val quotes = remember(entry, platform.supportsPdfSearch) {
                            if (entry.canFindQuote(platform.supportsPdfSearch)) savedQuotes(entry.note)
                            else emptyList()
                        }
                        Row(
                            Modifier.padding(top = 5.dp, bottom = if (quotes.isEmpty()) 16.dp else 0.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surfaceVariant)
                                .clickable(onClickLabel = "Edit note for " + entry.displayTitle) { edit(p) }
                                .padding(15.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                search.marked(search.excerpt(entry.note) ?: entry.note, note = true),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                Icons.Outlined.EditNote,
                                null,
                                Modifier.padding(start = 8.dp),
                                tint = c.primary,
                            )
                        }
                        if (quotes.isNotEmpty()) {
                            TextButton(
                                {
                                    if (quotes.size == 1) open(p.copy(findPassage = quotes.single()))
                                    else quoteSource = entry
                                },
                                Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Search, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (quotes.size == 1) "Find quote" else "Find a quote · ${quotes.size}")
                            }
                        }
                    } else if (!history) {
                        TextButton({ edit(p) }, Modifier.padding(start = 56.dp)) {
                            Text("Add note", Modifier.clearAndSetSemantics {
                                contentDescription = "Add note for " + entry.displayTitle
                            })
                        }
                    } else Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

internal fun coverFor(id: String, title: String = "") =
    when (id) {
        "sky",
        "earth",
        "past",
        "sea" -> id
        else -> topicCover(title) ?: "library"
    }
