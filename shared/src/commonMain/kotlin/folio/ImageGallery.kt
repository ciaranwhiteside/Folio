package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@Composable
fun GalleryButton(captions: List<String>, current: Int, select: (Int) -> Unit,
    thumbnail: suspend (Int) -> ImageBitmap?) {
    if (captions.size < 2) return
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }) { Icon(Icons.Outlined.GridView, "Browse images") }
    if (!open) return
    Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        var query by remember { mutableStateOf("") }
        val gate = remember { Semaphore(2) }
        val matches = remember(query, captions) {
            val term = query.trim()
            if (term.isEmpty()) return@remember captions.indices.toList()
            val exact = term.toIntOrNull()?.takeIf { it in 1..captions.size }?.minus(1)
            val words = term.split(Regex("\\s+"))
            buildList {
                if (exact != null) add(exact)
                for (i in captions.indices) {
                    if (i != exact && words.all { captions[i].contains(it, true) }) add(i)
                }
            }
        }
        val grid = key(query) { rememberLazyGridState(if (query.isBlank()) current else 0) }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Images · ${matches.size}", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge)
                    IconButton({ open = false }) { Icon(Icons.Outlined.Close, "Close gallery") }
                }
                OutlinedTextField(query, { query = it.take(120) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = {
                        if (query.isNotBlank()) matches.firstOrNull()?.let { open = false; select(it) }
                    }),
                    label = { Text("Caption or image number") }, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) {
                        Icon(Icons.Outlined.Clear, "Clear image search")
                    } })
                if (matches.isEmpty()) Column(Modifier.padding(vertical = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text("No matching images")
                    Text("Try a shorter caption or a number from 1 to ${captions.size}.", style = MaterialTheme.typography.bodySmall)
                }
                LazyVerticalGrid(GridCells.Adaptive(132.dp), state = grid,
                    contentPadding = PaddingValues(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(matches, key = { it }) { i ->
                        var loaded by remember(i) { mutableStateOf(false) }
                        val bitmap by produceState<ImageBitmap?>(null, i) {
                            delay(80)
                            value = gate.withPermit {
                                try { thumbnail(i) } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { null }
                            }
                            loaded = true
                        }
                        val colors = MaterialTheme.colorScheme
                        val shape = MaterialTheme.shapes.medium
                        Surface(onClick = { open = false; select(i) },
                            modifier = Modifier.semantics { selected = current == i },
                            shape = shape, color = colors.surfaceVariant,
                            border = if (current == i) BorderStroke(2.dp, colors.primary) else null) {
                            Column {
                                Box(Modifier.fillMaxWidth().aspectRatio(1.4f), contentAlignment = Alignment.Center) {
                                    bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                                        ?: if (loaded) Icon(Icons.Outlined.BrokenImage, "Thumbnail unavailable")
                                        else Icon(Icons.Outlined.Image, null)
                                }
                                Text("Image ${i + 1}", Modifier.padding(start = 10.dp, top = 6.dp),
                                    style = MaterialTheme.typography.labelLarge, color = colors.primary)
                                Text(captions[i], Modifier.padding(10.dp, 4.dp, 10.dp, 10.dp),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
