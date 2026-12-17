package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.ln
import kotlin.math.sqrt

internal data class Passage(val index: Int, val section: String, val text: String, val match: String = "",
    val highlights: Set<String> = emptySet(),
) {
    // Android WebView searches rendered text. Include nearby words to distinguish repeated hits.
    val contextPhrase: String
        get() {
            if (match.isEmpty()) return phrase
            val at = text.indexOf(match)
            if (at < 0) return match
            val before = text.substring(0, at).removePrefix("…")
            val after = text.substring(at + match.length).removeSuffix("…")
            val left = if (before.length <= 24) before else
                before.takeLast(24).trimStart { it.isLowSurrogate() }.substringAfter(' ')
            val right = if (after.length <= 32) after else
                after.take(32).trimEnd { it.isHighSurrogate() }.substringBeforeLast(' ')
            return (left + match + right).trim()
        }

    val phrase: String
        get() {
            if (match.isNotEmpty()) return match
            if (text.length <= 64) return text
            val boundary = text.lastIndexOf(' ', startIndex = 64)
            return text.take(if (boundary >= 40) boundary else 64).trimEnd { it.isHighSurrogate() }
        }
}

private val spaces = Regex("\\s+")
private val sentenceEnd = Regex("""[。！？]|[.!?](?:\[\d+])*(?=\s|$)""")
private val words = Regex("[\\p{L}\\p{N}]+")
private data class Candidate(val passage: Passage, val terms: Set<String>)

private fun ArticleBlock.prefix(limit: Int) = buildString {
    for (span in spans) {
        append(span.text, 0, minOf(limit - length, span.text.length))
        if (length == limit) break
    }
}.trimEnd { it.isHighSurrogate() }

private fun Char.compactScript() = this in '一'..'鿿' || this in '㐀'..'䶿' || this in 'ぁ'..'ヿ'

internal fun passageTerms(text: String): Set<String> = buildSet {
    for (match in words.findAll(text.lowercase())) {
        val token = match.value
        if (token.any { it.compactScript() }) {
            for (i in 1 until token.length) {
                if (token[i - 1].compactScript() && token[i].compactScript())
                    add(token.substring(i - 1, i + 1))
                if (size >= 64) break
            }
        } else if (token.length in 4..36) add(token)
        if (size >= 64) break
    }
}

// Sample across the entire document, including its first and last prose blocks.
// The returned indices are always original reader block indices.
internal suspend fun keyPassages(blocks: List<ArticleBlock>): List<Passage> {
    var section = ""
    val candidates = mutableListOf<Candidate>()
    val frequency = hashMapOf<String, Int>()
    val seen = hashSetOf<String>()
    val prose = blocks.count { it.tag == "p" || it.tag == "blockquote" }
    var ordinal = 0
    var sample = 0
    for ((index, block) in blocks.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (block.tag.length == 2 && block.tag.first() == 'h' && block.tag.last() in '1'..'6') {
            section = block.prefix(160).trim()
            continue
        }
        if (block.tag != "p" && block.tag != "blockquote") continue
        val current = ordinal++
        if (prose > 1500 && current.toLong() != sample.toLong() * (prose - 1) / 1499) continue
        sample++
        val raw = block.prefix(400)
        val text = raw.replace(spaces, " ").trim()
        if (text.length < 60 || text.count { it.isLetter() } < 35) {
            if (text.count { it.compactScript() } < 22) continue
        }
        val start = text.take(300).trimEnd { it.isHighSurrogate() }
        val excerpt = if (text.length <= 300 && raw.length < 400) start else {
            val sentence = sentenceEnd.findAll(start).lastOrNull()?.range?.last
            if (sentence != null && sentence >= 70) start.take(sentence + 1)
            else start.take(start.lastIndexOf(' ').takeIf { it >= 210 } ?: start.length) + "…"
        }
        if (!seen.add(excerpt.lowercase())) continue
        val terms = passageTerms(excerpt)
        for (term in terms) frequency[term] = (frequency[term] ?: 0) + 1
        candidates.add(Candidate(Passage(index, section, excerpt), terms))
    }
    val selected = mutableListOf<Candidate>()
    val covered = hashSetOf<String>()
    val scores = candidates.associateWith { candidate ->
        candidate.terms.sumOf { term ->
            val n = frequency.getValue(term)
            if (n < 2) 0.0 else ln(1.0 + n) * ln(1.0 + candidates.size.toDouble() / n)
        } / sqrt(1.0 + candidate.terms.size)
    }
    repeat(minOf(5, candidates.size)) {
        currentCoroutineContext().ensureActive()
        // Cover distinct sections before returning to a previously represented one.
        val sections = selected.mapTo(hashSetOf()) { it.passage.section }
        val fresh = candidates.filter { it.passage.section !in sections }
        val best = fresh.ifEmpty { candidates }.maxBy { candidate ->
            val overlap = candidate.terms.count { it in covered }.toDouble() / candidate.terms.size.coerceAtLeast(1)
            (1.0 + scores.getValue(candidate)) * (1.0 - overlap * .85) *
                (if (candidate === candidates.first() && selected.isEmpty()) 1.5 else 1.0)
        }
        candidates.remove(best)
        selected.add(best)
        covered.addAll(best.terms)
    }
    return selected.map { it.passage }.sortedBy { it.index }
}

