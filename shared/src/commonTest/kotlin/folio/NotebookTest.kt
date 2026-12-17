package folio

import kotlin.test.*

class NotebookTest {
    @Test fun unknownGuidePathKeepsImportedSource() {
        val sky = guides.first { it.id == "sky" }
        val books = mapOf(sky.id to sky)
        val external = Page("sky", "sun", "Sun")
        val known = sky.pages.first()
        val previous = mapOf("sky" to "Sky")
        for (pages in listOf(listOf(external, known), listOf(known, external))) {
            val names = savedSources(pages, books, previous)
            assertEquals(previous, names)
            val rows = notebookEntries(pages, books, names, emptyMap(), false)
            assertEquals("Sky", rows.single { !it.available }.source)
            assertEquals(sky.title, rows.single { it.available }.source)
        }
    }

    @Test fun guideEscapesMarkupAndKeepsNotesPrivateByDefault() {
        val clip = Clip(Page("secret", "hidden", "<img src=x>"), "A & B", "#private\n“Sea 🌊”")
        val rows = listOf(clip, clip.copy(note = "<script>secret</script>"))
        val safe = buildString { rows.writeGuide(this, "</title><script>", false) }
        assertContains(safe, "&lt;img src=x&gt;")
        assertContains(safe, "A &amp; B")
        assertContains(safe, "Sea 🌊")
        assertContains(safe, "href=\"#p1\"")
        assertContains(safe, "id=\"p1\"")
        for (word in listOf("<script", "<img", "secret", "hidden", "#private")) assertFalse(word in safe)
        val full = buildString { rows.writeGuide(this, "", true) }
        assertContains(full, "#private")
        assertContains(full, "&lt;script&gt;secret&lt;/script&gt;")
    }

    @Test fun quoteExportPreservesOmissionsAndExcludesSurroundingNotes() {
        val page = Clip(Page("private", "/secret", "Sea"), "Atlas",
            "private #tag\r\n “ …🌊 & sky… ” \n“ …🌊 & sky… ”\n“one” private “two”\n“…”\n“<img>”")
        val other = Clip(Page("another", "hidden", "Hidden"), "Private", "draft “inline”")
        val rows = listOf(other, page)
        assertEquals(2, page.exportQuotes().count())
        assertEquals("# Folio quotes\n\n## Sea\n\n**Collection** · Atlas\n\n>  …🌊 \\& sky… \n\n> \\<img\\>\n",
            buildString { rows.writeQuotes(this) })
    }

    @Test fun retryPreservesOriginalUntilManualEdit() {
        val original = "  sea   ice "
        val choices = passageChoices(original.trim())
        assertEquals(listOf("sea", "ice"), choices.map { it.second })
        val retry = PassageRetry(original, "ice")
        assertEquals(original, retry.forInput("ice")?.original)
        assertNull(retry.forInput("ices"))
        assertEquals(1, passageChoices("x".repeat(100)).size)
    }

    @Test fun failedShortPhrasesOfferDistinctSourceWords() {
        assertEquals(listOf("Greenhouse", "gases"), passageKeywords("Greenhouse, gases GASes"))
        assertEquals(listOf("東京", "海"), passageKeywords("東京・海"))
        assertEquals(listOf("cafe\u0301", "sun"), passageKeywords("sun cafe\u0301"))
        assertEquals(listOf("solar", "wind", "on", "a"), passageKeywords("solar wind on a x"))
        assertTrue(passageKeywords("planet").isEmpty())
        assertTrue(passageKeywords(" .. ").isEmpty())
        assertTrue(passageKeywords("solar wind ".repeat(6)).isEmpty())
    }

    @Test fun shorterPassagesKeepUnicodeAndNeverExpandTheQuery() {
        assertNull(passageEnds("short query"))
        val text = "A" + "🌊".repeat(60) + "Z"
        val (head, tail) = requireNotNull(passageEnds(text))
        assertTrue(text.startsWith(head) && text.endsWith(tail))
        for (part in listOf(head, tail)) {
            assertEquals(part, part.encodeToByteArray().decodeToString())
            assertNull(passageEnds(part)?.takeIf { it.first == part })
        }
    }

    @Test fun quoteSearchRequiresAnAvailableReaderWithTextSupport() {
        val page = Page("link-doc-one", "2", "Page 2")
        val book = Book(page.book, "Atlas", "Linked · PDF")
        val linked = notebookEntries(listOf(page), mapOf(book.id to book), emptyMap(), emptyMap(), false).single()
        assertFalse(linked.canFindQuote(false))
        assertTrue(linked.canFindQuote(true))
        assertFalse(linked.copy(available = false).canFindQuote(true))
        val embedded = Clip(Page("zim", DocumentRoute.prefix("pdf", "study.pdf") + "2", "Page 2"), "Study", "")
        assertFalse(embedded.canFindQuote(false))
        assertTrue(embedded.canFindQuote(true))
        assertTrue(Clip(Page("zim", "Article", "Title"), "Book", "").canFindQuote(false))
    }

