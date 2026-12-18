package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

const val STORAGE_TAB = 4

private fun Long.amount() = if (this < 1000) "$this B" else sizeLabel()

@Composable
internal fun StorageScreen(
    platform: Platform,
    archives: List<Book>,
    open: (Book) -> Unit,
    transfers: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var refresh by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val snapshot by
        produceState<StorageSnapshot?>(null, archives, refresh) {
            failed = false
            try {
                value = platform.storage()
                failed = value == null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
    val data = snapshot
    if (failed) {
        TextButton({ refresh++ }, Modifier.padding(20.dp)) { Text("Could not read storage. Retry") }
        return
    }
    if (data == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var order by rememberSaveable { mutableIntStateOf(0) }
    var pins by remember {
        mutableStateOf(
            platform.read("pins").orEmpty().lineSequence().filter { it.isNotEmpty() }.toSet()
        )
    }
    var menu by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Book?>(null) }
    var working by remember { mutableStateOf(false) }
    var removalFailed by remember { mutableStateOf(false) }
    var pendingPins by remember { mutableStateOf<LibraryResults?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val result by
        produceState<LibraryResults?>(null, archives, data, query, filter, order, pins) {
            refreshing = true
            val q = query
            val mode = filter
            val sort = order
            val pinned = pins
            value =
                withContext(Dispatchers.Default) {
                    libraryResults(archives, data.copies, q, mode, sort, pinned, data.indexSizes)
                }
            refreshing = false
        }
    val rows = result
    val bar = colors.primary
    val savedBytes = remember(data) { data.copies.values.sum() }
    val total = (data.used + data.available).coerceAtLeast(1L)
    val accent =
        if (colors.surface.luminance() > .5f) androidx.compose.ui.graphics.Color(0xffaf562d)
        else androidx.compose.ui.graphics.Color(0xffffb387)
    val indexColor = colors.tertiary
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Keep the filters and first result in view together, including with the keyboard open.
    LaunchedEffect(query, filter, order) {
        if (query.isNotBlank() || filter != 0 || order != 0) list.scrollToItem(1)
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Column(
                    Modifier.padding(20.dp, 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(colors.surfaceVariant)
                        .padding(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Available on device",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        IconButton({ refresh++ }) {
                            Icon(Icons.Outlined.Refresh, "Refresh storage")
                        }
                    }
                    Text(
                        data.available.amount(),
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1).sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Canvas(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)) {
                        drawRect(bar.copy(alpha = .14f))
                        if (data.indexes > 0)
                            drawRect(
                                indexColor,
                                size = size.copy(width = size.width * data.used / total),
                            )
                        drawRect(
                            accent,
                            size =
                                size.copy(width = size.width * (savedBytes + data.pending) / total),
                        )
                        drawRect(bar, size = size.copy(width = size.width * savedBytes / total))
                    }
                    Spacer(Modifier.height(16.dp))
                    for ((name, bytes, color) in
                        listOfNotNull(
                            Triple("Offline copies", savedBytes, bar),
                            Triple("Transfers", data.pending, accent),
                            if (data.indexes > 0)
                                Triple("Article indexes", data.indexes, indexColor)
                            else null,
                        )) {
                        Row(
                            Modifier.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(10.dp).background(color, CircleShape))
                            Text(name, Modifier.weight(1f).padding(start = 10.dp))
                            Text(bytes.amount(), fontWeight = FontWeight.Medium)
                        }
                    }
                    TextButton(transfers) { Text("Manage downloads") }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 18.dp)) {
                    Heading("Manage library", Modifier.padding(vertical = 8.dp), 24)
                    SearchBox(
                        query,
                        { query = it },
                        Modifier.fillMaxWidth(),
                        hint = "Filter by title or details",
                    )
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("All", "Copies", "Linked", "Pinned", "Indexed").forEachIndexed { i, label ->
                            FilterChip(
                                filter == i,
                                { filter = i },
                                { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = CircleShape,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val sorts = listOf("Largest", "Newest", "A–Z")
                        Box {
                            TextButton({ menu = true }) {
                                Text(sorts[order])
                                Icon(Icons.Outlined.ArrowDropDown, null)
                            }
                            DropdownMenu(menu, { menu = false }) {
                                sorts.forEachIndexed { i, label ->
                                    DropdownMenuItem(
                                        { Text(label) },
                                        {
                                            order = i
                                            menu = false
                                        },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (rows != null && rows.books.isNotEmpty())
                            TextButton({ pendingPins = rows }, enabled = !refreshing) {
                                Text(if (rows.allPinned) "Unpin results" else "Pin results")
                            }
                    }
                    if (rows != null)
                        Text(
                            "${rows.books.size} ${if(rows.books.size==1)"collection" else "collections"}  ·  ${if (filter == 4) "${rows.indexBytes.amount()} in indexes" else "${rows.bytes.amount()} in copies"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                        )
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (rows != null) {
                items(rows.books, key = { it.id }) { book ->
                    StorageRow(
                        book,
                        if (filter == 4) "" else data.copies[book.id]?.amount() ?: "Linked",
                        data.indexSizes[book.id],
                        if (filter == 4) ({
                            removalFailed = false
                            removing = book
                        }) else null,
                        open,
                        book.id in pins,
                    ) {
                        pins = if (book.id in pins) pins - book.id else pins + book.id
                        platform.write("pins", pins.joinToString("\n"))
                    }
                }
                if (rows.books.isEmpty())
                    item {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                if (archives.isEmpty()) "Add an archive to manage it here."
                                else if (filter == 4 && data.indexSizes.isEmpty()) "No local search indexes."
                                else "No matching collections.",
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            if (archives.isNotEmpty() && (query.isNotEmpty() || filter != 0))
                                TextButton({
                                    query = ""
                                    filter = 0
                                }) { Text("Show all collections") }
                        }
                    }
            }
        }
        if (rows != null && rows.books.size > 40) {
            val books = rows.books
            val current by
                remember(list, books) {
                    derivedStateOf { (list.firstVisibleItemIndex - 2).coerceIn(0, books.lastIndex) }
                }
            var target by remember(books) { mutableStateOf<Float?>(null) }
            val index = target?.toInt() ?: current
            HorizontalDivider()
            Row(
                Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton({ scope.launch { list.scrollToItem(0) } }) {
                    Icon(Icons.Outlined.VerticalAlignTop, "Back to filters")
                }
                Column(Modifier.weight(1f).padding(top = 8.dp)) {
                    Text(
                        "${index+1} / ${books.size}   ${books[index].title}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Slider(
                        target ?: current.toFloat(),
                        { target = it },
                        valueRange = 0f..books.lastIndex.toFloat(),
                        onValueChangeFinished = {
                            val to = target?.toInt() ?: current
                            target = null
                            scope.launch { list.scrollToItem(to + 2) }
                        },
                    )
                }
                IconButton({ scope.launch { list.scrollToItem(books.size + 1) } }) {
                    Icon(Icons.Outlined.VerticalAlignBottom, "Last collection")
                }
            }
        }
    }
    removing?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!working) removing = null },
            title = { Text("Remove search index?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(target.title, fontWeight = FontWeight.SemiBold)
                    Text("This stops any indexing in progress. Your archive, notes and bookmarks stay here. You can rebuild the index later.")
                    data.indexSizes[target.id]?.let { Text("Index size · ${it.amount()}") }
                    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (removalFailed) Text("Could not remove the whole index. Try again.", color = colors.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !working, onClick = {
                    working = true
                    removalFailed = false
                    scope.launch {
                        try {
                            if (platform.removeSearchIndex(target)) removing = null
                            else removalFailed = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            removalFailed = true
                        } finally {
                            working = false
                            refresh++
                        }
                    }
                }) { Text("Remove index", color = colors.error) }
            },
            dismissButton = { TextButton({ removing = null }, enabled = !working) { Text("Cancel") } },
        )
    }
    pendingPins?.let { selection ->
        AlertDialog(
            { pendingPins = null },
            title = {
                Text(
                    if (selection.allPinned) "Unpin these collections?"
                    else "Pin these collections?"
                )
            },
            text = {
                Text(
                    if (selection.books.size == 1) "This affects one collection."
                    else
                        "This affects all ${selection.books.size} matching collections, including those off screen."
                )
            },
            confirmButton = {
                TextButton({
                    pins = selection.updatePins(pins)
                    platform.write("pins", pins.joinToString("\n"))
                    pendingPins = null
                }) {
                    Text(if (selection.allPinned) "Unpin all" else "Pin all")
                }
            },
            dismissButton = { TextButton({ pendingPins = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StorageRow(
    book: Book,
    amount: String,
    indexBytes: Long?,
    removeIndex: (() -> Unit)?,
    open: (Book) -> Unit,
    pinned: Boolean,
    toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable { open(book) }.padding(20.dp, 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconToggleButton(pinned, { toggle() }) {
            Icon(
                Icons.Outlined.PushPin,
                if (pinned) "Unpin ${book.title}" else "Pin ${book.title}",
                tint = if (pinned) colors.primary else colors.onSurfaceVariant.copy(alpha = .55f),
            )
        }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                book.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (amount.isEmpty()) book.info else book.info.substringBefore(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (indexBytes != null)
                Text("Index · ${indexBytes.amount()}", color = colors.tertiary,
                    style = MaterialTheme.typography.labelLarge)
        }
        if (removeIndex != null && indexBytes != null) {
            IconButton(removeIndex) {
                Icon(Icons.Outlined.DeleteOutline, "Remove search index for ${book.title}")
            }
        }
        if (amount.isNotEmpty())
            Text(amount, color = colors.primary, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
    }
}
