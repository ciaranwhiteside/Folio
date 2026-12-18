package folio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlin.math.*

internal data class BriefQuote(val source: Page, val text: String)
private data class BriefCandidate(val quote: BriefQuote, val terms: Set<String>, val relevance: Double)
private val token = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*""")
private val boundary = Regex("""(?:…+|\.{3,}|(?<=[.!?])\s+|(?<=[。！？]))""")
private val compact = Regex("""[\u3040-\u30ff\u3400-\u9fff\u0e00-\u0eff]""")

private fun features(text: String) = buildSet {
    for (match in token.findAll(text.lowercase())) {
        val word = match.value
        if (word.length >= 2 && compact.containsMatchIn(word)) {
            for (i in 1 until word.length) {
                if (!word[i].isSurrogate() && !word[i-1].isSurrogate()) add(word.substring(i-1, i+1))
            }
        } else if (word.length >= 2) add(word)
    }
}

// Extract only contiguous source text. Re-rank after each choice to reward new
// evidence and avoid counting syndicated copies as independent observations.
internal suspend fun researchBrief(query: String, selected: List<Page>): List<BriefQuote> =
    withContext(Dispatchers.Default) {
        val targets = features(query.take(512))
        val frequencies = mutableMapOf<String, Int>()
        val pool = mutableListOf<BriefCandidate>()
        for (page in selected) {
            ensureActive()
            val excerpt = searchExcerpt(page.matchText, query, 52).text
            val parts = boundary.split(excerpt).map { it.trim() }.filter { it.length in 12..440 }
            val candidates = parts.mapNotNull { part ->
                val words = features(part)
                if (words.size < 3) return@mapNotNull null
                val overlap = words.count { it in targets }
                val literal = query.isNotBlank() && part.contains(query.trim(), true)
                if (!literal && targets.isNotEmpty() && overlap == 0) return@mapNotNull null
                val relevance = overlap.toDouble() / max(1, targets.size) +
                    (if (literal) 0.4 else 0.0) + min(words.size, 16) / 64.0
                BriefCandidate(BriefQuote(page, part), words, relevance)
            }
            val best = candidates.maxByOrNull { it.relevance } ?: continue
            pool.add(best)
            for (word in best.terms) frequencies[word] = (frequencies[word] ?: 0) + 1
        }
        val weights = frequencies.mapValues { 1.0 + ln((pool.size + 1.0) / (it.value + 1)) }
        val covered = mutableSetOf<String>()
        val books = mutableSetOf<String>()
        val chosen = mutableListOf<BriefCandidate>()
        while (chosen.size < 6 && pool.isNotEmpty()) {
            ensureActive()
            var winner: BriefCandidate? = null
            var high = Double.NEGATIVE_INFINITY
            for (candidate in pool) {
                val words = candidate.terms
                val duplicate = chosen.any { other ->
                    val common = words.count { it in other.terms }
                    common * 5 >= 4 * max(words.size, other.terms.size)
                }
                if (duplicate) continue
                val novelty = words.sumOf { if (it in covered) 0.0 else weights.getValue(it) } /
                    words.sumOf { weights.getValue(it) }
                val score = candidate.relevance + novelty * 0.65 +
                    if (candidate.quote.source.book !in books) 0.5 else 0.0
                if (score > high) {
                    high = score
                    winner = candidate
                }
            }
            val next = winner ?: break
            chosen.add(next)
            books.add(next.quote.source.book)
            covered.addAll(next.terms)
            pool.remove(next)
        }
        chosen.map { it.quote }
    }

internal fun briefText(query: String, quotes: List<BriefQuote>, titles: Map<String, String>) =
    buildString {
        appendLine(query)
        quotes.forEachIndexed { i, quote ->
            appendLine()
            appendLine("“" + quote.text + "” [" + (i + 1) + "]")
        }
        appendLine()
        quotes.forEachIndexed { i, quote ->
            appendLine("[" + (i + 1) + "] " + quote.source.title + " — " +
                (titles[quote.source.book] ?: "Offline collection"))
        }
    }.trimEnd()

@Suppress("DEPRECATION")
@Composable
internal fun ResearchBrief(query: String, titles: Map<String, String>, session: ComparisonSession, rows: List<BriefQuote>, open: (Page) -> Unit) {
    val selected = session.selected
    val clipboard = LocalClipboardManager.current
    var copied by remember(query, rows) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(copied) {
        if (copied == true) { delay(3000); copied = null }
    }
    val back = { session.summary = null }
    Dialog(back, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 760.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(Modifier.padding(horizontal = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to comparison") }
                    Text("Research brief", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                LazyColumn(Modifier.weight(1f), state = session.briefScroll, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item {
                        Text(query, style = MaterialTheme.typography.headlineSmall)
                        Text("Offline selection of excerpts from " + selected.size +
                            " passages. Check each source for context.", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (rows.isEmpty()) item { Text("No substantial excerpts matched. Select longer passages or try a different search.") }
                    itemsIndexed(rows) { i, quote ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("[" + (i + 1) + "] " + (titles[quote.source.book] ?: "Offline collection"),
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                                Text(quote.source.title, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                SelectionContainer { Text(highlight(quote.text, query), style = MaterialTheme.typography.bodyLarge) }
                                TextButton({ open(quote.source.openSearchResult(quote.text, quote.text)) },
                                    Modifier.semantics { contentDescription = "Open source: " + quote.source.title }) {
                                    Text("Open source")
                                }
                            }
                        }
                    }
                }
                if (copied == false) Text("Couldn’t copy. Select an excerpt to copy it individually.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                if (rows.isNotEmpty()) Button({
                    copied = try {
                        clipboard.setText(AnnotatedString(briefText(query, rows, titles)))
                        true
                    } catch (_: Exception) {
                        false
                    }
                }, Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(if (copied == true) "Copied" else "Copy brief with sources",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
}
