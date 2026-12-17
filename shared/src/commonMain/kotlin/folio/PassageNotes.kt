package folio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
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

@Composable
fun ShorterPassageSearch(query: String, choose: (String) -> Unit) {
    val (start, end) = passageEnds(query) ?: return
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton({ choose(start) }) { Text("Find beginning") }
        if (start != end) TextButton({ choose(end) }) { Text("Find ending") }
    }
}
