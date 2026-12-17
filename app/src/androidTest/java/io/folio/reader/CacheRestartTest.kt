package io.folio.reader

import androidx.test.platform.app.InstrumentationRegistry
import android.system.Os
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Only on a disposable emulator. Force-stop after seed and launch verify in a fresh process.
class CacheRestartTest {
    @Test fun staleCopies() {
        val phase = InstrumentationRegistry.getArguments().getString("cachePhase")
        assumeTrue(phase == "seed" || phase == "verify")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as FolioApp
        val cache = app.cacheDir
        val keep = cache.resolve("cache-test-keep.tmp")
        val link = cache.resolve("folio-reader-12345.tmp")
        val prefs = app.getSharedPreferences("cache-test", 0)
        if (phase == "seed") {
            require(!keep.exists() && !link.exists())
            keep.writeText("unrelated")
            Os.symlink(keep.path, link.path)
            val names = StagedContent.entries.map { kind ->
                readerCache.create(cache, kind).apply { writeBytes(ByteArray(1048576)) }.name
            }
            assertTrue(prefs.edit().putStringSet("stale", names.toSet()).commit())
            assertTrue(names.all { cache.resolve(it).length() == 1048576L })
            return
        }
        val names = requireNotNull(prefs.getStringSet("stale", null))
        assertEquals(3, names.size)
        runBlocking {
            withTimeout(10000) {
                app.store.ready.await()
                while (names.any { cache.resolve(it).exists() }) delay(50)
            }
        }
        assertEquals("unrelated", keep.readText())
        assertEquals(keep.path, Os.readlink(link.path))
        link.delete()
        keep.delete()
        prefs.edit().clear().commit()
    }
}
