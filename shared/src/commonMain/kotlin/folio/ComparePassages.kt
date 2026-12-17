package folio

import androidx.compose.foundation.layout.*
import kotlinx.coroutines.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// Round-robin keeps a large encyclopedia from crowding out smaller collections.
internal fun comparisonPages(pages: List<Page>): List<Page> {
    val groups = pages.filter { it.matchText.isNotBlank() }.distinctBy { it.book to it.path }
        .groupBy { it.book }.values.map { it.iterator() }.toMutableList()
    return buildList {
        while (groups.isNotEmpty()) {
            val iter = groups.iterator()
            while (iter.hasNext()) {
                val group = iter.next()
                add(group.next())
                if (!group.hasNext()) iter.remove()
            }
        }
    }
}

internal fun comparisonText(query: String, pages: List<Page>, titles: Map<String, String>) = buildString {
    appendLine(query.trim())
    pages.forEachIndexed { i, page ->
        appendLine()
        appendLine("[${i + 1}] ${page.title} — ${titles[page.book] ?: "Offline collection"}")
        appendLine(searchExcerpt(page.matchText, query, 52).text)
    }
}.trimEnd()

internal data class ComparisonNotes(
    val pages: List<Page>, val notes: List<Page>, val sources: Map<String, String>, val added: Int,
)

internal class ComparisonLimit(val article: String) : Exception()

internal fun saveComparison(
    query: String, selected: List<Page>, saved: List<Page>, notes: List<Page>,
    books: Map<String, Book>, sources: Map<String, String>, commit: (NotebookSnapshot) -> Unit,
): ComparisonNotes {
    val known = saved.mapTo(hashSetOf()) { it.book to it.path }
    val existing = notes.associateBy { it.book to it.path }
    val additions = mutableListOf<Page>()
    val changes = linkedMapOf<Pair<String, String>, Page>()
    for (hit in selected) {
        if (hit.matchText.isBlank()) continue
        val page = hit.copy(matchText = "", findPassage = "")
        val key = page.book to page.path
        if (known.add(key)) additions.add(page)
        val prior = changes[key] ?: existing[key]
        val original = prior?.title.orEmpty()
        val excerpt = searchExcerpt(hit.matchText, query, 52).text
        val draft = PassageNotes(original) {}.draft(excerpt) ?: throw ComparisonLimit(page.title)
        if (draft != original) changes[key] = (prior ?: page).copy(title = draft)
    }
    if (changes.isEmpty() && additions.isEmpty()) return ComparisonNotes(saved, notes, sources, 0)
    val next = additions + saved
    val updated = changes.values.toList() + notes.filterNot { (it.book to it.path) in changes }
    val names = savedSources(next, books, sources)
    commit(NotebookSnapshot(next, updated, names))
    return ComparisonNotes(next, updated, names, (changes.keys + additions.map { it.book to it.path }).size)
}

// Keep excerpts in memory only, outside the reader's navigation trail.
class ComparisonSession(val pages: List<Page>) {
    var selected by mutableStateOf(emptyList<Page>())
    internal var briefScroll = androidx.compose.foundation.lazy.LazyListState()
    internal var summary by mutableStateOf<List<BriefQuote>?>(null)
    var focused by mutableStateOf(false)
    val allState = LazyGridState()
    val selectedState = LazyGridState()
}

@Suppress("DEPRECATION")
@Composable
fun ComparePassages(
    pages: List<Page>, query: String, titles: Map<String, String>,
    dismiss: () -> Unit, open: (Page) -> Unit,
    session: ComparisonSession = remember(pages) { ComparisonSession(pages) },
    save: (suspend (List<Page>) -> Int)? = null,
) {
    session.summary?.let { quotes ->
        ResearchBrief(query, titles, session, quotes, open)
        return
    }
    val clipboard = LocalClipboardManager.current
    val selected = session.selected
    val focused = session.focused
    var copied by remember(selected) { mutableStateOf(false) }
    val count = remember(pages) { pages.map { it.book }.distinct().size }
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember(selected) { mutableStateOf("") }
    Dialog({ if (!saving) dismiss() }, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = 1120.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Compare passages", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(dismiss, enabled = !saving) { Icon(Icons.Outlined.Close, "Close comparison") }
                }
                Text(query, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text("${pages.size} passages · $count " + if (count == 1) "collection" else "collections",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(focused, { session.focused = !focused }, enabled = selected.isNotEmpty(),
                        label = { Text("Selected (${selected.size})") })
                    TextButton({
                        clipboard.setText(AnnotatedString(comparisonText(query, selected, titles)))
                        copied = true
                    }, enabled = selected.isNotEmpty()) {
                        Text(if (copied) "Copied" else "Copy with sources")
                    }
                }
                if (selected.size >= 2) OutlinedButton({
                    preparing = true
                    scope.launch {
                        try {
                            val quotes = researchBrief(query, selected)
                            if (session.selected == selected) {
                                session.briefScroll = androidx.compose.foundation.lazy.LazyListState()
                                session.summary = quotes
                            }
                        } finally { preparing = false }
                    }
                }, enabled = !saving && !preparing, modifier = Modifier.fillMaxWidth()) {
                    Text(if (preparing) "Preparing brief…" else "Create research brief")
                }
                if (selected.isNotEmpty() && save != null) {
                    FilledTonalButton({
                        saving = true
                        scope.launch {
                            try {
                                val count = save(selected)
                                message = when (count) {
                                    0 -> "Already in your notebook"
                                    1 -> "Saved one passage to your notebook"
                                    else -> "Saved $count passages to your notebook"
                                }
                            } catch (e: ComparisonLimit) {
                                message = "Nothing saved. Make room in the note for ${e.article} or deselect it."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                message = "Couldn’t save. Check available storage and try again."
                            } finally { saving = false }
                        }
                    }, enabled = !saving && !preparing, modifier = Modifier.fillMaxWidth()) {
                        Text(if (saving) "Saving…" else "Save selected to notebook")
                    }
                    if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                LazyVerticalGrid(
                    GridCells.Adaptive(320.dp), Modifier.weight(1f),
                    state = if (focused) session.selectedState else session.allState,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(if (focused) selected else pages, key = { "${it.book.length}:${it.book}${it.path}" }) { page ->
                        val chosen = page in selected
                        val colors = MaterialTheme.colorScheme
                        Surface(shape = MaterialTheme.shapes.large,
                            color = if (chosen) colors.secondaryContainer else colors.surfaceContainer) {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(titles[page.book] ?: "Offline collection", color = colors.primary,
                                            style = MaterialTheme.typography.labelMedium)
                                        Text(page.title, fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.titleMedium)
                                    }
                                    IconToggleButton(chosen, {
                                        session.selected = if (it) selected + page else selected - page
                                        if (session.selected.isEmpty()) session.focused = false
                                    }, enabled = !saving) {
                                        Icon(if (chosen) Icons.Outlined.CheckCircle else Icons.Outlined.AddCircleOutline,
                                            if (chosen) "Remove ${page.title} from comparison" else "Select ${page.title}")
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                SelectionContainer {
                                    Text(remember(page, query) { searchExcerpt(page.matchText, query, 52) },
                                        style = MaterialTheme.typography.bodyLarge)
                                }
                                TextButton({ open(page.openSearchResult(query)) }, enabled = !saving) {
                                    Text("Open source")
                                    Icon(Icons.Outlined.ArrowForward, null, Modifier.padding(start = 6.dp).size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
