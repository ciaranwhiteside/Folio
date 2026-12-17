package io.folio.reader

import android.os.SystemClock.elapsedRealtime
import android.system.Os
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import folio.searchLibrary
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*

class LibraryStressTest {
    @Test
    fun thousandCollections() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("stress") == "yes")
        val app =
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
                as FolioApp
        val source =
            File(app.filesDir, "archives").listFiles()!!.single { it.length() == 296858160L }
        val dir = java.nio.file.Files.createTempDirectory(app.filesDir.toPath(), "stress").toFile()
        fun fd() = File("/proc/self/fd").list()!!.size
        try {
            repeat(1024) { Os.symlink(source.path, File(dir, "volume-$it.zim").path) }
            runBlocking {
                val t0 = elapsedRealtime()
                Library(app, dir.name).ready.await()
                val t1 = elapsedRealtime()
                val library = Library(app, dir.name)
                library.ready.await()
                val books = library.archives.value.filter { it.id.startsWith("volume-") }
                assertEquals(1024, books.size)
                val t2 = elapsedRealtime()
                repeat(3) { round ->
                    val start = elapsedRealtime()
                    val before = fd()
                    var peak = before
                    val last =
                        searchLibrary(books, "London", 120, library::search)
                            .onEach { peak = maxOf(peak, fd()) }
                            .last()
                    val end = elapsedRealtime()
                    val immediate = fd()
                    // JNI suggestion objects expose a finalizer only. Distinguish pending cleanup
                    // from leaks.
                    Runtime.getRuntime().gc()
                    System.runFinalization()
                    delay(250)
                    val after = fd()
                    Log.i(
                        "FolioStress",
                        "Round $round, 1024 volumes. Metadata " +
                            (t1 - t0) +
                            "ms, cached " +
                            (t2 - t1) +
                            "ms, search " +
                            (end - start) +
                            "ms, descriptors $before/$peak/$immediate/$after, scanned " +
                            last.scanned +
                            ", returned " +
                            last.pages.size,
                    )
                    assertEquals(1024, last.scanned)
                    assertEquals(120, last.pages.size)
                    assertEquals("London", last.pages.first().title)
                    assertTrue(after <= before + 12)
                }
            }
        } finally {
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
            app.deleteSharedPreferences(dir.name)
        }
    }
}
