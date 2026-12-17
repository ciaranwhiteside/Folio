package folio

import io.folio.reader.assetPath
import java.net.URLDecoder
import java.net.URLEncoder
import org.jsoup.Jsoup
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist

internal class NearbyResponse(val mime: String, val bytes: ByteArray)

private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
private fun String.html() = replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;")

internal val nearbyMediaTypes = setOf(
    "audio/mpeg", "audio/mp4", "audio/ogg", "audio/wav", "audio/x-wav", "audio/webm",
    "audio/flac", "audio/aac", "video/mp4", "video/webm", "video/ogg",
)

private val allowed = Safelist.none()
    .addTags("video", "audio", "source", "details", "summary", "p", "h1", "h2", "h3", "h4", "h5", "h6", "br", "hr", "strong", "b",
        "em", "i", "ul", "ol", "li", "dl", "dt", "dd", "sup", "sub", "blockquote",
        "figure", "figcaption", "code", "pre", "table", "thead", "tbody", "th", "td",
        "tr", "caption", "a", "img", "section", "div", "span", "bdi")
    .addAttributes("a", "href").addAttributes("img", "src", "alt")
    .addAttributes("video", "src", "poster").addAttributes("audio", "src")
    .addAttributes("source", "src").addAttributes(":all", "id")

// Rebuild every URL from an archive path. Never serve archive HTML or scripts directly.
internal fun readingBody(path: String, source: String): String {
    val original = Jsoup.parse(source)
    original.select("script,style,form,iframe,object,embed,svg,template,nav,footer,noscript,.mw-editsection,.navbox,.preview-warning,.noprint,[hidden]").remove()
    val facts = original.select("table.infobox,table[class*=infobox],table.sidebar")
    val first = facts.firstOrNull()
    if (first != null) {
        first.wrap("<details></details>")
        val panel = requireNotNull(first.parent())
        panel.prependElement("summary").text("Quick facts")
        for (table in facts.drop(1)) {
            if (panel !in table.parents()) panel.appendChild(table)
        }
    }
    val body = Cleaner(allowed).clean(original).body()
    for (element in body.select("[id]")) element.attr("id", "s-" + element.id())
    for (a in body.select("a[href]")) {
        val href = a.attr("href")
        a.removeAttr("href")
        val fragment = href.substringAfter('#', "")
        val suffix = if (fragment.isBlank()) "" else "#s-" +
            runCatching { encode(URLDecoder.decode(fragment.replace("+", "%2B"), "UTF-8")) }
                .getOrElse { encode(fragment) }.replace("+", "%20")
        if (href.startsWith("#")) {
            if (suffix.isNotEmpty()) a.attr("href", suffix)
        } else assetPath(path, href)?.let { a.attr("href", "?article=" + encode(it) + suffix) }
    }
    for (img in body.select("img")) {
        val target = assetPath(path, img.attr("src"))
        if (target == null) img.remove()
        else img.attr("src", "?image=" + encode(target)).attr("loading", "lazy")
    }
    for (element in body.select("video,audio,source")) {
        val target = assetPath(path, element.attr("src"))
        element.removeAttr("src")
        if (element.tagName() == "source") {
            if (target == null || element.parent()?.tagName() !in setOf("video", "audio")) {
                element.remove()
                continue
            }
        } else {
            element.attr("controls", "").attr("preload", "none").attr("playsinline", "")
            val poster = assetPath(path, element.attr("poster"))
            element.removeAttr("poster")
            if (poster != null) element.attr("poster", "?image=" + encode(poster))
        }
        if (target != null) element.attr("src", "?media=" + encode(target))
    }
    for (player in body.select("video,audio")) {
        if (!player.hasAttr("src") && player.select("source[src]").isEmpty()) player.remove()
    }
    return body.html()
}

private val raster = setOf("image/png", "image/jpeg", "image/webp", "image/gif", "image/avif")

