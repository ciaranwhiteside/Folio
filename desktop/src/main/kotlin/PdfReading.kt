import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun PdfTextPanel(
    text: String,
    index: Int,
    size: Int,
    query: String,
    error: String? = null,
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
            val scroll = rememberScrollState()
            val scope = rememberCoroutineScope()
            val hit = if (query.isBlank()) -1 else text.indexOf(query, ignoreCase = true)
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(scroll).padding(28.dp)) {
                Text("Page ${index + 1}  ·  Extracted text", color = colors.primary,
                    style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(18.dp))
                SelectionContainer {
                    Text(
                        remember(text, query) { highlight(text, query) },
                        color = colors.onSurface,
                        fontSize = (18f * size / 100).sp,
                        lineHeight = (29f * size / 100).sp,
                        onTextLayout = { layout ->
                            if (hit >= 0) {
                                val top = layout.getBoundingBox(hit).top.toInt()
                                scope.launch { scroll.scrollTo(top) }
                            }
                        },
                    )
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
internal fun PdfSearch(file: File, initial: String, close: () -> Unit, select: (Int, String) -> Unit) {
    var input by remember { mutableStateOf(initial) }
    val query = input.trim()
    var hits by remember(query) { mutableStateOf<List<Page>?>(null) }
    var failed by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.isEmpty()) return@LaunchedEffect
        delay(220)
        try {
            hits = withContext(Dispatchers.IO) { findDocument(file, Book("", "", ""), query) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Find in PDF") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(),
                    label = { Text("Search all pages") }, singleLine = true)
                val pages = hits
                when {
                    query.isEmpty() -> Text("Choose a match to open it in text view.")
                    failed -> Text("Couldn’t search this PDF.")
                    pages == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    pages.isEmpty() -> Text("No matches in accessible text. Scanned pages may contain only images.")
                    else -> {
                        if (pages.size == 30) Text("First 30 matching pages")
                        key(query) {
                            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                                items(pages) { page ->
                                    Column(Modifier.fillMaxWidth().clickable {
                                        select(page.path.toInt() - 1, query)
                                    }.padding(12.dp)) {
                                        Text(page.title, color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelLarge)
                                        Text(highlight(page.matchText, query))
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
