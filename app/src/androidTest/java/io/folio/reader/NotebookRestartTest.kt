package io.folio.reader

import androidx.test.platform.app.InstrumentationRegistry
import folio.*
import kotlinx.coroutines.runBlocking
import org.junit.*

class NotebookRestartTest {
    @Test fun notebookSurvivesRestart() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("notebookPhase")
        Assume.assumeTrue(phase == "seed" || phase == "verify")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (context.applicationContext as FolioApp).store
        library.ready.await()
        val pages = List(20000) { Page("volume-${it % 100}", "path-$it", "Étoile $it") }
        val notes = pages.map { it.copy(title = "海 🌊\n${it.path} #research") }
        val sources = (0 until 100).associate { "volume-$it" to "Ocean & sky $it" }
        val exchange = NotebookExchange(emptyMap())
        val decoded = exchange.decode(exchange.encode(pages, notes, sources))
        val plan = ImportPlan(decoded, emptyList(), emptyList())
        val snapshot = NotebookSnapshot(plan.additions, plan.approved(emptySet()), decoded.sources)
        if (phase == "seed") {
            check(snapshot.entries.keys.all { library.read(it).isNullOrEmpty() })
            library.commitNotebook(snapshot)
        }
        Assert.assertEquals(pages, library.read("saved")!!.decode(emptyList()))
        Assert.assertEquals(notes, library.read("notes")!!.decode(emptyList()))
        Assert.assertEquals(sources, library.read("saved-sources")!!.decode(emptyList()).associate { it.book to it.title })
    }
}
