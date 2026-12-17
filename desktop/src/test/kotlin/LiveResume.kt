import io.folio.reader.Staging
import io.folio.reader.https
import java.net.HttpURLConnection
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking

// Explicit opt-in only. Never make the offline test suite depend on mirror availability.
private class SimulatedDisconnect : IOException()

object LiveResume {
    @JvmStatic
    fun main(args: Array<String>) = runBlocking<Unit> {
        val directory = File(args.single())
        exercise(directory, "gutenberg/gutenberg_et_all_2026-01.zim", 2237102L,
            "d7df6be6da500ea4f3bb3156d52fb8be7edd6860973c12d3c5a2b177c1884bd5")
        exercise(directory, "wikipedia/wikipedia_en_climate-change_mini_2026-10.zim", 12143778L,
            "dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67")
    }

    private suspend fun exercise(directory: File, edition: String, size: Long, sha: String) {
        val url = "https://lb.download.kiwix.org/zim/$edition"
        println(edition)
        val part = File.createTempFile("folio-resume-", ".part", directory)
        try {
            for (cutoff in listOf(size / 8, size / 2, size)) {
                val start = part.length()
                var first = true
                val stage = Staging(part)
                try {
                    lateinit var response: HttpURLConnection
                    stage.fetchFrom({ https(url).also { response = it } }) { done, total ->
                        if (first) println("HTTP ${response.responseCode} " +
                            (response.getHeaderField("Content-Range") ?: "full response"))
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
                println("Retained $start -> ${part.length()} bytes")
            }
            check(Staging(part).verify { _, _ -> } == sha)
            println("ZIM checksum and pinned SHA-256 passed")
        } finally {
            Staging(part).clear()
        }
    }
}
