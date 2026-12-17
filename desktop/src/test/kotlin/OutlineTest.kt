@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import folio.*
import java.io.File
import kotlin.test.*

class OutlineTest {
    @Test fun researchBriefOpensCitedTextAndReturnsToSelection() {
        val first = Page("a", "one", "Glaciers", matchText = "Ice sea changes rapidly every summer.")
        val second = Page("b", "two", "Ocean", matchText = "Sea ice cools the surrounding water.")
        var opened: Page? = null
        val scene = ImageComposeScene(width = 390, height = 880, density = Density(1f)) {
            MaterialTheme {
                ComparePassages(listOf(first, second), "ice sea", mapOf("a" to "Atlas", "b" to "Climate"),
                    {}, { opened = it })
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Select Glaciers")
                click("Select Ocean")
                click("Create research brief")
                await("[1] Atlas")
                await("[2] Climate")
                click("Open source")
                assertEquals(first.matchText, opened?.findPassage)
                click("Back to comparison")
                await("Selected (2)")
            }
        } finally { scene.close() }
    }

    @Test fun comparePassagesAcrossWindowSizes() {
        for (width in listOf(360, 1080)) {
            val first = Page("a", "one", "Glaciers", matchText = "sea and ice")
            val second = Page("b", "two", "Ocean", matchText = "polar ice at sea")
            var opened: Page? = null
            var closed = false
            val scene = ImageComposeScene(width = width, height = 780, density = Density(1f)) {
                MaterialTheme {
                    ComparePassages(listOf(first, second), "ice sea", mapOf("a" to "Atlas", "b" to "Climate"),
                        { closed = true }, { opened = it }, save = { assertEquals(listOf(second), it); it.size })
                }
            }
            try {
                with(ReaderControls(scene)) {
                    click("Select Ocean")
                    click("Selected (1)")
                    await("Remove Ocean from comparison")
                    click("Save selected to notebook")
                    await("Saved one passage to your notebook")
                    click("Open source")
                    assertEquals(second.openSearchResult("ice sea"), opened)
                    click("Remove Ocean from comparison")
                    await("Select Glaciers")
                    click("Close comparison")
                    assertTrue(closed)
                }
            } finally { scene.close() }
        }
    }

    @Test fun overviewIncludesFinalSectionsAndCompactScripts() = kotlinx.coroutines.runBlocking {
        fun block(tag: String, text: String) = ArticleBlock(tag, listOf(ArticleSpan(text)))
        val body = buildList {
            add(block("h2", "Early history"))
            repeat(5000) { add(block("p", "Chapter $it " + "An account of the early movement. ".repeat(14))) }
            add(block("h2", "海洋"))
            add(block("p", "海洋吸收了大量的熱能，改變了全球氣候和海洋生態系統。"))
        }
        val overview = keyPassages(body)
        assertEquals(5, overview.size)
        assertEquals(body.lastIndex, overview.last().index)
        assertEquals("海洋", overview.last().section)
        assertEquals(body.last().text, overview.last().text)
        assertTrue("海洋" in passageTerms(body.last().text))
        assertTrue("気候" in passageTerms("日本の気候と海流"))
        assertTrue(passageTerms(body.last().text.repeat(20)).size <= 64)
    }

    @Test fun nearbyWordsInUnspacedText() = kotlinx.coroutines.runBlocking {
        suspend fun find(text: String, query: String) = matchingPassages(
            listOf(ArticleBlock("p", listOf(ArticleSpan(text)))), query, nearby = true
        ).rows
        for ((text, query, expected) in listOf(
            Triple("全球氣候影響海洋生態。", "海洋 氣候", "氣候影響海洋"),
            Triple("世界の気候と海流です", "海流 気候", "気候と海流"),
            Triple("海洋CO2濃度上昇", "co2 海洋", "海洋CO2"),
            Triple("研究海洋生態學", "海洋生態 洋生", "海洋生態"),
            Triple("文字𠀀研究", "𠀀 研究", "𠀀研究"),
        )) {
            val passage = find(text, query).single()
            assertEquals(expected, passage.match)
            val labels = mutableListOf<String>()
            PassageMatcher(passage.highlights).scan(passage.text) { _, a, b ->
                labels.add(passage.text.substring(a, b).lowercase())
            }
            assertEquals(passage.highlights, labels.toSet())
        }
        assertTrue(find("海洋CO20濃度", "海洋 CO2").isEmpty())
        assertTrue(find("海洋ecosystem", "海洋 system").isEmpty())
    }

