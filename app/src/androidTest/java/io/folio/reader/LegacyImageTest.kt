package io.folio.reader

import androidx.test.platform.app.InstrumentationRegistry
import folio.LocalZim
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LegacyImageTest {
    @Test fun parallelImageRequests() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.cacheDir.resolve("legacy-small.zim")
        assumeTrue(file.isFile)
        val expected = LocalZim(file).use { it.resource("I/favicon.png").second }
        assertTrue(expected.size > 8)
        val article = LocalZim(file).use { it.resource("A/main.html").second }
        assertTrue(article.isNotEmpty())
        val workers = Executors.newFixedThreadPool(8)
        val ready = CountDownLatch(8)
        try {
            val results = List(8) {
                workers.submit(Callable {
                    LocalZim(file).use { archive ->
                        ready.countDown()
                        check(ready.await(10, TimeUnit.SECONDS))
                        repeat(3) {
                            assertArrayEquals(article, archive.resource("A/main.html").second)
                            assertArrayEquals(expected, archive.resource("-/favicon").second)
                        }
                    }
                })
            }
            results.forEach { it.get(60, TimeUnit.SECONDS) }
            android.util.Log.i("LegacyImageTest", "24 XZ and 24 image reads passed, heap limit ${Runtime.getRuntime().maxMemory()}")
        } finally {
            workers.shutdownNow()
        }
    }
}
