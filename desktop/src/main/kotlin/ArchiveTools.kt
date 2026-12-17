import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import folio.*
import java.io.File
import kotlinx.coroutines.*

internal val mediaExtensions =
    mapOf(
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "audio/ogg" to "ogg",
        "audio/wav" to "wav",
        "audio/webm" to "webm",
        "video/mp4" to "mp4",
        "video/webm" to "webm",
        "video/ogg" to "ogv",
    )

@Composable
internal fun MediaHandoff(file: File, page: Page, mime: String) {
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(page.title, style = MaterialTheme.typography.headlineMedium)
        Text(
            "Open this $mime file with your default player. Folio creates a temporary copy up to 512 MB and requests deletion when Folio exits. Only open trusted media."
        )
        if (error)
            Text(
                "Check your player, archive and available disk space.",
                color = MaterialTheme.colorScheme.error,
            )
        if (working) LinearProgressIndicator()
        Button(
            {
                scope.launch {
                    working = true
                    error = false
                    try {
                        withContext(Dispatchers.IO) {
                            val temp =
                                extractDocument(file, page.path, mediaExtensions.getValue(mime))
                            try {
                                ensureActive()
                                temp.deleteOnExit()
                                java.awt.Desktop.getDesktop().open(temp)
                            } catch (e: Exception) {
                                temp.delete()
                                throw e
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = true
                    } finally {
                        working = false
                    }
                }
            },
            enabled = !working,
        ) {
            Text("Open in system player")
        }
    }
}

@Composable
internal fun ArchiveIndex(file: File, page: Page, navigate: (Page) -> Unit) {
    var show by remember { mutableStateOf(false) }
    TextButton({ show = true }) { Text("Browse") }
    if (!show) return
    var offset by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    val data by
        produceState<Pair<Int, List<Pair<String, String>>>?>(null, offset, query) {
            value = null
            if (query.isNotBlank()) delay(200)
            value =
                withContext(Dispatchers.IO) {
                    runCatching {
                            LocalZim(file).use { zim ->
                                if (query.isBlank()) zim.titles(offset)
                                else {
                                    val result = zim.search(query).map { it.path to it.title }
                                    result.size to result
                                }
                            }
                        }
                        .getOrDefault(-1 to emptyList())
                }
        }
    val snapshot = data
    AlertDialog(
        { show = false },
        title = {
            Column {
                Text("Browse collection")
                OutlinedTextField(
                    query,
                    {
                        query = it
                        offset = 0
                    },
                    singleLine = true,
                    label = { Text("Title prefix") },
                )
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (snapshot == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    Text(
                        if (snapshot.first < 0) "Archive unavailable"
                        else if (snapshot.second.isEmpty()) "No titles here"
                        else if (query.isNotBlank()) "${snapshot.second.size} results"
                        else "${offset+1}–${minOf(offset+48,snapshot.first)} of ${snapshot.first}",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(snapshot.second) { (path, title) ->
                            val label = title.ifBlank { path }
                            Text(
                                label,
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        show = false
                                        navigate(Page(page.book, path, label))
                                    }
                                    .padding(vertical = 12.dp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (query.isBlank() && snapshot != null)
                Row {
                    TextButton({ offset = 0 }, enabled = offset > 0) { Text("First") }
                    TextButton({ offset -= 48 }, enabled = offset > 0) { Text("Prev") }
                    TextButton({ offset += 48 }, enabled = offset + 48 < snapshot.first) {
                        Text("Next")
                    }
                    TextButton(
                        { offset = (snapshot.first - 1) / 48 * 48 },
                        enabled = offset + 48 < snapshot.first,
                    ) {
                        Text("Last")
                    }
                }
        },
        dismissButton = { TextButton({ show = false }) { Text("Close") } },
    )
}
