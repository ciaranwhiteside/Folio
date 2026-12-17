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
        val zip = InstrumentationRegistry.getArguments().getString("notebookZip") == "yes"
        val pages = List(if (zip) 25000 else 20000) { Page("volume-${it % 100}", "path-$it", "Étoile $it") }
        val notes = pages.map { it.copy(title = "海 🌊\n${it.path} #research") }
        val sources = (0 until 100).associate { "volume-$it" to "Ocean & sky $it" }
        val exchange = NotebookExchange(emptyMap())
        val decoded = if (zip) context.cacheDir.resolve("desktop-notebook.zip").inputStream().use(exchange::read)
            else exchange.decode(exchange.encode(pages, notes, sources))
        val plan = ImportPlan(decoded, emptyList(), emptyList())
        val snapshot = NotebookSnapshot(plan.additions, plan.approved(emptySet()), decoded.sources)
        if (phase == "seed") {
            check(snapshot.entries.keys.all { library.read(it).isNullOrEmpty() })
            library.commitNotebook(snapshot)
        }
        val stored = library.read("saved")!!.decode(emptyList())
        val annotations = library.read("notes")!!.decode(emptyList())
        val names = library.read("saved-sources")!!.decode(emptyList()).associate { it.book to it.title }
        Assert.assertEquals(pages, stored)
        Assert.assertEquals(notes, annotations)
        Assert.assertEquals(sources, names)
        if (zip && phase == "verify") context.cacheDir.resolve("android-notebook.zip").outputStream().use {
            exchange.backup(stored, annotations, names).write(it)
        }
    }
}
