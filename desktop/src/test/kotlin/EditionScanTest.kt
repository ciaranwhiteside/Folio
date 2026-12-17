import folio.*
import kotlin.test.*
import kotlinx.coroutines.*

class EditionScanTest {
    @Test
    fun offlineCatalogSurvivesInterruptedRefresh() =
        runBlocking<Unit> {
            val folder = java.io.File("../build/catalog-replay20")
            org.junit.Assume.assumeTrue(folder.resolve("0.xml").exists())
            val root = java.nio.file.Files.createTempDirectory("catalog-test").toFile()
            val file = root.resolve("saved.json")
            try {
                val progress = mutableListOf<Float>()
                val initial = CatalogFile(file) { folder.resolve("$it.xml").readText() }
                assertNull(initial.readCatalog())
                val saved = initial.refreshCatalog { progress.add(it) }
                assertEquals(1f, progress.last())
                assertTrue(saved.items.size > 3000)
                assertTrue(saved.items.any { it.url.contains("maps_en_bhutan") })
                val disconnected =
                    CatalogFile(file) {
                        if (it == 0) folder.resolve("0.xml").readText() else error("offline")
                    }
                assertFails { disconnected.refreshCatalog {} }
                assertEquals(saved, disconnected.readCatalog())
                val job = launch { initial.refreshCatalog { cancel() } }
                job.join()
                assertTrue(job.isCancelled)
                assertEquals(saved, disconnected.readCatalog())
                assertEquals(saved.items, initial.refreshCatalog {}.items)
                disconnected.deleteCatalog()
                assertNull(disconnected.readCatalog())
                assertTrue(root.listFiles()!!.isEmpty())
            } finally {
                root.deleteRecursively()
            }
        }

    @Test
    fun catalogReplayAndRestore() =
        runBlocking<Unit> {
            val folder = java.io.File("../build/catalog-replay20")
            org.junit.Assume.assumeTrue(folder.resolve("0.xml").exists())
            val data = mutableMapOf<String, String>()
            val fake =
                object : Platform by Desktop {
                    override val archives =
                        kotlinx.coroutines.flow.MutableStateFlow(
                            listOf(
                                Book(
                                    "bhutan",
                                    "Bhutan",
                                    "",
                                    editionFile = "maps_en_bhutan_2020-01.zim",
                                ),
                                Book(
                                    "wiki",
                                    "Wikipedia",
                                    "",
                                    editionFile = "wikipedia_en_all_nopic_2020-01.zim",
                                ),
                            )
                        )

                    override fun read(key: String) = data[key]

                    override fun write(key: String, value: String) {
                        data[key] = value
                    }
                }
            val checker = CatalogUpdates(fake, "Test")
            var calls = 0
            assertTrue(
                checker.checkNow {
                    calls++
                    folder.resolve("$it.xml").readText()
                }
            )
            assertTrue(calls > 1)
            val result = checker.report.value
            assertEquals(2, result.matched)
            assertEquals(2, result.items.size)
            val restored = CatalogUpdates(fake, "Test")
            restored.restore()
            assertEquals(result, restored.report.value)
            assertFalse(restored.checkNow { error("Network disconnected") })
            assertTrue(restored.report.value.failed)
            assertEquals(result.items, restored.report.value.items)
        }

    private val index =
        EditionIndex(listOf(Book("x", "English", "", editionFile = "wiki_en_all_mini_2024-12.zim")))

    private fun page(offset: Int, vararg names: String) =
        """<feed><startIndex>$offset</startIndex><totalResults>4</totalResults>${names.joinToString(""){"""<entry><title>Test</title><link type="application/x-zim" href="https://example.invalid/$it.zim.meta4" length="8273"/></entry>"""}}</feed>"""

    @Test
    fun newestAcrossPages() = runBlocking {
        val progress = mutableListOf<Float>()
        val result =
            scanEditions(index, { progress.add(it) }) { offset ->
                if (offset == 0) page(0, "wiki_en_all_mini_2025-05", "wiki_en_all_maxi_2026-01")
                else page(2, "wiki_en_all_mini_2025-07", "wiki_fr_all_mini_2026-04")
            }
        assertEquals(1, result.matched)
        assertTrue(result.items.single().url.endsWith("mini_2025-07.zim"))
        assertEquals(listOf(.5f, 1f), progress)
    }

    @Test
    fun stalledOrIncompleteFeedFails() =
        runBlocking<Unit> {
            assertFailsWith<IllegalArgumentException> { scanEditions(index, {}) { page(0, "a") } }
            assertFailsWith<IllegalArgumentException> { scanEditions(index, {}) { page(it) } }
        }
}
