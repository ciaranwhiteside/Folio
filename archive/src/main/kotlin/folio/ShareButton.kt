package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import kotlinx.coroutines.*

@Suppress("DEPRECATION")
@Composable
internal fun ShareButton(
    book: Book,
    file: File,
    library: List<Book> = emptyList(),
    resolve: (Book) -> File = { file },
    textSearch: ((Book, File) -> SharedTextSearch)? = null,
    permission: ((Boolean) -> Unit) -> Unit = { it(true) },
    extra: @Composable () -> Unit = {},
) {
    var open by remember(book.id) { mutableStateOf(false) }
    IconButton({ open = true }) { Icon(Icons.Outlined.Wifi, "Share collection") }
    if (!open) return
    val candidates = remember(library, book.id) {
        library.filter { it.id != book.id && it.pages.isEmpty() && !it.id.startsWith("link-") &&
            !it.id.startsWith("doc-") }.distinctBy { it.id }
    }
    var extras by remember(book.id) { mutableStateOf(emptyList<Book>()) }
    var reading by remember { mutableStateOf(false) }
    var minutes by remember { mutableIntStateOf(15) }
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        NearbyPicker(candidates, extras, { picking = false }) {
            extras = it
            picking = false
        }
        return
    }
    var active by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var seconds by remember { mutableIntStateOf(900) }
    var sent by remember { mutableLongStateOf(0L) }
    var transfers by remember { mutableIntStateOf(0) }
    LaunchedEffect(candidates, extras) {
        if (extras.isNotEmpty() && !candidates.toSet().containsAll(extras)) {
            active = false
            url = ""
            extras = extras.intersect(candidates.toSet()).toList()
            error = "The library changed. Review your selection before sharing."
        }
    }
    if (active)
        LaunchedEffect(file, extras) {
            try {
                withContext(Dispatchers.IO) {
                    fun shared(item: Book, source: File) = SharedArchive(source, item.title,
                        if (reading) textSearch?.invoke(item, source) else null)
                    val selection = listOf(shared(book, file)) + extras.map {
                        val source = resolve(it)
                        require(source.extension.equals("zim", true))
                        shared(it, source)
                    }
                    LocalShare(selection, lanAddress(), minutes, reading).use { server ->
                        withContext(Dispatchers.Main) {
                            seconds = minutes * 60
                            url = server.url
                            val start = System.nanoTime()
                            while (seconds > 0 && server.isRunning) {
                                delay(1000)
                                transfers = server.activeTransfers
                                sent = server.bytesSent
                                seconds = minutes * 60 - ((System.nanoTime() - start) / 1000000000).toInt()
                            }
                            open = false
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = if (e is IllegalArgumentException) "Check that the selected ZIM files are still available."
                    else "Connect to a private Wi-Fi or hotspot and try again."
                active = false
            }
        }
    AlertDialog(
        { open = false },
        title = { Text(if (active && url.isNotBlank()) "Sharing nearby" else "Share nearby") },
        text = {
            val scroll = rememberScrollState()
            LaunchedEffect(active, url, error) { scroll.scrollTo(0) }
            Column(
                Modifier.verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (error.isNotEmpty()) Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error)
                Text(book.title, style = MaterialTheme.typography.titleMedium)
                if (extras.isNotEmpty()) {
                    Text("Also sharing · ${extras.size}")
                    extras.take(3).forEach { Text(it.title, style = MaterialTheme.typography.bodyMedium) }
                    if (extras.size > 3) Text("+ ${extras.size - 3} more")
                }
                if (candidates.isNotEmpty() && !active) TextButton({ picking = true }) {
                    Text(if (extras.isEmpty()) "Add collections" else "Review selection")
                }
                if (!active) Text(
                    "Anyone on this network with the link can download the selected collections. The connection is unencrypted. Only use trusted networks."
                )
                if (!active) {
                    extra()
                    Row(Modifier.fillMaxWidth().toggleable(reading, role = Role.Checkbox) { reading = it }
                        .heightIn(min = 48.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(reading, null)
                        Text("Allow browser reading", Modifier.padding(start = 10.dp))
                    }
                    if (reading) Text("Readers can search titles and indexed text and open articles without downloading. Searches and page requests travel over this network.", style = MaterialTheme.typography.bodySmall)
                    Text("Stop sharing after", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (duration in listOf(15, 60, 180)) {
                            FilterChip(
                                selected = minutes == duration,
                                onClick = { minutes = duration },
                                label = { Text(if (duration == 15) "15 min" else "${duration / 60} h") },
                            )
                        }
                    }
                    Text("Transfers stop when the timer ends. Allow extra time for large collections.",
                        style = MaterialTheme.typography.bodySmall)
                }
                else if (url.isBlank()) {
                    Text("Starting local sharing…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                else {
                    val clipboard = LocalClipboardManager.current
                    var copied by remember(url) { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(copied) {
                        if (copied == true) { delay(2500); copied = null }
                    }
                    Text("Keep this open · ${seconds / 60}m ${(seconds % 60).toString().padStart(2, '0')}s left")
                    Text(
                        when {
                            transfers == 1 -> "1 active transfer · ${sent.sizeLabel()} sent"
                            transfers > 1 -> "$transfers active transfers · ${sent.sizeLabel()} sent"
                            sent > 0 -> "${sent.sizeLabel()} sent · No active transfers"
                            else -> "Waiting for a connection"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(if (reading) "Scan to read or download in a browser." else "Scan with the other device’s camera or open the link in a browser.")
                    val qr =
                        remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 1, 1) }
                    Canvas(
                        Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally)
                            .size(188.dp)
                            .background(Color.White)
                    ) {
                        val cell = kotlin.math.floor(size.minDimension / qr.width)
                        val pad = (size.minDimension - cell * qr.width) / 2
                        for (x in 0 until qr.width) for (y in 0 until qr.height) if (qr[x, y])
                            drawRect(
                                Color.Black,
                                Offset(pad + cell * x, pad + cell * y),
                                Size(cell, cell),
                            )
                    }
                    OutlinedButton({
                        copied = try {
                            clipboard.setText(AnnotatedString(url))
                            true
                        } catch (_: Exception) {
                            false
                        }
                    }, Modifier.fillMaxWidth()) {
                        Text(if (copied == true) "Link copied" else "Copy link",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (copied == false) Text("Couldn’t copy. Select the link below to copy it manually.",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                    SelectionContainer { Text(url, color = MaterialTheme.colorScheme.primary) }
                    Text("This link is unencrypted. Share only with people you trust.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (!active)
                Button({
                    permission {
                        if (it) { error = ""; url = ""; sent = 0; transfers = 0; active = true }
                        else error = "Allow local network access to start sharing."
                    }
                }) {
                    Text(if (extras.isEmpty()) "Start sharing" else "Share ${extras.size + 1} collections")
                }
        },
        dismissButton = {
            TextButton({ open = false }) { Text(if (active) "Stop sharing" else "Cancel") }
        },
    )
}

@Composable
internal fun NearbyPicker(
    books: List<Book>,
    initial: List<Book>,
    close: () -> Unit,
    apply: (List<Book>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateMapOf<String, Book>().apply { initial.forEach { put(it.id, it) } } }
    val rows = remember(books, query) {
        val term = query.trim()
        if (term.isEmpty()) books else books.filter { it.title.contains(term, true) }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Add collections") },
        text = {
            Column {
                OutlinedTextField(
                    query, { query = it },
                    Modifier.fillMaxWidth().semantics { contentDescription = "Find a local ZIM" },
                    singleLine = true, placeholder = { Text("Find a local ZIM") },
                )
                if (rows.isEmpty()) Text("No matching collections", Modifier.padding(vertical = 16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite })
                val list = rememberLazyListState()
                LaunchedEffect(query) { list.scrollToItem(0) }
                LazyColumn(Modifier.weight(1f, fill = false), state = list) {
                    items(rows, key = { it.id }) { item ->
                        val checked = selected.containsKey(item.id)
                        Row(
                            Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                                if (it) selected[item.id] = item else selected.remove(item.id)
                            }.heightIn(min = 56.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Checkbox(checked, null)
                            Column(Modifier.weight(1f).padding(10.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall)
                                if (item.info.isNotBlank()) Text(item.info, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (selected.isNotEmpty()) TextButton({ selected.clear() }) { Text("Clear selection") }
            }
        },
        confirmButton = {
            TextButton({ apply(books.filter { it.id in selected }) }) { Text("Done · ${selected.size}") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
