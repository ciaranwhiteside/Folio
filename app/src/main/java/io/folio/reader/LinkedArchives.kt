package io.folio.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.edit
import androidx.core.net.toUri
import folio.Book
import folio.LocalZim
import org.json.JSONObject

/** A document grant is read-only. Neither unlink nor removal ever deletes a provider's file. */
internal class LinkedArchives(private val context: Context) {
    private val links = context.getSharedPreferences("linked-zim", 0)
    private val resolver = context.contentResolver
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION

    private fun entries() =
        links.all.mapNotNull { (id, raw) ->
            runCatching { id to JSONObject(raw.toString()) }.getOrNull()
        }

    fun books() =
        entries().map { (id, data) -> Book(id, data.getString("title"), data.getString("info")) }

    private val queue = context.getSharedPreferences("queue", 0)
    val grants = DocumentGrants(
        acquire = { resolver.takePersistableUriPermission(it.toUri(), read) },
        referenced = { source ->
            queue.all.values.any {
                runCatching { JSONObject(it.toString()).optString("source") == source }.getOrDefault(false)
            } || links.all.values.any {
                runCatching { JSONObject(it.toString()).optString("uri") == source }.getOrDefault(false)
            }
        },
        release = { resolver.releasePersistableUriPermission(it.toUri(), read) },
    )

    fun document(id: String): ArticleSource {
        val data = JSONObject(requireNotNull(links.getString(id, null)))
        return object : LinkedDocumentSource {
            override fun asset() = requireNotNull(
                resolver.openAssetFileDescriptor(data.getString("uri").toUri(), "r")
            )
            override fun canonical(path: String) = "document." + data.getString("format")

            override fun resource(path: String): Pair<String, ByteArray> =
                error("Use the document stream")

            override fun documentStream(path: String) =
                requireNotNull(resolver.openInputStream(data.getString("uri").toUri()))
        }
    }

    @Synchronized
    fun addDocument(uri: Uri, name: String, format: String): Book {
        require(uri.scheme == "content" && format in listOf("pdf", "epub"))
        return grants.registering(uri.toString()) {
            val id =
                entries()
                    .firstOrNull {
                        it.second.optString("uri") == uri.toString() &&
                            it.first.startsWith("link-doc-")
                    }
                    ?.first ?: "link-doc-" + java.util.UUID.randomUUID()
            val b =
                Book(
                    id,
                    name.substringBeforeLast('.').ifBlank { format.uppercase() },
                    "Linked · " + format.uppercase(),
                )
            val record =
                JSONObject()
                    .put("uri", uri.toString())
                    .put("format", format)
                    .put("title", b.title)
                    .put("info", b.info)
            save(id, record)
            b
        }
    }

    private fun openDocument(uri: Uri): LocalZim {
        val fd = resolver.openFileDescriptor(uri, "r") ?: error("File unavailable")
        return LocalZim(ParcelFileDescriptor.AutoCloseInputStream(fd))
    }

    fun open(id: String): LocalZim {
        val data = JSONObject(requireNotNull(links.getString(id, null)))
        val a = openDocument(data.getString("uri").toUri())
        try {
            require("link-" + a.id == id)
            return a
        } catch (e: Exception) {
            a.close()
            throw e
        }
    }

    @Synchronized
    fun add(uri: Uri): Book {
        require(uri.scheme == "content")
        return grants.registering(uri.toString()) {
            val a = openDocument(uri)
            try {
                val info = a.describe()
                a.canonical("")
                val book =
                    info.copy(
                        id = "link-" + info.id,
                        info = "Linked · " + info.info.removeSuffix(" · ZIM"),
                    )
                val record =
                    JSONObject()
                        .put("title", book.title)
                        .put("uri", uri.toString())
                        .put("info", book.info)
                save(book.id, record)
                book
            } finally {
                a.close()
            }
        }
    }

    @android.annotation.SuppressLint("UseKtx")
    private fun save(id: String, record: JSONObject) {
        val previous = links.getString(id, null)
        val oldUri = previous?.let { JSONObject(it).getString("uri") }
        grants.replaceLink(oldUri, record.getString("uri"),
            commit = { links.edit().putString(id, record.toString()).commit() },
            // A failed commit still changes SharedPreferences in memory.
            rollback = { links.edit { putString(id, previous) } },
        )
    }

    fun hasGrant(id: String): Boolean {
        val saved = links.getString(id, null) ?: return false
        val source = JSONObject(saved).getString("uri")
        return resolver.persistedUriPermissions.any { it.isReadPermission && it.uri.toString() == source }
    }

    @Synchronized
    fun reconnect(id: String, uri: Uri) {
        require(uri.scheme == "content")
        val record = JSONObject(requireNotNull(links.getString(id, null)))
        grants.registering(uri.toString()) {
            if (id.startsWith("link-doc-")) {
                // PDF and EPUB links lack an archive UUID. Never retarget notes by filename.
                require(record.getString("uri") == uri.toString())
                resolver.openInputStream(uri)?.use { require(it.read() >= 0) } ?: error("File unavailable")
            } else {
                openDocument(uri).use {
                    require("link-" + it.id == id)
                    it.canonical("")
                }
            }
            save(id, record.put("uri", uri.toString()))
        }
    }

    // A grant must outlive the record on disk, even if the process dies immediately.
    @android.annotation.SuppressLint("UseKtx")
    @Synchronized
    fun remove(id: String): Boolean {
        val previous = links.getString(id, null) ?: return true
        val uri = JSONObject(previous).getString("uri")
        if (!links.edit().remove(id).commit()) {
            links.edit { putString(id, previous) }
            return false
        }
        grants.releaseIfUnused(uri)
        return true
    }
}
