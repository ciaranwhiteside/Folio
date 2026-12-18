package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun <T : Any> catalogWork(size: Int, vararg keys: Any?, work: (() -> Unit) -> T): T? {
    if (size <= 120) return remember(*keys) { work {} }
    // Reset stale results immediately without hashing an entire catalog as a Compose key.
    val request = remember(*keys) { Any() }
    return key(request) {
        produceState<T?>(null) {
            value = withContext(Dispatchers.Default) { work { ensureActive() } }
        }.value
    }
}

private data class Topic(val label: String, val term: String)

private val topics =
    listOf(
        Topic("Wikipedia", "wikipedia"),
        Topic("Travel", "wikivoyage"),
        Topic("Maps", "maps"),
        Topic("Books", "gutenberg"),
        Topic("Talks", "ted"),
        Topic("Dictionaries", "wiktionary"),
        Topic("All categories", ""),
        Topic("Repair guides", "ifixit"),
        Topic("Developer docs", "devdocs"),
        Topic("Textbooks", "wikibooks"),
        Topic("Science simulations", "phet"),
    ) + categories.map { (key, group) -> Topic(group.title, key) }
private val palette
    @Composable get() = MaterialTheme.colorScheme

private const val downloadReserve = 16_000_000L

internal fun Listing.fits(free: Long, required: Long = bytes) =
    bytes > 0 && free > downloadReserve && required in 0 until (free - downloadReserve)

// Round the shortfall up so freeing the displayed amount also covers the strict reserve.
internal fun Listing.spaceNeeded(free: Long): String? {
    if (bytes <= 0 || fits(free)) return null
    val difference = bytes - free.coerceAtLeast(0)
    val missing = difference.coerceAtMost(Long.MAX_VALUE - downloadReserve) + downloadReserve
    return if (missing < 1_000_000) "${missing / 1000 + 1} KB"
        else "${(missing / 100_000 + 1) / 10.0} MB"
}

internal fun Listing.compareSize(selected: Listing): String? = when {
    bytes <= 0 || selected.bytes <= 0 -> null
    bytes == selected.bytes -> "Same size"
    bytes < selected.bytes -> (selected.bytes - bytes).sizeLabel() + " smaller"
    else -> (bytes - selected.bytes).sizeLabel() + " larger"
}

internal fun Listing.fittingAlternative(
    variants: List<Listing>,
    space: Long,
    installed: EditionIndex,
): Listing? {
    fun retained(candidate: Listing) =
        (if (pictures == true && candidate.pictures == true) 1 else 0) +
            (if (indexed == true && candidate.indexed == true) 1 else 0)
    return variants.asSequence()
        .filter { it.url != url && it.fits(space) && !installed.installed(it) }
        .minWithOrNull(compareByDescending<Listing> { retained(it) }.thenBy { it.bytes })
}

internal val Listing.isMapDownload
    get() = url.substringAfterLast('/').startsWith("maps_")

internal fun catalogTerm(term: String) = if (term.equals("maps", true)) "\"full map\"" else term

// OPDS keyword results can mention a different publisher in their description.
// Keep provider results without a directory when there is no source to verify.
internal fun Listing.inTopic(key: String): Boolean =
    key.isEmpty() || "/zim/" !in url || sourceKey() == key

internal fun Listing.features() =
    if (isMapDownload) "Offline map · Place search"
    else
        listOfNotNull(
                when (pictures) {
                    true -> "With images"
                    false -> "No images"
                    null -> null
                },
                when (indexed) {
                    true -> "Full-text index"
                    false -> "Title search"
                    null -> null
                },
            )
            .joinToString(" · ")

internal fun Listing.amount() = if (bytes > 0) bytes.sizeLabel() else "Size unknown"

internal fun Listing.byline() =
    listOf(if (isMapDownload) "Map" else "", languageLine(), date)
        .filter { it.isNotBlank() }
        .joinToString("  ·  ")