internal fun nearbyRead(item: SharedArchive, query: String): NearbyResponse {
    val key = query.substringBefore('=')
    val value = URLDecoder.decode(query.substringBefore('&').substringAfter('=', ""), "UTF-8")
    require(value.length <= 2048)
    return item.file.inputStream().use { stream ->
        LocalZim(stream).use { zim ->
            if (key == "image") {
                val mime = zim.mime(value)
                require(mime in raster)
                return NearbyResponse(mime, zim.resource(value).second)
            }
            val title = item.title.take(256).html()
            val textMode = key == "text"
            val term = if (key == "q" || textMode) value.trim().take(128) else ""
            val label = if (textMode) "Search article text" else "Search titles"
            val html = buildString {
                append("""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>$title · Folio</title>
<style>
:root{color-scheme:light dark;--paper:#faf8ef;--ink:#102f2a;--link:#146554;--rule:#c8d4ca}
@media(prefers-color-scheme:dark){:root{--paper:#0b1f1d;--ink:#fbf7e8;--link:#ffcf83;--rule:#34534b}}
body{max-width:42rem;margin:auto;padding:1rem;background:var(--paper);color:var(--ink);font:1rem/1.55 system-ui,sans-serif;overflow-wrap:anywhere}
a{color:var(--link);text-underline-offset:.18em}nav,form{display:flex;align-items:center;justify-content:space-between;gap:.75rem}
nav a,li a{display:block;padding:.75rem 0}form{margin:1.25rem 0}input,button{font:inherit;padding:.7rem;border-radius:1rem;border:1px solid var(--rule)}
input{min-width:0;flex:1}button{background:var(--ink);color:var(--paper)}h1,h2{line-height:1.2}
li p{margin:0 0 1rem}mark{background:#ffdf97;color:#142b25}main>ul{list-style:none;padding:0}main>ul>li{border-bottom:1px solid var(--rule)}
details{border-block:1px solid var(--rule);margin-block:1rem}
summary{cursor:pointer;color:var(--link);padding:.8rem 0;font:600 1rem system-ui}
article{font:1.15rem/1.65 Georgia,serif}article h1{font-size:1.9em;margin-bottom:.65em}
article a{text-decoration-thickness:.055em}article a:not([href]){color:inherit;text-decoration:none}
article sup{font-size:.7em;line-height:0}img{max-width:100%;height:auto}figure{margin:1rem 0}
audio,video{display:block;width:100%;max-height:80vh;margin:1rem auto;border-radius:.6rem}
table,pre{display:block;overflow:auto;font-size:.95rem}td,th{padding:.5rem;border:1px solid var(--rule)}
figcaption{font:.9rem/1.5 system-ui} :focus-visible{outline:3px solid var(--link)}
</style><nav><a href="../">← Collections</a><strong>Folio</strong></nav>
<header><bdi>$title</bdi></header>
<form method="get"><input type="search" aria-label="$label" placeholder="$label" maxlength="128" name="${if (textMode) "text" else "q"}" value="${term.html()}"><button>Search</button></form><main>""")
                if (key == "article") {
                    require(zim.mime(value) in setOf("text/html", "application/xhtml+xml"))
                    val canonical = zim.canonical(value)
                    val body = readingBody(canonical, zim.resource(canonical).second.decodeToString())
                    append("""<article dir="auto">$body</article>""")
                } else if (term.isNotEmpty() && textMode) {
                    val offset = query.substringAfter("&offset=", "0").toInt()
                    require(offset in 0..zim.entryCount && offset % TEXT_PAGE_SIZE == 0)
                    append(textResults(item, term, offset))
                } else if (term.isNotEmpty()) {
                    val hits = zim.search(term, 49)
                    append("<h1>Title matches</h1>")
                    if (item.search != null)
                        append("""<a href="?text=${encode(term)}">Search article text instead →</a>""")
                    if (hits.isEmpty()) append("<p>No matches. Try the beginning of a title.</p>")
                    append("<ul>")
                    hits.take(48).forEach { append(row(it.path, it.title)) }
                    append("</ul>")
                    if (hits.size > 48) append("<p>Showing the first 48. Type more to narrow your search.</p>")
                } else {
                    val start = if (key == "start") value.toInt() else 0
                    val (total, rows) = zim.titles(start)
                    append("<h1>Browse titles</h1><ul>")
                    rows.forEach { (path, label) -> append(row(path, label)) }
                    append("</ul><nav>")
                    if (start > 0) append("""<a href="?start=${(start - 48).coerceAtLeast(0)}">← Previous</a>""")
                    if (total - start > 48) append("""<a href="?start=${start + 48}">Next →</a>""")
                    append("</nav>")
                }
                append("</main></html>")
            }
            NearbyResponse("text/html; charset=utf-8", html.encodeToByteArray())
        }
    }
}

private fun textResults(item: SharedArchive, term: String, offset: Int): String = buildString {
    val encoded = encode(term)
    append("""<a href="?q=$encoded">← Title matches</a><h1>Article text</h1>""")
    val hits = try {
        item.search?.invoke(term, offset)
    } catch (_: Exception) {
        append("<p>Search failed. Reload to try again.</p>")
        return@buildString
    }
    if (hits == null) {
        append("<p>No text index is available. Search titles instead.</p>")
        return@buildString
    }
    if (hits.isEmpty()) append("<p>No text matches on this page.</p>")
    else {
        append("<p>Matches ${offset + 1L}–${offset.toLong() + minOf(hits.size, TEXT_PAGE_SIZE)}</p><ul>")
        for (hit in hits.take(TEXT_PAGE_SIZE)) {
            append("""<li><a href="?article=${encode(hit.path)}"><bdi>${hit.title.ifBlank { hit.path }.html()}</bdi></a>""")
            val snippet = hit.matchText.take(600)
            if (snippet.isNotBlank()) {
                val at = snippet.indexOf(term, ignoreCase = true)
                append("<p dir=\"auto\">")
                if (at < 0) append(snippet.html())
                else {
                    append(snippet.take(at).html())
                    append("<mark>").append(snippet.substring(at, at + term.length).html()).append("</mark>")
                    append(snippet.drop(at + term.length).html())
                }
                append("</p>")
            }
            append("</li>")
        }
        append("</ul>")
    }
    append("<nav>")
    if (offset > 0) append("""<a href="?text=$encoded&amp;offset=${offset - TEXT_PAGE_SIZE}">← Previous</a>""")
    if (hits.size > TEXT_PAGE_SIZE)
        append("""<a href="?text=$encoded&amp;offset=${offset.toLong() + TEXT_PAGE_SIZE}">Next →</a>""")
    append("</nav>")
}

private fun row(path: String, label: String) =
    """<li><a href="?article=${encode(path)}"><bdi>${label.ifBlank { path }.html()}</bdi></a></li>"""
