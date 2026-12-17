import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import folio.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal val LocalArticleKeys = staticCompositionLocalOf<Flow<String>> { emptyFlow() }

internal fun ArticleBlock.level(): Int =
    if (tag.length == 2 && tag[0] == 'h' && tag[1] in '1'..'6') tag[1] - '0' else 0

internal fun List<Int>.sectionAt(index: Int): Int {
    val pos = binarySearch(index)
    return if (pos >= 0) pos else pos.inv() - 1
}

// Index snippets collapse whitespace, while links and preformatted blocks retain it.
// Match the normalized phrase and translate highlights back to original UTF-16 offsets.
internal class DesktopPhrase(query: String) {
    private val term = query.trim().replace(spaces, " ")
    private val flexible = ' ' in term
    private companion object {
        val spaces = Regex("""[\s\p{Z}]+""")
    }

    fun ranges(text: String): Sequence<IntRange> = sequence {
        if (term.isEmpty()) return@sequence
        val offsets = if (flexible && text.indices.any { i ->
                text[i].isWhitespace() && (text[i] != ' ' || (i > 0 && text[i - 1] == ' '))
            }) IntArray(text.length + 1) else null
        val body = if (offsets == null) text else buildString {
            for (i in text.indices) {
                val c = text[i]
                if (c.isWhitespace() && lastOrNull() == ' ') continue
                offsets[length] = i
                append(if (c.isWhitespace()) ' ' else c)
            }
            offsets[length] = text.length
        }
        var from = 0
        while (from < body.length) {
            val at = body.indexOf(term, from, ignoreCase = true)
            if (at < 0) break
            from = at + term.length
            yield((offsets?.get(at) ?: at) until (offsets?.get(from) ?: from))
        }
    }

    fun marked(text: String) = androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        for (range in ranges(text)) addStyle(searchMarker, range.first, range.last + 1)
    }
}

internal fun passagePreview(text: String, query: String): String {
    val hit = if (query.isBlank()) null else DesktopPhrase(query).ranges(text).firstOrNull()
    var start = ((hit?.first ?: 0) - 32).coerceAtLeast(0)
    if (start > 0 && text[start].isLowSurrogate()) start--
    var end = minOf(text.length, maxOf(start + 240, (hit?.last ?: 0) + 1))
    if (end < text.length && text[end].isLowSurrogate()) end++
    return (if (start > 0) "…" else "") +
        text.substring(start, end) +
        (if (end < text.length) "…" else "")
}

