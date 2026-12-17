package folio

fun String.hasPresentationGlyphs() = any { it in '\uFB00'..'\uFB06' || it == '\u00ad' }

private val ligatures = listOf("ff", "fi", "fl", "ffi", "ffl", "st", "st")

// Keep the rendered page intact. Only search keys expand presentation glyphs.
fun documentSearchText(text: String): String = foldDocument(text, false, null)

private fun foldDocument(text: String, spaces: Boolean, offsets: IntArray?): String {
    val first = text.indexOfFirst { it in '\uFB00'..'\uFB06' || it == '\u00ad' || spaces && it.isWhitespace() }
    if (first < 0) return text
    return buildString(text.length) {
        append(text, 0, first)
        for (i in 0 until first) offsets?.set(i, i)
        for (i in first until text.length) {
            val ch = text[i]
            when {
                ch == '\u00ad' -> continue
                ch in '\uFB00'..'\uFB06' -> for (letter in ligatures[ch - '\uFB00']) {
                    offsets?.set(length, i)
                    append(letter)
                }
                spaces && ch.isWhitespace() && lastOrNull() == ' ' -> continue
                else -> {
                    offsets?.set(length, i)
                    append(if (spaces && ch.isWhitespace()) ' ' else ch)
                }
            }
        }
    }
}

fun documentRanges(text: String, query: String): Sequence<IntRange> = sequence {
    val term = foldDocument(query, true, null).trim()
    if (term.isEmpty()) return@sequence
    val spaces = ' ' in term
    val extra = text.sumOf { if (it in '\uFB00'..'\uFB06') ligatures[it - '\uFB00'].length - 1 else 0 }
    val irregular = spaces && text.indices.any { i ->
        text[i].isWhitespace() && (text[i] != ' ' || (i > 0 && text[i - 1] == ' '))
    }
    val offsets = if (irregular || extra > 0 || '\u00ad' in text) IntArray(text.length + extra) else null
    val flat = if (offsets == null) text else foldDocument(text, spaces, offsets)
    var start = 0
    var previousEnd = -1
    while (start < flat.length) {
        val at = flat.indexOf(term, start, ignoreCase = true)
        if (at < 0) break
        start = at + term.length
        val range = if (flat === text || offsets == null) at until start else offsets[at]..offsets[start - 1]
        // Multiple letters can share one glyph. Never emit overlapping selections.
        if (previousEnd < range.first) {
            yield(range)
            previousEnd = range.last
        }
    }
}
