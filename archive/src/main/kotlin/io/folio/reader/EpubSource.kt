package io.folio.reader

import java.io.*
import folio.referenceText
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

internal fun InputStream.limitedBytes(limit: Int): ByteArray {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        require(bytes.size() + n <= limit) { "Entry exceeds reader limit" }
        bytes.write(buffer, 0, n)
    }
    return bytes.toByteArray()
}

private const val EPUB_HTML_LIMIT = 6_000_000

// EPUB XML and XHTML can use either byte order. Normalize only text consumed by the
// reader, leaving original streams and binary assets untouched.
private fun ByteArray.readerUtf8(): ByteArray {
    if (size < 2) return this
    val prefix = ((this[0].toInt() and 255) shl 8) or (this[1].toInt() and 255)
    val encoding = when (prefix) {
        0xfeff, 0xfffe -> Charsets.UTF_16
        0x003c -> Charsets.UTF_16BE
        0x3c00 -> Charsets.UTF_16LE
        else -> return this
    }
    val decoded = String(this, encoding)
    val end = if (decoded.startsWith("<?xml ")) decoded.indexOf("?>") else -1
    val text = if (end in 6..512)
        decoded.substring(0, end).replace(Regex("(?i)utf-16(?:le|be)?"), "UTF-8") +
            decoded.substring(end)
    else decoded
    return text.encodeToByteArray()
}

// Detached from the ZIP so desktop navigation can close the file after loading.
internal class EpubContents(
    val chapters: List<Pair<String, String>>,
    private val aliases: Map<String, String>,
) {
    private val indices = chapters.indices.associateBy { chapters[it].first }

    fun indexOf(path: String): Int = indices[path] ?: indices[aliases[path]] ?: -1

    fun resume(requested: String, saved: String, legacyIndex: Int = 0): Int =
        indexOf(requested).takeIf { it >= 0 }
            ?: indexOf(saved).takeIf { it >= 0 }
            ?: legacyIndex.coerceIn(chapters.indices)
}

// Resolve resources in the ZIP itself. No publisher-controlled path reaches the filesystem.
internal class EpubSource private constructor(private val zip: ZipFile, probeHeadings: Boolean) : ArticleSource, Closeable {
    companion object {
        fun open(file: File, probeHeadings: Boolean = true): EpubSource {
            val zip = ZipFile(file)
            try {
                return EpubSource(zip, probeHeadings)
            } catch (t: Throwable) {
                zip.close()
                throw t
            }
        }
    }

    override fun close() = zip.close()

    private fun bytes(path: String, max: Int): ByteArray {
        require(
            path.isNotEmpty() && !path.startsWith("/") && ".." !in path.split('/') && '\\' !in path
        )
        val item = requireNotNull(zip.getEntry(path))
        require(!item.isDirectory && item.size in 0..max.toLong())
        return zip.getInputStream(item).use { it.limitedBytes(max) }
    }

    private fun xml(path: String) =
        Jsoup.parse(bytes(path, 2_000_000).readerUtf8().decodeToString(), "", Parser.xmlParser()).apply {
            // Container, OPF, NCX and XHTML may all use explicit namespace prefixes.
            for (element in getAllElements()) {
                val tag = element.tagName()
                if (':' in tag) element.tagName(tag.substringAfterLast(':'))
            }
        }

    private val chapterRedirects = mutableMapOf<String, String>()
    private val types = mutableMapOf<String, String>()
    val contents: EpubContents
    val unavailableChapters: Int
    val chapters: List<Pair<String, String>>
    val title: String
    val coverPath: String?

