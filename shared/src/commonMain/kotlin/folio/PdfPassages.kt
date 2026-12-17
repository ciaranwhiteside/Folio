package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

private val ligatures = listOf("ff", "fi", "fl", "ffi", "ffl", "st", "st")

// Keep the rendered page intact. Only search keys expand presentation glyphs.
fun documentSearchText(text: String): String = foldDocument(text, false, null)

private fun foldDocument(text: String, spaces: Boolean, offsets: IntArray?): String {
    val first = text.indexOfFirst { it in '\uFB00'..'\uFB06' || it == '\u00ad' || spaces && it.isWhitespace() }
    if (first < 0) return text
    return buildString(text.length) {
        append(text, 0, first)
        for (i in 0 until first) offsets?.set(i, i)
        for (i in first until text.length) {
            val ch = text[i]
            when {
                ch == '\u00ad' -> continue
                ch in '\uFB00'..'\uFB06' -> for (letter in ligatures[ch - '\uFB00']) {
                    offsets?.set(length, i)
                    append(letter)
                }
                spaces && ch.isWhitespace() && lastOrNull() == ' ' -> continue
                else -> {
                    offsets?.set(length, i)
                    append(if (spaces && ch.isWhitespace()) ' ' else ch)
                }
            }
        }
    }
}

fun pdfMatches(text: String, query: String) = documentRanges(text, query).toList()

fun documentRanges(text: String, query: String): Sequence<IntRange> = sequence {
    val term = foldDocument(query, true, null).trim()
    if (term.isEmpty()) return@sequence
    val spaces = ' ' in term
    val extra = text.sumOf { if (it in '\uFB00'..'\uFB06') ligatures[it - '\uFB00'].length - 1 else 0 }
    val irregular = spaces && text.indices.any { i ->
        text[i].isWhitespace() && (text[i] != ' ' || (i > 0 && text[i - 1] == ' '))
    }
    val offsets = if (irregular || extra > 0 || '\u00ad' in text) IntArray(text.length + extra) else null
    val flat = if (offsets == null) text else foldDocument(text, spaces, offsets)
    var start = 0
    var previousEnd = -1
    while (start < flat.length) {
        val at = flat.indexOf(term, start, ignoreCase = true)
        if (at < 0) break
        start = at + term.length
        val range = if (flat === text || offsets == null) at until start else offsets[at]..offsets[start - 1]
        // Multiple letters can share one glyph. Never emit overlapping selections.
        if (previousEnd < range.first) {
            yield(range)
            previousEnd = range.last
        }
    }
}

// Work from the selected source range, even if the same words appear elsewhere on this page.
internal fun pdfQuote(text: String, range: IntRange, context: Boolean): String {
    var start = range.first
    var end = range.last + 1
    if (context) {
        start = (start - 110).coerceAtLeast(0)
        end = (end + 150).coerceAtMost(text.length)
        if (start > 0) {
            val boundary = (start until range.first).firstOrNull { text[it].isWhitespace() }
            if (boundary != null) start = boundary + 1
            else if (start > 0 && text[start].isLowSurrogate()) start--
        }
        if (end < text.length) {
            val boundary = (end downTo range.last + 1).firstOrNull { text[it].isWhitespace() }
            if (boundary != null) end = boundary
            else if (text[end].isLowSurrogate()) end--
        }
    }
    val excerpt = text.substring(start, end).trim().replace(Regex("\\s+"), " ")
    return (if (context && start > 0) "…" else "") + excerpt +
        (if (context && end < text.length) "…" else "")
}

