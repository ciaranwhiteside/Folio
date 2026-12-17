package io.folio.reader

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import folio.*
import java.io.File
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
                Assert.assertTrue(more.none { p -> early.any { it.path == p.path } })
            } finally {
                prefs.edit().remove(book.id).commit()
            }
        }
}
