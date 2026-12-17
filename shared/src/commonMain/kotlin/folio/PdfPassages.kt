package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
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

// Keep original offsets so a phrase split across PDF lines can be selected without reflowing it.
fun pdfMatches(text: String, query: String): List<IntRange> {
    val term = query.trim().replace(Regex("\\s+"), " ")
    if (term.isEmpty()) return emptyList()
    val offsets = if (' ' in term) IntArray(text.length) else null
    val flat = if (offsets == null) text else buildString {
        text.forEachIndexed { i, ch ->
            if (!ch.isWhitespace() || lastOrNull() != ' ') {
                offsets[length] = i
                append(if (ch.isWhitespace()) ' ' else ch)
            }
        }
    }
    return buildList {
        var start = 0
        while (start < flat.length) {
            val at = flat.indexOf(term, start, ignoreCase = true)
            if (at < 0) break
            start = at + term.length
            add(if (offsets == null) at until start else offsets[at]..offsets[start - 1])
        }
    }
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
    var selected by remember(text, query) { mutableIntStateOf(0) }
    fun step(delta: Int) {
        if (matches.isNotEmpty()) selected = (selected + delta).mod(matches.size)
    }
    LaunchedEffect(steps, text, query) { steps.collect { step(it) } }
    val active = matches.getOrNull(selected)
    val scroll = rememberScrollState()
    var layout by remember(text, size) { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(active, layout) {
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
                Text(query, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (active == null) "No match" else "${selected + 1} of ${matches.size}",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelLarge,
                )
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
