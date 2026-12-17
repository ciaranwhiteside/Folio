package io.folio.reader

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import folio.*
import java.io.File
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*

class LinkedSearchTest {
    @Test
    fun searchThroughDescriptor() =
        runBlocking<Unit> {
            val run = InstrumentationRegistry.getInstrumentation()
            Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("climate") == "yes")
            val ctx = run.targetContext
            val library = (ctx.applicationContext as FolioApp).store
            library.ready.await()
            val f = File(ctx.filesDir, "archives/climate.zim")
            val prefs = ctx.getSharedPreferences("linked-zim", 0)
            val book = LocalZim(f).use { Book("link-" + it.id, "Climate", "Linked") }
            Assume.assumeFalse(prefs.contains(book.id))
            try {
                val row =
                    JSONObject()
                        .put("uri", Uri.fromFile(f).toString())
                        .put("title", book.title)
                        .put("info", book.info)
                prefs.edit().putString(book.id, row.toString()).commit()
                val hits = library.search(book, "greenhouse gases")
                Assert.assertTrue(
                    "Expected body hits, got " + hits.take(3),
                    hits.any { !it.title.contains("greenhouse", true) && it.book == book.id },
                )
                Assert.assertTrue("Expected text excerpts", hits.any { it.matchText.isNotBlank() })
                val early = mutableListOf<Page>()
                val more = library.searchInStages(book, "Glacier") { early.addAll(it) }
                Assert.assertTrue(early.any { it.title == "Glacier" })
                val merged = folio.mergeArchiveHits(early, more)
                Assert.assertTrue("Expected a title enriched by the full-text stage",
                    early.any { title -> title.matchText.isEmpty() &&
                        merged.any { it.path == title.path && it.matchText.isNotBlank() } })
                Assert.assertEquals((early + more).map { it.path }.toSet().size, merged.size)
                for (hit in more.filter { it.matchText.isNotBlank() }) {
                    Assert.assertTrue(merged.single { it.path == hit.path }.matchText.isNotBlank())
                }
                val copied = Book("climate", "Climate copy", "Local")
                val shared = SharedArchive(f, copied.title, library.nearbyTextSearch(copied, f))
                val browser = org.jsoup.Jsoup.parse(
                    nearbyRead(shared, "text=climate&offset=960").bytes.decodeToString()
                )
                Assert.assertTrue(browser.text().contains("Matches 961"))
                Assert.assertTrue(browser.select("li a[href^=?article]").isNotEmpty())
                Assert.assertTrue(browser.select("mark").isNotEmpty())
                val both = searchProgressively(
                    listOf(copied, book), "greenhouse gases", 120, library::searchInStages
                ).last()
                Assert.assertTrue(both.incomplete.isEmpty())
                for (source in listOf(copied, book)) {
                    val fast = searchProgressively(
                        listOf(source), "climate", LIBRARY_LIMIT, library::searchInStages
                    ).last()
                    val expanded = searchProgressively(
                        listOf(source), "climate", LIBRARY_LIMIT, library::searchArchive
                    ).last()
                    android.util.Log.i("FolioSearch", "${source.id}: ${fast.pages.size} -> ${expanded.pages.size}, more=${expanded.more}")
                    Assert.assertTrue(fast.pages.any { it.title.contains("climate", true) && it.matchText.isNotBlank() })
                    Assert.assertEquals(fast.pages.size, fast.matchesByBook[source.id])
                    val eighth = library.fullTextPage(source, "climate", LIBRARY_LIMIT - TEXT_PAGE_SIZE)
                    val ninth = library.fullTextPage(source, "climate", LIBRARY_LIMIT)
                    Assert.assertEquals(TEXT_PAGE_SIZE + 1, eighth.size)
                    Assert.assertTrue(ninth.size > 1)
                    Assert.assertEquals(eighth.last().path, ninth.first().path)
                    Assert.assertTrue(ninth.none { hit -> eighth.dropLast(1).any { it.path == hit.path } })
                    Assert.assertTrue(ninth.any { it.matchText.isNotBlank() })
                    Assert.assertTrue(expanded.incomplete.isEmpty())
                    Assert.assertTrue(expanded.pages.size > fast.pages.size)
                    Assert.assertTrue(expanded.pages.all { it.book == source.id })
                    Assert.assertTrue(expanded.pages.any { it.matchText.isNotBlank() })
                    Assert.assertEquals(expanded.pages.size, expanded.pages.distinctBy { it.path }.size)
                    val pages = both.pages.filter { it.book == source.id }
                    Assert.assertTrue(pages.any { it.matchText.isNotBlank() })
                    Assert.assertEquals(pages.size, pages.distinctBy { it.path }.size)
                }
            } finally {
                prefs.edit().remove(book.id).commit()
            }
        }
}
