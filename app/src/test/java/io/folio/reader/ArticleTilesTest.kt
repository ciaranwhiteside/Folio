package io.folio.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleTilesTest {
    @Test fun onlyAffectedProvidersUseSoftwareRendering() {
        for (sdk in 26..27) {
            assertTrue(needsSoftwareTiles(sdk) { "69.0.3497.100" })
            assertFalse(needsSoftwareTiles(sdk) { "169.0" })
            assertFalse(needsSoftwareTiles(sdk) { null })
            assertFalse(needsSoftwareTiles(sdk) { throw SecurityException() })
        }
        assertFalse(needsSoftwareTiles(28) { throw AssertionError("Unexpected lookup") })
    }
}
