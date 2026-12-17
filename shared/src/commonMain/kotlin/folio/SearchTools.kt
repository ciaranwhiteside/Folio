package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

fun highlight(value: String, query: String) = buildAnnotatedString {
    append(value)
    val term = query.trim()
    if (term.isEmpty()) return@buildAnnotatedString
    var from = 0
    while (from < value.length) {
        val i = value.indexOf(term, from, ignoreCase = true)
        if (i < 0) break
        from = i + term.length
        addStyle(
            searchMarker,
            i,
            from,
        )
    }
}

@Composable
fun SearchRecovery(books: List<Book>, result: Batch, select: (Book) -> Unit, retry: () -> Unit) {
    val failed = remember(books, result.incomplete) { books.filter { it.id in result.incomplete } }
    var reviewing by remember(failed) { mutableStateOf(false) }
    if (reviewing) {
        SourcePicker(failed, null, result, { reviewing = false }, review = true) { id ->
            reviewing = false
            failed.firstOrNull { it.id == id }?.let(select)
        }
    }
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Search incomplete", style = MaterialTheme.typography.titleMedium)
            val single = failed.singleOrNull()
            Text(
                if (single != null) "Couldn’t finish searching ${single.title}."
                else if (result.failures == 1) "Couldn’t finish searching one collection."
                else "Couldn’t finish searching ${result.failures} collections.",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(retry) { Text("Retry") }
                if (single != null) TextButton({ select(single) }) { Text("Open collection") }
                else if (failed.isNotEmpty()) TextButton({ reviewing = true }) { Text("Review sources") }
            }
        }
    }
}

@Composable
internal fun SourcePicker(
    books: List<Book>,
    selected: String?,
    result: Batch?,
    close: () -> Unit,
    review: Boolean = false,
    choose: (String?) -> Unit,
) {
    var term by remember { mutableStateOf("") }
    val matching = result?.matchesByBook.orEmpty()
    val incomplete = result?.incomplete.orEmpty()
    var filter by remember { mutableStateOf("") }
    val rows =
        remember(term, books, matching, incomplete, filter) {
            val q = term.trim()
            books.filter {
                when (filter) {
                    "hits" -> it.id in matching
                    "failed" -> it.id in incomplete
                    else -> true
                } && it.title.contains(q, true)
            }
        }
    AlertDialog(
        close,
        title = { Text(if (review) "Incomplete sources" else "Search in") },
        text = {
            Column {
                SearchBox(term, { term = it }, Modifier.fillMaxWidth(), hint = "Find a collection")
                if (!review && (matching.isNotEmpty() || incomplete.isNotEmpty())) {
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                filter.isEmpty(),
                                { filter = "" },
                                { Text("All") },
                                Modifier.heightIn(min = 48.dp),
                            )
                        }
                        if (matching.isNotEmpty())
                            item {
                                FilterChip(
                                    filter == "hits",
                                    { filter = "hits" },
                                    { Text("Matches · ${matching.size}") },
                                    Modifier.heightIn(min = 48.dp),
                                )
                            }
                        if (incomplete.isNotEmpty())
                            item {
                                FilterChip(
                                    filter == "failed",
                                    { filter = "failed" },
                                    { Text("Incomplete · ${incomplete.size}") },
                                    Modifier.heightIn(min = 48.dp),
                                )
                            }
                    }
                }
                LazyColumn {
                    if (!review) item { TextButton({ choose(null) }) { Text("Entire library") } }
                    if (rows.isEmpty()) item { Text("No matching collections") }
                    items(rows, key = { it.id }) { b ->
                        Row(
                            Modifier.fillMaxWidth()
                                .then(if (review) Modifier.clickable(onClickLabel = "Open collection") { choose(b.id) }
                                    else Modifier.selectable(b.id == selected) { choose(b.id) })
                                .heightIn(min = 60.dp)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.title, fontWeight = FontWeight.SemiBold)
                                val count = matching[b.id]
                                if (count != null || b.id in incomplete) {
                                    val summary =
                                        when (count) {
                                            null -> ""
                                            1 -> "1 result"
                                            else -> "$count results"
                                        }
                                    Text(
                                        listOfNotNull(
                                                summary.takeIf { it.isNotEmpty() },
                                                "Incomplete".takeIf { b.id in incomplete },
                                            )
                                            .joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    b.info,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (review) Icon(Icons.Outlined.OpenInNew, null)
                            else if (b.id == selected) Icon(Icons.Outlined.Check, null)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Cancel") } },
    )
}

// The preview can arrive after the title. Only a tap on its text should
// change where a title-only result opens.
@Composable
internal fun Modifier.openPreview(page: Page, query: String, text: String, open: (Page) -> Unit): Modifier {
    val target = remember(page, query, text) { page.openSearchResult(query, text) }
    val label = if (target.findPassage.isBlank()) "Open article" else "Find passage in article"
    return clickable(onClickLabel = label) { open(target) }
}

@Composable
internal fun ResultRow(
    platform: Platform,
    page: Page,
    source: String,
    query: String,
    marked: Boolean,
    toggle: () -> Unit,
    open: (Page) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val openResult = { open(page.openSearchResult(query)) }
    var expanded by remember(page.book, page.path, query) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f)
                    .clickable(onClickLabel = "Open article", onClick = openResult)
                    .heightIn(min = 60.dp)
                    .padding(vertical = 14.dp)
            ) {
                Text(
                    highlight(page.title, query),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    source,
                    color = c.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton({ expanded = !expanded }) {
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    if (expanded) "Hide preview" else "Preview " + page.title,
                    tint = c.primary,
                )
            }
            IconButton(toggle) {
                Icon(
                    if (marked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                    (if (marked) "Unsave " else "Save ") + page.title,
                    tint = c.primary,
                )
            }
        }
        if (!expanded && page.matchText.isNotBlank()) {
            Text(
                rememberSearchExcerpt(page.matchText, query),
                Modifier.fillMaxWidth().clickable(onClick = openResult).padding(bottom = 14.dp),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = c.onSurfaceVariant,
            )
        }
        if (expanded) {
            val excerpt by
                produceState<String?>(null, page) {
                    value = page.matchText.ifBlank { platform.excerpt(page) }
                }
            val body = excerpt
            if (body == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else
                Text(
                    if (body.isBlank()) AnnotatedString("No text preview. Open the article to read it.")
                    else rememberSearchExcerpt(body, query, before = 52),
                    Modifier.fillMaxWidth().openPreview(page, query, body, open).padding(bottom = 16.dp),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.onSurfaceVariant,
                )
        }
        HorizontalDivider(color = c.outlineVariant)
    }
}
