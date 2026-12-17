package folio

internal fun clipCount(count: Int) = if (count == 1) "1 saved page" else "$count saved pages"

// Treat archive titles and notes as literal text, including HTML and embedded images.
private fun Appendable.literal(text: String) {
    for (ch in text) {
        if (ch in '!'..'~' && !ch.isLetterOrDigit()) append('\\')
        append(if (ch.isISOControl()) ' ' else ch)
    }
}

internal fun List<Clip>.writeMarkdown(out: Appendable) =
    with(out) {
        append("# Folio notebook\n\n")
        append(clipCount(size)).append("\n")
        for (clip in this@writeMarkdown) {
            append("\n## ")
            literal(clip.displayTitle.ifBlank { "Untitled" })
            append("\n\n**Collection** · ")
            literal(clip.source)
            append("\n")
            if (clip.note.isNotBlank()) {
                append("\n")
                for (line in clip.note.lineSequence()) {
                    append("> ")
                    literal(line)
                    append("  \n")
                }
            }
        }
        Unit
    }

// Preserve ellipses and punctuation. Skip ambiguous lines with commentary between quotes.
internal fun Clip.exportQuotes() = note.lineSequence()
    .map { it.trim() }
    .filter { it.startsWith('“') && it.endsWith('”') }
    .map { it.substring(1, it.lastIndex) }
    .filter { '“' !in it && '”' !in it && it.trim('…', ' ', '\t').isNotBlank() }
    .distinct()

internal fun List<Clip>.writeQuotes(out: Appendable) {
    out.append("# Folio quotes\n")
    for (clip in this) {
        var first = true
        for (quote in clip.exportQuotes()) {
            if (first) {
                out.append("\n## ")
                out.literal(clip.displayTitle.ifBlank { "Untitled" })
                out.append("\n\n**Collection** · ")
                out.literal(clip.source)
                out.append("\n")
                first = false
            }
            out.append("\n> ")
            out.literal(quote)
            out.append("\n")
        }
    }
}

// Keep each value on one line so a publisher cannot inject additional RIS fields.
private fun Appendable.risField(tag: String, value: String) {
    append(tag).append("  - ")
    for (ch in value)
        append(if (ch.isISOControl() || ch == '\u2028' || ch == '\u2029') ' ' else ch)
    append("\r\n")
}

internal fun List<Clip>.writeReferences(out: Appendable) {
    for (clip in this) {
        out.risField("TY", "CHAP")
        out.risField("TI", clip.displayTitle.ifBlank { "Untitled" })
        if (clip.source.isNotBlank()) out.risField("T2", clip.source)
        out.append("ER  -\r\n\r\n")
    }
}

private fun Appendable.bibLiteral(text: String) {
    for (ch in text) {
        when (ch) {
            '\\' -> append("\\textbackslash{}")
            '^' -> append("\\textasciicircum{}")
            '~' -> append("\\textasciitilde{}")
            '{' -> append("\\textbraceleft{}")
            '}' -> append("\\textbraceright{}")
            '#', '$', '%', '&', '_' -> append('\\').append(ch)
            else -> append(if (ch.isISOControl() || ch == '\u2028' || ch == '\u2029') ' ' else ch)
        }
    }
}

// Keys depend only on exported fields, so filtering unrelated pages preserves citations.
internal fun List<Clip>.writeBibTeX(out: Appendable) {
    val occurrences = mutableMapOf<String, Int>()
    for (clip in this) {
        val title = clip.displayTitle.ifBlank { "Untitled" }
        val key = title.hashCode().toUInt().toString(16) + "-" + clip.source.hashCode().toUInt().toString(16)
        val ordinal = (occurrences[key] ?: 0) + 1
        occurrences[key] = ordinal
        out.append("@misc{folio-").append(key)
        if (ordinal > 1) out.append("-").append(ordinal.toString())
        out.append(",\n  title = {{")
        out.bibLiteral(title)
        out.append("}}")
        if (clip.source.isNotBlank()) {
            out.append(",\n  howpublished = {")
            out.bibLiteral(clip.source)
            out.append("}")
        }
        out.append("\n}\n\n")
    }
}
