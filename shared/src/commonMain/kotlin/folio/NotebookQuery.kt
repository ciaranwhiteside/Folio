package folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight

private val tokens = Regex("\"([^\"]*)\"?|[^\\s\"]+")
internal val searchMarker = SpanStyle(
    background = Color(0xffffdf9f),
    color = Color(0xff103c33),
    fontWeight = FontWeight.SemiBold,
)

internal class NotebookQuery(raw: String) {
    private val terms = linkedSetOf<String>()
    private val tags = linkedSetOf<String>()

    init {
        for (token in tokens.findAll(raw)) {
            val quoted = token.groups[1]?.value
            val word = (quoted ?: token.value).trim()
            if (word.isEmpty()) continue
            if (quoted == null && word.startsWith('#') && word.lowercase() in tagsIn(word))
                tags.add(word.lowercase())
            else terms.add(word)
        }
        if (empty && raw.isNotBlank()) terms.add(raw.trim())
    }

    val empty get() = terms.isEmpty() && tags.isEmpty()

    fun matches(title: String, source: String, note: String, knownTags: Set<String>? = null): Boolean =
        terms.all { title.contains(it, true) || source.contains(it, true) || note.contains(it, true) } &&
            (tags.isEmpty() || (knownTags ?: tagsIn(note)).containsAll(tags))

    // Called only for matches. A tag constraint can only be satisfied by the note.
    fun matchesNote(note: String) = tags.isNotEmpty() ||
        (note.isNotEmpty() && terms.any { note.contains(it, ignoreCase = true) })

    fun matchesTitle(title: String) = terms.any { title.contains(it, ignoreCase = true) }

    fun exactTitle(title: String) = terms.singleOrNull()?.equals(title, ignoreCase = true) == true

    private fun exactTag(text: String, at: Int, length: Int): Boolean {
        if (at > 0 && !text[at - 1].isWhitespace()) return false
        val next = text.getOrNull(at + length) ?: return true
        return !next.isLetterOrDigit() && next != '_' && next != '-'
    }

    private fun firstTag(text: String, tag: String): Int {
        var start = 0
        while (true) {
            val at = text.indexOf(tag, start, true)
            if (at < 0 || exactTag(text, at, tag.length)) return at
            start = at + tag.length
        }
    }

    fun excerpt(note: String): String? {
        val hit = terms.map { note.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull()
            ?: tags.map { firstTag(note, it) }.filter { it >= 0 }.minOrNull()
            ?: return null
        var start = (hit - 36).coerceAtLeast(0)
        var end = (hit + 145).coerceAtMost(note.length)
        if (start > 0 && note[start].isLowSurrogate()) start--
        if (end < note.length && note[end].isLowSurrogate()) end++
        return (if (start > 0) "… " else "") +
            note.substring(start, end).replace('\n', ' ').replace('\r', ' ') +
            (if (end < note.length) "…" else "")
    }

    fun marked(value: String, note: Boolean = false) = buildAnnotatedString {
        append(value)
        fun mark(term: String, tag: Boolean) {
            var from = 0
            while (from < value.length) {
                val at = value.indexOf(term, from, true)
                if (at < 0) break
                from = at + term.length
                if (!tag || exactTag(value, at, term.length)) addStyle(searchMarker, at, from)
            }
        }
        terms.forEach { mark(it, false) }
        if (note) tags.forEach { mark(it, true) }
    }
}