    @Test fun nearbyTermsPreserveOriginalPassage() = kotlinx.coroutines.runBlocking {
        fun paragraph(s: String) = ArticleBlock("p", listOf(ArticleSpan(s)))
        val body = listOf(
            paragraph("Oceans warming"),
            paragraph("Ocean " + "x".repeat(110) + " warming"),
            paragraph("Ocean conditions, including warming. Later, WARMING of the ocean."),
            paragraph("warming"),
            paragraph("ocean"),
        )
        assertTrue(matchingPassages(body, "ocean warming").rows.isEmpty())
        val hit = matchingPassages(body, "ocean warming", nearby = true).rows.single()
        assertEquals(2, hit.index)
        assertEquals("WARMING of the ocean", hit.match)
        assertTrue(hit.match in hit.contextPhrase)
        assertEquals(setOf("ocean", "warming"), hit.highlights)
        assertTrue(matchingPassages(body, "!!!", nearby = true).rows.isEmpty())
    }

    @Test fun passagesRetainTheirSource() = kotlinx.coroutines.runBlocking<Unit> {
        val file = File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        LocalZim(file).use { archive ->
            val path = archive.search("Climate change").first().path
            val body = readingBlocks(path, archive.resource(path).second)
            val passages = keyPassages(body)
            assertEquals(5, passages.size)
            assertEquals(passages, passages.sortedBy { it.index })
            for (passage in passages) {
                assertContains(body[passage.index].text.replace(Regex("\\s+"), " "), passage.text.removeSuffix("…"))
                assertTrue(passage.phrase.length in 40..64)
            }
            assertTrue(passages.map { it.section }.distinct().size >= 2)
        }
    }

    @Test fun openKeyPassage() = openPassage(false)
    @Test fun openMatchingPassage() = openPassage(true)

    private fun openPassage(search: Boolean) = kotlinx.coroutines.runBlocking<Unit> {
        val file = File("../build/nopic15.zim")
        org.junit.Assume.assumeTrue(file.isFile)
        val body = LocalZim(file).use { archive ->
            val path = archive.search("Climate change").first().path
            readingBlocks(path, archive.resource(path).second)
        }
        val selected = keyPassages(body).first()
        val matching = matchingPassages(body, "carbon dioxide").rows.first()
        val state = LazyListState()
        val scene = ImageComposeScene(width = 760, height = 760, density = Density(1f)) {
            MaterialTheme {
                Surface {
                    Column {
                        DesktopOutline(body, state, "", {}) {}
                        LazyColumn(state = state) {
                            items(body) { Text(it.text, Modifier.padding(16.dp)) }
                        }
                    }
                }
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Contents")
                click("Key passages")
                if (!search) {
                    await(selected.text)
                    repeat(25) {
                        Thread.sleep(16)
                        scene.render(System.nanoTime()).close()
                    }
                    scene.render(System.nanoTime()).use {
                        File("build/key-passages.png").writeBytes(it.encodeToData()!!.bytes)
                    }
                    click(selected.text)
                    repeat(10) { scene.render().close() }
                    assertEquals(selected.index, state.firstVisibleItemIndex)
                    repeat(25) {
                        Thread.sleep(16)
                        scene.render(System.nanoTime()).close()
                    }
                    click("Contents")
                    await("Key passages")
                    return@runBlocking
                }
                click("Find passages")
                fun enter(term: String) {
                    val set = await("input").config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!
                    assertTrue(set(androidx.compose.ui.text.AnnotatedString(term)))
                }
                enter("z".repeat(110))
                await("Use a phrase of up to 100 characters.")
                enter("nonexistentphrase")
                await("No matching paragraphs. Try a shorter phrase.")
                enter("dioxide carbon")
                click("Nearby words")
                await(matching.text)
                click("Nearby words")
                enter("carbon dioxide")
                await(matching.text)
                repeat(25) {
                    Thread.sleep(16)
                    scene.render(System.nanoTime()).close()
                }
                scene.render(System.nanoTime()).use {
                    File("build/matching-passages.png").writeBytes(it.encodeToData()!!.bytes)
                }
                click(matching.text)
                repeat(10) { scene.render().close() }
                assertEquals(matching.index, state.firstVisibleItemIndex)
            }
        } finally {
            scene.close()
        }
    }

    @Test fun shortAndMultilingualPassageAnchors() {
        assertEquals("Red sea ice", Passage(1, "", "Red sea ice", "sea").contextPhrase)
        val phrase = "流れ"
        val text = "海🌊".repeat(25) + phrase + "海🌊".repeat(25)
        val context = Passage(1, "", "…$text…", phrase).contextPhrase
        assertContains(text, context)
        assertContains(context, phrase)
        assertEquals(context, context.encodeToByteArray().decodeToString())
    }

