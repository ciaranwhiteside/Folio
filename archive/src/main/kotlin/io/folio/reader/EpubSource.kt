package io.folio.reader

import java.io.*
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

// Resolve resources in the ZIP itself. No publisher-controlled path reaches the filesystem.
internal class EpubSource private constructor(private val zip: ZipFile) : ArticleSource, Closeable {
    companion object {
        fun open(file: File): EpubSource {
            val zip = ZipFile(file)
            try {
                return EpubSource(zip)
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
        Jsoup.parse(bytes(path, 2_000_000).readerUtf8().decodeToString(), "", Parser.xmlParser())

    private val types = mutableMapOf<String, String>()
    val chapters: List<Pair<String, String>>
    val title: String

    init {
        require(zip.size() in 1..30000)
        val opf =
            xml("META-INF/container.xml").selectFirst("rootfile[full-path]")!!.attr("full-path")
        val pkg = xml(opf)
        title = pkg.getElementsByTag("dc:title").firstOrNull()?.text().orEmpty().take(300)
        val items = mutableMapOf<String, String>()
        var nav: String? = null
        var ncx: String? = null
        for (item in pkg.select("manifest > item")) {
            val path = assetPath(opf, item.attr("href")) ?: continue
            val type = item.attr("media-type")
            types[path] = type
            items[item.attr("id")] = path
            if ("nav" in item.attr("properties").split(' ')) nav = path
            if (type == "application/x-dtbncx+xml") ncx = path
        }
        val labels = mutableMapOf<String, String>()
        (nav ?: ncx)?.let { toc ->
            runCatching {
                for (link in xml(toc).select("nav a[href],navPoint > content[src]")) {
                    val path =
                        assetPath(toc, link.attr("href").ifEmpty { link.attr("src") }) ?: continue
                    val name =
                        link.text().ifBlank {
                            link.parent()?.selectFirst("navLabel")?.text().orEmpty()
                        }
                    if (name.isNotBlank()) labels.putIfAbsent(path, name.take(180))
                }
            }
        }
        chapters =
            pkg.select("spine > itemref")
                .mapNotNull { items[it.attr("idref")] }
                .filter {
                    zip.getEntry(it) != null && readerMime(types[it].orEmpty()) == "text/html"
                }
                .distinct()
                .mapIndexed { i, path -> path to (labels[path] ?: "Chapter ${i+1}") }
        require(chapters.isNotEmpty())
    }

    override fun canonical(path: String): String {
        val key = path.ifEmpty { chapters.first().first }
        require(key in types && zip.getEntry(key) != null)
        return key
    }

    override fun titles(start: Int) = chapters.size to chapters.drop(start).take(48)

    override fun documentStream(path: String): InputStream {
        val e = requireNotNull(zip.getEntry(canonical(path)))
        require(e.size in 0..536870912L)
        return zip.getInputStream(e)
    }

    override fun mime(path: String) = types[path]

    override fun resource(path: String): Pair<String, ByteArray> {
        val type = requireNotNull(types[path])
        return type to if (readerMime(type) == "text/html")
            bytes(path, 6_000_000).readerUtf8()
        else bytes(path, 16_000_000)
    }
}
