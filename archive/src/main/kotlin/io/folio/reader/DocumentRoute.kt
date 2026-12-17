package io.folio.reader

import java.util.Base64

// Retain the desktop folio-epub format. Only the outer entry is encoded, so a colon
// or non-ASCII character in a chapter name survives without URL normalization.
internal data class DocumentRoute(val format: String, val entry: String, val location: String) {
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
                Base64.getUrlDecoder().decode(rest.substringBefore(':')).decodeToString(
                    throwOnInvalidSequence = true
                )
            } catch (_: IllegalArgumentException) {
                return null
            } catch (_: java.nio.charset.CharacterCodingException) {
                return null
            }
            if (entry.isBlank() || '\u0000' in entry) return null
            return DocumentRoute(format, entry, location)
        }

        fun prefix(format: String, entry: String): String {
            require(format == "epub" || format == "pdf")
            return "folio-$format:" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(entry.encodeToByteArray()) + ":"
        }
    }
}
