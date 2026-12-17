package io.folio.reader

import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject

// Read provider streams once, without staging a second copy on local storage.
internal fun documentDigest(input: InputStream, expected: Long = -1, checkActive: () -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    var size = 0L
    while (true) {
        checkActive()
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) throw java.io.IOException("Document stream stalled")
        digest.update(buffer, 0, count)
        size += count
    }
    if (expected >= 0 && size != expected) throw java.io.EOFException("Document length changed")
    require(size > 0)
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal class DocumentAlreadyLinked : IllegalStateException()
internal class DocumentMismatch : IllegalArgumentException()

internal fun JSONObject.verifyDocument(uri: String, digest: String, format: String) {
    if (getString("format") != format) throw DocumentMismatch()
    // Links from older releases have no proof of identity beyond the provider URI.
    val matches = if (has("sha256")) getString("sha256") == digest else getString("uri") == uri
    if (!matches) throw DocumentMismatch()
}
