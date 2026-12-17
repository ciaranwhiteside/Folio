package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal fun chapterMatches(chapters: List<Pair<String, String>>, query: String): List<Int> {
    val term = query.trim()
    val number = term.toIntOrNull()?.takeIf { it in 1..chapters.size }?.minus(1)
    val words = term.split(Regex("\\s+"))
    return buildList {
        if (number != null) add(number)
        for (i in chapters.indices) {
            if (i != number && words.all { chapters[i].second.contains(it, ignoreCase = true) })
                add(i)
        }
    }
}

@Composable
fun ChapterPicker(
    chapters: List<Pair<String, String>>,
    current: Int,
    close: () -> Unit,
    open: (Int) -> Unit,
    cover: (suspend () -> androidx.compose.ui.graphics.ImageBitmap?)? = null,
) {
    var query by remember { mutableStateOf("") }
    val term = query.trim()
    val matches = key(term, chapters) {
        val filtered by produceState<List<Int>?>(null) {
            if (term.isNotEmpty()) value = withContext(Dispatchers.Default) {
                chapterMatches(chapters, term)
            }
        }
        filtered
    }
    val target = if (term.isEmpty()) null else matches?.firstOrNull()
    AlertDialog(
        onDismissRequest = close,
        title = {
            val artwork by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, chapters) {
                if (cover != null) value = withContext(Dispatchers.Default) {
                    try { cover() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { null }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                artwork?.let {
                    Image(it, "Book cover", Modifier.width(48.dp).height(64.dp))
                    Spacer(Modifier.width(12.dp))
                }
                Text("Chapters")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    query, { query = it.take(120) },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Chapter title or number" },
                    placeholder = { Text("Title or number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { target?.let(open) }),
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton({ query = "" }) {
                            Icon(Icons.Outlined.Clear, "Clear chapter filter")
                        }
                    },
                )
                val count = if (term.isBlank()) chapters.size else matches?.size ?: 0
                val status = when {
                    term.isBlank() -> "Chapter ${current + 1} of $count"
                    matches == null -> "Filtering…"
                    count == 0 -> "No matching chapters"
                    count == 1 -> "1 match"
                    else -> "$count matches"
                }
                Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium)
                key(term) {
                    LazyColumn(
                        state = rememberLazyListState(if (term.isBlank()) current else 0),
                        modifier = Modifier.weight(1f, fill = false).heightIn(max = 420.dp),
                    ) {
                        items(count, key = { matches?.get(it) ?: it }) { row ->
                            val i = matches?.get(row) ?: row
                            val active = current == i
                            val colors = MaterialTheme.colorScheme
                            Text(
                                "${i + 1}   ${chapters[i].second}",
                                Modifier.fillMaxWidth()
                                    .background(if (active) colors.primaryContainer else colors.surface,
                                        MaterialTheme.shapes.medium)
                                    .selectable(active, role = Role.Button) { open(i) }
                                    .heightIn(min = 48.dp).padding(12.dp),
                                color = if (active) colors.onPrimaryContainer else colors.onSurface,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (target != null) TextButton({ open(target) }) { Text("Go to ${target + 1}") }
        },
        dismissButton = { TextButton(close) { Text("Close") } },
    )
}
