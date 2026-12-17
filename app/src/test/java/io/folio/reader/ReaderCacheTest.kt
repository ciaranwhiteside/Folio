package io.folio.reader

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.io.path.createTempDirectory
import org.junit.Assert.*
import org.junit.Test

class ReaderCacheTest {
    @Test fun recoverOnlyOwnedTemporaryFiles() {
        val root = createTempDirectory().toFile()
        try {
            val previous = ReaderCache()
            val stale = StagedContent.entries.map { previous.create(root, it) } +
                File(root, "folio-reader--123.tmp").apply { writeText("old") }
            val keep = listOf("folio-reader-123.zim", "folio-search-private.tmp",
                "folio-media-10.tmp.part", "other-12.tmp", "folio-reader-1.tmp.bak")
                .map { File(root, it).apply { writeText("keep") } }
            val nested = File(root, "folio-search-45.tmp").apply { mkdir() }
            val child = File(nested, "folio-search-46.tmp").apply { writeText("keep") }
            ReaderCache().recover(root)
            assertTrue(stale.none { it.exists() })
            assertTrue((keep + child).all { it.readText() == "keep" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun concurrentOpenAndStartupPreserveLiveFiles() {
        val root = createTempDirectory().toFile()
        val pool = Executors.newFixedThreadPool(6)
        try {
            val old = ReaderCache().create(root, StagedContent.MEDIA)
            val cache = ReaderCache()
            val files = pool.invokeAll(List(60) { i -> Callable {
                val file = cache.create(root, StagedContent.entries[i % 3])
                file.writeText("live")
                cache.recover(File(root, "."))
                file
            } }).map { it.get() }
            assertFalse(old.exists())
            assertEquals(60, files.distinct().size)
            assertTrue(files.all { it.readText() == "live" })
        } finally {
            pool.shutdownNow()
            root.deleteRecursively()
        }
    }
}
