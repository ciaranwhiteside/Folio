package folio

import androidx.compose.runtime.compositionLocalOf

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
