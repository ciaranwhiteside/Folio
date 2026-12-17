package folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString

private val excerptWords = Regex("""[\p{L}\p{M}\p{N}]+""")
private val excerptSpaces = Regex("""[\s\p{Z}]+""")

@Composable
fun rememberSearchExcerpt(raw: String, query: String, before: Int = 16): AnnotatedString {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val context = (before / (scale * scale)).toInt()
    return remember(raw, query, context) { searchExcerpt(raw, query, context) }
}

// Leave the underlying hit intact for Find. An index may match separate words
// or offer only a prefix of the word present in the article.
fun searchExcerpt(raw: String, query: String, before: Int = 16): AnnotatedString {
    val text = raw.trim().replace(excerptSpaces, " ")
    val phrase = query.trim().replace(excerptSpaces, " ")
    if (phrase.isEmpty()) return AnnotatedString(text)
    val exact = text.indexOf(phrase, ignoreCase = true)
    val words = if (exact >= 0) emptyList() else
        excerptWords.findAll(phrase.take(512)).take(12).map { it.value }.toList()
    val ranges = if (words.isEmpty()) emptyList() else
        excerptWords.findAll(text).mapNotNull { token ->
            val length = words.filter { token.value.startsWith(it, ignoreCase = true) }
                .maxOfOrNull { it.length } ?: return@mapNotNull null
            token.range.first until token.range.first + length
        }.toList()
    val match = if (exact >= 0) exact else ranges.firstOrNull()?.first ?: return AnnotatedString(text)
    // Prefer a word boundary. For unspaced scripts avoid splitting a surrogate pair.
    var start = (match - before.coerceAtLeast(0)).coerceAtLeast(0)
    if (start > 0 && text[start - 1] != ' ') {
        val space = text.indexOf(' ', start)
        if (space in start until match) start = space + 1
        else if (text[start].isLowSurrogate()) start++
    }
    val prefix = if (start > 0) "… " else ""
    val visible = prefix + text.substring(start)
    if (exact >= 0) return highlight(visible, phrase)
    return buildAnnotatedString {
        append(visible)
        for (range in ranges) {
            val offset = prefix.length - start
            addStyle(searchMarker, range.first + offset, range.last + 1 + offset)
        }
    }
}