    @Test fun savedQuotesSeparatePrivateNotesFromSourceText() {
        val first = PassageNotes("My private note #night") {}.draft("…Dawn at sea…")!!
        val both = PassageNotes(first) {}.draft("A “blue” sky.")!!
        val note = "$both\r\n“Dawn at sea”\n“…”\n“unfinished\nprivate”\nSee “other” here"
        assertEquals(listOf("Dawn at sea", "A “blue” sky."), savedQuotes(note))
        val page = Page("volume", "chapter", "Title")
        assertEquals(listOf(page).encode(), listOf(page.copy(findPassage = "Dawn at sea")).encode())
    }

    @Test fun lateUndoProtectsNewNotesAndOpenDrafts() {
        val deleted = Page("one", "index", "Old title")
        val current = deleted.copy(title = "Current title")
        val other = Page("two", "index", "Another archive")
        val saved = listOf(other, current)
        assertEquals(current, undoNoteTarget(deleted, saved, listOf(other), null))
        assertNull(undoNoteTarget(deleted, saved, listOf(current.copy(title = "New note")), null))
        assertNull(undoNoteTarget(deleted, listOf(other), emptyList(), null))
        assertNull(undoNoteTarget(deleted, saved, emptyList(), other))
    }

    @Test fun filterLargeNotebookAndInterruptObsoleteQueries() {
        val entries = List(100_000) { i ->
            Clip(Page("book", "$i", "Page $i"), "Science",
                if (i % 100 == 0) "#ice #sea polar waves" else "", i % 300 != 0)
        }
        val notebook = PreparedNotebook(entries)
        assertEquals(listOf("", "notes", "missing", "#ice", "#sea"), notebook.filters)
        assertEquals("Notes · 1000", notebook.labels["notes"])
        assertSame(entries, notebook.results(NotebookQuery(""), ""))
        val hits = notebook.results(NotebookQuery("science #sea \"polar waves\""), "missing")
        assertEquals(334, hits.size)
        assertEquals("99900", hits.last().page.path)
        var checks = 0
        assertFailsWith<kotlin.coroutines.cancellation.CancellationException> {
            notebook.results(NotebookQuery("none"), "#ice") {
                if (++checks == 3) throw kotlin.coroutines.cancellation.CancellationException("obsolete")
            }
        }
        assertEquals(3, checks)
    }

    @Test fun citationLocatorsOnlyUseRecognizedPdfPages() {
        val pages = listOf(
            Page("link-doc-a", "23", "Page 23"),
            Page("doc-b", "7", "Page 7"),
            Page("zim", DocumentRoute.prefix("pdf", "private/b.pdf?token=secret") + "41", "Page 41"),
            Page("zim", "9", "Page 9"),
            Page("doc-c", "33", "Page 33"),
            Page("link-doc-a", "0", "Cover"),
            Page("link-doc-a", "12\nSP  - fake", "Invalid"),
            Page("doc-missing", "18", "Page 18"),
        )
        val books = listOf(Book("link-doc-a", "Atlas", "Linked · PDF"),
            Book("doc-b", "Birds", "PDF · 12 pages · 4 MB"), Book("doc-c", "Trees", "EPUB · 40 chapters"),
            Book("zim", "Fieldwork", "")).associateBy { it.id }
        val rows = notebookEntries(pages, books, emptyMap(), emptyMap(), false)
        val ris = buildString { rows.writeReferences(this) }
        val bib = buildString { rows.writeBibTeX(this) }
        val csl = buildString { rows.writeCsl(this) }
        val expected = listOf("23", "7", "41")
        assertEquals(expected, ris.lines().filter { it.startsWith("SP  - ") }.map { it.removePrefix("SP  - ") })
        assertEquals(expected, bib.lines().filter { it.startsWith("  pages = ") }.map { it.substringAfter('{').substringBefore('}') })
        assertEquals(expected, csl.lines().filter { "\"page\":" in it }.map { it.substringAfter("\"page\":\"").substringBefore('"') })
        for (format in listOf(ris, bib, csl)) {
            assertFalse("secret" in format || "private/" in format || "fake" in format)
        }
    }

