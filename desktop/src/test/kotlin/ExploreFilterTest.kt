@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.*

class ExploreFilterTest {
    @Test fun onlineStartCategoryUsesTheRightFeedAndFallsBackForRemovedTopics() {
        for ((id, expected, count) in listOf(
            Triple("@books", "", "1 of 2 editions match"),
            Triple("", "", "2 editions loaded"),
            Triple("removed", "wikipedia", "1 edition loaded"),
        )) {
            val requests = mutableListOf<String>()
            val platform = object : Platform by Desktop {
                override val archives = MutableStateFlow(emptyList<Book>())
                override val offlineCatalog: OfflineCatalog? = null
                override val updates: UpdateChecks? = null
                override fun read(key: String) = if (key == "explore-online-start") id else null
                override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
                override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
                override suspend fun catalog(query: String, language: String, start: Int): List<Listing> {
                    requests.add(query)
                    return listOf("wikipedia", "wikibooks").map {
                        Listing(it, "https://example.org/zim/$it/item.zim", 100, "")
                    }
                }
            }
            val dispatcher = FrameDispatcher()
            val scene = ImageComposeScene(width = 390, height = 940, density = Density(1f),
                coroutineContext = dispatcher) { Folio(platform, initial = Destination(tab = 1)) }
            try {
                ReaderControls(scene, dispatcher::drain).await(count)
                assertEquals(listOf(expected), requests)
            } finally { scene.close() }
        }
    }

