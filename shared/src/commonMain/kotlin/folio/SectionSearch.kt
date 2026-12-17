package folio

import androidx.compose.ui.text.buildAnnotatedString

data class SectionHeading(val title: String, val level: Int, val anchor: String = "")

class SectionSearch(text: String) {
    private val terms = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()

    // Require at least one word in the actual heading so a match on the
    // article title alone does not flood the results with every subsection.
    fun matches(title: String, parent: String) = terms.isEmpty() ||
        (terms.any { title.contains(it, true) } &&
            terms.all { title.contains(it, true) || parent.contains(it, true) })

    fun marked(text: String) = buildAnnotatedString {
        append(text)
        for (term in terms) {
            var start = 0
            while (start < text.length) {
                val pos = text.indexOf(term, start, ignoreCase = true)
                if (pos < 0) break
                start = pos + term.length
                addStyle(searchMarker, pos, start)
            }
        }
    }
}

fun List<SectionHeading>.sectionParents(): List<String> {
    val stack = mutableListOf<SectionHeading>()
    return map { section ->
        while (stack.isNotEmpty() && stack.last().level >= section.level) stack.removeAt(stack.lastIndex)
        val parent = stack.joinToString(" › ") { it.title.take(128).trimEnd { c -> c.isHighSurrogate() } }
        stack.add(section)
        parent
    }
}
