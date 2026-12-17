package folio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier

const val NOTE_LIMIT = 4000

/** Drafts are reviewed in the regular note editor before storage. */
class PassageNotes(val existing: String, val review: (String) -> Unit) {
    fun draft(excerpt: String): String? {
        val quote = "“${excerpt.trim()}”"
        if (quote in existing) return existing
        val text = if (existing.isBlank()) quote else "$existing\n\n$quote"
        return text.takeIf { it.length <= NOTE_LIMIT }
    }
}

val LocalPassageNotes = compositionLocalOf<PassageNotes?> { null }

// Folio appends each excerpt as a standalone curly-quoted line. Never search the surrounding note.
internal fun savedQuotes(note: String): List<String> = note.lineSequence()
    .map { it.trim() }
    .filter { it.length > 2 && it.first() == '“' && it.last() == '”' }
    .map { it.substring(1, it.lastIndex).trim().removePrefix("…").removeSuffix("…").trim() }
    .filter { it.isNotEmpty() }
    .distinct()
    .toList()

// Only shorten a failed search after the reader chooses which part to keep.
internal fun passageEnds(query: String): Pair<String, String>? {
    val text = query.trim()
    if (text.length < 48) return null
    val width = minOf(48, text.length / 2)
    val start = text.take(width).trimEnd { it.isHighSurrogate() }
    val end = text.takeLast(width).trimStart { it.isLowSurrogate() }
    val first = start.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
    val last = end.indexOfAny(charArrayOf(' ', '\n', '\t'))
    return start.take(if (first >= width / 2) first else start.length).trimEnd() to
        end.drop(if (last in 0 until width / 2) last + 1 else 0).trimStart()
}

// Prefer an interior phrase that does not cross punctuation or an index gap.
internal fun interiorPhrase(query: String): String? {
    if (query.length !in 48..NOTE_LIMIT) return null
    val middle = query.length / 2
    val words = Regex("""[\p{L}\p{M}\p{N}]+""").findAll(query).toList()
    val pairs = words.zipWithNext().mapNotNull { (a, b) ->
        if (b.range.first != a.range.last + 2 || query[a.range.last + 1] != ' ') null
        else a.range.first..b.range.last
    }.filter { it.last - it.first in 7..39 }
    val best = pairs.minByOrNull {
        val split = query.indexOf(' ', it.first)
        val shortest = minOf(split - it.first, it.last - split)
        // Favor two substantial words over a nearby pair of short connecting words.
        kotlin.math.abs((it.first + it.last) / 2 - middle) - 6 * shortest.coerceAtMost(5) - (it.last - it.first).coerceAtMost(16)
    } ?: return null
    return query.substring(best)
}

internal fun passageKeywords(query: String): List<String> {
    val text = query.trim()
    if (text.length !in 2..47) return emptyList()
    val words = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*""").findAll(text)
        .map { it.value }.toList()
    if (words.size < 2) return emptyList()
    return words.distinctBy { it.lowercase() }.sortedByDescending { it.length }.take(4)
}

internal data class PassageRetry(val original: String, val selected: String) {
    fun forInput(input: String) = takeIf { selected == input }
}

@Composable
fun ShorterPassageSearch(input: String, failed: Boolean, choose: (String) -> Unit) {
    val state = remember { mutableStateOf<PassageRetry?>(null) }
    val retry = state.value?.forInput(input)
    if (state.value != null && retry == null) SideEffect { state.value = null }
    if (!failed && retry == null) return
    val original = retry?.original ?: input
    val query = original.trim()
    val choices = remember(query) { passageChoices(query) }
    if (choices.isEmpty()) return
    val scroll = key(input) { rememberScrollState() }
    // Let two actions wrap on narrow displays. Keep longer lists compact above the keyboard.
    FlowRow(if (choices.size <= 2) Modifier else Modifier.horizontalScroll(scroll)) {
        if (retry != null) TextButton({
            state.value = null
            choose(original)
        }) { Text("Restore phrase") }
        choices.forEach { (label, value) ->
            if (value != input) TextButton({
                state.value = PassageRetry(original, value)
                choose(value)
            }) { Text(label) }
        }
    }
}

internal fun passageChoices(query: String): List<Pair<String, String>> {
    val ends = passageEnds(query)
    if (ends == null) return passageKeywords(query).map { "Find “$it”" to it }
    val (start, end) = ends
    return listOfNotNull("Find beginning" to start,
        interiorPhrase(query)?.let { "Find middle" to it }, "Find ending" to end)
        .filter { it.second.isNotBlank() }.distinctBy { it.second }
}
