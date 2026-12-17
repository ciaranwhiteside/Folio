import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import folio.DocumentText
import kotlinx.coroutines.*

internal fun writeNewText(file: java.io.File, write: folio.NotebookWriter) {
    java.nio.file.Files.newBufferedWriter(file.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW)
        .use { write(it) }
}

// Avoid laying out a multi-megabyte paragraph as a single text node.
// Only the preview is split. Copy and Save both use the exact original text.
internal fun previewChunks(text: String): List<String> = buildList {
    var start = 0
    while (start < text.length) {
        var end = minOf(text.length, start + 2048)
        if (end < text.length) {
            val breakAt = (end - 1 downTo start + 1024).firstOrNull { text[it].isWhitespace() }
            if (breakAt != null) end = breakAt + 1
            if (text[end].isLowSurrogate()) end--
        }
        add(text.substring(start, end))
        start = end
    }
}

@Composable
internal fun DesktopText(source: DocumentText, copy: (String) -> Unit, save: (String) -> Unit) {
    var review by remember(source) { mutableStateOf(false) }
    FilledTonalButton({ review = true }) { Text("Copy or save text") }
    if (!review) return
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(source.unavailable) }
    var content by remember { mutableStateOf("") }
    var chunks by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(source) {
        if (error != null) return@LaunchedEffect
        try {
            val text = source.load()
            if (text.isBlank()) error = "No readable text here. Scanned pages may contain only images."
            else {
                chunks = withContext(Dispatchers.Default) { previewChunks(text) }
                content = text
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            error = "This document restricts text extraction."
        } catch (_: Exception) {
            error = "Couldn’t read this text. Reopen the document and try again."
        }
    }
    AlertDialog(
        onDismissRequest = { review = false },
        title = { Text(source.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val problem = error
                when {
                    problem != null -> Text(problem)
                    content.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> {
                        Text(status.ifEmpty { "${content.length} characters" },
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.labelLarge)
                        val state = rememberLazyListState()
                        Box(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                            SelectionContainer {
                                LazyColumn(Modifier.fillMaxWidth().padding(end = 16.dp), state) {
                                    items(chunks) { Text(it) }
                                }
                            }
                            VerticalScrollbar(rememberScrollbarAdapter(state),
                                Modifier.align(androidx.compose.ui.Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (content.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ save(content) }) { Text("Save TXT") }
                    Button({
                        status = try {
                            copy(content)
                            "Copied to clipboard"
                        } catch (_: Exception) {
                            "Clipboard unavailable. Try Save TXT."
                        }
                    }) { Text("Copy all") }
                }
            }
        },
        dismissButton = { TextButton({ review = false }) { Text("Close") } },
    )
}
