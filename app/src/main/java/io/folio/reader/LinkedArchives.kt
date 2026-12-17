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
        return object : LinkedDocumentSource {
            // A reader can outlive the picker that replaces a lost grant.
            private val data get() = JSONObject(requireNotNull(links.getString(id, null)))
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

    fun addDocument(uri: Uri, name: String, format: String): Book {
        require(uri.scheme == "content" && format in listOf("pdf", "epub"))
        return grants.registering(uri.toString()) {
            val digest = fingerprint(uri)
            synchronized(this) {
                val existing = entries().firstOrNull {
                    it.second.optString("uri") == uri.toString() && it.first.startsWith("link-doc-")
                }
                existing?.second?.let { it.verifyDocument(uri.toString(), digest, format) }
                val id = existing?.first ?: "link-doc-" + java.util.UUID.randomUUID()
                val book = Book(
                    id,
                    name.substringBeforeLast('.').ifBlank { format.uppercase() },
                    "Linked · " + format.uppercase(),
                )
                val record = JSONObject()
                    .put("uri", uri.toString())
                    .put("format", format)
                    .put("sha256", digest)
                    .put("title", book.title)
                    .put("info", book.info)
                save(id, record)
                book
            }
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

    private fun fingerprint(uri: Uri, checkActive: () -> Unit = {}): String =
        (resolver.openAssetFileDescriptor(uri, "r") ?: error("File unavailable")).use { asset ->
            val length = asset.length
            asset.createInputStream().use { documentDigest(it, length, checkActive) }
        }

    // Only migrate a document the reader actually opened. Never scan the library at launch.
    fun rememberDocumentIdentity(id: String, checkActive: () -> Unit) {
        val previous = links.getString(id, null) ?: return
        val record = JSONObject(previous)
        if (record.has("sha256")) return
        val digest = fingerprint(record.getString("uri").toUri(), checkActive)
        synchronized(this) {
            checkActive()
            if (links.getString(id, null) == previous) save(id, record.put("sha256", digest))
        }
    }

    fun canMoveDocument(id: String): Boolean =
        links.getString(id, null)?.let { JSONObject(it).has("sha256") } == true

    fun reconnect(id: String, uri: Uri, checkActive: () -> Unit = {}) {
        require(uri.scheme == "content")
        val previous = requireNotNull(links.getString(id, null))
        val record = JSONObject(previous)
        grants.registering(uri.toString()) {
            if (id.startsWith("link-doc-")) {
                val digest = fingerprint(uri, checkActive)
                record.verifyDocument(uri.toString(), digest, record.getString("format"))
                record.put("sha256", digest)
            } else {
                openDocument(uri).use {
                    require("link-" + it.id == id)
                    it.canonical("")
                }
            }
            synchronized(this) {
                checkActive()
                check(links.getString(id, null) == previous)
                if (entries().any { (other, data) ->
                        other != id && data.optString("uri") == uri.toString()
                    }) throw DocumentAlreadyLinked()
                save(id, record.put("uri", uri.toString()))
            }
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
