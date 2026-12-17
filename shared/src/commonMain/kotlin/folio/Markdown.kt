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

// A numeric ZIM path or EPUB chapter is not evidence of a PDF page.
internal fun Clip.pdfPage(): String? {
    val location = if (linkedPdf) page.path else
        DocumentRoute.parse(page.path)?.takeIf { it.format == "pdf" }?.location ?: return null
    return location.toIntOrNull()?.takeIf { it > 0 }?.toString()
}

internal fun List<Clip>.writeReferences(out: Appendable) {
    for (clip in this) {
        out.risField("TY", "CHAP")
        out.risField("TI", clip.displayTitle.ifBlank { "Untitled" })
        if (clip.source.isNotBlank()) out.risField("T2", clip.source)
        clip.pdfPage()?.let { out.risField("SP", it) }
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
private inline fun List<Clip>.forEachCitation(write: (Clip, String, String) -> Unit) {
    val occurrences = mutableMapOf<String, Int>()
    for (clip in this) {
        val title = clip.displayTitle.ifBlank { "Untitled" }
        val key = title.hashCode().toUInt().toString(16) + "-" + clip.source.hashCode().toUInt().toString(16)
        val ordinal = (occurrences[key] ?: 0) + 1
        occurrences[key] = ordinal
        write(clip, title, if (ordinal > 1) "folio-$key-$ordinal" else "folio-$key")
    }
}

private fun Appendable.jsonTitle(value: String) {
    append('"')
    value.forEachIndexed { i, ch ->
        when {
            ch == '"' || ch == '\\' -> append('\\').append(ch)
            ch.isISOControl() || ch == '\u2028' || ch == '\u2029' -> append(' ')
            ch.isHighSurrogate() && value.getOrNull(i + 1)?.isLowSurrogate() != true -> append('\uFFFD')
            ch.isLowSurrogate() && value.getOrNull(i - 1)?.isHighSurrogate() != true -> append('\uFFFD')
            else -> append(ch)
        }
    }
    append('"')
}

internal fun List<Clip>.writeCsl(out: Appendable) {
    out.append("[")
    var first = true
    forEachCitation { clip, title, id ->
        if (!first) out.append(',')
        first = false
        out.append("\n  {\"id\":\"").append(id).append("\",\"type\":\"chapter\",\"title\":")
        out.jsonTitle(title)
        if (clip.source.isNotBlank()) {
            out.append(",\"container-title\":")
            out.jsonTitle(clip.source)
        }
        clip.pdfPage()?.let { out.append(",\"page\":\"").append(it).append('"') }
        out.append('}')
    }
    out.append("\n]\n")
}

internal fun List<Clip>.writeBibTeX(out: Appendable) {
    forEachCitation { clip, title, id ->
        out.append("@misc{").append(id)
        out.append(",\n  title = {{")
        out.bibLiteral(title)
        out.append("}}")
        if (clip.source.isNotBlank()) {
            out.append(",\n  howpublished = {")
            out.bibLiteral(clip.source)
            out.append("}")
        }
        clip.pdfPage()?.let { out.append(",\n  pages = {").append(it).append("}") }
        out.append("\n}\n\n")
    }
}
