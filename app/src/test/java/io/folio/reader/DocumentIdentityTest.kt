package io.folio.reader

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class DocumentIdentityTest {
    @Test fun movedCopyRetainsIdentityButReplacedContentCannotClaimNotes() {
        val bytes = ByteArray(500000) { it.toByte() }
        val original = documentDigest(bytes.inputStream())
        for (format in listOf("epub", "pdf")) {
            val record = JSONObject().put("uri", "old").put("format", format)
            record.verifyDocument("old", original, format)
            assertThrows(IllegalArgumentException::class.java) { record.verifyDocument("new", original, format) }
            record.put("sha256", original)
            record.verifyDocument("new", documentDigest(bytes.inputStream()), format)
            val changed = bytes.clone().apply { this[250000]++ }
            for (uri in listOf("old", "new")) {
                assertThrows(IllegalArgumentException::class.java) {
                    record.verifyDocument(uri, documentDigest(changed.inputStream()), format)
                }
            }
        }
    }

    @Test fun cancelledAndEmptyReadsNeverProduceAnIdentity() {
        assertThrows(IllegalArgumentException::class.java) { documentDigest(byteArrayOf().inputStream()) }
        assertThrows(java.io.EOFException::class.java) {
            documentDigest(byteArrayOf(1, 2).inputStream(), expected = 3)
        }
        val stream = ByteArray(500000).inputStream()
        assertThrows(CancellationException::class.java) {
            documentDigest(stream) { if (stream.available() < 500000) throw CancellationException() }
        }
        assertTrue(stream.available() > 0)
    }
}
