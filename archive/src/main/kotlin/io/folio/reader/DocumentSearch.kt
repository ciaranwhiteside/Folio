package io.folio.reader

internal fun documentExcerpt(text: String, query: String): String? {
    val i = text.indexOf(query, ignoreCase = true)
    if (i < 0) return null
    val start = maxOf(0, i - 45)
    val end = minOf(text.length, i + query.length + 95)
    return (if (start > 0) "…" else "") +
        text.substring(start, end).replace(Regex("\\s+"), " ") +
        (if (end < text.length) "…" else "")
}

internal fun EpubSource.chapterExcerpt(path: String, query: String): String? {
    val body = org.jsoup.Jsoup.parse(resource(path).second.decodeToString()).body()
    body.select("script,style,nav,[hidden]").remove()
    return documentExcerpt(body.text(), query)
}
