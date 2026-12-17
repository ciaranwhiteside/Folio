package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.ln
import kotlin.math.sqrt

internal data class Passage(val index: Int, val section: String, val text: String) {
    val phrase: String
        get() {
            if (text.length <= 64) return text
            val boundary = text.lastIndexOf(' ', startIndex = 64)
            return text.take(if (boundary >= 40) boundary else 64).trimEnd { it.isHighSurrogate() }
        }
}

private val spaces = Regex("\\s+")
private val sentenceEnd = Regex("""[.!?。！？](?:\[\d+])*(?=\s|$)""")
private val words = Regex("[\\p{L}\\p{N}]+")
private data class Candidate(val passage: Passage, val terms: Set<String>)

// Bounded extractive ranking. Prefer shared vocabulary, then penalize repetition.
// The returned indices are always original reader block indices.
internal suspend fun keyPassages(blocks: List<ArticleBlock>): List<Passage> {
    var section = ""
    val candidates = mutableListOf<Candidate>()
    val frequency = hashMapOf<String, Int>()
    val seen = hashSetOf<String>()
    var remaining = 600_000
    for ((index, block) in blocks.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (remaining <= 0 || candidates.size >= 1500) break
        if (block.tag.length == 2 && block.tag.first() == 'h' && block.tag.last() in '1'..'6') {
            section = block.text.trim().take(160)
            continue
        }
        if (block.tag != "p" && block.tag != "blockquote") continue
        val raw = block.text.take(1600)
        remaining -= raw.length
        val text = raw.replace(spaces, " ").trim()
        if (text.length < 60 || text.count { it.isLetter() } < 35) continue
        val start = text.take(300).trimEnd { it.isHighSurrogate() }
        if (!seen.add(start.lowercase())) continue
        val terms = words.findAll(start.lowercase()).map { it.value }
            .filter { it.length in 4..36 }.toSet()
        for (term in terms) frequency[term] = (frequency[term] ?: 0) + 1
        val excerpt = if (text.length <= 300) start else {
            val sentence = sentenceEnd.findAll(start).lastOrNull()?.range?.last
            if (sentence != null && sentence >= 70) start.take(sentence + 1)
            else start.take(start.lastIndexOf(' ').takeIf { it >= 210 } ?: start.length) + "…"
        }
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
        val best = candidates.maxBy { candidate ->
            val overlap = candidate.terms.count { it in covered }.toDouble() / candidate.terms.size.coerceAtLeast(1)
            val repeated = selected.any { it.passage.section == candidate.passage.section }
            (1.0 + scores.getValue(candidate)) * (1.0 - overlap * .85) *
                (if (repeated) .55 else 1.0) * (if (candidate === candidates.first() && selected.isEmpty()) 1.5 else 1.0)
        }
        candidates.remove(best)
        selected.add(best)
        covered.addAll(best.terms)
    }
    return selected.map { it.passage }.sortedBy { it.index }
}

@Composable
internal fun PassageDialog(
    load: suspend () -> List<ArticleBlock>,
    close: () -> Unit,
    open: (Passage) -> Unit,
) {
    val notes = LocalPassageNotes.current
    val passages by produceState<List<Passage>?>(null) {
        value = try {
            withContext(Dispatchers.Default) { keyPassages(load()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Key passages") },
        text = {
            val rows = passages
            when {
                rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                rows.isEmpty() -> Text("No passages available. Try Find in page.")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text("Selected offline in reading order. Choose a passage to see it in context.",
                        style = MaterialTheme.typography.bodySmall) }
                    itemsIndexed(rows) { i, row ->
                        Surface(onClick = { open(row) }, shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant) {
                            Column(Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(row.section.ifBlank { "Passage ${i + 1}" },
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold)
                                Text(row.text, style = MaterialTheme.typography.bodyLarge)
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