@Composable
internal fun Explore(platform: Platform, enabled: Boolean) {
    val ui = LocalCatalogLanguage.current
    if (!enabled) {
        Text(
            "Use + in Library to import a file. Catalog downloads are unavailable on this device.",
            Modifier.padding(20.dp),
        )
        return
    }
    val store = platform.offlineCatalog
    var offline by remember {
        mutableStateOf(store != null && platform.read("offline-catalog") == "yes")
    }
    var managing by remember { mutableStateOf(false) }
    var copy by remember { mutableStateOf<CatalogCopy?>(null) }
    var ready by remember { mutableStateOf(store == null) }
    var damaged by remember { mutableStateOf(false) }
    LaunchedEffect(store) {
        try {
            copy = store?.readCatalog()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            damaged = true
        }
        ready = true
    }
    if (managing && store != null) {
        CatalogManager(store, copy, ready, damaged, offline, { managing = false }) { saved, use ->
            platform.write("offline-catalog", if (use) "yes" else "no")
            copy = saved
            damaged = false
            offline = use
            managing = false
        }
    }
    var onlineText by rememberSaveable { mutableStateOf("") }
    var localText by rememberSaveable { mutableStateOf("") }
    val text = if (offline) localText else onlineText
    // Persist stable source IDs separately. A saved catalog can contain publishers
    // the online topic picker cannot request directly.
    var onlineStart by remember {
        mutableStateOf(platform.read("explore-online-start")?.takeIf { id -> topics.any { it.term == id } }
            ?: topics.first().term)
    }
    var offlineStart by remember { mutableStateOf(platform.read("explore-offline-start").orEmpty()) }
    var topicIndex by rememberSaveable { mutableIntStateOf(topics.indexOfFirst { it.term == onlineStart }) }
    val topic = topics[topicIndex]
    var defaults by remember { mutableStateOf(CatalogDefaults.read(platform.read("explore-defaults"))) }
    var order by rememberSaveable { mutableStateOf(defaults.order) }

    var lang by rememberSaveable { mutableStateOf(platform.read("catalog-language") ?: "eng") }
    var languages by remember { mutableStateOf(false) }
    fun selectLanguage(code: String) {
        lang = code
        platform.write("catalog-language", code)
        languages = false
    }
    var small by rememberSaveable { mutableStateOf(defaults.small) }
    var images by rememberSaveable { mutableStateOf(defaults.images) }
    var indexed by rememberSaveable { mutableStateOf(defaults.indexed) }
    var fits by rememberSaveable { mutableStateOf(defaults.fits) }
    val budget = platform.transfers?.let { rememberDownloadSpace(it, monitor = fits) }
    val checkingSpace = fits && budget == null && platform.transfers != null
    val filters = EditionFilters(small, images, indexed, if (fits) budget?.available ?: 0L else null,
        budget?.extraByUrl.orEmpty(), if (fits) null else budget?.available)
    var selected by remember { mutableStateOf<List<Listing>?>(null) }
    var category by rememberSaveable { mutableStateOf(offlineStart) }
    // Check the complete snapshot once per saved start, independent of language,
    // search and filters. A later refresh can bring the preferred source back.
    val preferred = offlineStart
    val snapshotItems = copy?.items
    val missingStart = if (offline && preferred.isNotEmpty() && snapshotItems != null) {
        catalogWork(snapshotItems.size, snapshotItems, preferred) { check ->
            for ((index, item) in snapshotItems.withIndex()) {
                if (index % 128 == 0) check()
                if (item.sourceKey().matchesSource(preferred)) return@catalogWork false
            }
            true
        } == true && category == preferred
    } else false
    val source = if (offline && !missingStart) category else ""
    val browse = text.isBlank()
    // Multi-source categories filter the unscoped catalog. Their IDs are never server queries.
    val grouped = browse && !offline && topic.term in categories
    val term = if (browse && !offline && !grouped) topic.term else text.trim()
    val showSources = !offline && (!browse || topic.term.isEmpty())
    // The initial Wikipedia shelf is a suggestion. Only an explicit pick scopes a search.
    var onlineSource by rememberSaveable { mutableStateOf(onlineStart.takeUnless { it == topics.first().term }.orEmpty()) }
    fun chooseTopic(index: Int) {
        topicIndex = index
        onlineSource = topics[index].term
    }
    fun chooseSource(key: String) {
        onlineSource = key
        if (key != topic.term) topicIndex = topics.indexOfFirst { it.term.isEmpty() }
    }
    val scopeSource = if (grouped) topic.term else if (showSources) onlineSource else ""
    val browseKey = if (browse && !offline) term else ""
    var pickingSource by remember(showSources) { mutableStateOf(false) }
    val state = rememberLazyListState()
    // Keep the category chooser and first result within reach on short phones.
    val viewport = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val shortPhone = with(androidx.compose.ui.platform.LocalDensity.current) {
        viewport.width in 1..420.dp.roundToPx() && viewport.height in 1..740.dp.roundToPx()
    }
    var expandedFilters by rememberSaveable { mutableStateOf(!shortPhone) }
    val filterScope = rememberCoroutineScope()
    val filterFocus = androidx.compose.ui.platform.LocalFocusManager.current
    fun showFilters(expanded: Boolean) {
        filterFocus.clearFocus()
        expandedFilters = expanded
        if (expanded) filterScope.launch { state.scrollToItem(0) }
    }
    var start by remember(term, lang, browse, offline) { mutableIntStateOf(0) }
    var next by remember(term, lang, browse, offline) { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var books by remember(term, lang, browse, offline) { mutableStateOf(emptyList<Listing>()) }
    var matches by remember(term, lang, offline, copy) { mutableStateOf<OfflineMatches?>(null) }
    var loading by remember(term, lang, browse, offline) { mutableStateOf(true) }
    var cached by remember(term, lang, browse, offline) { mutableStateOf(false) }
    var repeated by remember(term, lang, browse, offline) { mutableStateOf(false) }
    var more by remember(term, lang, browse, offline) { mutableStateOf(false) }
    var pageError by remember(term, lang, browse, offline) { mutableStateOf(false) }
    LaunchedEffect(term, browse, offline, lang, source, scopeSource) { state.scrollToItem(0) }
    LaunchedEffect(
        term,
        lang,
        browse,
        start,
        retry,
        offline,
        if (offline) copy else null,
        offline && ready,
    ) {
        pageError = false
        loading = true
        if (offline) {
            if (!ready) return@LaunchedEffect
            val saved = copy
            pageError = saved == null
            matches = withContext(Dispatchers.Default) {
                OfflineMatches(saved?.items.orEmpty(), term, lang) { ensureActive() }
            }
            loading = false
            return@LaunchedEffect
        }
        if (browse && start == 0 && books.isEmpty()) {
            books = platform.browseSnapshot(term, lang)
            cached = books.isNotEmpty()
        }
        if (!browse && start == 0) delay(360)
        try {
            val batch = platform.catalog(catalogTerm(term), lang, start)
            ensureActive()
            val old = if (start == 0) emptyList() else books
            books = if (old.size + batch.size <= 120) (old + batch).distinctBy { it.url }
            else withContext(Dispatchers.Default) {
                val seen = HashSet<String>(old.size + batch.size)
                buildList(old.size + batch.size) {
                    for (part in listOf(old, batch)) part.forEachIndexed { i, item ->
                        if (i % 256 == 0) ensureActive()
                        if (seen.add(item.url)) add(item)
                    }
                }
            }
            next = start + 30
            more = batch.hasNextCatalogPage
            repeated = more && batch.isNotEmpty() && books.size == old.size
            cached = false
            if (browse && start == 0) platform.storeSnapshot(term, lang, batch)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ensureActive()
            pageError = true
        }
        loading = false
    }
    val queue = platform.transfers
    val queued = if (queue == null) emptyMap() else {
        val tasks by queue.tasks.collectAsState()
        val urls by remember(queue) { derivedStateOf { tasks.editionStates() } }
        urls
    }
    val library by platform.archives.collectAsState()
    val installed = remember(library) { EditionIndex(library) }
    var checking by rememberSaveable { mutableStateOf(false) }
    val checker = platform.updates
    if (checking && checker != null)
        UpdatePanel(checker, installed, { checking = false }) { selected = listOf(it) }
    var updatesOnly by remember(term, browse, offline) { mutableStateOf(false) }
    val criteria = SourceCriteria(if (offline) term else "", filters, installed.takeIf { updatesOnly })
    val scanKeys = listOf(term, lang, browse, offline, small, images, indexed, fits, updatesOnly, scopeSource)
    var interrupted by remember(scanKeys) { mutableStateOf(false) }
    val error = pageError || interrupted
    var scanning by remember(scanKeys) { mutableStateOf(false) }
    var mode by remember(scanKeys) { mutableStateOf(ScanMode.More) }
    var scanProgress by remember(scanKeys) { mutableStateOf<CatalogProgress?>(null) }
    LaunchedEffect(scanKeys, scanning) {
        if (!scanning) return@LaunchedEffect
        val resume = if (interrupted) scanProgress else null
        interrupted = false
        scanProgress = resume
        try {
            scanCatalog(books, next, { it.inTopic(browseKey) && (scopeSource.isEmpty() || it.sourceKey().matchesSource(scopeSource)) &&
                filters.matches(it) && (!updatesOnly || installed.update(it)) },
                { platform.catalog(catalogTerm(term), lang, it) }, resume, mode) { progress ->
                books = progress.items
                next = progress.next
                more = progress.more
                repeated = progress.repeated
                scanProgress = progress
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ensureActive()
            interrupted = true
        } finally {
            if (isActive) scanning = false
        }
    }
    val loadedBooks = if (offline) matches?.get(source).orEmpty() else books
    val snapshot = if (scopeSource.isEmpty() && browseKey.isEmpty()) loadedBooks
    else catalogWork(loadedBooks.size, loadedBooks, scopeSource, browseKey) { check ->
        if (scopeSource.isNotEmpty()) loadedBooks.localCatalogSearch("", "", scopeSource, check)
        else loadedBooks.filterIndexed { index, item ->
            if (index % 128 == 0) check()
            item.inTopic(browseKey)
        }
    }
    val scoped = snapshot.orEmpty()
    val onlyUpdates = updatesOnly
    val sort = order
    // Publish the first selection with its index in a single result. Later filter
    // changes reuse the index without waiting for an intermediate composition.
    var cachedEntries by remember(scoped, installed) { mutableStateOf<CatalogEntries?>(null) }
    val previous = cachedEntries
    val result = catalogWork(scoped.size, scoped, installed, filters, sort, onlyUpdates) { check ->
        val index = previous ?: CatalogEntries(scoped, installed, check)
        index to index.select(filters, sort, onlyUpdates, check)
    }
    val entries = result?.first ?: previous
    if (previous == null && entries != null) SideEffect { cachedEntries = entries }
    val selection = result?.second
    val filtering = selection == null || snapshot == null
    val groups = selection?.groups.orEmpty()
    val alternatives = selection?.alternatives.orEmpty()
    val noMatches = !loading && !scanning && !filtering && !error && !checkingSpace && groups.isEmpty()
    // Broad categories share an unfiltered feed. Look just beyond the first page once,
    // without restarting after Stop or silently paging through the entire catalog.
    var attempted by remember(scanKeys) { mutableStateOf(false) }
    val lookAhead = grouped && noMatches && more && next == 30 && start == 0 && !attempted
    if (lookAhead) SideEffect {
        attempted = true
        mode = ScanMode.FirstMatch
        scanning = true
    }
    val emptyResults = noMatches && !lookAhead
    val saved = copy?.items.orEmpty()
    val currentSource = if (offline) source else scopeSource
    val otherSources = if (emptyResults && currentSource.isNotEmpty()) {
        // Both lists already reflect the current keyword query and language.
        val candidates = if (offline) matches?.all.orEmpty() else loadedBooks
        catalogWork(candidates.size, candidates, currentSource, criteria) { check ->
            candidates.sourceCounts("", check, criteria.copy(term = "")).sourceSuggestions(currentSource)
        }.orEmpty()
    } else emptyList()
    val otherLanguages = if (emptyResults && offline && lang.isNotEmpty()) {
        catalogWork(saved.size, saved, source, criteria, lang) { check ->
            saved.languageCounts(source, criteria, check).entries
                .filter { it.key.isNotEmpty() && it.key != lang && it.value > 0 }
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(3)
        }.orEmpty()
    } else emptyList()
    Column {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            key(offline) {
                val local = offline
                SearchBox(
                    text,
                    { if (local) localText = it else onlineText = it },
                    Modifier.weight(1f),
                    hint = when {
                        offline -> ui.catalog("Search offline catalog")
                        onlineSource.isNotEmpty() -> sourceName(onlineSource).let {
                            ui.localized("Search $it", "Rechercher dans $it", "Buscar en $it")
                        }
                        else -> ui.catalog("Search Kiwix catalog")
                    },
                )
            }
            IconToggleButton(expandedFilters, { showFilters(it) }) {
                Icon(Icons.Outlined.Tune, if (expandedFilters) ui.catalog("Hide filters") else ui.catalog("Show filters"))
            }
            if (store != null)
                IconButton({ managing = true }) {
                    Icon(
                        if (offline) Icons.Outlined.CloudOff else Icons.Outlined.CloudDownload,
                        ui.catalog("Offline catalog"),
                        tint = palette.primary,
                    )
                }
        }
        if (offline) {
            OfflineSources(copy, matches, lang, source, criteria, { category = it }, { managing = true })
        } else if (showSources) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ pickingSource = true }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.FilterList, null)
                    Spacer(Modifier.width(6.dp))
                    Text(ui.catalog(sourceName(scopeSource)))
                    Icon(Icons.Outlined.ArrowDropDown, null)
                }
                if (scopeSource.isNotEmpty()) IconButton({ chooseSource("") }) {
                    Icon(Icons.Outlined.Close, ui.catalog("Clear source"))
                }
                if (!browse) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        CompactTopics(topics.indexOfFirst { it.term == scopeSource }, searching = true) {
                            chooseTopic(it)
                        }
                    }
                }
            }
            if (pickingSource) SourceDialog(books, "", scopeSource, true, criteria,
                { pickingSource = false }, { chooseSource(it) })
        }
        LazyColumn(state = state, contentPadding = PaddingValues(bottom = 30.dp)) {
            if (missingStart) item {
                val name = ui.catalog(sourceName(preferred))
                Text(ui.localized(
                    "$name is missing from this catalog. Showing all sources.",
                    "$name est absent de ce catalogue. Toutes les sources sont affichées.",
                    "$name no está en este catálogo. Se muestran todas las fuentes.",
                ), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant)
            }
            if (browse && !offline)
                item {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                        val style = MaterialTheme.typography.labelMedium
                        val tileSize = if (maxWidth < 440.dp) 54.dp else 62.dp
                        val required = remember(measurer, style, density, tileSize, ui) {
                            with(density) {
                                18.dp.roundToPx() + topics.sumOf { topic ->
                                    maxOf(tileSize.roundToPx(), measurer.measure(
                                        ui.catalog(topic.label), style.copy(fontWeight = FontWeight.Bold),
                                        softWrap = false,
                                    ).size.width)
                                }
                            }
                        }
                        val roomy = density.fontScale <= 1.05f && constraints.maxWidth >= required
                        if (!roomy) CompactTopics(topicIndex) { chooseTopic(it) }
                        else
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 6.dp)
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                topics.forEachIndexed { i, t ->
                                    val chosen = topicIndex == i
                                    val tile = RoundedCornerShape(19.dp)
                                    Column(
                                        Modifier.widthIn(min = tileSize)
                                            .clip(RoundedCornerShape(14.dp))
                                            .selectable(chosen, role = Role.Tab) { chooseTopic(i) },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Box(
                                            Modifier.size(tileSize)
                                                .selectionMotion(chosen)
                                                .then(
                                                    if (chosen)
                                                        Modifier.border(2.dp, palette.primary, tile)
                                                    else Modifier
                                                )
                                                .padding(4.dp)
                                        ) {
                                            TopicArt(
                                                t,
                                                Modifier.fillMaxSize()
                                                    .clip(RoundedCornerShape(15.dp)),
                                            )
                                            if (chosen)
                                                Icon(
                                                    Icons.Outlined.Check,
                                                    null,
                                                    Modifier.align(Alignment.BottomEnd)
                                                        .background(Color(0xffffd28a), CircleShape)
                                                        .padding(2.dp)
                                                        .size(14.dp),
                                                    tint = Color(0xff103c33),
                                                )
                                        }
                                        Text(
                                            ui.catalog(t.label),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight =
                                                if (chosen) FontWeight.Bold else FontWeight.Medium,
                                            color =
                                                if (chosen) palette.primary
                                                else palette.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 4.dp, bottom = 9.dp),
                                        )
                                    }
                                }
                            }
                    }
                }
            item {
                if (expandedFilters) CatalogControls(
                    lang,
                    { languages = true },
                    order,
                    { order = it },
                    small,
                    { small = it },
                    images,
                    { images = it },
                    indexed,
                    { indexed = it },
                    fits,
                    { fits = it },
                    if (loading || filtering || checkingSpace || scoped.isEmpty()) emptyMap()
                    else selection?.afterToggle.orEmpty(),
                )
                val active = CatalogDefaults(order, small, images, indexed, fits)
                if (!expandedFilters) {
                    val summary = listOfNotNull(
                        ui.catalog(catalogLanguages[lang] ?: lang), ui.catalog(order.label),
                        ui.catalog("Under 1 GB").takeIf { small }, ui.catalog("With images").takeIf { images },
                        ui.catalog("Fits storage").takeIf { fits }, ui.catalog("Full-text index").takeIf { indexed },
                    ).joinToString(" · ")
                    TextButton({ showFilters(true) }, Modifier.padding(horizontal = 12.dp)) {
                        Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Icon(Icons.Outlined.ExpandMore, null)
                    }
                }
                val startKey = if (offline) offlineStart else onlineStart
                val initialKey = if (offline) "" else topics.first().term
                val selectedKey = if (offline) category else topic.term
                val canPin = browse && (offline || scopeSource.isEmpty() || grouped) &&
                    (selectedKey != initialKey || startKey != initialKey)
                val showDefaults = active != CatalogDefaults() || defaults != CatalogDefaults()
                if (expandedFilters && (showDefaults || canPin)) {
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        if (canPin) {
                            val pinned = selectedKey == startKey
                            val target = if (pinned) initialKey else selectedKey
                            val pref = if (offline) "explore-offline-start" else "explore-online-start"
                            val local = offline
                            PreferenceAction(platform, pref, target, {
                                if (local) {
                                    if (missingStart && category == preferred) category = ""
                                    offlineStart = target
                                } else onlineStart = target
                            }) {
                                Icon(Icons.Outlined.PushPin, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (pinned || target == initialKey)
                                    ui.localized("Reset start category", "Réinitialiser la catégorie", "Restablecer categoría inicial")
                                else ui.localized("Start here", "Commencer ici", "Empezar aquí"))
                            }
                        }
                        if (defaults != CatalogDefaults() && defaults != active)
                            TextButton({
                                order = defaults.order
                                small = defaults.small
                                images = defaults.images
                                indexed = defaults.indexed
                                fits = defaults.fits
                            }) { Text(ui.catalog("Use my filters")) }
                        val saved = active == defaults
                        val next = if (saved) CatalogDefaults() else active
                        if (showDefaults) PreferenceAction(platform, "explore-defaults", next.encode(), { defaults = next }) {
                            Icon(if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                                null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(when {
                                saved || active == CatalogDefaults() -> ui.catalog("Forget defaults")
                                defaults == CatalogDefaults() -> ui.catalog("Set as default")
                                else -> ui.catalog("Update defaults")
                            })
                        }
                    }
                }
                if (fits) Text(
                    when {
                        checkingSpace -> ui.catalog("Checking storage…")
                        budget == null -> ui.catalog("Storage unavailable")
                        else -> "${budget.available.sizeLabel()} available · 16 MB reserved" +
                            if (budget.summary.isBlank()) "" else " · ${budget.summary}"
                    },
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                if (loading || scanning || filtering) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                else Spacer(Modifier.height(3.dp))
                if (checker != null && installed.seriesCount > 0) {
                    val report by checker.report.collectAsState()
                    val available =
                        remember(report.items, installed) { report.items.count(installed::update) }
                    TextButton({ checking = true }, Modifier.padding(horizontal = 10.dp)) {
                        Icon(Icons.Outlined.SystemUpdateAlt, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                report.busy -> "Checking for updates…"
                                available > 0 -> "Library updates · $available"
                                else -> "Check library for updates"
                            }
                        )
                    }
                }
                if ((entries?.updates ?: 0) > 0 || updatesOnly)
                    FilterChip(
                        updatesOnly,
                        { updatesOnly = !updatesOnly },
                        {
                            val count = selection?.afterToggle?.get(CatalogConstraint.Updates)
                            Text(if (updatesOnly) "Updates only · Remove to show ${count ?: "…"}"
                                else "Updates in loaded results · ${count ?: "…"}")
                        },
                        modifier = Modifier.padding(horizontal = 20.dp).heightIn(min = 48.dp),
                        shape = CircleShape,
                    )
                CatalogSummary(
                    if (!browse) ui.catalog("Results") else if (offline) ui.catalog(sourceName(source)) else ui.catalog(topic.label),
                    if (browseKey.isEmpty()) loadedBooks.size else scoped.size,
                    selection?.count ?: -1,
                    filters.active || updatesOnly || scopeSource.isNotEmpty(),
                ) {
                    if (scopeSource.isNotEmpty()) chooseSource("")
                    updatesOnly = false
                    small = false
                    images = false
                    indexed = false
                    fits = false
                }
                val categoryMiss = browseKey.isNotEmpty() && !filtering && scoped.isEmpty()
                if (!offline && !loading && !error && (filters.active || updatesOnly || scopeSource.isNotEmpty() || categoryMiss) && !checkingSpace) {
                    val progress = scanProgress
                    if (progress != null || scanning) Text(
                        if (progress == null) "Checking more editions…"
                        else "${progress.pages} of ${mode.pages} pages checked · ${progress.matches} new matches",
                        Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (more || scanning) OutlinedButton(
                        {
                            if (!scanning) mode = ScanMode.More
                            scanning = !scanning
                        },
                        Modifier.padding(horizontal = 20.dp, vertical = 4.dp).heightIn(min = 48.dp),
                    ) {
                        Text(if (scanning) ui.catalog("Stop search") else ui.catalog("Find more matches · Up to 10 pages"))
                    }
                }
                if (error || cached)
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when {
                                offline -> "Saved catalog unavailable. Download a fresh copy."
                                cached && error ->
                                    "Offline · Showing the last catalog snapshot. Downloads need a connection."
                                cached -> "Updating saved catalog…"
                                next > 0 -> "Couldn’t load more results."
                                else -> "Catalog unavailable. Check your connection."
                            },
                            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (error)
                            TextButton({
                                when {
                                    offline -> managing = true
                                    interrupted -> scanning = true
                                    else -> {
                                        start = next
                                        scanProgress = null
                                        retry++
                                    }
                                }
                            }) {
                                Text(if (offline) ui.catalog("Manage") else ui.catalog("Retry"))
                            }
                    }
                if (emptyResults)
                    Column(Modifier.padding(20.dp)) {
                        Text(
                            if (scopeSource.isNotEmpty() && scoped.isEmpty() && more)
                                "No ${ui.catalog(sourceName(scopeSource))} matches on these pages"
                            else if (categoryMiss) "No ${ui.catalog(topic.label)} editions on these pages"
                            else if (books.isEmpty() && more) "No downloadable editions on these pages"
                            else if (loadedBooks.isEmpty()) ui.catalog("No collections found")
                            else if (more) ui.catalog("No matches in loaded editions") else ui.catalog("No editions match these filters"),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (otherSources.isNotEmpty()) {
                            Text(ui.localized("Keep filters and switch source", "Garder les filtres et changer de source",
                                "Mantener filtros y cambiar de fuente"), style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for ((key, count) in otherSources) {
                                    FilledTonalButton({ if (offline) category = key else chooseSource(key) },
                                        Modifier.heightIn(min = 48.dp)) {
                                        Text("${ui.catalog(sourceName(key))} · $count")
                                    }
                                }
                            }
                        }
                        if (otherLanguages.isNotEmpty()) {
                            Text(ui.localized("Keep filters and switch language", "Garder les filtres et changer de langue",
                                "Mantener filtros y cambiar de idioma"), style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for ((code, count) in otherLanguages) {
                                    FilledTonalButton({ selectLanguage(code) }, Modifier.heightIn(min = 48.dp)) {
                                        Text("${catalogLanguages[code] ?: code.uppercase()} · $count")
                                    }
                                }
                            }
                        }
                        if ((otherLanguages.isEmpty() && otherSources.isEmpty()) || alternatives.isNotEmpty()) Text(
                            when {
                                alternatives.isNotEmpty() -> ui.catalog("Choose which filters to relax. Counts show matching editions.")
                                more && books.isEmpty() -> "Choose Show more to check the next catalog page."
                                more -> ui.catalog("More editions are available. Load the next page or clear filters.")
                                filters.active -> ui.catalog("Try removing a filter or changing the language.")
                                else -> ui.catalog("Try another search or language.")
                            },
                            color = palette.onSurfaceVariant,
                        )
                        FlowRow(
                            modifier = Modifier.padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for ((changes, count) in alternatives) {
                                OutlinedButton({
                                    for (change in changes) when (change) {
                                        CatalogConstraint.Size -> small = false
                                        CatalogConstraint.Images -> images = false
                                        CatalogConstraint.Index -> indexed = false
                                        CatalogConstraint.Space -> fits = false
                                        CatalogConstraint.Updates -> updatesOnly = false
                                    }
                                }, Modifier.heightIn(min = 48.dp)) {
                                    Text(changes.joinToString(" + ") { ui.catalog(it.label) } + " · $count")
                                }
                            }
                            if (categoryMiss)
                                TextButton({ chooseSource("") }) { Text(ui.catalog("Browse all categories")) }
                            if (source.isNotEmpty() || scopeSource.isNotEmpty())
                                TextButton({ if (offline) category = "" else chooseSource("") }) { Text(ui.catalog("Search all sources")) }
                            if (lang.isNotEmpty())
                                TextButton({ languages = true }) { Text(ui.catalog("Change language")) }
                        }
                    }
            }
            itemsIndexed(groups, key = { _, group -> group.first().url }) { index, group ->
                Box(
                    Modifier.animateItem(
                        fadeInSpec = androidx.compose.animation.core.tween(155),
                        placementSpec = androidx.compose.animation.core.tween(205),
                        fadeOutSpec = null,
                    )
                ) {
                    CatalogRow(group, index == 0 && browseKey.isNotEmpty(), browseKey, installed, group.preferredEdition(queued).let { queued[it.url]?.badge }) {
                        selected = group
                    }
                }
            }
            if (!loading && !scanning && !error && repeated)
                item { Text("The catalog repeated editions. Continue to check later pages.",
                    Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
            if (!loading && !scanning && !error && more)
                item { TextButton({ scanProgress = null; start = next }, Modifier.fillMaxWidth()) { Text(ui.catalog("Show more")) } }
        }
    }
    if (languages)
        LanguagePicker(lang, saved, source, criteria.takeIf { offline }, { languages = false }, ::selectLanguage)
    selected?.let { choices ->
        platform.transfers?.let { queue ->
            EditionPicker(
                choices,
                queue,
                installed,
                if (browseKey.isNotEmpty()) browseKey
                else topicCover(choices.first().title) ?: "library",
            ) {
                selected = null
            }
        }
    }
}

