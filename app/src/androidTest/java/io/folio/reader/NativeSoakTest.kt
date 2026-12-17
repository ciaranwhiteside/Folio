package io.folio.reader

import android.os.Debug
import android.os.SystemClock.elapsedRealtime
import android.os.SystemClock.elapsedRealtimeNanos
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*

/** Cold, scattered content. Each lane samples independently and hashes the extracted HTML. */
class NativeSoakTest {
    private data class Lane(
        val times: MutableList<Long> = mutableListOf(),
        val searches: MutableList<Long> = mutableListOf(),
        val hashes: MutableSet<String> = hashSetOf(),
        var bytes: Long = 0,
        var matched: Int = 0,
        var failed: Int = 0,
    )

    @Test
    fun scatteredReads() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("soak") == "yes")
        val app =
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
                as FolioApp
        val library = app.store
        fun fd() = File("/proc/self/fd").list()!!.size
        runBlocking {
            library.ready.await()
            val book =
                library.archives.value.single {
                    it.id == "5b1e992139023362715de9eedbb366a23d95849c513c53e955a943b7f5efc517"
                }
            val source = NativeSource(library.archive(book.id))
            val t0 = elapsedRealtime()
            val startFd = fd()
            var peakPss = 0
            val tasks =
                List(3) {
                    async(Dispatchers.IO) {
                        val lane = Lane()
                        val digest = MessageDigest.getInstance("SHA-256")
                        repeat(384) { n ->
                            val start = elapsedRealtimeNanos()
                            val page = library.random(book)
                            if (page == null) {
                                lane.failed++
                                return@repeat
                            }
                            try {
                                val doc = source.resource(source.canonical(page.path))
                                if (doc.second.isEmpty() || !doc.first.startsWith("text/html")) {
                                    lane.failed++
                                    return@repeat
                                }
                                lane.times.add((elapsedRealtimeNanos() - start) / 1000)
                                lane.bytes += doc.second.size
                                lane.hashes.add(
                                    android.util.Base64.encodeToString(
                                        digest.digest(doc.second),
                                        android.util.Base64.NO_WRAP,
                                    )
                                )
                            } catch (e: Exception) {
                                lane.failed++
                                return@repeat
                            }
                            if (n % 3 == 0 && page.title.isNotBlank()) {
                                val searchStart = elapsedRealtimeNanos()
                                val hits = library.search(book, page.title)
                                lane.searches.add((elapsedRealtimeNanos() - searchStart) / 1000)
                                if (hits.any { it.path == page.path }) lane.matched++
                            }
                        }
                        lane
                    }
                }
            while (tasks.any { it.isActive }) {
                peakPss = maxOf(peakPss, Debug.getPss().toInt())
                delay(300)
            }
            val lanes = tasks.awaitAll()
            val reads = lanes.flatMap { it.times }.sorted()
            val queries = lanes.flatMap { it.searches }.sorted()
            val distinct = lanes.flatMap { it.hashes }.toSet().size
            val failures = lanes.sumOf { it.failed }
            fun stats(values: List<Long>) =
                listOf(50, 95, 99).map { values.getOrNull((values.size - 1) * it / 100) }
            Log.i(
                "FolioSoak",
                "3 workers, elapsedMs=" +
                    (elapsedRealtime() - t0) +
                    " readCount=" +
                    reads.size +
                    " uniqueContents=$distinct failed=$failures bytes=" +
                    lanes.sumOf { it.bytes } +
                    " readUs=" +
                    stats(reads) +
                    " searches=" +
                    queries.size +
                    " searchUs=" +
                    stats(queries) +
                    " sourcePathHits=" +
                    lanes.sumOf { it.matched } +
                    " sampledPssKiB=$peakPss descriptors=$startFd/" +
                    fd(),
            )
            assertEquals(0, failures)
            assertTrue(distinct > 1100)
            assertTrue(queries.size > 375)
        }
    }
}