    @Test fun cslEscapesTitlesAndSeparatesDuplicateCitations() {
        val clip = Clip(Page("private", "/secret", "海 \"🌊\"\n\\path"), "Atlas\u0000\uD800", "#secret")
        val rows = listOf(clip, clip)
        val csl = buildString { rows.writeCsl(this) }
        val ids = buildString { rows.writeBibTeX(this) }.lines().filter { it.startsWith("@misc") }
            .map { it.substringAfter('{').substringBefore(',') }
        assertEquals(2, ids.distinct().size)
        assertEquals(ids.joinToString(",\n", "[\n", "\n]\n") {
            """  {"id":"$it","type":"chapter","title":"海 \"🌊\" \\path","container-title":"Atlas �"}"""
        }, csl)
        assertEquals("[\n]\n", buildString { emptyList<Clip>().writeCsl(this) })
    }

    @Test fun citationExportsKeepNotesAndStorageIdentifiersPrivate() {
        val clip = Clip(Page("private", "/secret", "海 & 50%"), "A_B", "#confidential")
        val rows = listOf(clip, clip.copy(note = "private"))
        val bib = buildString { rows.writeBibTeX(this) }
        val ris = buildString { rows.writeReferences(this) }
        for (word in listOf("private", "secret", "confidential")) {
            assertFalse(word in bib || word in ris)
        }
        assertContains(bib, "title = {{海 \\& 50\\%}}")
        assertContains(bib, "howpublished = {A\\_B}")
        val keys = bib.lines().filter { it.startsWith("@misc") }
        assertEquals(2, keys.distinct().size)
        assertEquals(keys.first(), buildString { rows.takeLast(1).writeBibTeX(this) }.lines().first())
    }

    @Test fun bibtexNeutralizesCommandsAndFieldBreakouts() {
        val clip = Clip(Page("id", "path", "}\n@misc{\\input^~"), "", "")
        val bib = buildString { listOf(clip).writeBibTeX(this) }
        assertContains(bib, "\\textbraceright{} @misc\\textbraceleft{}\\textbackslash{}input\\textasciicircum{}\\textasciitilde{}")
        assertFalse("howpublished" in bib)
    }

    @Test fun passageDraftDoesNotTruncateOrRepeatQuotes() {
        val draft = PassageNotes("My note #sky") {}.draft("A bright comet.")
        assertEquals("My note #sky\n\n“A bright comet.”", draft)
        assertEquals(draft, PassageNotes(requireNotNull(draft)) {}.draft("A bright comet."))
        val full = PassageNotes("a".repeat(NOTE_LIMIT - 5)) {}
        assertEquals(NOTE_LIMIT, full.draft("x")?.length)
        assertNull(full.draft("xx"))
    }

    @Test fun distinguishPapersWithoutRewritingBookmarks() {
        val prefix = DocumentRoute.prefix("pdf", "private/folder/海_ice.PDF?token=secret")
        val ice = Page("science", prefix + "2", "Page 2")
        val snow = ice.copy(path = DocumentRoute.prefix("pdf", "other/Snow.pdf") + "2")
        val note = ice.copy(title = "Survey #winter")
        val notes = mapOf((ice.book to ice.path) to note)
        val saved = listOf(ice, snow)
        val titles = mapOf("science" to "Climate")
        val hit = personalMatches(saved, notes, titles.keys, null, "climate ice 2 #winter", titles).single()
        assertEquals(ice, hit.page)
        assertEquals("Page 2 · 海 ice", hit.displayTitle)
        val rows = notebookEntries(saved, emptyMap(), titles, notes, false)
        assertEquals(listOf(ice), rows.filter { it.matches("ice climate", "") }.map { it.page })
        assertEquals("Page 2 · Snow", rows.last().displayTitle)
        val ris = buildString { rows.writeReferences(this) }
        val md = buildString { rows.writeMarkdown(this) }
        for (export in listOf(ris, md)) {
            assertTrue("海 ice" in export && "Snow" in export)
            assertFalse("private" in export || "folder" in export || "secret" in export)
        }
        assertFalse("winter" in ris)
        assertTrue("winter" in md)
        assertEquals("folio-epub:YS5lcHVi:", DocumentRoute.prefix("epub", "a.epub"))
        assertNull(DocumentRoute.parse("folio-epub:_w:chapter"))
    }

    @Test
    fun referencesRespectFiltersAndKeepPrivateTextOut() {
        val page = Page("private-id", "file:///secret", "東京\r\nAU  - injected", "unpublished")
        val clips = listOf(
            Clip(page, "Atlas\u2028ER  -", "private #sky"),
            Clip(page.copy(title = "Skipped"), "Source", "#other"),
            Clip(page.copy(title = "Moon"), "Field notes", "#sky", available = false),
        )
        val result = buildString {
            clips.filter { it.matches("", "#sky") }.writeReferences(this)
        }
        assertEquals(
            "TY  - CHAP\r\nTI  - 東京  AU  - injected\r\nT2  - Atlas ER  -\r\nER  -\r\n\r\n" +
                "TY  - CHAP\r\nTI  - Moon\r\nT2  - Field notes\r\nER  -\r\n\r\n",
            result,
        )
    }