@Composable
private fun PdfMatchPicker(
    page: Int, text: String, matches: List<IntRange>, selected: Int, dismiss: () -> Unit, choose: (Int) -> Unit,
) {
    val state = rememberLazyListState(selected)
    val marker = SpanStyle(background = MaterialTheme.colorScheme.tertiaryContainer,
        color = MaterialTheme.colorScheme.onTertiaryContainer)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Matches on page $page") },
        text = {
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(matches.size) { index ->
                    val range = matches[index]
                    val snippet = remember(text, range, marker) {
                        val start = (range.first - 55).coerceAtLeast(0)
                        val end = (range.last + 96).coerceAtMost(text.length)
                        val spaces = Regex("\\s+")
                        buildAnnotatedString {
                            if (start > 0) append("…")
                            append(text.substring(if (text[start].isLowSurrogate()) start - 1 else start,
                                range.first).replace(spaces, " "))
                            withStyle(marker) { append(text.substring(range).replace(spaces, " ")) }
                            append(text.substring(range.last + 1,
                                if (end < text.length && text[end].isLowSurrogate()) end - 1 else end).replace(spaces, " "))
                            if (end < text.length) append("…")
                        }
                    }
                    Surface(
                        selected = index == selected, onClick = { choose(index) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (index == selected) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text("Match ${index + 1}", style = MaterialTheme.typography.labelLarge)
                            Text(snippet, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text("Close") } },
    )
}

@Composable
private fun PdfQuoteDialog(
    page: Int,
    text: String,
    active: IntRange,
    notes: PassageNotes,
    close: () -> Unit,
) {
    var context by remember { mutableStateOf(true) }
    val quote = remember(context) { pdfQuote(text, active, context) }
    val draft = notes.draft(quote)
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Quote from page $page") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(context, role = Role.Checkbox) { context = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(context, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text("Include surrounding text")
                }
                Text(quote, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
                if (draft == null) Text("This quote won’t fit. Shorten the note or quote first.")
            }
        },
        confirmButton = {
            TextButton({
                close()
                notes.review(draft ?: notes.existing)
            }) {
                Text(when (draft) {
                    null -> "Edit note"
                    notes.existing -> "View in note"
                    else -> "Add to note"
                })
            }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
fun PdfPassages(
    text: String,
    page: Int,
    size: Int,
    query: String,
    clear: () -> Unit,
    steps: Flow<Int> = emptyFlow(),
    scrollbar: @Composable BoxScope.(ScrollState) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val matches = remember(text, query) { pdfMatches(text, query) }
    var selected by remember(page, text, query) { mutableIntStateOf(0) }
    fun step(delta: Int) {
        if (matches.isNotEmpty()) selected = (selected + delta).mod(matches.size)
    }
    LaunchedEffect(steps, page, text, query) { steps.collect { step(it) } }
    val active = matches.getOrNull(selected)
    val notes = LocalPassageNotes.current
    var jump by remember { mutableIntStateOf(0) }
    var picking by remember(page, text, query) { mutableStateOf(false) }
    if (picking) PdfMatchPicker(page, text, matches, selected, { picking = false }) {
        selected = it
        jump++
        picking = false
    }
    var quoting by remember(page, text, query, active) { mutableStateOf(false) }
    if (quoting && active != null && notes != null)
        PdfQuoteDialog(page, text, active, notes) { quoting = false }
    val scroll = rememberScrollState()
    var layout by remember(text, size) { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(active, layout, jump) {
        val result = layout ?: return@LaunchedEffect
        if (active != null) scroll.scrollTo(result.getBoundingBox(active.first).top.toInt().coerceAtLeast(0))
    }
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(scroll).padding(24.dp)) {
                Text("Page $page  ·  Extracted text", color = colors.primary,
                    style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(18.dp))
                SelectionContainer {
                    Text(
                        remember(text, active) {
                            buildAnnotatedString {
                                append(text)
                                if (active != null) addStyle(searchMarker, active.first, active.last + 1)
                            }
                        },
                        color = colors.onSurface,
                        fontSize = (18f * size / 100).sp,
                        lineHeight = (29f * size / 100).sp,
                        onTextLayout = { layout = it },
                    )
                }
            }
            scrollbar(scroll)
        }
        if (query.isNotBlank()) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val picker = if (matches.size > 1) Modifier.clickable(
                    role = Role.Button, onClickLabel = "Browse matches on this page"
                ) { picking = true } else Modifier
                Column(Modifier.weight(1f).then(picker).heightIn(min = 48.dp),
                    verticalArrangement = Arrangement.Center) {
                    Text(query, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (active == null) "No match" else "${selected + 1} of ${matches.size}",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.labelLarge,
                        )
                        if (matches.size > 1) Icon(Icons.Outlined.ArrowDropDown, null)
                    }
                }
                if (active != null && notes != null)
                    IconButton({ quoting = true }) {
                        Icon(Icons.Outlined.EditNote, "Quote this match")
                    }
                if (matches.size > 1) {
                    IconButton({ step(-1) }) {
                        Icon(Icons.Outlined.KeyboardArrowUp, "Previous match on page")
                    }
                    IconButton({ step(1) }) {
                        Icon(Icons.Outlined.KeyboardArrowDown, "Next match on page")
                    }
                }
                IconButton(clear) { Icon(Icons.Outlined.Close, "Clear PDF search") }
            }
        }
    }
}
