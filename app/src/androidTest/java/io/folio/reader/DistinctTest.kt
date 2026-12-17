package io.folio.reader

import android.os.SystemClock.elapsedRealtime
import android.os.SystemClock.elapsedRealtimeNanos
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*

/**
 * Opt-in on a disposable test device. Tests linked Wikibooks or an independently staged Wikipedia.
 */
class DistinctTest {
    @Test
    fun largeVolume() {
        val expected = InstrumentationRegistry.getArguments().getString("volume")
        Assume.assumeTrue(expected == "books" || expected == "wiki")
        val app =
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
                as FolioApp
        val library = app.store
        val size = if (expected == "books") 4739740672L else 5217311744L
        runBlocking {
            library.ready.await()
            val linked = expected == "books"
            val book =
                if (linked)
                    library.archives.value.single {
                        it.id.startsWith("link-") && it.info.contains("4.7 GB")
                    }
                else {
                    val part = File(app.filesDir, "scale4.part")
                    val args = InstrumentationRegistry.getArguments()
                    args.getString("port")?.toInt()?.let { port ->
                        java.net.Socket("10.0.2.2", port).use { socket ->
                            socket.soTimeout = 30000
                            socket
                                .getOutputStream()
                                .write(requireNotNull(args.getString("token")).toByteArray())
                            val started = elapsedRealtime()
                            Staging(part).copyStream(socket.getInputStream(), false) { _, _ -> }
                            Log.i(
                                "FolioDistinct",
                                "Copied ${part.length()} bytes in ${elapsedRealtime()-started} ms",
                            )
                        }
                    }
                    if (part.exists()) {
                        assertTrue(part.length() in (size - 1023)..size)
                        val start = elapsedRealtime()
                        val hash = Staging(part).verify { _, _ -> }
                        assertEquals(
                            "5b1e992139023362715de9eedbb366a23d95849c513c53e955a943b7f5efc517",
                            hash,
                        )
                        val info = library.describe(part).copy(id = hash)
                        library.install(part, info)
                        Log.i(
                            "FolioDistinct",
                            "Verified and published $hash in " + (elapsedRealtime() - start) + " ms",
                        )
                    }
                    library.archives.value.single { it.info.contains("5.2 GB") }
                }
            val t = elapsedRealtime()
            val words =
                if (expected == "books")
                    listOf(
                        "Python",
                        "French",
                        "Java",
                        "Biology",
                        "Algebra",
                        "Music",
                        "German",
                        "Calculus",
                        "Chess",
                        "Physics",
                    )
                else
                    listOf(
                        "London",
                        "Berlin",
                        "Tokyo",
                        "Sydney",
                        "Chicago",
                        "Moscow",
                        "Paris",
                        "Madrid",
                        "Dublin",
                        "Rome",
                    )
            val early = mutableListOf<Long>()
            val search = mutableListOf<Long>()
            val read = mutableListOf<Long>()
            val paths = mutableSetOf<String>()
            val hashes = mutableSetOf<String>()
            var peak = 0
            var hits = 0
            val before = File("/proc/self/fd").list()!!.size
            repeat(3) {
                for (q in words) {
                    val start = elapsedRealtimeNanos()
                    val previews = mutableListOf<folio.Page>()
                    val rest =
                        library.searchInStages(book, q) { batch ->
                            early.add((elapsedRealtimeNanos() - start) / 1000)
                            previews.addAll(batch)
                        }
                    val result = folio.mergeArchiveHits(previews, rest)
                    assertEquals(result.size, result.map { it.path }.distinct().size)
                    search.add((elapsedRealtimeNanos() - start) / 1000)
                    hits += result.size
                    for (p in result.take(4)) {
                        val ts = elapsedRealtimeNanos()
                        val data =
                            if (linked)
                                library.linked.open(book.id).use { zim ->
                                    zim.resource(zim.canonical(p.path))
                                }
                            else {
                                val a = NativeSource(library.archive(book.id))
                                a.resource(a.canonical(p.path))
                            }
                        read.add((elapsedRealtimeNanos() - ts) / 1000)
                        assertTrue(data.second.isNotEmpty())
                        paths.add(p.path)
                        hashes.add(
                            MessageDigest.getInstance("SHA-256").digest(data.second).joinToString(
                                ""
                            ) {
                                "%02x".format(it)
                            }
                        )
                    }
                    peak = maxOf(peak, File("/proc/self/fd").list()!!.size)
                }
            }
            fun stats(values: List<Long>) =
                values.sorted().let {
                    listOf(it[(it.size - 1) / 2], it[((it.size - 1) * 95) / 100])
                }
            val summary =
                if (linked)
                    library.linked.open(book.id).use { a ->
                        assertTrue(a.fileSize in (size - 1023)..size)
                        "bytes=" + a.fileSize + " uuid=" + a.id + " entries=" + a.entryCount
                    }
                else
                    library.archive(book.id).let { a ->
                        assertTrue(a.filesize in (size - 1023)..size)
                        "bytes=" +
                            a.filesize +
                            " uuid=" +
                            a.uuid +
                            " articles=" +
                            a.articleCount +
                            " fulltext=" +
                            a.hasFulltextIndex() +
                            " titleIndex=" +
                            a.hasTitleIndex() +
                            " checksum=" +
                            a.checksum
                    }
            Log.i(
                "FolioDistinct",
                "$expected $summary queries=" +
                    search.size +
                    " hits=$hits uniquePaths=" +
                    paths.size +
                    " uniqueContent=" +
                    hashes.size +
                    " reads=" +
                    read.size +
                    " searchUs=" +
                    stats(search) +
                    " earlyBatches=" +
                    early.size +
                    " titleUs=" +
                    (if (early.isEmpty()) "none" else stats(early)) +
                    " readUs=" +
                    stats(read) +
                    " elapsedMs=" +
                    (elapsedRealtime() - t) +
                    " fd=$before/$peak/" +
                    File("/proc/self/fd").list()!!.size,
            )
            assertTrue(hashes.size >= 10)
            assertTrue(paths.size >= 10)
        }
    }
}