    @Test fun findPassageBeyondOpeningAndKeepSource() = kotlinx.coroutines.runBlocking<Unit> {
        val text = "🌌 distant ".repeat(300) + "Ocean   currents" + " 🌌 distant".repeat(50)
        val body = listOf(
            ArticleBlock("h2", listOf(ArticleSpan("Water"))),
            ArticleBlock("pre", listOf(ArticleSpan(text))),
            ArticleBlock("p", listOf(ArticleSpan(text))),
        )
        val hit = matchingPassages(body, "ocean currents").rows.single()
        assertEquals(2, hit.index)
        assertEquals("Water", hit.section)
        assertEquals("Ocean currents", hit.phrase)
        assertContains(hit.text, hit.phrase)
        assertEquals(hit.text, hit.text.encodeToByteArray().decodeToString())
        assertTrue(hit.text.startsWith("…") && hit.text.endsWith("…"))
        val many = matchingPassages(List(60) { body.last() }, "Ocean")
        assertTrue(many.limited)
        assertEquals(50, many.rows.size)
        assertTrue(matchingPassages(body, "forest").rows.isEmpty())
    }

    @Test fun duplicateAndNonProseBlocksAreExcluded()  = kotlinx.coroutines.runBlocking<Unit> {
        val paragraph = "The northern forest stretches from the coast to the high mountains."
        val html = "<nav>$paragraph</nav><h2>Forest</h2><p>$paragraph</p><p>$paragraph</p><pre>$paragraph</pre>"
        val passages = keyPassages(readingBlocks("A", html.encodeToByteArray()))
        assertEquals(paragraph, passages.single().text)
        assertEquals("Forest", passages.single().section)
    }

    private val blocks =
        readingBlocks(
            "Index",
            """<h1>Climate</h1><p>Ice at sea</p><h2>Ice sheets</h2><p>Sea ice</p><h4>Flow</h4><h6>Ice cores</h6>"""
                .encodeToByteArray(),
        )

