package folio

import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.*
import org.jsoup.parser.Parser

data class ArticleSpan(val text: String, val link: String? = null)

data class ArticleBlock(
    val tag: String,
    val spans: List<ArticleSpan>,
    val image: String? = null,
    val anchor: String = "",
    val row: TableRow? = null,
) {
    val text
        get() = spans.joinToString("") { it.text }
}

fun localReference(path: String, href: String): String? =
    runCatching {
            require(href.isNotBlank() && href.length <= 4096 && '\\' !in href)
            val uri =
                URI("https", "folio.invalid", "/" + path, null)
                    .resolve(href.replace(" ", "%20"))
                    .normalize()
            require(
                uri.scheme == "https" &&
                    uri.authority == "folio.invalid" &&
                    ".." !in uri.path.split('/')
            )
            uri.path.drop(1) + uri.fragment?.let { "#$it" }.orEmpty()
        }
        .getOrNull()

fun readingBlocks(path: String, html: ByteArray): List<ArticleBlock> {
    require(html.size <= 6_000_000)
    val doc = Jsoup.parse(html.decodeToString())
    doc.select(
            "style,script,nav,footer,noscript,.mw-editsection,.navbox,.preview-warning,.noprint,form"
        )
        .remove()
    val blocks = mutableListOf<ArticleBlock>()
    val spans = mutableListOf<ArticleSpan>()
    val counters = mutableMapOf<Element, Long>()
    var tag = "p"
    var anchor = ""
    fun flush() {
        if (spans.any { it.text.isNotBlank() }) {
            blocks.add(ArticleBlock(tag, spans.toList(), anchor = anchor))
            anchor = ""
        }
        spans.clear()
    }
    fun walk(node: Node, link: String?, depth: Int) {
        if (depth > 96 || blocks.size >= 12000) return
        if (node is TextNode) {
            val text = if (tag == "pre") node.wholeText else node.text()
            if (text.isNotBlank() || spans.isNotEmpty()) spans.add(ArticleSpan(text, link))
            return
        }
        if (node !is Element) return
        val name = node.normalName()
        val block = node.isBlock || name == "br"
        if (block) flush()
        if (name == "table") {
            val rows = tableBlocks(node, path, blocks.size, 12000 - blocks.size)
            if (rows != null) {
                val target = node.id().ifBlank { anchor }
                blocks +=
                    if (target.isBlank()) rows
                    else listOf(rows.first().copy(anchor = target)) + rows.drop(1)
                anchor = ""
                return
            }
        }
        val prev = tag
        if (block && name != "br") tag = name
        if (node.id().isNotBlank() && spans.isEmpty()) anchor = node.id()
        if (name == "audio" || name == "video") {
            val ref =
                node.attr("src").ifBlank { node.selectFirst("source[src]")?.attr("src").orEmpty() }
            val dest = localReference(path, ref)
            if (dest != null) {
                flush()
                blocks.add(
                    ArticleBlock(
                        "media",
                        listOf(
                            ArticleSpan(if (name == "video") "Open video" else "Open audio", dest)
                        ),
                    )
                )
                return
            }
        }
        if (name == "img") {
            val src = localReference(path, node.attr("src").ifBlank { node.attr("data-src") })
            if (src != null && (node.attr("width").toIntOrNull() ?: 200) > 40) {
                flush()
                blocks.add(ArticleBlock("img", listOf(ArticleSpan(node.attr("alt"))), src))
            }
        }
        val next = if (name == "a") localReference(path, node.attr("href")) else link
        if (name == "li") {
            val parent = node.parent()
            if (parent?.normalName() == "ol") {
                val reversed = parent.hasAttr("reversed")
                val number =
                    node.attr("value").toIntOrNull()?.toLong()
                        ?: counters[parent]
                        ?: parent.attr("start").toIntOrNull()?.toLong()
                        ?: if (reversed)
                            parent.children().count { it.normalName() == "li" }.toLong()
                        else 1L
                counters[parent] = number + if (reversed) -1 else 1
                spans.add(ArticleSpan("$number.  "))
            } else spans.add(ArticleSpan("•  "))
        }
        if (name == "td" || name == "th") spans.add(ArticleSpan("  "))
        for (child in node.childNodes()) walk(child, next, depth + 1)
        if (block) flush()
        tag = prev
    }
    walk(doc.body(), null, 0)
    flush()
    if (blocks.firstOrNull()?.tag != "h1" && doc.title().isNotBlank())
        blocks.add(0, ArticleBlock("h1", listOf(ArticleSpan(doc.title()))))
    return blocks
}

internal fun resolvedBlocks(
    path: String,
    bytes: ByteArray,
    anchor: String?,
    fetch: (String) -> Pair<String, ByteArray>,
): List<ArticleBlock> {
    val target = io.folio.reader.sectionLink(path, bytes)
    val blocks =
        if (target == null) readingBlocks(path, bytes)
        else {
            val (canonical, html) = fetch(target.path)
            readingBlocks(canonical, html)
        }
    val start = anchor?.takeIf { it.isNotBlank() } ?: target?.anchor ?: return blocks
    val i = blocks.indexOfFirst { it.anchor == start }
    return if (i > 0) blocks.drop(i) else blocks
}

fun parseCatalog(input: java.io.InputStream): List<Listing> {
    val doc = Jsoup.parse(input, "UTF-8", "", Parser.xmlParser())
    return catalogListings(doc)
}

internal fun catalogListings(doc: org.jsoup.nodes.Document) =
    doc.select("entry").mapNotNull { entry ->
        fun field(name: String) =
            entry
                .children()
                .firstOrNull { it.tagName().substringAfter(':') == name }
                ?.text()
                .orEmpty()
        val link = entry.selectFirst("link[type=application/x-zim]") ?: return@mapNotNull null
        val url = link.attr("href").removeSuffix(".meta4")
        if (!url.startsWith("https://") || !url.endsWith(".zim")) return@mapNotNull null
        val tags = field("tags").split(';')
        fun flag(name: String) =
            when {
                "_$name:yes" in tags -> true
                "_$name:no" in tags -> false
                else -> null
            }
        Listing(
            field("title"),
            url,
            link.attr("length").toLongOrNull() ?: 0,
            field("summary"),
            field("flavour"),
            field("language"),
            field("updated").take(7),
            field("articleCount").toIntOrNull() ?: 0,
            flag("pictures"),
            flag("ftindex"),
        )
    }