internal enum class EditionState(val badge: String) {
    RetryRemoval("Removal interrupted"),
    Paused("In downloads · Paused"),
    Active("In downloads"),
    Removing("Removing…"),
}

private fun Transfer.editionState() = when {
    removing && paused -> EditionState.RetryRemoval
    removing -> EditionState.Removing
    paused -> EditionState.Paused
    else -> EditionState.Active
}

internal fun List<Transfer>.editionStates() = buildMap {
    for (task in this@editionStates) task.catalogUrl?.let { put(it, task.editionState()) }
}

// Preserve the catalog order for ties and when no edition is queued.
internal fun List<Listing>.preferredEdition(states: Map<String, EditionState>) =
    minBy { states[it.url]?.ordinal ?: Int.MAX_VALUE }

@Composable
private fun CatalogRow(
    group: List<Listing>,
    hero: Boolean,
    cover: String,
    installed: EditionIndex,
    queued: String?,
    choose: () -> Unit,
) {
    val b = group.first()
    val c = palette
    val badge = queued ?:
        group.firstNotNullOfOrNull { if (installed.update(it)) installed.status(it) else null }
            ?: if (group.any { installed.installed(it) }) "In library" else installed.status(b)
    val size =
        if (group.size > 1) "${group.size} editions  ·  From " + b.amount()
        else if (b.flavour.isBlank()) b.amount() else b.editionName() + "  ·  " + b.amount()
    val shape = RoundedCornerShape(22.dp)
    if (hero)
        Box(
            Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                .fillMaxWidth()
                .heightIn(min = 158.dp)
                .clip(shape)
                .clickable(onClickLabel = "View editions", onClick = choose)
        ) {
            Landscape(cover, Modifier.matchParentSize(), true)
            val largeText = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f
            Column(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            if (largeText) listOf(Color(0xd9061c1b), Color(0x99061c1b))
                            else listOf(Color(0x99061c1b), Color(0x560a2020), Color.Transparent)
                        )
                    )
                    .padding(20.dp)
            ) {
                Text(
                    badge ?: b.byline(),
                    color = Color(0xffffe1a6),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    b.subject(),
                    Modifier.padding(top = 7.dp).fillMaxWidth(if (largeText) 1f else .63f),
                    style =
                        if (b.subject().length > 14) MaterialTheme.typography.headlineSmall
                        else MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.padding(top = 20.dp)
                        .background(Color(0xffffd28a), RoundedCornerShape(22.dp))
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        size,
                        Modifier.weight(1f, false),
                        color = Color(0xff103c33),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        null,
                        Modifier.size(18.dp),
                        tint = Color(0xff103c33),
                    )
                }
            }
        }
    else
        Column(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = "View editions", onClick = choose)
                .padding(horizontal = 20.dp)
        ) {
            Row(
                Modifier.padding(vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (b.isMapDownload)
                    Landscape("maps", Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)))
                else ArchiveMark(b.subject(), 48)
                Column(Modifier.weight(1f)) {
                    Text(
                        b.subject(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (badge == null) b.byline() else b.byline() + " · " + badge,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                    )
                    Text(
                        size,
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = c.primary,
                    )
                }
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    null,
                    tint = c.onSurfaceVariant,
                )
            }
            HorizontalDivider(color = c.outlineVariant)
        }
}