internal fun passageMatches(
    blocks: List<ArticleBlock>,
    query: String,
    contents: Boolean,
): List<Int> {
    if (query.isBlank()) return if (contents) blocks.indices.filter { blocks[it].level() > 0 } else emptyList()
    val phrase = DesktopPhrase(query)
    return blocks.indices.filter { i ->
        val block = blocks[i]
        (!contents || block.level() > 0) && phrase.ranges(block.text).any()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopOutline(
    blocks: List<ArticleBlock>,
    state: LazyListState,
    active: String,
    highlightMatches: (String) -> Unit,
    initialSearch: String = "",
    browse: @Composable () -> Unit,
) {
    var mode by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val headings = remember(blocks) { passageMatches(blocks, "", true) }
    val section = headings.sectionAt(state.firstVisibleItemIndex)
    val current = headings.getOrNull(section)
    val percent =
        when {
            !state.canScrollBackward -> 0
            !state.canScrollForward -> 100
            else ->
                (state.firstVisibleItemIndex * 100 / blocks.lastIndex.coerceAtLeast(1)).coerceIn(
                    0,
                    99,
                )
        }
    // Render the selected passage and its controls in the same frame as the chapter.
    var hits by remember(blocks, initialSearch) {
        mutableStateOf(if (initialSearch.isBlank()) emptyList() else passageMatches(blocks, initialSearch, false))
    }
    var selected by remember(blocks, initialSearch) { mutableIntStateOf(0) }
    LaunchedEffect(blocks, initialSearch) {
        if (initialSearch.isNotBlank()) {
            val target = hits.firstOrNull()
            if (target != null) state.scrollToItem(target)
            else {
                query = initialSearch
                mode = "Find in page"
            }
        }
    }
    fun openFind() {
        query = active
        mode = "Find in page"
    }
    fun step(delta: Int) {
        if (hits.isEmpty()) {
            openFind()
            return
        }
        selected = (selected + delta).mod(hits.size)
        val target = hits[selected]
        scope.launch { state.scrollToItem(target) }
    }
    val keys = LocalArticleKeys.current
    val handler by
        rememberUpdatedState<(String) -> Unit> { command ->
            when (command) {
                "next" -> step(1)
                "previous" -> step(-1)
                else -> openFind()
            }
        }
    LaunchedEffect(keys) { keys.collect { handler(it) } }
    if (!LocalReadingFocus.current) {
        FlowRow(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 12.dp)) {
            browse()
            TextButton(
                {
                    query = ""
                    mode = "Contents"
                },
                enabled = blocks.isNotEmpty(),
            ) {
                Icon(Icons.AutoMirrored.Outlined.List, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Contents")
            }
            TextButton(::openFind) {
                Icon(Icons.Outlined.Search, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Find in page")
            }
            if (current != null) {
                Text(
                    blocks[current].text,
                    Modifier.weight(1f)
                        .align(Alignment.CenterVertically)
                        .padding(horizontal = 10.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                { mode = "Jump to position" },
                Modifier.semantics { contentDescription = "Jump to position" },
            ) {
                Text("$percent%")
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
        }
        if (hits.isNotEmpty())
            Row(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(active, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${selected + 1} / ${hits.size}",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                IconButton({ step(-1) }) {
                    Icon(Icons.Outlined.KeyboardArrowUp, "Previous passage")
                }
                IconButton({ step(1) }) { Icon(Icons.Outlined.KeyboardArrowDown, "Next passage") }
                IconButton({
                    hits = emptyList()
                    highlightMatches("")
                }) {
                    Icon(Icons.Outlined.Close, "Clear highlights")
                }
            }
        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
    }
    if (mode == "Key passages") {
        PassageDialog({ blocks }, { mode = "" }) { passage ->
            mode = ""
            scope.launch { state.scrollToItem(passage.index) }
        }
    } else if (mode == "Jump to position") {
        val slider = remember { SliderState(value = percent / 100f) }
        val value = slider.value * 100f
        val target = (value * blocks.lastIndex / 100).roundToInt()
        AlertDialog(
            { mode = "" },
            title = { Text(mode) },
            text = {
                Column {
                    Text("${value.roundToInt()}%", style = MaterialTheme.typography.headlineMedium)
                    val heading = headings.getOrNull(headings.sectionAt(target))
                    Text(
                        passagePreview(blocks[heading ?: target].text, ""),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Slider(
                        state = slider,
                        onValueChange = { slider.value = it },
                        modifier = Modifier.semantics { contentDescription = "Article position" },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ slider.value = 0f }) { Text("Start") }
                        TextButton({ slider.value = 1f }) { Text("End") }
                    }
                }
            },
            confirmButton = {
                Button({
                    mode = ""
                    scope.launch {
                        state.scrollToItem(target)
                        if (value == 100f) state.scrollBy(Float.MAX_VALUE)
                    }
                }) {
                    Text("Jump")
                }
            },
            dismissButton = { TextButton({ mode = "" }) { Text("Cancel") } },
        )
    } else if (mode.isNotEmpty()) {
        val contents = mode == "Contents"
        val term = query.trim()
        val sectionSearch = remember(term) { SectionSearch(term) }
        val parents = remember(blocks, contents) {
            if (!contents) emptyMap() else {
                val labels = headings.map { SectionHeading(blocks[it].text, blocks[it].level()) }
                headings.zip(labels.sectionParents()).toMap()
            }
        }
        val found by
            key(mode, term) {
                produceState<List<Int>?>(null, blocks) {
                    value = null
                    value =
                        if (term.isBlank()) {
                            if (contents) headings else emptyList()
                        } else
                            withContext(Dispatchers.Default) {
                                if (contents) headings.filter { sectionSearch.matches(blocks[it].text, parents.getValue(it)) }
                                else passageMatches(blocks, term, false)
                            }
                }
            }
        val requester = remember { FocusRequester() }
        AlertDialog(
            { mode = "" },
            title = { Text(mode) },
            text = {
                Column {
                    OutlinedTextField(
                        query,
                        { query = it },
                        Modifier.fillMaxWidth().focusRequester(requester),
                        singleLine = true,
                        label = { Text(if (contents) "Find a section" else "Search this article") },
                    )
                    if (contents && term.isBlank()) {
                        TextButton({ mode = "Key passages" }) { Text("Key passages") }
                    }
                    LaunchedEffect(Unit) { if (!contents) requester.requestFocus() }
                    val rows = found
                    if (rows == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (rows.isEmpty()) {
                        Text(
                            if (term.isBlank()) "Enter a word or phrase" else "No matches",
                            Modifier.padding(12.dp),
                        )
                        if (!contents) ShorterPassageSearch(term) { query = it }
                    } else
                        key(term, rows) {
                            val start =
                                if (contents && term.isBlank()) section.coerceAtLeast(0) else 0
                            LazyColumn(
                                Modifier.heightIn(max = 380.dp),
                                state = rememberLazyListState(start),
                            ) {
                                itemsIndexed(rows) { pos, index ->
                                    val block = blocks[index]
                                    val here = contents && current == index
                                    Text(
                                        if (contents && term.isNotBlank()) {
                                            val context = parents.getValue(index)
                                            sectionSearch.marked(
                                                if (context.isEmpty()) block.text else "$context › ${block.text}"
                                            )
                                        } else DesktopPhrase(term).marked(passagePreview(block.text, term)),
                                        Modifier.fillMaxWidth()
                                            .clickable {
                                                if (!contents) {
                                                    hits = rows
                                                    selected = pos
                                                    highlightMatches(term)
                                                }
                                                mode = ""
                                                scope.launch { state.scrollToItem(index) }
                                            }
                                            .semantics { this.selected = here }
                                            .heightIn(min = 48.dp)
                                            .padding(
                                                start =
                                                    if (contents && term.isBlank()) (block.level() * 10).dp
                                                    else 10.dp,
                                                end = 8.dp,
                                                top = 14.dp,
                                                bottom = 14.dp,
                                            ),
                                        color =
                                            if (here) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface,
                                        fontWeight =
                                            if (here) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = if (contents) Int.MAX_VALUE else 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                }
            },
            confirmButton = { TextButton({ mode = "" }) { Text("Done") } },
        )
    }
}
