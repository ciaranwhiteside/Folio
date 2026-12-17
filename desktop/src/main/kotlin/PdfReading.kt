import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import folio.*
import io.folio.reader.documentTerm
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun PdfTextPanel(
    text: String,
    index: Int,
    size: Int,
    query: String,
    error: String? = null,
    clear: () -> Unit = {},
    steps: Flow<Int> = emptyFlow(),
    original: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.TopCenter) {
        if (text.isBlank()) {
            Column(Modifier.align(Alignment.Center).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error ?: "No selectable text on this page", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(original) { Text("Show original page") }
            }
        } else {
            PdfPassages(text, index + 1, size, query, clear, steps) { scroll ->
                VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
internal fun DocumentSearch(file: File, initial: String, close: () -> Unit, select: (Page, String) -> Unit) {
    val epub = file.kind == "epub"
    var input by remember { mutableStateOf(initial) }
    val query = documentTerm(input)
    var hits by remember(file, query) { mutableStateOf(emptyList<Page>()) }
    var failure by remember(file, query) { mutableStateOf<String?>(null) }
    var searching by remember(file, query) { mutableStateOf(query.isNotEmpty()) }
    LaunchedEffect(file, query) {
        if (query.isEmpty()) return@LaunchedEffect
        delay(220)
        try {
            val tail = withContext(Dispatchers.IO) {
                findDocument(file, Book("", "", ""), query, { batch ->
                    ensureActive()
                    hits = hits + batch
                }, LIBRARY_LIMIT + 1)
            }
            hits = hits + tail
        } catch (e: CancellationException) {
            throw e
        } catch (e: io.folio.reader.IncompleteEpubSearch) {
            failure = e.message
        } catch (_: SecurityException) {
            failure = if (epub) "Access to this book was denied." else "This PDF restricts text extraction."
        } catch (_: Exception) {
            failure = "Couldn’t finish searching this document."
        } finally {
            searching = false
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (epub) "Find in book" else "Find in PDF") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(focus) { focus.requestFocus() }
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth()
                    .focusRequester(focus)
                    .onPreviewKeyEvent { event ->
                        val first = hits.firstOrNull()
                        if (event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter) && first != null) {
                            select(first, query)
                            true
                        } else false
                    },
                    label = { Text(if (epub) "Search all chapters" else "Search all pages") }, singleLine = true)
                val pages = hits
                folio.ShorterPassageSearch(input, pages.isEmpty() && !searching && failure == null) { input = it }
                if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when {
                    query.isEmpty() -> Text(if (epub) "Search chapter titles and text." else "Choose a match to open it in text view.")
                    pages.isEmpty() && (searching || failure != null) -> Unit
                    pages.isEmpty() -> {
                        Text(if (epub) "No matches in this book." else "No matches in accessible text. Scanned pages may contain only images.")
                    }
                    else -> {
                        if (pages.size > LIBRARY_LIMIT)
                            Text(if (epub) "First $LIBRARY_LIMIT matching chapters" else "First $LIBRARY_LIMIT matching pages")
                        else if (!searching) Text(if (pages.size == 1) "1 match" else "${pages.size} matches")
                        key(query) {
                            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                                items(minOf(pages.size, LIBRARY_LIMIT)) { index ->
                                    val page = pages[index]
                                    Column(Modifier.fillMaxWidth().clickable {
                                        select(page, query)
                                    }.padding(12.dp)) {
                                        Text(highlight(page.title, query), color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelLarge)
                                        if (page.matchText.isNotBlank()) Text(highlight(page.matchText, query))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Close") } },
    )
}
