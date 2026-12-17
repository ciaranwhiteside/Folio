package io.folio.reader

internal fun localCandidates(path: String): List<String> =
    buildList {
            add(path)
            if (path.isEmpty()) return@buildList
            val clean = path.substringBefore('?')
            if (clean != path) add(clean)
            if (clean.startsWith("A/") || clean.startsWith("C/")) add(clean.drop(2))

            if (clean.endsWith('/')) {
                add(clean + "index.html")
                add(clean + "index.htm")
                add(clean + "index")
                add(clean.dropLast(1))
            } else if (clean.endsWith(".html")) add(clean.removeSuffix(".html"))
            else if ('.' !in clean.substringAfterLast('/')) add("$clean.html")
            if (' ' in clean) add(clean.replace(' ', '_'))
            if ('_' in clean) add(clean.replace('_', ' '))
        }
        .filter { it.isNotEmpty() || path.isEmpty() }
        .distinct()

internal fun ArticleSource.resolveLocal(path: String): String {
    for (candidate in localCandidates(path)) {
        try {
            return canonical(candidate)
        } catch (_: Exception) {}
    }
    error("No matching entry")
}

internal fun byteWindow(range: String?, length: Long): LongRange? {
    if (length <= 0) return null
    if (range == null) return 0L until length
    val match = Regex("""bytes=(\d*)-(\d*)""").matchEntire(range.trim()) ?: return null
    val (first, last) = match.destructured
    if (first.isEmpty()) {
        val count = last.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return (length - count).coerceAtLeast(0L) until length
    }
    val start = first.toLongOrNull() ?: return null
    val end =
        if (last.isEmpty()) length - 1
        else (last.toLongOrNull() ?: return null).coerceAtMost(length - 1)
    return if (start <= end) start..end else null
}

internal const val INTERACTIVE_POLICY =
    "default-src 'none'; script-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; font-src 'self' data:; media-src 'self' blob:; connect-src 'self'; object-src 'none'; worker-src 'none'; frame-src 'none'; base-uri 'self'; form-action 'none'"

internal fun interactiveMime(raw: String, path: String): String {
    val type = readerMime(raw)
    if (type != "application/octet-stream" && type != "text/plain") return type
    return when (path.substringBefore('?').substringAfterLast('.').lowercase()) {
        "js",
        "mjs" -> "application/javascript"
        "css" -> "text/css"
        "json",
        "map" -> "application/json"
        "wasm" -> "application/wasm"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "svg" -> "image/svg+xml"
        "html",
        "htm" -> "text/html"
        else -> type
    }
}
