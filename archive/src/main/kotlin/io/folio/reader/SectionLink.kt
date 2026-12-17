package io.folio.reader

import java.net.URI
import org.jsoup.Jsoup

/** A small HTML refresh entry may point to a section in another local article. */
internal data class SectionLink(val path: String, val anchor: String)

internal fun sectionLink(path: String, bytes: ByteArray): SectionLink? {
    if (bytes.size > 8192) return null
    val html = bytes.decodeToString()
    if (!html.contains("refresh", ignoreCase = true)) return null
    return runCatching {
            val tag = Jsoup.parse(html).selectFirst("meta[http-equiv=refresh]") ?: return null
            val target =
                Regex("""^\s*0\s*;\s*url\s*=\s*(.+)$""", RegexOption.IGNORE_CASE)
                    .matchEntire(tag.attr("content"))
                    ?.groupValues
                    ?.get(1)
                    ?.trim()
                    ?.trim('\'', '"') ?: return null
            val raw = URI(target)
            if (raw.isAbsolute || raw.rawAuthority != null || raw.rawQuery != null) return null
            val uri = URI("https", "folio.invalid", "/" + path, null).resolve(raw).normalize()
            val article = uri.path.removePrefix("/")
            val anchor = uri.fragment?.takeIf { it.isNotBlank() } ?: return null
            if (
                article.isBlank() ||
                    article == path ||
                    article.startsWith("/") ||
                    article.split('/').any { it == ".." } ||
                    '\\' in article
            )
                return null
            SectionLink(article, anchor)
        }
        .getOrNull()
}

internal fun sectionExcerpt(bytes: ByteArray, anchor: String): String? {
    if (bytes.size > 1_500_000) return null
    val doc = Jsoup.parse(bytes.decodeToString())
    val target = doc.getElementById(anchor) ?: return null
    val heading = target.closest("h1,h2,h3,h4,h5,h6") ?: target
    // MediaWiki wraps the heading and its paragraph in separate containers.
    val nodes = doc.select("h1,h2,h3,h4,h5,h6,p")
    val start = nodes.indexOf(heading)
    if (start < 0) return null
    for (next in nodes.asSequence().drop(start + 1).take(24)) {
        if (next.tagName() in setOf("h1", "h2", "h3", "h4")) break
        if (
            next.tagName() == "p" &&
                next.closest("table,figure,details") == null &&
                next.text().length > 24
        )
            return next.text().take(360)
    }
    return null
}