internal data class PassageResults(val rows: List<Passage>, val limited: Boolean = false)

private val passageWord = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*""")

// A script transition can separate words without whitespace (for example 海洋CO2濃度).
// Match contiguous Han and kana terms literally, including overlapping search terms.
private fun compactAt(text: String, index: Int): Boolean {
    val c = text.getOrNull(index) ?: return false
    return c.compactScript() || (c.isHighSurrogate() && Character.isIdeographic(text.codePointAt(index)))
}

private fun compactBefore(text: String, index: Int) =
    index > 0 && (text[index - 1].compactScript() ||
        (text[index - 1].isLowSurrogate() && Character.isIdeographic(text.codePointBefore(index))))

internal class PassageMatcher(terms: Set<String>) {
    private val byInitial = terms.groupBy { it.first().lowercaseChar() }

    fun scan(
        text: String,
        check: () -> Unit = {},
        hit: (String, Int, Int) -> Unit,
    ) {
        for (token in passageWord.findAll(text)) {
            check()
            for (at in token.range) {
                if (at % 1024 == 0) check()
                val options = byInitial[text[at].lowercaseChar()] ?: continue
                if (at != token.range.first && !compactAt(text, at) && !compactBefore(text, at)) continue
                for (word in options) {
                    val end = at + word.length
                    if (end > token.range.last + 1 || !text.regionMatches(at, word, 0, word.length, true)) continue
                    if (end <= token.range.last && !compactAt(text, end) && !compactBefore(text, end)) continue
                    hit(word, at, end)
                }
            }
        }
    }
}

private suspend fun closestWords(text: String, terms: Set<String>, matcher: PassageMatcher): IntRange? {
    if (terms.isEmpty()) return null
    val context = currentCoroutineContext()
    val recent = linkedMapOf<String, Int>()
    var best: IntRange? = null
    var furthest = 0
    matcher.scan(text, { context.ensureActive() }) { word, at, end ->
        recent.remove(word)
        recent[word] = at
        // A later occurrence of the same fixed-length term always ends later.
        furthest = maxOf(furthest, end)
        if (recent.size == terms.size) {
            val start = recent.values.first()
            val previous = best
            if (furthest - start <= 100 && (previous == null || furthest - start < previous.last - previous.first + 1))
                best = start until furthest
        }
    }
    return best
}

// Keep the original block index even when the excerpt starts far into a paragraph.
internal suspend fun matchingPassages(blocks: List<ArticleBlock>, phrase: String, nearby: Boolean = false): PassageResults {
    val term = phrase.trim().replace(spaces, " ")
    require(term.length in 1..100)
    val terms = if (nearby) passageWord.findAll(term).map { it.value.lowercase() }.toSet() else emptySet()
    val matcher = if (nearby) PassageMatcher(terms) else null
    val rows = mutableListOf<Passage>()
    var section = ""
    var remaining = 600_000
    for ((index, block) in blocks.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (block.tag.length == 2 && block.tag.first() == 'h' && block.tag.last() in '1'..'6') {
            section = block.text.trim().take(160)
            continue
        }
        if (block.tag != "p" && block.tag != "blockquote") continue
        if (remaining <= 0 || rows.size == 50) return PassageResults(rows, true)
        val raw = block.text
        val text = raw.take(remaining).replace(spaces, " ").trim()
        remaining -= raw.length
        val span = if (matcher != null) closestWords(text, terms, matcher) else null
        val at = if (nearby) span?.first ?: -1 else text.indexOf(term, ignoreCase = true)
        if (at >= 0) {
            var start = (at - 90).coerceAtLeast(0)
            if (start > 0) {
                val boundary = text.indexOf(' ', start)
                if (boundary in start until at) start = boundary + 1
                else if (text[start].isLowSurrogate()) start--
            }
            val after = if (span == null) at + term.length else span.last + 1
            var end = (after + 130).coerceAtMost(text.length)
            if (end < text.length) {
                val boundary = text.lastIndexOf(' ', end)
                if (boundary > after) end = boundary
                else if (text[end].isLowSurrogate()) end--
            }
            val excerpt = (if (start > 0) "…" else "") +
                text.substring(start, end).trimEnd { it.isHighSurrogate() } +
                (if (end < text.length || remaining < 0) "…" else "")
            rows.add(Passage(index, section, excerpt, text.substring(at, after), terms))
        }
        if (remaining < 0) return PassageResults(rows, true)
    }
    return PassageResults(rows)
}

@Composable
private fun Passage.highlighted(): AnnotatedString {
    if (match.isEmpty()) return AnnotatedString(text)
    val colors = MaterialTheme.colorScheme
    return buildAnnotatedString {
        append(text)
        if (highlights.isNotEmpty()) {
            PassageMatcher(highlights).scan(text) { _, start, end ->
                addStyle(SpanStyle(background = colors.primary, color = colors.onPrimary), start, end)
            }
            return@buildAnnotatedString
        }
        var at = text.indexOf(match, ignoreCase = true)
        while (at >= 0) {
            addStyle(SpanStyle(background = colors.primary, color = colors.onPrimary), at, at + match.length)
            at = text.indexOf(match, at + match.length, ignoreCase = true)
        }
    }
}

@Composable
internal fun PassageDialog(
    load: suspend () -> List<ArticleBlock>,
    close: () -> Unit,
    open: (Passage) -> Unit,
) {
    val notes = LocalPassageNotes.current
    var filtering by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var nearby by remember { mutableStateOf(false) }
    val term = if (filtering && query.length <= 100) query.trim() else ""
    val blocks by produceState<List<ArticleBlock>?>(null) {
        value = try {
            withContext(Dispatchers.Default) { load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    val body = blocks
    var results by remember(body, term, nearby) { mutableStateOf<PassageResults?>(null) }
    LaunchedEffect(body, term, nearby) {
        if (body == null) return@LaunchedEffect
        if (term.isNotEmpty()) delay(130)
        results = withContext(Dispatchers.Default) {
            if (term.isEmpty()) PassageResults(keyPassages(body)) else matchingPassages(body, term, nearby)
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = {
            if (filtering) Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(101) },
                    isError = query.length > 100,
                    label = { Text(if (nearby) "Find words" else "Find a phrase") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FilterChip(nearby, { nearby = !nearby }, { Text("Nearby words") },
                    leadingIcon = if (nearby) ({ Text("✓") }) else null)
            } else Text("Key passages")
        },
        dismissButton = {
            TextButton({ filtering = !filtering }) {
                Text(if (filtering) "Key passages" else "Find passages")
            }
        },
        text = {
            val rows = results?.rows
            when {
                filtering && query.length > 100 -> Text("Use a phrase of up to 100 characters.")
                filtering && nearby && !passageWord.containsMatchIn(term) -> Text("Separate terms with spaces. They can appear in any order within 100 characters of one paragraph.")
                filtering && term.isEmpty() -> Text("Enter words in order to find and quote matching paragraphs offline.")
                rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                rows.isEmpty() && term.isNotEmpty() -> Text(
                    if (results?.limited == true) "No matches in the first 600,000 characters. Try Find in page."
                    else if (nearby) "No paragraph contains all those words within 100 characters. Try fewer words."
                    else "No matching paragraphs. Try a shorter phrase."
                )
                rows.isEmpty() -> Text("No passages available. Try Find in page.")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(
                        when {
                            term.isEmpty() -> "Selected offline across sections, in reading order. Choose a passage to see it in context."
                            results?.limited == true -> "Showing the first ${rows.size} matching paragraphs from a limited scan."
                            rows.size == 1 -> "1 matching paragraph"
                            else -> "${rows.size} matching paragraphs"
                        },
                        style = MaterialTheme.typography.bodySmall) }
                    itemsIndexed(rows) { i, row ->
                        Surface(onClick = { open(row) }, shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant) {
                            Column(Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(row.section.ifBlank { "Passage ${i + 1}" },
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold)
                                Text(row.highlighted(), style = MaterialTheme.typography.bodyLarge)
                                if (notes != null) {
                                    val draft = notes.draft(row.text)
                                    if (draft == null)
                                        Text("This excerpt won’t fit. Shorten the note first.",
                                            style = MaterialTheme.typography.bodySmall)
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
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Close") } },
    )
}
