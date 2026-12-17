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
            literal(clip.page.title.ifBlank { "Untitled" })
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
