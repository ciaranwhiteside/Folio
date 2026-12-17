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
