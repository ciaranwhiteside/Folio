package folio

import kotlin.test.*

class CatalogTest {
    @Test fun opensTheQueuedEditionAndPrioritizesRecovery() {
        val mini = Listing("Atlas", "mini.zim", 100, "")
        val full = mini.copy(url = "full.zim")
        val choices = listOf(mini, full)
        val task = Transfer("full", "Atlas", "Waiting", catalogUrl = full.url)
        val other = task.copy(id = "mini", catalogUrl = mini.url)
        fun pick(vararg tasks: Transfer) = choices.preferredEdition(tasks.toList().editionStates())
        assertEquals(mini, pick(task.copy(catalogUrl = null)))
        assertEquals(full, pick(task))
        assertEquals(mini, pick(task, other))
        assertEquals(full, pick(other, task.copy(paused = true)))
        assertEquals(mini, pick(other, task.copy(removing = true)))
        assertEquals(full, pick(other.copy(paused = true), task.copy(paused = true, removing = true)))
        assertEquals(full, pick(task.copy(removing = true)))
    }

    @Test fun queuedEditionsOnlyNeedUnreservedBytes() {
        val item = Listing("Atlas", "atlas.zim", 100_000_000, "")
        val task = Transfer("ticket", "Atlas", "Downloading", retained = 60_000_000,
            total = item.bytes, catalogUrl = item.url)
        for (paused in listOf(false, true)) {
            fun filters(free: Long): EditionFilters {
                val budget = downloadSpace(free, listOf(task.copy(paused = paused)))
                return EditionFilters(available = budget.available, extraByUrl = budget.extraByUrl)
            }
            assertTrue(filters(56_000_001).matches(item))
            assertFalse(filters(56_000_000).matches(item))
            assertFalse(filters(56_000_001).matches(item.copy(url = "other.zim")))
        }
    }

    @Test fun smallerDownloadRetainsKnownFeaturesAndSkipsInstalledCopies() {
        val full = Listing("Stars", "full.zim", 200_000_000, "", pictures = true, indexed = true)
        val mini = full.copy(url = "mini.zim", bytes = 20_000_000, pictures = false, indexed = false)
        val text = full.copy(url = "text.zim", bytes = 40_000_000, pictures = false)
        val illustrated = full.copy(url = "photos.zim", bytes = 80_000_000)
        val all = listOf(full, mini, text, illustrated, full.copy(url = "unknown", bytes = 0))
        val installed = EditionIndex(listOf(Book("a", "Stars", "", editionFile = "photos.zim")))
        assertEquals(illustrated, full.fittingAlternative(all, 150_000_000, EditionIndex(emptyList())))
        assertEquals(text, full.fittingAlternative(all, 150_000_000, installed))
        assertEquals(mini, full.fittingAlternative(all, 56_000_000, installed))
        assertNull(full.fittingAlternative(all, 36_000_000, installed))
        assertEquals("66.1 MB", full.spaceNeeded(150_000_000))
        assertEquals("1 KB", mini.spaceNeeded(36_000_000))
        assertNull(mini.spaceNeeded(36_000_001))
        assertNull(full.copy(bytes = 0).spaceNeeded(0))
        assertEquals("120.0 MB smaller", illustrated.compareSize(full))
        assertEquals("120.0 MB larger", full.compareSize(illustrated))
    }

    @Test fun storageAndIndexRequireKnownMetadataAndRespectAllOtherFilters() {
        val item = Listing("Atlas", "one", 20_000_000, "", pictures = true, indexed = true)
        val filters = EditionFilters(true, true, true, 36_000_001)
        assertTrue(filters.matches(item))
        assertFalse(filters.matches(item.copy(bytes = 20_000_001)))
        assertFalse(filters.matches(item.copy(bytes = 0)))
        assertFalse(filters.matches(item.copy(indexed = null)))
        assertFalse(filters.matches(item.copy(indexed = false)))
        assertFalse(filters.matches(item.copy(pictures = false)))
        assertFalse(filters.copy(available = null).matches(item.copy(bytes = 1_000_000_000)))
        assertTrue(filters.copy(available = null).matches(item.copy(bytes = 50_000_000)))
    }

    @Test
    fun storageBudgetCountsOnlyOutstandingActiveBytes() {
        val active = Transfer("a", "Atlas", "Queued", total = 100_000_000, retained = 70_000_000)
        val paused = active.copy(id = "b", paused = true)
        val done = active.copy(id = "c", retained = 101_000_000)
        val unknown = active.copy(id = "d", total = 0)
        val space = downloadSpace(50_000_000, listOf(active, paused, done, unknown))
        assertEquals(20_000_000L, space.available)
        assertEquals(30_000_000L, space.paused)
        assertEquals(1, space.unknown)
        assertFalse(mini.fits(space.available))
        assertTrue(mini.fits(downloadSpace(50_000_001, listOf(active)).available))
        assertTrue(downloadSpace(50_000_000, listOf(active, paused.copy(paused = false))).overBudget)
        assertFalse(downloadSpace(50_000_000, listOf(paused)).overBudget)
    }

