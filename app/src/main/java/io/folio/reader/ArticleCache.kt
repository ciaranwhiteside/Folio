package io.folio.reader

import android.util.LruCache
import java.util.concurrent.atomic.AtomicLong

internal data class ArticleDocument(
    val mime: String,
    val bytes: ByteArray,
    val excerpt: String,
    val shelf: String? = null,
    val photos: List<ArchivePhoto> = emptyList(),
    val references: List<String> = emptyList(),
)

/** HTML only. The reader still resolves every resource against its own archive. */
internal class ArticleCache {
    private val generation = AtomicLong()
    private val cache =
        object : LruCache<Triple<Long, String, String>, ArticleDocument>(4 * 1024 * 1024) {
            override fun sizeOf(key: Triple<Long, String, String>, value: ArticleDocument) =
                value.bytes.size +
                    value.excerpt.length * 2 +
                    256 + value.references.sumOf { 64 + it.length * 2 } +
                    value.photos.sumOf { 128 + 2 * (it.path.length + it.caption.length) }
        }
    private val locks = Array(8) { Any() }

    fun clear() {
        generation.incrementAndGet()
        cache.evictAll()
    }

    fun preview(archive: ArticleSource, book: String, path: String): String {
        val doc = get(archive, book, path)
        if (doc.excerpt.isNotBlank() || doc.mime.substringBefore(';') != "text/html")
            return doc.excerpt
        val link = sectionLink(path, doc.bytes) ?: return ""
        val destination = get(archive, book, archive.canonical(link.path))
        return sectionExcerpt(destination.bytes, link.anchor) ?: destination.excerpt
    }

    fun get(archive: ArticleSource, book: String, path: String): ArticleDocument {
        val key = Triple(generation.get(), book, path)
        cache.get(key)?.let {
            return it
        }
        synchronized(locks[key.hashCode() and 7]) {
            cache.get(key)?.let {
                return it
            }
            val (rawType, raw) = archive.resource(path)
            val mime = readerMime(rawType)
            if (mime.substringBefore(';') != "text/html" || raw.size > 1_500_000)
                return ArticleDocument(mime, raw, "")
            var excerpt = ""
            val photos = mutableListOf<ArchivePhoto>()
            var shelf: String? = null
            val references = mutableListOf<String>()
            val bytes = readingCopy(raw, path, photos, { shelf = it }, archive, references) { excerpt = it }
            return ArticleDocument(mime, bytes, excerpt, shelf, photos, references).also {
                if (key.first == generation.get()) cache.put(key, it)
            }
        }
    }
}