    @Test fun localizedCategorySearchKeepsTheCatalogLanguage() {
        for ((language, travel, filter) in listOf(Triple("French", "Voyages", "Avec images"),
            Triple("Spanish", "Viajes", "Con imágenes"))) {
            val requests = mutableListOf<Pair<String, String>>()
            val platform = object : Platform by Desktop {
                override val archives = MutableStateFlow(emptyList<Book>())
                override val offlineCatalog: OfflineCatalog? = null
                override val updates: UpdateChecks? = null
                override fun read(key: String) = if (key == "navigation") language else null
                override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
                override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
                override suspend fun catalog(query: String, language: String, start: Int): List<Listing> {
                    requests.add(query to language)
                    return listOf(Listing("Paris", "https://example.org/zim/$query/paris.zim", 120, "", pictures = true))
                }
            }
            val dispatcher = FrameDispatcher()
            val scene = ImageComposeScene(width = 390, height = 980, density = Density(1f),
                coroutineContext = dispatcher) { Folio(platform, initial = Destination(tab = 1)) }
            try {
                with(ReaderControls(scene, dispatcher::drain)) {
                    await("Paris")
                    click(if (language == "French") "Parcourir les thèmes" else "Explorar temas")
                    val hint = if (language == "French") "Catégorie ou source" else "Categoría o fuente"
                    val field = generateSequence(await(hint)) { it.parent }
                        .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
                    assertTrue(field.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                        androidx.compose.ui.text.AnnotatedString(travel)))
                    click(travel)
                    await(if (language == "French") "Rechercher dans Wikivoyage" else "Buscar en Wikivoyage")
                    click(filter)
                    await(if (language == "French") "1 sur 1" else "1 de 1")
                    assertEquals("wikivoyage" to "eng", requests.last())
                }
            } finally { scene.close() }
        }
    }

    @Test fun compactFiltersKeepRowsAlignedAndRevealResults() {
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override val offlineCatalog: OfflineCatalog? = null
            override val updates: UpdateChecks? = null
            override fun read(key: String): String? = null
            override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
            override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
            override suspend fun catalog(query: String, language: String, start: Int) =
                listOf(Listing("Ocean", "https://example.org/zim/wikipedia/ocean.zim", 120, ""))
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 360, height = 800, density = Density(1f, 1.25f),
            coroutineContext = dispatcher) { Folio(platform, initial = Destination(tab = 1)) }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                val before = await("1 edition loaded").boundsInRoot.top
                fun button(label: String) = generateSequence(await(label)) { it.parent }
                    .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) }.boundsInRoot
                val space = button("Fits storage")
                val index = button("Full-text index")
                assertEquals(space.top, index.top)
                assertEquals(space.bottom, index.bottom)
                assertTrue(space.height >= 48f)
                assertTrue(space.height <= 92f, "Filter row grew to ${space.height} px")
                click("With images")
                await("Remove to show 1")
                val selected = button("With images")
                assertEquals(button("Under 1 GB").height, selected.height)
                assertTrue(selected.height in 48f..92f, "Selected row grew to ${selected.height} px")
                click("With images")
                await("1 edition loaded")
                click("Hide filters")
                await("English · Relevance")
                val after = await("1 edition loaded").boundsInRoot.top
                assertTrue(before - after >= 100f, "Summary moved from $before to $after")
                click("Show filters")
                click("Under 1 GB")
                await("1 of 1 editions match")
            }
        } finally { scene.close() }
    }

    @Test fun sparseCategoryFindsTheFirstMatchingPageAndReusesIt() {
        val offsets = mutableListOf<Int>()
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override val offlineCatalog: OfflineCatalog? = null
            override val updates: UpdateChecks? = null
            override fun read(key: String): String? = null
            override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
            override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
            override suspend fun catalog(query: String, language: String, start: Int): List<Listing> {
                if (query.isEmpty()) offsets.add(start)
                return List(30) { i ->
                    val source = if (start == 30 && i == 0) "libretexts" else "wikipedia"
                    Listing("Book $start $i", "https://example.org/zim/$source/$start-$i.zim", 120, "")
                }
            }
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 940, density = Density(1f),
            coroutineContext = dispatcher) { Folio(platform, initial = Destination(tab = 1)) }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                await("30 editions loaded")
                click("Browse topics")
                val picker = generateSequence(await("Category or source")) { it.parent }
                    .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
                assertTrue(picker.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                    androidx.compose.ui.text.AnnotatedString("literature")))
                click("Books & literature")
                await("1 of 60 editions match")
                click("Browse topics")
                click("All categories")
                await("60 editions loaded")
                assertEquals(listOf(0, 30), offsets)
            }
        } finally { scene.close() }
    }

    @Test fun categoryPickerCombinesWithMediaAndSearchWithoutRefetching() {
        val requests = mutableListOf<String>()
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override val offlineCatalog: OfflineCatalog? = null
            override val updates: UpdateChecks? = null
            override fun read(key: String): String? = null
            override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
            override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
            override suspend fun catalog(query: String, language: String, start: Int): List<Listing> {
                requests.add(query)
                if (query == "reef") return List(if (start == 0) 30 else 1) { i ->
                    val source = if (start == 0) "ted" else "wikivoyage"
                    Listing("Reef $start $i", "https://example.org/zim/$source/reef$i.zim", 120, "", pictures = true)
                }
                return List(12) { i ->
                    val source = when {
                        query == "wikipedia" -> "wikipedia"
                        i % 3 == 0 -> "wikivoyage"
                        query == "repair" || query == "ifixit" -> "ifixit"
                        else -> "ted"
                    }
                    Listing("Ocean $i", "https://example.org/zim/$source/$i.zim", 120, "", pictures = i % 2 == 0)
                }
            }
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 940, density = Density(1f),
            coroutineContext = dispatcher) { Folio(platform, initial = Destination(tab = 1)) }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                await("12 editions loaded")
                click("Browse topics")
                await("Browse categories")
                val categoryInput = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                    .last { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
                assertTrue(categoryInput.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                    androidx.compose.ui.text.AnnotatedString("iFixit")))
                click("Repair guides")
                await("8 editions loaded")
                fun search(value: String) = assertTrue(
                    await("input").config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                        androidx.compose.ui.text.AnnotatedString(value)))
                search("repair")
                await("8 of 12 editions match")
                await("iFixit")
                search("")
                await("8 editions loaded")
                await("Search iFixit")
                click("Browse topics")
                click("All categories")
                await("12 editions loaded")
                click("All sources")
                click("Wikivoyage")
                await("4 of 12 editions match")
                await("Show 2")
                click("With images")
                await("2 of 12 editions match")
                await("Remove to show 4")
                click("Hide filters")
                await("English · Relevance · With images")
                await("2 of 12 editions match")
                click("Show filters")
                await("Remove to show 4")
                search("coast")
                await("2 of 12 editions match")
                await("Wikivoyage")
                click("Clear source")
                await("6 of 12 editions match")
                assertTrue(await("input").config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                    androidx.compose.ui.text.AnnotatedString("Ocean")))
                await("6 of 12 editions match")
                click("All sources")
                await("Matching editions in loaded results")
                await("6")
                await("4")
                await("2")
                click("TED")
                await("4 of 12 editions match")
                click("Clear filters")
                await("12 editions loaded")
                assertEquals(listOf("wikipedia", "ifixit", "repair", "ifixit", "", "coast", "Ocean"), requests)
                val beforePaging = requests.size
                search("reef")
                await("30 editions loaded")
                click("Categories")
                click("Travel")
                await("No Wikivoyage matches on these pages")
                click("Find more matches · Up to 10 pages")
                await("1 of 31 editions match")
                assertEquals("reef", await("input").config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
                click("Categories")
                click("All categories")
                await("31 editions loaded")
                assertEquals(listOf("reef", "reef"), requests.drop(beforePaging))
                click("Categories")
                val picker = generateSequence(await("Category or source")) { it.parent }
                    .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
                assertTrue(picker.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                    androidx.compose.ui.text.AnnotatedString("videos")))
                click("Videos & talks")
                await("30 of 31 editions match")
                assertEquals("reef", await("input").config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
                search("")
                await("8 of 12 editions match")
                assertEquals("", requests.last())
                click("Browse topics")
                click("All categories")
                await("12 editions loaded")
                assertEquals(listOf("reef", "reef", ""), requests.drop(beforePaging))
            }
        } finally { scene.close() }
    }

    @Test fun realCatalogFindsBooksAcrossBothGutenbergDirectories() {
        val folder = java.io.File("../build/catalog-replay20")
        org.junit.Assume.assumeTrue(folder.resolve("0.xml").isFile)
        val items = folder.listFiles()!!.filter { it.extension == "xml" }.flatMap { file ->
            file.inputStream().use { parseCatalog(it) }
        }.distinctBy { it.url }
        val english = items.filter { item -> item.language.split(',').any { it.trim() == "eng" } }
        val books = english.filter { it.url.substringAfterLast('/').startsWith("gutenberg_") }
        assertTrue(books.any { "/zim/books/" in it.url })
        assertTrue(books.any { "/zim/gutenberg/" in it.url })
        withOfflineCatalog(CatalogCopy(items, "Replay")) {
            await("${english.size} editions loaded")
            click("All sources")
            await("Browse categories")
            val field = generateSequence(await("Category or source")) { it.parent }
                .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
            assertTrue(field.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                androidx.compose.ui.text.AnnotatedString("ebooks")))
            await("Project Gutenberg")
            click("Books")
            await("${books.size} editions loaded")
            await("Project Gutenberg")
            click("Clear category")
            await("${english.size} editions loaded")
        }
    }

    @Test fun broadCategoryCanBeNarrowedToOnePublisherAndCleared() {
        val items = listOf("gutenberg", "ted", "wikibooks", "books", "wikisource").mapIndexed { i, source ->
            Listing("Edition $i", "https://example.org/zim/$source/book$i.zim", 120, "", language = "eng")
        }
        withOfflineCatalog(CatalogCopy(items, "Today")) {
            await("5 editions loaded")
            click("Categories")
            click("Books & literature")
            await("4 editions loaded")
            click("Books & literature")
            click("Books")
            await("1 edition loaded")
            click("Clear category")
            await("5 editions loaded")
        }
    }

    @Test fun offlineSourcePickerAppliesAndClears() {
        val saved = CatalogCopy(List(6000) { i ->
            val source = if (i % 3 == 0) "ted" else "devdocs"
            Listing("Book $i", "https://example.org/zim/$source/book$i.zim", 120, "", language = "eng")
        }, "Today")
        withOfflineCatalog(saved) {
            await("6000 editions loaded")
            click("Categories")
            await("2000")
            await("TED")
            click("Talks")
            await("2000 editions loaded")
            click("TED")
            await("Browse categories")
            val field = generateSequence(await("Category or source")) { it.parent }
                .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
            assertTrue(field.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                androidx.compose.ui.text.AnnotatedString("Dev Docs")))
            click("DevDocs")
            await("4000 editions loaded")
            click("DevDocs")
            click("All sources")
            await("6000 editions loaded")
        }
    }

    @Test fun recoverWithAnotherSourcePreservesLanguageAndImageFilter() {
        val items = listOf("ted", "devdocs", "devdocs", "devdocs", "devdocs").mapIndexed { i, source ->
            Listing("Lecture $i", "https://example.org/zim/$source/$i.zim", 120, "",
                language = if (i == 4) "fra" else "eng", pictures = i > 1)
        }
        withOfflineCatalog(CatalogCopy(items, "Today")) {
            await("4 editions loaded")
            click("Categories")
            click("Talks")
            await("1 edition loaded")
            click("With images")
            await("Keep filters and switch source")
            click("DevDocs · 2")
            await("2 of 3 editions match")
            await("Remove to show 3")
            await("Clear category")
        }
    }

    @Test fun emptyCategoryOffersOnlyLanguagesMatchingTheCurrentFilters() {
        val items = listOf("eng", "gle", "gle", "fra", "gle").mapIndexed { index, language ->
            val source = if (index == 4) "devdocs" else "ted"
            Listing("Talk $index", "https://example.org/zim/$source/$index.zim", 120, "",
                language = language, pictures = language == "gle")
        }
        withOfflineCatalog(CatalogCopy(items, "Today")) {
            await("1 edition loaded")
            click("Categories")
            click("Talks")
            await("Clear category")
            click("With images")
            await("Keep filters and switch language")
            click("Gaeilge · 2")
            await("2 of 2 editions match")
            await("Clear category")
            await("Clear filters")
            click("Clear category")
            await("3 of 3 editions match")
        }
    }

    @Test fun switchingCatalogLanguageKeepsTheOfflineCategory() {
        val items = listOf("ted" to "eng", "ted" to "gle", "devdocs" to "gle").map { (source, lang) ->
            Listing("$source $lang", "https://example.org/zim/$source/$lang.zim", 120, "", language = lang)
        }
        withOfflineCatalog(CatalogCopy(items, "Today")) {
            await("1 edition loaded")
            click("Categories")
            click("Talks")
            await("Clear category")
            click("English")
            val field = generateSequence(await("Find language")) { it.parent }
                .first { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
            assertTrue(field.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!(
                androidx.compose.ui.text.AnnotatedString("ga")))
            await("Irish · gle")
            await("Matching saved editions")
            await("1")
            click("Gaeilge")
            await("ted gle")
            await("Clear category")
            click("Clear category")
            await("2 editions loaded")
        }
    }

    @Test fun absentStartCategoryFallsBackUntilTheCatalogRestoresIt() {
        val prefs = mutableMapOf("explore-offline-start" to "@books")
        val items = List(500) { i ->
            Listing("Talk $i", "https://example.org/zim/ted/$i.zim", 100, "", language = "eng")
        }
        val withoutBooks = CatalogCopy(items, "Yesterday")
        withOfflineCatalog(withoutBooks, prefs) {
            await("Books & literature is missing from this catalog. Showing all sources.")
            await("500 editions loaded")
            await("All sources")
        }
        val book = Listing("Novel", "https://example.org/zim/wikisource/novel.zim", 100, "", language = "fra")
        withOfflineCatalog(CatalogCopy(items + book, "Today"), prefs) {
            await("Clear category")
            click("Français · 1")
            await("1 edition loaded")
            await("Clear category")
        }
        withOfflineCatalog(withoutBooks, prefs) {
            await("500 editions loaded")
            click("Reset start category")
            await("500 editions loaded")
            await("All sources")
        }
        assertEquals("", prefs["explore-offline-start"])
    }

    @Test fun startCategorySurvivesReopeningAndCanBeReset() {
        val prefs = mutableMapOf("explore-online-start" to "wikivoyage")
        val saved = CatalogCopy(listOf("ted", "gutenberg", "wikibooks").map { source ->
            Listing(source, "https://example.org/zim/$source/item.zim", 100, "", language = "eng")
        }, "Today")
        withOfflineCatalog(saved, prefs) {
            await("3 editions loaded")
            click("Categories")
            click("Books & literature")
            await("2 editions loaded")
            click("Start here")
            await("Reset start category")
        }
        withOfflineCatalog(saved, prefs) {
            await("2 editions loaded")
            click("Reset start category")
            await("Start here")
            await("2 editions loaded")
        }
        withOfflineCatalog(saved, prefs) { await("3 editions loaded") }
        assertEquals("wikivoyage", prefs["explore-online-start"])
    }

    private fun withOfflineCatalog(saved: CatalogCopy, prefs: MutableMap<String, String> = mutableMapOf(),
        test: ReaderControls.() -> Unit) {
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override val updates: UpdateChecks? = null
            override val offlineCatalog = object : OfflineCatalog {
                override suspend fun readCatalog() = saved
                override suspend fun refreshCatalog(progress: (Float) -> Unit) = error("Unexpected refresh")
                override suspend fun deleteCatalog() = error("Unexpected delete")
            }
            override fun read(key: String) = if (key == "offline-catalog") "yes" else prefs[key]
            override suspend fun savePreference(key: String, value: String) { prefs[key] = value }
            override fun write(key: String, value: String) = Unit
            override suspend fun catalog(query: String, language: String, start: Int) = error("Unexpected network")
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 980, density = Density(1f),
            coroutineContext = dispatcher) {
            Folio(platform, initial = Destination(tab = 1))
        }
        try {
            ReaderControls(scene, dispatcher::drain).test()
        } finally { scene.close() }
    }

    @Test fun rapidLargeCatalogFiltersShowOnlyLatestResults() = largeCatalog(false)

    @Test fun recoverWithTwoFilterChanges() = largeCatalog(true)

    @Test fun repeatedColdCatalogLoads() {
        repeat(60) { largeCatalog(it % 2 == 0) }
    }

    private fun largeCatalog(noMedia: Boolean) {
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override val offlineCatalog: OfflineCatalog? = null
            override val updates: UpdateChecks? = null
            override fun read(key: String): String? = null
            override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
            override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
            override suspend fun catalog(query: String, language: String, start: Int) = List(6000) {
                Listing("Article $it", "url$it", 123, "", pictures = !noMedia && it % 2 == 0, indexed = !noMedia && it % 3 == 0)
            }
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 980, density = Density(1f),
            coroutineContext = dispatcher) {
            Folio(platform, initial = Destination(tab = 1))
        }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                await("6000 editions loaded")
                click("With images")
                click("Full-text index")
                if (noMedia) {
                    click("Images optional + Index optional · 6000")
                    await("6000 editions loaded")
                    return@with
                }
                click("With images")
                await("2000 of 6000 editions match")
                click("Clear filters")
                await("6000 editions loaded")
            }
        } finally { scene.close() }
    }

    @Test fun searchPastEmptyFilteredPages() = interruptedScan(false)

    @Test fun switchingFiltersAfterFailureKeepsLoadedPages() = interruptedScan(true)

    @Test fun stopDuringNetworkReadDoesNotReplaceResultsWithAnError() =
        interruptedScan(changeFilter = false, stop = true)

    private fun interruptedScan(changeFilter: Boolean, stop: Boolean = false) {
        val offsets = mutableListOf<Int>()
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override val offlineCatalog: OfflineCatalog? = null
            override val updates: UpdateChecks? = null
            override fun read(key: String): String? = null
            override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
            override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
            override suspend fun catalog(query: String, language: String, start: Int): List<Listing> {
                offsets.add(start)
                if (start == 60 && offsets.size == 3) {
                    if (stop) {
                        try {
                            kotlinx.coroutines.awaitCancellation()
                        } finally {
                            throw java.io.IOException("Socket closed")
                        }
                    }
                    error("Disconnected")
                }
                if (start <= 60) {
                    val base = if (start == 60) 0 else start
                    val xml = buildString {
                        append("<feed><entry><title>Unsupported</title></entry>")
                        repeat(29) {
                            append("""<entry><title>Book ${base + it}</title><link type="application/x-zim" href="https://example.org/${base + it}.zim"/></entry>""")
                        }
                        append("</feed>")
                    }
                    return parseCatalog(xml.byteInputStream())
                }
                return List(if (start == 90) 4 else 30) {
                    Listing("Book ${start + it}", "url${start + it}", 123, "", pictures = start >= 60)
                }
            }
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 980, density = Density(1f),
            coroutineContext = dispatcher) {
            Folio(platform, initial = Destination(tab = 1))
        }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                await("29 editions loaded")
                // Move onto the control before clicking, as a desktop mouse does.
                val center = await("With images").boundsInRoot.center
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, center)
                scene.render().close()
                click("With images")
                await("No matches in loaded editions")
                click("Find more matches · Up to 10 pages")
                await("0 of 58 editions match")
                if (stop) {
                    click("Stop search")
                    await("Find more matches · Up to 10 pages")
                } else await("Couldn’t load more results.")
                if (changeFilter) {
                    click("With images")
                    await("58 editions loaded")
                    click("With images")
                    await("No matches in loaded editions")
                    click("Find more matches · Up to 10 pages")
                } else click(if (stop) "Find more matches · Up to 10 pages" else "Retry")
                await("4 of 62 editions match")
                click("With images")
                await("62 editions loaded")
                assertEquals(listOf(0, 30, 60, 60, 90), offsets)
            }
        } finally { scene.close() }
    }

    @Test fun combineAndRecover() {
        val active = Transfer("job", "Atlas", "Queued", total = 70_000_000)
        val jobs = MutableStateFlow(listOf(active))
        val queue = object : Transfers {
            override val tasks = jobs
            override fun available() = 120_000_000L
            override fun pause(id: String) {
                assertEquals("ticket", id)
                jobs.value = jobs.value.map { if (it.id == id) it.copy(paused = true, status = "Paused") else it }
            }
            override fun resume(id: String) {
                assertEquals("ticket", id)
                jobs.value = jobs.value.map { if (it.id == id) it.copy(paused = false, status = "Queued") else it }
            }
            override fun cancel(id: String) = error("Unexpected cancel")
            override suspend fun enqueue(item: Listing, unmetered: Boolean) = error("Unexpected download")
        }
        val item = Listing("Stars", "one", 20_000_000, "Astronomy", pictures = true, indexed = true)
        val platform = object : Platform by Desktop {
            override val transfers = queue
            override val archives = MutableStateFlow(emptyList<Book>())
            override val offlineCatalog: OfflineCatalog? = null
            override val updates: UpdateChecks? = null
            override fun read(key: String): String? = null
            override fun write(key: String, value: String) = Unit
            override suspend fun browseSnapshot(topic: String, language: String) = emptyList<Listing>()
            override suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) = Unit
            override suspend fun catalog(query: String, language: String, start: Int) = listOf(
                item, item.copy(url = "two", bytes = 60_000_000),
                item.copy(url = "three", indexed = null), item.copy(url = "four", pictures = false),
            )
        }
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 390, height = 980, density = Density(1f),
            coroutineContext = dispatcher) {
            Folio(platform, initial = Destination(tab = 1))
        }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                await("4 editions loaded")
                fun settle() {
                    repeat(28) {
                        scene.render(System.nanoTime()).close()
                        Thread.sleep(16)
                    }
                }
                settle()
                click("Under 1 GB")
                await("4 of 4 editions match")
                click("With images")
                await("3 of 4 editions match")
                click("Full-text index")
                await("2 of 4 editions match")
                click("Fits storage")
                await("1 of 4 editions match")
                jobs.value = listOf(active.copy(paused = true))
                await("2 of 4 editions match")
                jobs.value = listOf(active.copy(total = 110_000_000))
                click("Ignore storage limit · 2")
                await("2 of 4 editions match")
                click("Clear filters")
                await("4 editions loaded")
                click("Stars")
                await("Choose an edition")
                await("40.0 MB larger · Needs 66.1 MB more space")
                settle()
                click("60.0 MB")
                await("40.0 MB smaller · Needs 26.1 MB more space")
                await("Free 66.1 MB to keep a 16 MB reserve.")
                val ticket = Transfer("ticket", "Stars", "Paused", paused = true, retained = 15_000_000,
                    total = 60_000_000, catalogUrl = "two")
                jobs.value = listOf(active, ticket)
                await("15.0 MB saved · 60.0 MB total")
                click("Resume")
                click("Pause")
                await("Resume")
                assertEquals(listOf(active, ticket), jobs.value)
                jobs.value = listOf(active)
                await("Download")
                click("Close details")
            }
        } finally {
            scene.close()
        }
    }
}