    @Test
    fun oversizedQueueCannotWrapBackToPositiveSpace() {
        val huge = Transfer("a", "Atlas", "Queued", total = Long.MAX_VALUE)
        val space = downloadSpace(Long.MAX_VALUE, listOf(huge, huge.copy(id = "b")))
        assertEquals(0L, space.available)
        assertTrue(space.overBudget)
    }

    @Test
    fun downloadedEditions() {
        fun item(file: String) = Listing("Same title", "https://mirror.invalid/$file.zim", 123, "")
        val index =
            EditionIndex(
                listOf(
                    Book("a", "Same title", "", editionFile = "wiki_en_mini_2025-12.zim"),
                    Book("b", "Same title", "", editionFile = "wiki_en_mini_2026-02.zim"),
                )
            )
        assertTrue(index.installed(item("wiki_en_mini_2025-12")))
        assertTrue(index.update(item("wiki_en_mini_2026-03")))
        assertFalse(index.update(item("wiki_en_mini_2026-01")))
        assertFalse(index.update(item("wiki_en_maxi_2026-03")))
        assertEquals(
            "Update available · You have 2026-02",
            index.status(item("wiki_en_mini_2026-02b")),
        )
        assertEquals(
            "You have a newer edition · 2026-02",
            index.status(item("wiki_en_mini_2026-01")),
        )
        assertNull(index.status(item("wiki_en_maxi_2026-04")))
        assertNull(index.status(item("wiki_fr_mini_2026-04")))
        assertNull(index.status(item("wiki_en_mini_2026-15")))
        assertNull(EditionIndex(emptyList()).status(item("wiki_en_mini_2025-12")))
    }

    @Test
    fun mapDownload() {
        val map =
            Listing(
                "Bhutan",
                "https://example.org/maps_en_bhutan_2026-06.zim",
                161253376,
                "Full map",
            )
        assertTrue(map.isMapDownload)
        assertFalse(map.copy(url = "https://example.org/ted_mul_maps.zim").isMapDownload)
        assertEquals("\"full map\"", catalogTerm("Maps"))
        assertEquals("road maps", catalogTerm("road maps"))
        assertTrue(map.features().contains("Place"))
    }

    @Test
    fun pickerSupportsEnglishNativeAndCode() {
        assertEquals(setOf("spa"), matchingLanguages(" Spanish ").keys)
        assertEquals(setOf("spa"), matchingLanguages("Español").keys)
        assertEquals(setOf("spa"), matchingLanguages("spa").keys)
        assertEquals(setOf("deu"), matchingLanguages("german").keys)
        assertEquals(setOf("deu"), matchingLanguages("DE").keys)
        assertEquals(setOf("spa"), matchingLanguages("espanol").keys)
        assertEquals(setOf("fra"), matchingLanguages("francais").keys)
        assertEquals(setOf("gle"), matchingLanguages("Gaeilge").keys)
        assertEquals(setOf("gle"), matchingLanguages("ga").keys)
        assertEquals(setOf("yid"), matchingLanguages("YID", setOf("yid")).keys)
        assertEquals(setOf(""), matchingLanguages("todos los idiomas", ui = Navigation.Spanish).keys)
        assertEquals(catalogLanguages, matchingLanguages(""))
    }

    @Test fun multilingualEntriesCountOncePerLanguage() {
        val item = Listing("Dictionary", "one", 10, "", language = " ENG, fra, eng , yid, !")
        assertEquals(mapOf("" to 1, "eng" to 1, "fra" to 1, "yid" to 1), listOf(item).languageCounts())
    }

    @Test fun languageCountsMatchFilteredCatalogAcrossSources() {
        val hit = Listing("Ocean", "https://example.org/zim/ted/a.zim", 100, "",
            language = "eng,gle", pictures = true)
        val rows = listOf(hit, hit,
            hit.copy(url = "https://example.org/zim/ted/b.zim", title = "Sun"),
            hit.copy(url = "https://example.org/zim/ted/c.zim", pictures = false),
            hit.copy(url = "https://example.org/zim/devdocs/d.zim", language = "gle"))
        val criteria = SourceCriteria("ocean", EditionFilters(images = true))
        assertEquals(mapOf("" to 1, "eng" to 1, "gle" to 1), rows.languageCounts("ted", criteria))
        assertEquals(mapOf("" to 2, "eng" to 1, "gle" to 2), rows.languageCounts("", criteria))
        assertEquals(mapOf("" to 0), rows.languageCounts("", criteria.copy(updates = EditionIndex(emptyList()))))
    }

