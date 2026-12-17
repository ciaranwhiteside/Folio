@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.flow.*
import folio.*
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.*

class IndexTest {
    @Test
    fun storagePressurePreservesCommittedRows() = runBlocking<Unit> {
        val file = File("../build/climate.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        val book = describeFile(file)
        val folder = java.nio.file.Files.createTempDirectory("folio-space").toFile()
        var free = INDEX_RESERVE
        val index = SearchIndex(folder) { free }
        try {
            val failure = assertFailsWith<IndexSpaceLow> { index.build(file, book) }
            assertContains(failure.message.orEmpty(), "1 MB")
            assertFalse(index.db(book).exists())
            free = 1000000000L
            var last = Scan()
            assertFailsWith<IndexSpaceLow> {
                index.build(file, book) {
                    last = it
                    if (it.articles >= 10) free = INDEX_RESERVE - 500000L
                }
            }
            assertEquals(last, index.inspect(file, book))
            assertFalse(last.done)
            assertTrue(indexFootprint(index.db(book)) > 0)
            free = 1000000000L
            index.build(file, book)
            assertEquals(3701, index.inspect(file, book).articles)
        } finally {
            folder.listFiles()?.forEach { it.delete() }
            folder.delete()
        }
    }

    @Test
    fun coverageControlsAndSearchRefresh() = runBlocking<Unit> {
        val file = File("../build/climate.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        val book = describeFile(file)
        val folder = java.nio.file.Files.createTempDirectory("folio-coverage").toFile()
        val db = SearchIndex(folder)
        val scene = ImageComposeScene(width = 500, height = 270, density = Density(1f)) {
            MaterialTheme { IndexPanel(db, file, book, search = true) }
        }
        val updates = mutableListOf<Int>()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            db.updates(book).collect { updates.add(db.states.value.getValue(book.id).position) }
        }
        try {
            with(ReaderControls(scene)) {
                await("Titles only")
                assertTrue(db.search(file, book, "climate").isEmpty())
                click("Build index")
                withTimeout(20000) {
                    db.states.first { (it[book.id]?.position ?: 0) >= 128 }
                }
                click("Pause")
                withTimeout(10000) { while (updates.isEmpty()) delay(20) }
                assertTrue(updates.single() in 128 until db.inspect(file, book).total)
                await("Resume")
                click("Resume")
                withTimeout(30000) { while (updates.size < 2) delay(20) }
                val final = db.inspect(file, book)
                assertTrue(final.done)
                assertEquals(2, updates.size)
                assertEquals(final.total, updates.last())
                await("Text index · ${final.articles} articles")
                assertTrue(db.search(file, book, "greenhouse gases").isNotEmpty())
            }
        } finally {
            observer.cancelAndJoin()
            scene.close()
            db.pause(book)
            folder.listFiles()?.forEach { it.delete() }
            folder.delete()
        }
    }

    @Test
    fun climateSearch() =
        runBlocking<Unit> {
            val file = File("../build/climate.zim")
            org.junit.Assume.assumeTrue(file.isFile)
            val book = describeFile(file)
            val folder = java.nio.file.Files.createTempDirectory("folio-test-").toFile()
            try {
                val db = SearchIndex(folder)
                val first = launch { db.build(file, book) { if (it.position >= 128) cancel() } }
                first.join()
                assertEquals(128, db.inspect(file, book).position)
                db.build(file, book)
                val scan = db.inspect(file, book)
                assertTrue(scan.done)
                assertTrue(scan.articles > 100)
                val quick = db.search(file, book, "climate")
                val expanded = db.search(file, book, "climate", LIBRARY_LIMIT + 1)
                val ninth = db.search(file, book, "climate", TEXT_PAGE_SIZE + 1, LIBRARY_LIMIT)
                assertEquals(expanded.last(), ninth.first())
                assertTrue(ninth.size > 1)
                assertTrue(ninth.none { hit -> expanded.take(LIBRARY_LIMIT).any { it.first.path == hit.first.path } })
                assertEquals(32, quick.size)
                assertTrue(expanded.size > quick.size)
                assertEquals(quick, expanded.take(quick.size))
                LocalZim(file).use { zim ->
                    val first = zim.search("C")
                    val all = zim.search("C", LIBRARY_LIMIT + 1)
                    assertEquals(30, first.size)
                    assertTrue(all.size > first.size)
                    assertEquals(first, all.take(first.size))
                }
                val hits = db.search(file, book, "greenhouse gases")
                assertTrue(
                    hits.any {
                        !it.first.title.contains("greenhouse", true) &&
                            it.second.contains("greenhouse", true)
                    }
                )
                println("Indexed $scan · ${hits.size} body matches")
                assertTrue(db.search(file, book, " : *** ").isEmpty())
                assertTrue(
                    db.search(file, book, "greenhouse").distinctBy { it.first.path }.size ==
                        db.search(file, book, "greenhouse").size
                )
            } finally {
                folder.listFiles()?.forEach { it.delete() }
                folder.delete()
            }
        }
}
