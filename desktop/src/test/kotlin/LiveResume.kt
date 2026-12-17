import io.folio.reader.Staging
import io.folio.reader.https
import java.net.HttpURLConnection
import java.io.File
import java.io.IOException
import java.io.FilterInputStream
import kotlinx.coroutines.runBlocking

// Explicit opt-in only. Never make the offline test suite depend on mirror availability.
private class SimulatedDisconnect : IOException()

// Count entity bytes consumed by Staging, including prefix checks and discarded
// responses. TLS, headers and network stack read-ahead are outside this measure.
private class MeasuredResponse(
    private val delegate: HttpURLConnection,
    private val forceFull: Boolean,
) : HttpURLConnection(delegate.url) {
    var consumed = 0L
        private set
    override fun connect() = delegate.connect()
    override fun disconnect() = delegate.disconnect()
    override fun usingProxy() = delegate.usingProxy()
    override fun setRequestProperty(key: String, value: String) {
        if (forceFull && (key.equals("Range", true) || key.equals("If-Range", true))) return
        delegate.setRequestProperty(key, value)
    }
    override fun getHeaderField(name: String?): String? = delegate.getHeaderField(name)
    override fun getContentLengthLong() = delegate.contentLengthLong
    override fun getResponseCode(): Int = delegate.responseCode.also {
        println("HTTP $it " + (delegate.getHeaderField("Content-Range") ?: "full response"))
    }
    override fun getInputStream() = object : FilterInputStream(delegate.inputStream) {
        override fun read() = super.read().also { if (it >= 0) consumed++ }
        override fun read(bytes: ByteArray, off: Int, len: Int) =
            super.read(bytes, off, len).also { if (it > 0) consumed += it }
    }
}

object LiveResume {
    @JvmStatic
    fun main(args: Array<String>) = runBlocking<Unit> {
        val directory = File(args.single())
        for (forceFull in listOf(false, true)) {
            exercise(directory, "gutenberg/gutenberg_et_all_2026-01.zim", 2237102L,
                "d7df6be6da500ea4f3bb3156d52fb8be7edd6860973c12d3c5a2b177c1884bd5", forceFull)
        }
        exercise(directory, "wikipedia/wikipedia_en_climate-change_mini_2026-10.zim", 12143778L,
            "dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67")
    }

    private suspend fun exercise(directory: File, edition: String, size: Long, sha: String, forceFull: Boolean = false) {
        val url = "https://lb.download.kiwix.org/zim/$edition"
        println(edition)
        if (forceFull) println("Control: omit Range and If-Range to exercise complete responses")
        val part = File.createTempFile("folio-resume-", ".part", directory)
        var bodyBytes = 0L
        var restartBytes = 0L
        try {
            for (cutoff in listOf(size / 8, size / 2, size)) {
                val start = part.length()
                var first = true
                val stage = Staging(part)
                val responses = mutableListOf<MeasuredResponse>()
                try {
                    stage.fetchFrom({ MeasuredResponse(https(url), forceFull).also { responses.add(it) } }) { done, total ->
                        check(total == size) { "Expected pinned edition, got $total bytes" }
                        if (first && start > 0) check(done == start)
                        first = false
                        if (cutoff < size && done >= cutoff) throw SimulatedDisconnect()
                    }
                    check(cutoff == size)
                } catch (_: SimulatedDisconnect) {
                    check(part.length() in cutoff until size)
                }
                check(part.length() > start)
                val consumed = responses.sumOf { it.consumed }
                val added = part.length() - start
                check(consumed >= added) { "Read counter missed payload bytes" }
                bodyBytes += consumed
                restartBytes += part.length()
                println("Retained $start -> ${part.length()}, read $consumed, reread ${consumed - added} bytes")
            }
            check(Staging(part).verify { _, _ -> } == sha)
            if (forceFull) check(bodyBytes == restartBytes) { "Full-response byte accounting mismatch" }
            println("Body bytes $bodyBytes vs $restartBytes restarting from zero, saved ${restartBytes - bodyBytes}")
            println("ZIM checksum and pinned SHA-256 passed")
        } finally {
            Staging(part).clear()
        }
    }
}