    @Test
    fun subjectCollectionsDoNotCollapseIntoOneBook() {
        val history =
            Listing(
                "Project Gutenberg Library",
                "https://example.org/gutenberg_en_lcc-d_2026-11b.zim",
                100,
                "Project Gutenberg books: History",
            )
        val science =
            history.copy(
                url = "https://example.org/gutenberg_en_lcc-q_2026-11a.zim",
                description = "Project Gutenberg books: Science",
            )
        val books = editions(listOf(history, science), false)
        assertEquals(listOf("History", "Science"), books.map { it.first().subject() })
        val full = item.copy(url = "https://example.org/wiki_en_all_maxi_2026-11.zim")
        val excerpt = mini.copy(url = "https://example.org/wiki_en_all_mini_2026-11.zim")
        assertEquals(listOf(excerpt, full), editions(listOf(full, excerpt), false).single())
        assertEquals("3 languages", item.copy(language = "eng,spa,ara").languageLine())
    }

    @Test
    fun artworkUsesNamedSourcesOnly() {
        assertEquals("wikipedia", topicCover("Football by Wikipedia"))
        assertEquals("wiktionary", topicCover("Wiktionary (English)"))
        assertEquals("gutenberg", topicCover("Project Gutenberg"))
        assertEquals("ted", topicCover("TED Talks"))
        assertEquals("wikivoyage", topicCover("Wikivoyage"))
        assertNull(topicCover("United Kingdom"))
        assertEquals("library", coverFor("link-123", "Unidentified source"))
        assertEquals("sea", coverFor("sea", "Ocean Life"))
    }

    @Test
    fun catalogSortsWithoutSplittingEditions() {
        val missing = item.copy(title = "Alpha", url = "3", bytes = 0, date = "2026-02")
        val recent = mini.copy(title = "Zulu", url = "4", bytes = 100, date = "2026-03")
        val group = editions(listOf(missing, item, mini, recent), false)
        assertEquals(
            listOf(recent, mini, missing),
            group.ordered(CatalogOrder.Size).map { it.first() },
        )
        assertEquals(
            listOf(recent, missing, mini),
            group.ordered(CatalogOrder.Date).map { it.first() },
        )
        assertEquals(
            listOf(missing, mini, recent),
            group.ordered(CatalogOrder.Name).map { it.first() },
        )
        assertEquals(listOf(mini, item), group.ordered(CatalogOrder.Size)[1])
        assertEquals(group, group.ordered(CatalogOrder.Relevant))
    }

    private val item = Listing("Example", "one", 1_500_000_000, "", "maxi", "eng", "2026-01")
    private val mini = item.copy(url = "two", bytes = 4_000_000, flavour = "mini")

    @Test
    fun compareKnownFeaturesAndAllowStorageHeadroom() {
        assertFalse(mini.fits(20_000_000))
        assertTrue(mini.fits(20_000_001))
        assertFalse(mini.copy(bytes = 0).fits(Long.MAX_VALUE))
        assertEquals("", mini.features())
        assertEquals(
            "No images · Full-text index",
            mini.copy(pictures = false, indexed = true).features(),
        )
    }

    @Test
    fun matchesUseLiteralTextAndPreserveUnicode() {
        val value = highlight("Ice + ICE + 鳥", "ice")
        assertEquals(2, value.spanStyles.size)
        assertEquals(2, highlight(value.text, "+").spanStyles.size)
        assertEquals(0, highlight(value.text, "  ").spanStyles.size)
        assertEquals(value.text, highlight(value.text, "鳥").text)
    }

    @Test
    fun groupsEditionsByLanguageAndDate() {
        val rows =
            editions(
                listOf(
                    item,
                    mini,
                    item,
                    item.copy(url = "three", language = "spa"),
                    item.copy(url = "four", date = "2025-01"),
                ),
                false,
            )
        assertEquals(3, rows.size)
        assertEquals(listOf(mini, item), rows.first())
    }

    @Test
    fun combinedFiltersRequireBothPropertiesOnTheSameEdition() {
        val match = mini.copy(bytes = 999_999_999, pictures = true)
        val large = match.copy(url = "large", bytes = 1_000_000_000)
        val unknown = match.copy(url = "unknown", bytes = 0)
        val entries =
            listOf(
                match,
                large,
                unknown,
                match.copy(url = "missing", pictures = null),
                match.copy(url = "plain", pictures = false),
            )
        assertEquals(listOf(match), editions(entries, small = true, images = true).flatten())
        assertEquals(
            listOf(match, large, unknown),
            editions(entries, small = false, images = true).flatten(),
        )
    }

    @Test
    fun smallFilterRejectsUnknownAndLargeEditions() {
        assertEquals(
            listOf(listOf(mini)),
            editions(listOf(item, mini, mini.copy(url = "three", bytes = 0)), true),
        )
    }

    @Test
    fun noteTextRoundTripsSeparatelyFromGuideTitles() {
        val note = guides.first().pages.first().copy(body = "", title = "Line one\nLine two : 🌳")
        assertEquals(note, listOf(note).encode().decode(emptyList()).single())
    }
}
