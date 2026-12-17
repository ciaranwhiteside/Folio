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
) {
    val message
        get() =
            if (skipped > 0)
                "Loaded ${saved.size} bookmarks. $skipped unmatched or invalid. Existing notes kept."
            else "Loaded ${saved.size} bookmarks. Existing notes kept."
}

private val safeId = Regex("[a-zA-Z0-9_-]{1,128}")
private val zimId = Regex("zim-[a-f0-9]{32}")

private fun Page.validate() {
    require(
        safeId.matches(book) && path.length <= 4096 && title.length <= 8192 && '\u0000' !in path
    )
}

// Map each library's local keys to portable archive UUIDs. Linked files and copies
// may both exist, so prefer the exact local key whenever it is present.
internal class NotebookExchange(private val ids: Map<String, String>) {
    private val local = ids.entries.associate { it.value to it.key }

    private fun List<Page>.portable() =
        map { p ->
                p.validate()
                p.copy(book = ids[p.book] ?: p.book)
            }
            .encode()

    fun encode(saved: List<Page>, notes: List<Page>): ByteArray {
        require(saved.size <= 20000 && notes.size <= 20000)
        val bytes =
            JSONObject()
                .put("folio", 1)
                .put("saved", saved.portable())
                .put("notes", notes.portable())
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
            return entries.map { p ->
                p.validate()
                val key = p.book.removePrefix("link-")
                p.copy(book = if (p.book in ids) p.book else local[key] ?: p.book)
            }
        }
        val bookmarks = rows("saved")
        val keys = bookmarks.map { it.book to it.path }.toSet()
        return ImportResult(
            bookmarks.encode().decode(guides),
            rows("notes").filter { it.book to it.path in keys },
        )
    }

    private fun xml(text: String): ImportResult {
        require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true))
        val root = Jsoup.parse(text, "", Parser.xmlParser()).children().single()
        require(root.tagName() == "bookmarks" && root.childrenSize() <= 20000)
        val entries =
            root.children().mapNotNull { item ->
                runCatching {
                        require(item.tagName() == "bookmark")
                        fun field(name: String) = item.children().first { it.tagName() == name }
                        val uuid =
                            field("book").selectFirst("id")!!.text().replace("-", "").lowercase()
                        val key = "zim-$uuid"
                        require(zimId.matches(key))
                        val id = requireNotNull(local[key])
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
                        }
                    }
                    .getOrNull()
            }
        return ImportResult(entries, emptyList(), root.childrenSize() - entries.size)
    }
}