    init {
        require(zip.size() in 1..30000)
        val roots = xml("META-INF/container.xml").select("rootfile[full-path]")
        val opf = roots.asSequence().map { it.attr("full-path") }
            .mapNotNull { raw ->
                if (zip.getEntry(raw) != null) raw
                else assetPath("root", raw)?.takeIf { zip.getEntry(it) != null }
            }.firstOrNull() ?: error("Missing EPUB package")
        val pkg = xml(opf)
        title = pkg.selectFirst("metadata > title")?.text().orEmpty().take(300)
        val items = mutableMapOf<String, String>()
        val fallbacks = mutableMapOf<String, String>()
        var cover: String? = null
        var nav: String? = null
        var ncx: String? = null
        val whitespace = Regex("\\s+")
        for (item in pkg.select("manifest > item")) {
            val id = item.attr("id")
            if (id.isBlank()) continue
            val fallback = item.attr("fallback")
            if (fallback.isNotBlank()) fallbacks[id] = fallback
            val path = assetPath(opf, item.attr("href")) ?: continue
            val type = item.attr("media-type")
            types[path] = type
            items[id] = path
            val properties = item.attr("properties").split(whitespace)
            if ("nav" in properties) nav = path
            if ("cover-image" in properties) cover = path
            if (readerMime(type) == "application/x-dtbncx+xml") ncx = path
        }
        val legacyCover = pkg.select("metadata > meta[name]").firstOrNull {
            it.attr("name").equals("cover", true)
        }?.attr("content")
        coverPath = listOfNotNull(cover, legacyCover?.let(items::get)).firstOrNull { path ->
            readerMime(types[path].orEmpty()) in setOf("image/jpeg", "image/png", "image/webp", "image/gif") &&
                (zip.getEntry(path)?.size ?: 0L) in 1..8_000_000L
        }
        val spine = requireNotNull(pkg.selectFirst("spine"))
        val labels = mutableMapOf<String, String>()
        // A page list or landmarks may precede the real contents. Fill gaps from
        // the legacy navigation file even when the EPUB 3 nav exists but is broken.
        fun readLabels(toc: String, legacy: Boolean) {
            val doc = runCatching { xml(toc) }.getOrNull() ?: return
            val links = if (legacy) doc.select("navPoint > content[src]") else {
                val sections = doc.select("nav")
                val contents = sections.firstOrNull {
                    "toc" in it.attr("epub:type").split(whitespace) || it.attr("role") == "doc-toc"
                } ?: sections.firstOrNull { it.attr("epub:type").isBlank() }
                contents?.select("a[href]").orEmpty()
            }
            for (link in links) {
                val path = assetPath(toc, link.attr(if (legacy) "src" else "href")) ?: continue
                val name = if (legacy) link.parent()?.selectFirst("navLabel")?.text().orEmpty()
                    else link.text().ifBlank { link.attr("aria-label") }
                if (name.isNotBlank()) labels.putIfAbsent(path, name.take(180))
            }
        }
        nav?.let { readLabels(it, false) }
        (items[spine.attr("toc")] ?: ncx)?.let { readLabels(it, true) }

        // Memoize failures as well as successes to keep shared and cyclic fallback
        // chains linear in the number of manifest entries.
        val aliases = mutableMapOf<String, String>()
        val resolved = mutableMapOf<String, String?>()
        fun readable(id: String): String? {
            if (id in resolved) return resolved[id]
            val visited = mutableSetOf<String>()
            var cursor: String? = id
            var result: String? = null
            while (cursor != null && visited.add(cursor)) {
                if (cursor in resolved) {
                    result = resolved[cursor]
                    break
                }
                val path = items[cursor]
                if (path != null && readerMime(types[path].orEmpty()) == "text/html" &&
                    zip.getEntry(path)?.let { !it.isDirectory && it.size in 1..EPUB_HTML_LIMIT.toLong() } == true) {
                    result = path
                    break
                }
                cursor = fallbacks[cursor]
            }
            for (key in visited) {
                resolved[key] = result
                val original = items[key] ?: continue
                if (result == null || original == result) continue
                aliases[original] = result
                if (readerMime(types[original].orEmpty()) == "text/html") {
                    chapterRedirects[original] = result
                }
            }
            return result
        }
        var probes = if (probeHeadings) 24 else 0
        val unavailable = mutableSetOf<String>()
        chapters = spine.select("itemref").mapNotNull { ref ->
            val id = ref.attr("idref")
            // Keep an existing unreadable chapter in place if there is no substitute.
            // Saved positions and later chapters must retain their indices.
            val path = readable(id) ?: items[id]?.takeIf {
                readerMime(types[it].orEmpty()) == "text/html" && zip.getEntry(it)?.isDirectory == false
            } ?: run {
                if (!ref.attr("linear").equals("no", ignoreCase = true)) unavailable.add(id)
                return@mapNotNull null
            }
            path to (labels[items[id]] ?: labels[path])
        }.distinctBy { it.first }.mapIndexed { i, (path, label) ->
            val fallback = if (label == null && probes > 0) {
                probes--
                heading(path)
            } else null
            path to (label ?: fallback ?: "Chapter ${i + 1}")
        }
        unavailableChapters = unavailable.size
        require(chapters.isNotEmpty())
        contents = EpubContents(chapters, aliases)
    }

    // Keep opening cost independent of total chapter length, including oversized ZIP entries.
    private fun heading(path: String): String? = runCatching {
        val prefix = ByteArray(8192)
        var count = 0
        documentStream(path).use { stream ->
            while (count < prefix.size) {
                val n = stream.read(prefix, count, prefix.size - count)
                if (n <= 0) break
                count += n
            }
        }
        val doc = Jsoup.parse(prefix.copyOf(count).readerUtf8().decodeToString())
        sequenceOf(doc.selectFirst("h1,h2")?.text(), doc.title()).filterNotNull()
            .map { it.trim() }.firstOrNull { it.isNotBlank() && it != title && it.length <= 180 }
    }.getOrNull()

    override fun canonical(path: String): String {
        val key = path.ifEmpty { chapters.first().first }
        chapterRedirects[key]?.let { return it }
        require(key in types && zip.getEntry(key) != null)
        return key
    }

    override fun titles(start: Int) = chapters.size to chapters.drop(start).take(48)

    override fun documentStream(path: String): InputStream {
        val e = requireNotNull(zip.getEntry(canonical(path)))
        require(e.size in 0..536870912L)
        return zip.getInputStream(e)
    }

    fun reference(path: String, anchor: String): String? {
        if (anchor.length !in 1..256 || readerMime(types[path] ?: return null) != "text/html") return null
        val html = bytes(canonical(path), 1_500_000).readerUtf8()
        return Jsoup.parse(html.decodeToString()).getElementById(anchor)?.referenceText()
    }

    override fun mime(path: String) = types[path]

    override fun resource(path: String): Pair<String, ByteArray> {
        val key = chapterRedirects[path] ?: path
        val type = requireNotNull(types[key])
        return type to if (readerMime(type) == "text/html")
            bytes(key, EPUB_HTML_LIMIT).also { require(it.isNotEmpty()) }.readerUtf8()
        else bytes(key, 16_000_000)
    }
}
