package io.folio.reader

import androidx.test.platform.app.InstrumentationRegistry
import com.github.luben.zstd.Zstd
import folio.LocalZim
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class NativeRuntimeTest {
    @Test fun compressionAndGraphics() {
        System.loadLibrary("androidx.graphics.path")
        val original = "Folio • Offline knowledge\n".repeat(1024).encodeToByteArray()
        val packed = Zstd.compress(original)
        assertTrue(packed.size < original.size)
        assertArrayEquals(original, Zstd.decompress(packed, original.size))
    }

    @Test fun indexedClimateArchive() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("nativeClimate") == "yes")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.cacheDir.resolve("native-climate.zim")
        val library = (context.applicationContext as FolioApp).store
        val book = library.describe(file)
        val hits = requireNotNull(library.nearbyTextSearch(book, file)("greenhouse", 0))
        assertTrue(hits.isNotEmpty())
        LocalZim(file).use { archive ->
            val (type, bytes) = archive.resource(hits.first().path)
            assertTrue(type.startsWith("text/html"))
            assertTrue(bytes.isNotEmpty())
        }
    }
}