internal fun categoryLabel(source: String): String? =
    topics.firstOrNull { it.term == source }?.label

@Composable
internal fun SourceArt(source: String) {
    val topic = topics.firstOrNull { it.term == source }
    if (topic == null) ArchiveMark(sourceName(source), 36)
    else TopicArt(topic, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
}

@Composable
private fun TopicArt(topic: Topic, modifier: Modifier) {
    val icon = when (topic.term) {
        "" -> Icons.Outlined.Category
        "ifixit", "@tech" -> Icons.Outlined.Build
        "@books" -> Icons.Outlined.MenuBook
        "@reference" -> Icons.Outlined.Public
        "@video" -> Icons.Outlined.PlayCircle
        "devdocs" -> Icons.Outlined.Code
        "wikibooks", "@learning" -> Icons.Outlined.School
        "phet" -> Icons.Outlined.Science
        else -> null
    }
    if (icon == null) Landscape(topic.term, modifier, false)
    else Icon(icon, null, modifier.background(palette.primaryContainer).padding(8.dp), tint = palette.onPrimaryContainer)
}

@Composable
private fun CompactTopics(index: Int, searching: Boolean = false, choose: (Int) -> Unit) {
    val ui = LocalCatalogLanguage.current
    var show by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Box(if (searching) Modifier else Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        if (searching) TextButton({
            focus.clearFocus()
            show = true
        }, Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Category, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(ui.catalog("Categories"))
        } else Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.surfaceVariant)
                .clickable(role = Role.Button, onClickLabel = ui.catalog("Browse topics")) { show = true }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val current = topics[index]
            TopicArt(current, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(ui.catalog("Category"), style = MaterialTheme.typography.labelSmall, color = palette.onSurfaceVariant)
                Text(ui.catalog(current.label), style = MaterialTheme.typography.titleMedium)
            }
            Icon(Icons.Outlined.ExpandMore, ui.catalog("Browse topics"), Modifier.padding(end = 6.dp))
        }
        if (show) {
            var query by remember { mutableStateOf("") }
            val rows = remember(query, ui, index) {
                ui.categoryChoices(topics.map { it.term }, query, topics.getOrNull(index)?.term)
                    .map { key -> topics.indexOfFirst { it.term == key } }
            }
            AlertDialog({ show = false }, title = { Text(ui.catalog("Browse categories")) }, text = {
                Column {
                    SearchBox(query, { query = it }, Modifier.fillMaxWidth(), hint = ui.catalog("Category or source"))
                    if (rows.isEmpty()) Text(ui.catalog("No matching categories"), Modifier.padding(vertical = 16.dp))
                    key(query) {
                        LazyColumn(Modifier.selectableGroup()) {
                            items(rows, key = { it }) { i ->
                                val t = topics[i]
                                Row(Modifier.fillMaxWidth().selectable(index == i, role = Role.RadioButton) {
                                    show = false
                                    choose(i)
                                }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TopicArt(t, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(ui.catalog(t.label), style = MaterialTheme.typography.titleSmall)
                                        val name = categories[t.term]?.members?.joinToString(" · ") { ui.catalog(sourceName(it)) }
                                            ?: sourceName(t.term)
                                        if (t.term.isNotEmpty() && !name.equals(ui.catalog(t.label), true))
                                            Text(name, style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                                    }
                                    if (index == i) Icon(Icons.Outlined.Check, null, tint = palette.primary)
                                }
                            }
                        }
                    }
                }
            }, confirmButton = { TextButton({ show = false }) { Text(ui.catalog("Cancel")) } })
        }
    }
}

