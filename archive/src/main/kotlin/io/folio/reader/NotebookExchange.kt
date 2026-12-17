package io.folio.reader

import folio.*
import java.net.URI
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

internal data class ImportResult(
    val saved: List<Page>,
    val notes: List<Page>,
    val skipped: Int = 0,
    val sources: Map<String, String> = emptyMap(),
)

private val safeId = Regex("[a-zA-Z0-9_-]{1,128}")
private val zimId = Regex("zim-[a-f0-9]{32}")

internal fun Page.validate() {
    require(
        safeId.matches(book) && path.length <= 4096 && title.length <= 8192 && '\u0000' !in path
    )
}

// Map each library's local keys to portable archive UUIDs. Linked files and copies
// may both exist, so prefer the exact local key whenever it is present.
internal class NotebookExchange(private val ids: Map<String, String>) {
    private val local = ids.entries.groupBy { it.value }.mapValues { it.value.singleOrNull()?.key }

    // A portable UUID may describe several local copies. Never collapse distinct
    // notebook keys during export or import, even when the article paths coincide.
    private fun uniqueMoves(pages: List<Page>, target: (String) -> String): Map<String, String> {
        val keys = pages.mapTo(hashSetOf()) { it.book }
        return keys
            .groupBy(target)
            .mapNotNull { (dest, from) ->
                if (dest !in keys && from.size == 1) from.single() to dest else null
            }
            .toMap()
    }

    private fun List<Page>.portable(moves: Map<String, String>) =
        map { p ->
                p.validate()
                p.copy(book = moves[p.book] ?: p.book)
            }
            .encode()

    fun backup(saved: List<Page>, notes: List<Page>, sources: Map<String, String>): NotebookBackup {
        val moves = uniqueMoves(saved) { ids[it] ?: it }
        fun portable(page: Page) = moves[page.book]?.let { page.copy(book = it) } ?: page
        val labels = saved.asSequence().map { it.book }.distinct().mapNotNull { book ->
            sources[book]?.let { portable(Page(book, "", it)) }
        }.toList()
        return NotebookBackup(saved.map(::portable), notes.map(::portable), labels)
    }

    fun read(input: java.io.InputStream): ImportResult {
        val stream = input.buffered()
        stream.mark(2)
        val zip = stream.read() == 80 && stream.read() == 75
        stream.reset()
        if (!zip) return decode(stream.limitedBytes(4000000))
        val data = NotebookBackup.read(stream)
        return resolve(data.saved, data.notes, data.labels)
    }

    fun encode(
        saved: List<Page>,
        notes: List<Page>,
        sources: Map<String, String> = emptyMap(),
    ): ByteArray {
        val moves = uniqueMoves(saved) { ids[it] ?: it }
        val labels =
            saved
                .asSequence()
                .map { it.book }
                .distinct()
                .mapNotNull { id -> sources[id]?.let { Page(id, "", it.take(8192)) } }
                .toList()
        require(saved.size <= 20000 && notes.size <= 20000)
        val bytes =
            JSONObject()
                .put("folio", 1)
                .put("saved", saved.portable(moves))
                .put("notes", notes.portable(moves))
                .put("sources", labels.portable(moves))
                .toString()
                .encodeToByteArray()
        require(bytes.size <= 4000000)
        return bytes
    }

    fun decode(bytes: ByteArray): ImportResult {
        require(bytes.size in 1..4000000)
        val text =
            bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF").trimStart()
        if (text.startsWith("<")) return xml(text)
        val json = JSONObject(text)
        require(json.getInt("folio") == 1)
        fun rows(key: String): List<Page> {
            val raw = json.getString(key)
            val entries = raw.decode(emptyList())
            require(entries.size <= 20000 && entries.encode() == raw)
            return entries.onEach { it.validate() }
        }
        return resolve(rows("saved"), rows("notes"), if (json.has("sources")) rows("sources") else emptyList())
    }

    private fun resolve(original: List<Page>, notes: List<Page>, names: List<Page>): ImportResult {
        val moves =
            uniqueMoves(original) { id ->
                if (id in ids) id else local[id.removePrefix("link-")] ?: id
            }
        fun resolve(p: Page) = moves[p.book]?.let { p.copy(book = it) } ?: p
        val bookmarks = original.map(::resolve)
        val keys = bookmarks.map { it.book to it.path }.toSet()
        val books = bookmarks.mapTo(hashSetOf()) { it.book }
        val labels = names.map(::resolve)
            .filter { it.book in books && it.title.isNotBlank() }
            .associate { it.book to it.title }
        val guidePages = guides.associate { guide -> guide.id to guide.pages.associateBy { it.path } }
        return ImportResult(
            bookmarks.map { guidePages[it.book]?.get(it.path) ?: it },
            notes.map(::resolve).filter { it.book to it.path in keys },
            sources = labels,
        )
    }

    private fun xml(text: String): ImportResult {
        require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true))
        val root = Jsoup.parse(text, "", Parser.xmlParser()).children().single()
        require(root.tagName() == "bookmarks" && root.childrenSize() <= 20000)
        val names = mutableMapOf<String, String>()
        val entries =
            root.children().mapNotNull { item ->
                runCatching {
                        require(item.tagName() == "bookmark")
                        fun field(name: String) = item.children().first { it.tagName() == name }
                        val uuid =
                            field("book").selectFirst("id")!!.text().replace("-", "").lowercase()
                        val key = "zim-$uuid"
                        require(zimId.matches(key))
                        val id = local[key] ?: key
                        val uri = URI(field("url").text().replace(" ", "%20"))
                        require(
                            (!uri.isAbsolute && uri.authority == null) ||
                                (uri.scheme == "https" && uri.authority == "kiwix.app")
                        )
                        val path = uri.path.removePrefix("/").removePrefix("A/").removePrefix("C/")
                        require(
                            path.isNotBlank() &&
                                !path.startsWith("/") &&
                                ".." !in path.split('/') &&
                                '\\' !in path
                        )
                        Page(id, path, field("title").text().ifBlank { path }).also {
                            it.validate()
                            field("book")
                                .selectFirst("title")
                                ?.text()
                                ?.takeIf { it.isNotBlank() }
                                ?.let { name -> names[id] = name.take(8192) }
                        }
                    }
                    .getOrNull()
            }
        return ImportResult(entries, emptyList(), root.childrenSize() - entries.size, names)
    }
}