    @Test
    fun reconnectOnlyUnambiguousUnoccupiedPaths() {
        val uuid = "zim-" + "a".repeat(32)
        val page = Page(uuid, "A/sky", "Sky")
        val linked = Book("link-$uuid", "Sky", "")
        val copy = Book("hash", "Sky", "", archiveId = uuid)
        fun moves(vararg books: Book) = reconnectPages(listOf(page), books.associateBy { it.id })
        assertEquals(linked.id, moves(linked)[uuid to page.path])
        assertEquals(copy.id, moves(copy)[uuid to page.path])
        assertTrue(moves(linked, copy).isEmpty())
        assertTrue(moves(copy.copy(archiveId = "")).isEmpty())
        assertTrue(
            reconnectPages(listOf(page, page.copy(book = copy.id)), mapOf(copy.id to copy))
                .isEmpty()
        )
    }

    @Test
    fun disconnectedCollectionKeepsNotesAndMatchesOnlyItsOwnIdentity() {
        val page = Page("archive", "A/1", "Summer")
        val pages = listOf(page)
        val annotations = mapOf((page.book to page.path) to page.copy(title = "Dawn #birds"))
        val book = Book("archive", "Field notes", "")
        val sources = savedSources(pages, mapOf(book.id to book), emptyMap())
        val other = book.copy(id = "other")
        val offline = mapOf(other.id to other)
        val retained = savedSources(pages, offline, sources)
        assertEquals(sources, retained)
        val clips = notebookEntries(pages, offline, retained, annotations, false)
        assertTrue(clips.single().matches("field", "missing"))
        assertTrue(clips.single().matches("dawn", "#birds"))
        assertTrue(buildString { clips.writeMarkdown(this) }.contains("Field notes"))
        assertTrue(notebookEntries(pages, offline, retained, annotations, true).isEmpty())
        val restored =
            notebookEntries(pages, mapOf(book.id to book), retained, annotations, false).single()
        assertTrue(restored.available)
        assertFalse(restored.matches("", "missing"))
        assertEquals("Dawn #birds", restored.note)
        assertTrue(savedSources(emptyList(), offline, sources).isEmpty())
    }

    @Test
    fun markdownOnlyContainsSelectedTitlesCollectionsAndNotes() {
        val entries =
            listOf(
                Clip(
                    Page("id", "/private/file", "Birds\n## Spring", "article body"),
                    "Field guide",
                    "Dawn #鳥\r\n\r\n![image](https://example.org)\n<script>",
                ),
                Clip(Page("id", "2", "Another"), "Field guide", "Private #winter"),
            )
        val selected = entries.filter { it.matches("dawn", "#鳥") }
        val result = buildString { selected.writeMarkdown(this) }
        assertTrue(result.startsWith("# Folio notebook\n\n1 saved page\n\n## Birds \\#\\# Spring"))
        assertTrue(result.contains("**Collection** · Field guide"))
        assertTrue(result.contains("> Dawn \\#鳥  \n>   \n> \\!\\[image\\]"))
        assertTrue(result.contains("\\<script\\>"))
        for (secret in
            listOf("Private", "Another", "/private/file", "article body", "\r")) assertFalse(
            result.contains(secret)
        )
    }

    @Test
    fun bookmarksWithoutNotesRetainTheirOrder() {
        val clips = listOf("First", "Second").map { Clip(Page("book", it, it), "Guide", "") }
        val result = buildString { clips.writeMarkdown(this) }
        assertTrue(result.contains("2 saved pages"))
        assertTrue(result.indexOf("## First") in 0 until result.indexOf("## Second"))
        assertFalse(result.contains("> "))
    }

    @Test
    fun notesGroupAcrossLanguages() {
        assertEquals(
            setOf("#birds", "#été", "#鳥", "#star_map"),
            tagsIn("#Birds, #birds #Été\n#鳥 #Star_map. https://example.org/#anchor C# # --"),
        )
    }

    @Test
    fun filterCombinesWithSearch() {
        val clip = Clip(Page("sky", "1", "Meteors"), "Night Sky", "Watch before dawn #summer")
        assertTrue(clip.matches("SKY", "notes"))
        assertTrue(clip.matches("meteor", "#summer"))
        assertTrue(clip.matches("dawn", ""))
        assertFalse(clip.matches("dawn", "#sum"))
        assertFalse(clip.copy(note = "").matches("", "notes"))
        assertFalse(clip.matches("winter", "#summer"))
    }
}
