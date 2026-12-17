package io.folio.reader

import folio.Page
import java.io.*
import java.util.zip.*

internal const val BACKUP_HINT =
    "Back up bookmarks and private notes in an unencrypted ZIP. Import a Folio ZIP, JSON or Kiwix XML."

private const val ENTRY = "folio-notebook-v1"
private const val MAX_ROWS = 100_000
private const val MAX_BYTES = 32_000_000

// One versioned ZIP member. Only page identity, display text and source labels
// travel with the notebook. No paths from the archive are written to disk.
internal class NotebookBackup(
    val saved: List<Page>,
    val notes: List<Page>,
    val labels: List<Page>,
) {
    init {
        var bytes = 12L
        for (rows in listOf(saved, notes, labels)) {
            require(rows.size <= MAX_ROWS)
            for (page in rows) {
                page.validate()
                for (value in listOf(page.book, page.path, page.title)) {
                    bytes += 4 + value.encodeToByteArray(throwOnInvalidSequence = true).size
                    require(bytes <= MAX_BYTES)
                }
            }
        }
    }

    fun write(output: OutputStream) {
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(ENTRY))
            val data = DataOutputStream(zip.buffered())
            for (rows in listOf(saved, notes, labels)) {
                data.writeInt(rows.size)
                for (page in rows) {
                    for (value in listOf(page.book, page.path, page.title)) {
                        val bytes = value.encodeToByteArray()
                        data.writeInt(bytes.size)
                        data.write(bytes)
                    }
                }
            }
            data.flush()
            zip.closeEntry()
        }
    }

    companion object {
        fun read(input: InputStream): NotebookBackup = ZipInputStream(input).use { zip ->
            require(zip.nextEntry?.name == ENTRY)
            val data = DataInputStream(zip.buffered())
            var remaining = MAX_BYTES - 12
            fun text(limit: Int): String {
                val size = data.readInt()
                require(size in 0..minOf(remaining - 4, limit * 3))
                remaining -= 4 + size
                return ByteArray(size).also { data.readFully(it) }
                    .decodeToString(throwOnInvalidSequence = true)
            }
            fun rows(): List<Page> {
                val count = data.readInt()
                require(count in 0..MAX_ROWS)
                return List(count) {
                    Page(text(128), text(4096), text(8192)).also { it.validate() }
                }
            }
            val result = NotebookBackup(rows(), rows(), rows())
            // Reading through EOF also verifies the member CRC.
            require(data.read() == -1 && zip.nextEntry == null)
            result
        }
    }
}
