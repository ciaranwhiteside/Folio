package folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString

private val excerptWords = Regex("""[\p{L}\p{M}\p{N}]+""")
private val excerptSpaces = Regex("""[\s\p{Z}]+""")

// Share term boundaries between search results and the reader's nearby-term search.
// High surrogates D840–D88F cover supplementary Han extensions in planes 2 and 3.
private fun String.unspacedAt(index: Int): Boolean {
    val c = getOrNull(index) ?: return false
    return when (c) {
        in '一'..'鿿', in '㐀'..'䶿', in 'ぁ'..'ヿ', in '豈'..'﫿',
        in '\u0E00'..'\u0EFF', in '\u1000'..'\u109F', in '\u1780'..'\u17FF' -> true
        in '\uD840'..'\uD88F' -> getOrNull(index + 1)?.isLowSurrogate() == true
        else -> false
    }
}

private fun String.unspacedBoundary(at: Int): Boolean {
    val prior = if (at >= 2 && this[at - 1].isLowSurrogate()) at - 2 else at - 1
    return unspacedAt(at) || unspacedAt(prior)
}

class PassageMatcher(terms: Set<String>, private val allowPrefixes: Boolean = false) {
    private val byInitial = terms.filter { it.isNotEmpty() }.groupBy { it.first().lowercaseChar() }

    fun scan(text: String, check: () -> Unit = {}, hit: (String, Int, Int) -> Unit) {
        for (token in excerptWords.findAll(text)) {
            check()
            for (at in token.range) {
                if (at % 1024 == 0) check()
                val options = byInitial[text[at].lowercaseChar()] ?: continue
                if (at != token.range.first && !text.unspacedBoundary(at)) continue
                for (word in options) {
                    val end = at + word.length
                    if (end > token.range.last + 1 || !text.regionMatches(at, word, 0, word.length, true)) continue
                    if (!allowPrefixes && end <= token.range.last && !text.unspacedBoundary(end)) continue
                    hit(word, at, end)
                }
            }
        }
    }
}

@Composable
fun rememberSearchExcerpt(raw: String, query: String, before: Int = 16): AnnotatedString {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val context = (before / (scale * scale)).toInt()
    return remember(raw, query, context) { searchExcerpt(raw, query, context) }
}

// Result rows display only a few lines. Avoid shaping the entire article tail.
private fun String.previewSlice(start: Int): String {
    if (length - start <= 1024) return substring(start)
    var end = start + 1024
    if (this[end].isLowSurrogate()) end--
    return substring(start, end) + "…"
}

private fun excerptCluster(text: String, words: List<String>, ranges: MutableList<IntRange>? = null): IntRange? {
    if (words.isEmpty()) return null
    val recent = linkedMapOf<String, Int>()
    var coverage = 0
    var width = Int.MAX_VALUE
    var best: IntRange? = null
    PassageMatcher(words.toSet(), allowPrefixes = true).scan(text) { word, start, end ->
        recent.remove(word)
        recent[word] = start
        while (start - recent.values.first() > 100) recent.remove(recent.keys.first())
        val first = recent.values.first()
        if (recent.size > coverage || (recent.size == coverage && start - first < width)) {
            best = first until recent.maxOf { it.value + it.key.length }
            coverage = recent.size
            width = start - first
        }
        if (ranges != null) {
            val last = ranges.lastOrNull()
            if (last != null && start <= last.last) {
                if (end > last.last + 1) ranges[ranges.lastIndex] = last.first until end
            } else ranges.add(start until end)
        }
    }
    // A tighter prefix hit or a break between index fragments can hide a
    // continuous passage that Find can actually open.
    if (words.size > 1 && coverage == words.size) {
        val passage = continuousPassage(text, words)
        if (passage != null) return passage
    }
    return best
}

private fun continuousPassage(text: String, words: List<String>): IntRange? {
    val recent = mutableMapOf<String, Int>()
    var best: IntRange? = null
    var width = Int.MAX_VALUE
    PassageMatcher(words.toSet()).scan(text) { word, start, _ ->
        recent[word] = start
        if (recent.size == words.size) {
            val first = recent.values.min()
            val end = recent.maxOf { it.value + it.key.length }
            if (end - first <= 100 && start - first < width) {
                val candidate = text.substring(first, end)
                if ('…' !in candidate && "..." !in candidate) {
                    best = first until end
                    width = start - first
                }
            }
        }
    }
    return best
}

// A multi-term index result can be opened with literal Find when all terms
// occur in the same continuous piece of the snippet, in any order.
internal fun excerptPassage(raw: String, term: String): String {
    val text = raw.trim().replace(excerptSpaces, " ")
    val phrase = term.trim().replace(excerptSpaces, " ")
    if (phrase.isBlank()) return ""
    if (text.contains(phrase, ignoreCase = true)) return phrase
    if (text.hasPresentationGlyphs() || phrase.hasPresentationGlyphs()) {
        documentRanges(text, phrase).firstOrNull()?.let { return text.substring(it) }
    }
    val words = excerptWords.findAll(phrase).map { it.value }.distinctBy { it.lowercase() }.take(13).toList()
    if (words.size !in 2..12) return ""
    return continuousPassage(text, words)?.let { text.substring(it) }.orEmpty()
}

// Leave the underlying hit intact for Find. An index may match separate words
// or offer only a prefix of the word present in the article.
fun searchExcerpt(raw: String, query: String, before: Int = 16): AnnotatedString {
    val text = raw.trim().replace(excerptSpaces, " ")
    val phrase = query.trim().replace(excerptSpaces, " ")
    if (phrase.isEmpty()) return AnnotatedString(text.previewSlice(0))
    val formatted = text.hasPresentationGlyphs() || phrase.hasPresentationGlyphs()
    // Prefer the literal spelling that openSearchResult will send to Find.
    val literal = text.indexOf(phrase, ignoreCase = true)
    val exact = if (literal < 0 && formatted) documentRanges(text, phrase).firstOrNull()?.first ?: -1 else literal
    val words = if (exact >= 0) emptyList() else
        excerptWords.findAll(phrase.take(512)).take(12).map { it.value }.distinctBy { it.lowercase() }.toList()
    val ranges = mutableListOf<IntRange>()
    val match = if (exact >= 0) exact else excerptCluster(text, words, ranges)?.first ?: -1
    if (match < 0) return AnnotatedString(text.previewSlice(0))
    // Prefer a word boundary. For unspaced scripts avoid splitting a surrogate pair.
    var start = (match - before.coerceAtLeast(0)).coerceAtLeast(0)
    if (start > 0 && text[start - 1] != ' ') {
        val space = text.indexOf(' ', start)
        if (space in start until match) start = space + 1
        else if (text[start].isLowSurrogate()) start++
    }
    val prefix = if (start > 0) "… " else ""
    val visible = prefix + text.previewSlice(start)
    if (exact >= 0) {
        if (!formatted) return highlight(visible, phrase)
        return buildAnnotatedString {
            append(visible)
            for (range in documentRanges(visible, phrase)) addStyle(searchMarker, range.first, range.last + 1)
        }
    }
    return buildAnnotatedString {
        append(visible)
        val offset = prefix.length - start
        val limit = if (text.length - start > 1024) visible.lastIndex - offset else text.length
        for (range in ranges) {
            if (range.first >= limit) break
            if (range.last >= start) {
                addStyle(searchMarker, maxOf(range.first, start) + offset, minOf(range.last + 1, limit) + offset)
            }
        }
    }
}