    @Test fun savedQuoteChooserAndRevisedSource() {
        val book = Book("fixture", "Frozen seas", "")
        val page = Page(book.id, "climate", "Arctic")
        val missing = "Old wording that no longer exists in this revised edition of the article"
        val note = page.copy(title = "Private #fieldwork\n\n“$missing”\n\n“…Ice at sea…”")
        val prefs = mutableMapOf("saved" to listOf(page).encode(), "notes" to listOf(note).encode())
        val platform = object : Platform by Desktop {
            override fun read(key: String) = prefs[key]
            override fun write(key: String, value: String) { prefs[key] = value }
            override val archives = kotlinx.coroutines.flow.MutableStateFlow(listOf(book))
            @androidx.compose.runtime.Composable
            override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
                val state = rememberLazyListState()
                Column {
                    DesktopOutline(blocks, state, page.findPassage, {}, page.findPassage) {}
                    LazyColumn(state = state) { items(blocks) { Text(it.text) } }
                }
            }
        }
        val narrow = ImageComposeScene(width = 320, height = 960, density = Density(1f, 1.6f)) {
            Folio(platform, initial = Destination(tab = 2))
        }
        try {
            with(ReaderControls(narrow)) {
                val count = await("1 saved page").boundsInRoot
                assertTrue(count.width > 100f && count.height < 50f, "Saved count squeezed to $count")
                val quotes = await("Quotes").boundsInRoot
                val export = await("Export").boundsInRoot
                assertTrue(quotes.top >= count.bottom && quotes.right <= export.left)
                click("Quotes")
                await("Saved quotes")
                click("Close")
            }
        } finally {
            narrow.close()
        }
        val scene = ImageComposeScene(width = 370, height = 760, density = Density(1f)) {
            Folio(platform, initial = Destination(tab = 2))
        }
        try {
            with(ReaderControls(scene)) {
                await("Find a quote · 2")
                click("Quotes")
                await("Saved quotes")
                fun searchQuote(text: String) {
                    val fields = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                        .filter { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.SetText) }
                    assertTrue(fields.last().config[androidx.compose.ui.semantics.SemanticsActions.SetText]
                        .action!!(androidx.compose.ui.text.AnnotatedString(text)))
                }
                searchQuote("Private")
                await("No matching quotes")
                searchQuote("SEA ice")
                await("Ice at sea")
                click("Find in source")
                await("1 / 1")
                click("Clear highlights")
                click("Back")
                await("Find a quote · 2")
                // Allow the initial Saved layout to place the button before sending pointer events.
                scene.render().close()
                click("Find a quote · 2")
                click(missing)
                await("No matches")
                assertEquals(missing, await("input").config[
                    androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
                click("Find ending")
                assertEquals("this revised edition of the article",
                    await("input").config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
                click("Done")
                click("Back")
                click("Find a quote · 2")
                click("Ice at sea")
                await("1 / 1")
                assertEquals(listOf(note).encode(), prefs["notes"])
                assertEquals(listOf(page).encode(), prefs["history"])
            }
        } finally {
            scene.close()
        }
    }

    @Test fun nestedSectionSearch() {
        val headings = listOf(
            SectionHeading("Regions", 1),
            SectionHeading("Arctic", 2),
            SectionHeading("Sea ice", 4),
            SectionHeading("Antarctic", 2),
            SectionHeading("Sea ice", 4),
        )
        val parents = headings.sectionParents()
        assertEquals("Regions › Antarctic", parents.last())
        val query = SectionSearch("ICE antarctic sea")
        assertEquals(listOf(4), headings.indices.filter { query.matches(headings[it].title, parents[it]) })
        assertFalse(SectionSearch("Regions").matches("Sea ice", parents.last()))
        assertEquals(2, query.marked("Sea ice").spanStyles.size)
    }

    @Test fun jumpsToNestedHeading() {
        val body = blocks + List(50) { ArticleBlock("p", listOf(ArticleSpan("After $it"))) }
        val state = LazyListState()
        val scene = ImageComposeScene(width = 560, height = 720, density = Density(1f, 1.4f)) {
            MaterialTheme {
                Column {
                    DesktopOutline(body, state, "", {}) {}
                    LazyColumn(state = state) { items(body) { Text(it.text, Modifier.padding(16.dp)) } }
                }
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Contents")
                await("input").config[androidx.compose.ui.semantics.SemanticsActions.SetText]
                    .action!!(androidx.compose.ui.text.AnnotatedString("cores climate"))
                click("Climate › Ice sheets › Flow › Ice cores")
                repeat(10) { scene.render().close() }
                assertEquals(5, state.firstVisibleItemIndex)
            }
        } finally {
            scene.close()
        }
    }

    @Test fun formattedPhrasesKeepOriginalOffsets() {
        val html = "<p>🌍 Sea <a href='ice'> ice</a> and sea&nbsp;ice.</p><pre>SEA\n\tICE</pre>"
        val article = readingBlocks("A", html.encodeToByteArray())
        val phrase = DesktopPhrase("sea ice")
        assertEquals(listOf(0, 1), passageMatches(article, "sea ice", false))
        val raw = "🌍 Sea  ice and sea\u00a0ice."
        val marked = phrase.marked(raw)
        assertEquals(raw, marked.text)
        assertEquals(listOf("Sea  ice", "sea\u00a0ice"), marked.spanStyles.map { raw.substring(it.start, it.end) })
        val long = "a".repeat(500) + "🌍" + "x".repeat(31) + "Sea\tice"
        val preview = passagePreview(long, "sea ice")
        assertTrue(preview.startsWith("…🌍"))
        assertEquals(1, phrase.marked(preview).spanStyles.size)
    }

    @Test
    fun contentsAndPassages() {
        val headings = passageMatches(blocks, "", true)
        assertEquals(listOf(0, 2, 4, 5), headings)
        assertEquals(listOf(2, 5), passageMatches(blocks, "ice", true))
        assertEquals(listOf(1, 2, 3, 5), passageMatches(blocks, "ICE", false))
        assertEquals(emptyList(), passageMatches(blocks, "", false))
        assertEquals(1, headings.sectionAt(3))
        assertEquals(3, headings.sectionAt(5))
        assertEquals(-1, listOf(2, 3).sectionAt(1))
        val excerpt = passagePreview("a".repeat(90000) + "Ice" + "z".repeat(500), "ice")
        assertContains(excerpt, "Ice")
        assertTrue(excerpt.length <= 242)
    }

    @Test
    fun positionBelongsToTheArticle() {
        val page = Page("book", "A/Climate", "Climate")
        assertEquals(
            articlePositionKey(page),
            articlePositionKey(page.copy(title = "Read more", anchor = "ice")),
        )
        assertNotEquals(articlePositionKey(page), articlePositionKey(page.copy(book = "other")))
        assertEquals(15 to 0, restoreArticlePosition("15", 20))
        assertEquals(15 to 428, restoreArticlePosition("15:428", 20))
        assertEquals(0 to 0, restoreArticlePosition("20:10", 20))
        assertEquals(15 to 0, restoreArticlePosition("15:-4", 20))
    }

    @Test
    fun outlineLayout() {
        for (w in listOf(350, 760)) {
            val scene =
                ImageComposeScene(width = w, height = 240, density = Density(1f)) {
                    MaterialTheme {
                        Surface {
                            Column {
                                val state = rememberLazyListState()
                                DesktopOutline(blocks, state, "", {}) {
                                    TextButton({}) { Text("Browse") }
                                    TextButton({}) { Text("Interactive") }
                                }
                                LazyColumn(state = state) {
                                    items(blocks) { Text(it.text, Modifier.padding(12.dp)) }
                                }
                            }
                        }
                    }
                }
            try {
                scene.render().use {
                    File("build/outline-$w.png").writeBytes(it.encodeToData()!!.bytes)
                }
            } finally {
                scene.close()
            }
        }
    }
}
