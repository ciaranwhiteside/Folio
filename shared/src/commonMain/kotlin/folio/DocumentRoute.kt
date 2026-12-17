package folio

import kotlin.io.encoding.Base64

private val routeCodec = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
// Retain the desktop folio-epub format. Only the outer entry is encoded, so a colon
// or non-ASCII character in a chapter name survives without URL normalization.
data class DocumentRoute(val format: String, val entry: String, val location: String) {
    companion object {
        fun parse(path: String): DocumentRoute? {
            val format = when {
                path.startsWith("folio-epub:") -> "epub"
                path.startsWith("folio-pdf:") -> "pdf"
                else -> return null
            }
            val rest = path.substringAfter(':')
            val location = rest.substringAfter(':', "")
            if (location.isBlank() || '\u0000' in location) return null
            if (format == "pdf" && (location.toIntOrNull() ?: 0) < 1) return null
            val entry = try {
                routeCodec.decode(rest.substringBefore(':')).decodeToString(
                    throwOnInvalidSequence = true
                )
            } catch (_: IllegalArgumentException) {
                return null
            } catch (_: CharacterCodingException) {
                return null
            }
            if (entry.isBlank() || '\u0000' in entry) return null
            return DocumentRoute(format, entry, location)
        }

        fun prefix(format: String, entry: String): String {
            require(format == "epub" || format == "pdf")
            return "folio-$format:" + routeCodec.encode(entry.encodeToByteArray()) + ":"
        }
    }
}

private val labelSpaces = Regex("[\\s\\p{Cc}]+")

// Derive a readable label for old and new saves without changing the navigation key.
internal fun Page.notebookTitle(): String {
    val route = DocumentRoute.parse(path) ?: return title
    val name = route.entry.substringBefore('?').substringBefore('#')
        .substringAfterLast('/').substringAfterLast('\\')
    val stem = if (name.endsWith("." + route.format, true)) name.substringBeforeLast('.') else name
    val label = stem.replace('_', ' ').replace(labelSpaces, " ").trim()
    if (label.isBlank() || label.equals(title, true)) return title
    return "$title · $label"
}