@Composable
private fun LanguagePicker(
    lang: String, saved: List<Listing>, source: String, criteria: SourceCriteria?,
    close: () -> Unit, pick: (String) -> Unit,
) {
    val ui = LocalCatalogLanguage.current
    val counts = catalogWork(saved.size, saved, source, criteria) { check ->
        saved.languageCounts(source, criteria ?: SourceCriteria(), check)
    }
    val showCounts = criteria != null && saved.isNotEmpty()
    var term by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        close,
        title = { Text(ui.catalog("Collection language")) },
        text = {
            Column {
                SearchBox(term, { term = it }, Modifier.fillMaxWidth(), hint = ui.catalog("Find language"))
                if (showCounts) Text(ui.catalog("Matching saved editions"), style = MaterialTheme.typography.labelSmall)
                val available = remember(term, counts, lang, ui, showCounts) {
                    val choices = matchingLanguages(term, counts.orEmpty().keys + lang, ui).entries.toList()
                    if (!showCounts || counts == null) choices else choices.sortedWith(
                        compareBy({ it.key.isNotEmpty() }, { it.key != lang }, { (counts[it.key] ?: 0) == 0 })
                    )
                }
                val list = rememberLazyListState()
                LaunchedEffect(term) { list.scrollToItem(0) }
                LazyColumn(state = list, modifier = Modifier.selectableGroup()) {
                    if (available.isEmpty())
                        item { Text(ui.catalog("No matching language"), Modifier.padding(16.dp)) }
                    items(available, key = { it.key }) { entry ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(
                                entry.key == lang, role = Role.RadioButton
                            ) {
                                pick(entry.key)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(ui.catalog(entry.value))
                                if (entry.key.isNotEmpty())
                                    Text(
                                        listOfNotNull(languageAliases[entry.key], entry.key).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.onSurfaceVariant,
                                    )
                            }
                            if (showCounts && counts != null)
                                Text((counts[entry.key] ?: 0).toString(), Modifier.padding(horizontal = 8.dp))
                            if (entry.key == lang)
                                Icon(Icons.Outlined.Check, null, tint = palette.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(ui.catalog("Close")) } },
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun EditionPicker(
    variants: List<Listing>,
    queue: Transfers,
    installed: EditionIndex,
    cover: String,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var submitting by remember { mutableStateOf(false) }
    var refreshSpace by remember { mutableIntStateOf(0) }
    val budget = key(refreshSpace) { rememberDownloadSpace(queue) }
    val space = budget?.available ?: 0L
    var b by remember(variants) { mutableStateOf(variants.preferredEdition(queue.tasks.value.editionStates())) }
    var submitFailed by remember(b) { mutableStateOf(false) }
    var descriptionExpanded by remember(b) { mutableStateOf(false) }
    var descriptionClipped by remember(b) { mutableStateOf(false) }
    var requireUnmetered by remember(variants) { mutableStateOf(false) }
    var allowMetered by remember(b) { mutableStateOf(false) }
    val wifi = queue.supportsMeteredControl &&
        (requireUnmetered || (b.bytes > 100_000_000 && !allowMetered))
    val tasks by queue.tasks.collectAsState()
    val pending = remember(tasks) { tasks.filter { it.catalogUrl != null }.associateBy { it.catalogUrl } }
    val transfer = pending[b.url]
    val have = installed.installed(b)
    val fits = b.fits(space)
    ModalBottomSheet(
        onDismissRequest = close,
        containerColor = palette.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Landscape(
                    if (b.isMapDownload) "maps" else cover,
                    Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)),
                    false,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        b.subject(),
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        b.byline(),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.onSurfaceVariant,
                    )
                }
                IconButton(close) { Icon(Icons.Outlined.Close, "Close details") }
            }
            Column(
                Modifier.weight(1f, false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (b.title.equals("Project Gutenberg Library", true))
                    Text("Project Gutenberg Library", style = MaterialTheme.typography.titleMedium)
                else if (b.description.isNotBlank()) {
                    Text(
                        b.description,
                        maxLines = if (descriptionExpanded) Int.MAX_VALUE else 5,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!descriptionExpanded) descriptionClipped = it.hasVisualOverflow },
                    )
                    if (descriptionExpanded || descriptionClipped)
                        TextButton({ descriptionExpanded = !descriptionExpanded }) {
                            Text(if (descriptionExpanded) "Show less" else "Read full description")
                        }
                }
                if (b.language.contains(','))
                    Text(
                        b.language
                            .split(',')
                            .map { it.trim() }
                            .distinct()
                            .joinToString(" · ") { catalogLanguages[it] ?: it },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onSurfaceVariant,
                    )
                if (b.isMapDownload)
                    Text(
                        "Open in Library to pan, zoom and find places or coordinates offline.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                else if (b.count > 0 && variants.size == 1)
                    Text(
                        "${b.count} " +
                            when (cover) {
                                "gutenberg" -> "books"
                                "ted" -> "entries"
                                else -> "articles"
                            },
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.onSurfaceVariant,
                    )
                if (variants.size > 1)
                    Text("Choose an edition", style = MaterialTheme.typography.titleMedium)
                Column(
                    Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    variants.forEach { v ->
                        val chosen = v == b
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (chosen) palette.primaryContainer else palette.surfaceVariant
                                )
                                .then(
                                    if (chosen)
                                        Modifier.border(
                                            1.dp,
                                            palette.primary,
                                            RoundedCornerShape(16.dp),
                                        )
                                    else Modifier
                                )
                                .selectable(chosen, enabled = !submitting, role = Role.RadioButton) { b = v }
                                .heightIn(min = 56.dp)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (v.flavour.isBlank()) v.amount()
                                    else v.editionName() + " · " + v.amount(),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                (pending[v.url]?.editionState()?.badge ?: installed.status(v))?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.primary,
                                    )
                                }
                                val details = listOfNotNull(
                                    v.features().takeIf { it.isNotEmpty() },
                                    if (variants.size > 1 && v.count > 0 && !v.isMapDownload) "${v.count} entries" else null,
                                )
                                if (details.isNotEmpty())
                                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                if (!chosen) {
                                    val difference = v.compareSize(b)
                                    val shortage = if (budget != null && v.url !in pending && !installed.installed(v)) v.spaceNeeded(space) else null
                                    val comparison = listOfNotNull(difference, shortage?.let { "Needs $it more space" })
                                    if (comparison.isNotEmpty()) Text(
                                        comparison.joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (shortage == null) palette.onSurfaceVariant else palette.error,
                                    )
                                }
                            }
                            if (variants.size > 1) RadioButton(chosen, null)
                            else Icon(Icons.Outlined.CheckCircle, null, tint = palette.primary)
                        }
                    }
                }
                if (transfer != null) {
                    TransferCard(transfer, queue)
                } else {
                    if (!have && installed.status(b) != null)
                        Text(
                            "Downloads a separate copy. Your existing edition, notes and bookmarks stay in place.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    if (!have && budget != null && budget.summary.isNotEmpty())
                        Text(budget.summary, style = MaterialTheme.typography.bodySmall,
                            color = palette.onSurfaceVariant)
                    if (!have && b.bytes > 0 && space > 0)
                        LinearProgressIndicator(
                            { (b.bytes.toFloat() / space).coerceIn(0f, 1f) },
                            Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp),
                            color = if (fits) palette.primary else palette.error,
                        )
                    Text(
                        when {
                            have -> "This edition is already saved on this device."
                            b.bytes <= 0 -> "Download size unavailable"
                            budget == null -> "Checking storage…"
                            !fits && budget.active > 0 -> "Not enough storage · ${space.sizeLabel()} available after active downloads"
                            !fits -> "Not enough storage · " + space.sizeLabel() + " free"
                            else -> "About " + (space - b.bytes).sizeLabel() + " free after download"
                        },
                        color = if (have || fits || budget == null) palette.onSurfaceVariant else palette.error,
                    )
                    if (!have && !fits && budget != null && !submitting) {
                        b.spaceNeeded(space)?.let { needed ->
                            Text("Free $needed to keep a 16 MB reserve.", style = MaterialTheme.typography.bodyMedium)
                        }
                        val smaller = b.fittingAlternative(variants.filterNot { it.url in pending }, space, installed)
                        if (smaller != null)
                            OutlinedButton({
                                requireUnmetered = wifi
                                b = smaller
                            }, Modifier.fillMaxWidth()) {
                                Text("Select smaller edition · ${smaller.editionName()} · ${smaller.amount()}")
                            }
                    }
                    if (!have && queue.supportsMeteredControl)
                        Row(
                            Modifier.fillMaxWidth()
                                .toggleable(wifi, enabled = !submitting, role = Role.Switch) {
                                    requireUnmetered = it
                                    allowMetered = !it
                                }
                                .heightIn(min = 52.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Unmetered network only")
                                Text(
                                    if (wifi) "Wait for an unmetered connection" else "May use mobile data",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.onSurfaceVariant,
                                )
                            }
                            Switch(wifi, null, enabled = !submitting)
                        }
                }
            }
            if (submitFailed && transfer == null)
                Text(
                    "Couldn’t queue this edition. Check Downloads before trying again.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(bottom = 8.dp),
                    color = palette.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            if (transfer == null) Button(
                {
                    if (!submitting) {
                        submitting = true
                        submitFailed = false
                        val edition = b
                        val unmetered = wifi
                        scope.launch {
                            try {
                                if (edition.fits(queue.readSpace().available)) {
                                    queue.enqueue(edition, unmetered)
                                    close()
                                } else refreshSpace++
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                submitFailed = true
                            } finally {
                                submitting = false
                            }
                        }
                    }
                },
                Modifier.fillMaxWidth().heightIn(min = 54.dp),
                enabled = fits && !have && !submitting,
            ) {
                Icon(if (have) Icons.Outlined.CheckCircle else Icons.Outlined.Download, null)
                Spacer(Modifier.width(10.dp))
                val action = when {
                    submitting -> "Adding…"
                    have -> "In library"
                    submitFailed -> "Retry"
                    else -> "Download"
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Text(action)
                    Text("·  " + b.amount())
                }
            }
        }
    }
}
