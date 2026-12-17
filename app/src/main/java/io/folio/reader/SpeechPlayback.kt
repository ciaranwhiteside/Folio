package io.folio.reader

import java.text.BreakIterator

internal fun documentShareTitle(title: String, location: String): String {
    val name = title.trim().trimEnd('.')
    return if (name.isEmpty() || name.equals(location.trim().trimEnd('.'), ignoreCase = true))
        location
    else "$title · $location"
}

internal data class SharedExcerpt(val text: String, val shortened: Boolean)

internal fun sharedExcerpt(text: String): SharedExcerpt {
    require(text.isNotBlank())
    if (text.length <= 50_000) return SharedExcerpt(text, false)
    val end = if (text[49_999].isHighSurrogate()) 49_999 else 50_000
    return SharedExcerpt(text.substring(0, end) + "…", true)
}

// Short utterances also bound the replay distance for voices without timing data.
internal fun speechPassages(text: String): List<String> = buildList {
    val sentences = BreakIterator.getSentenceInstance()
    for (line in text.lineSequence()) {
        if (line.isBlank()) continue
        sentences.setText(line)
        var start = sentences.first()
        while (true) {
            val end = sentences.next()
            if (end == BreakIterator.DONE) break
            while (start < end) {
                var cut = minOf(end, start + 280)
                if (cut < end) {
                    val space = (cut downTo start + 140).firstOrNull { line[it].isWhitespace() }
                    if (space != null) cut = space
                    if (line[cut].isLowSurrogate()) cut--
                }
                line.substring(start, cut).trim().takeIf { it.isNotEmpty() }?.let(::add)
                start = cut
            }
        }
    }
}

// All operations run on the UI thread, including dispatched engine callbacks.
// Word offsets are relative to the substring submitted on each resume.
internal class SpeechPlayback {
    private var generation = 0L
    private var active: String? = null
    private var base = 0
    private var passage = ""
    private var offset = 0

    fun begin(text: String): Pair<String, String> {
        if (passage != text) offset = 0
        passage = text
        base = offset
        val id = (++generation).toString()
        active = id
        return id to text.substring(base)
    }

    fun word(id: String, start: Int, end: Int): IntRange? {
        if (id != active || start < 0 || start >= end || end > passage.length - base) return null
        val first = base + start
        val last = base + end
        if (first < offset || passage[first].isLowSurrogate() ||
            (last < passage.length && passage[last].isLowSurrogate())) return null
        offset = first
        return first until last
    }

    fun stop(reset: Boolean = false) {
        active = null
        if (reset) offset = 0
    }

    fun complete(id: String, reset: Boolean = true): Boolean {
        if (id != active) return false
        stop(reset)
        return true
    }
}
