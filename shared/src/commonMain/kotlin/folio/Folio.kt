package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

// Only the main reading pane publishes a save target. Updating it must not reopen
// the document, push a navigation entry or persist a transient search highlight.
class DocumentText(val label: String, val unavailable: String?, val load: suspend () -> String)
val LocalDocumentText = staticCompositionLocalOf<MutableState<DocumentText?>?> { null }

@Composable
fun ReportDocumentText(document: Any, location: String, label: String, unavailable: String? = null, load: suspend () -> String) {
    val holder = LocalDocumentText.current ?: return
    DisposableEffect(holder, document, location, label, unavailable) {
        val source = DocumentText(label, unavailable, load)
        holder.value = source
        onDispose { if (holder.value === source) holder.value = null }
    }
}

val LocalDocumentPrefix = staticCompositionLocalOf { "" }
val LocalDocumentLocation = staticCompositionLocalOf<((Page) -> Unit)?> { null }

@Composable
fun ReportDocumentLocation(page: Page, path: String, title: String) {
    val publish = LocalDocumentLocation.current ?: return
    val prefix = LocalDocumentPrefix.current
    if (prefix.isEmpty() && !isDocumentId(page.book)) return
    SideEffect { publish(Page(page.book, prefix + path, title)) }
}

val LocalReadingFocus = compositionLocalOf { false }
val LocalUseSerif = compositionLocalOf { true }

val LocalDisplay = staticCompositionLocalOf<FontFamily> { FontFamily.Serif }
val LocalInterface = staticCompositionLocalOf<FontFamily> { FontFamily.SansSerif }
private val rounded = RoundedCornerShape(20.dp)
private val colors
    @Composable get() = MaterialTheme.colorScheme
private val tabs =
    listOf(
        "Library" to Icons.Outlined.LocalLibrary,
        "Explore" to Icons.Outlined.Explore,
        "Saved" to Icons.Outlined.BookmarkBorder,
        "History" to Icons.Outlined.History,
    )

data class Destination(
    val tab: Int = 0,
    val book: Book? = null,
    val page: Page? = null,
    val search: Boolean = false,
    val preferences: Boolean = false,
    val showTabs: Boolean = false,
)

@Composable
fun Folio(
    platform: Platform,
    commands: kotlinx.coroutines.flow.Flow<WorkspaceCommand>? = null,
    pick: (() -> Unit)? = null,
    initial: Destination = Destination(),
    home: (() -> Unit)? = null,
    notices: Map<String, suspend () -> String> = emptyMap(),
    backHandler: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
) {
    var nav by remember { mutableStateOf(Navigation.read(platform)) }
    val tabs = remember(nav) { folio.tabs.map { nav(it.first) to it.second } }
    val screens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val archives by platform.archives.collectAsState()
    val books = remember(archives) { archives + guides }
    var shelfKind by rememberSaveable { mutableStateOf(ShelfKind.All) }
    val transfers = platform.transfers
    val scope = rememberCoroutineScope()
    val notice by platform.notice.collectAsState()
    val systemDark = isSystemInDarkTheme()
    var dark by remember { mutableStateOf(platform.read("dark")?.toBoolean() ?: systemDark) }
    var design by remember { mutableStateOf(ReadingDesign.read(platform.read("design"))) }
    var serif by remember { mutableStateOf(platform.read("serif") != "false") }
    var zoom by remember {
        mutableIntStateOf(platform.read("zoom")?.toIntOrNull()?.coerceIn(80, 180) ?: 100)
    }
    var saved by remember { mutableStateOf(platform.read("saved").orEmpty().decode(guides)) }
    var history by remember { mutableStateOf(platform.read("history").orEmpty().decode(guides)) }
    var tab by rememberSaveable { mutableIntStateOf(initial.tab) }
    var returnTab by rememberSaveable { mutableIntStateOf(0) }
    fun downloads() {
        returnTab = tab
        tab = DOWNLOADS_TAB
    }
    var notes by remember { mutableStateOf(platform.read("notes").orEmpty().decode(emptyList())) }
    var tracking by remember { mutableStateOf(platform.read("track") != "false") }
    var incomingDraft by remember { mutableStateOf<String?>(null) }
    var editing by
        rememberSaveable(
            stateSaver =
                Saver<Page?, String>(
                    save = { it?.let { p -> listOf(p).encode() }.orEmpty() },
                    restore = { it.decode(guides).firstOrNull() },
                )
        ) {
            mutableStateOf<Page?>(null)
        }
    var savedQuery by rememberSaveable { mutableStateOf("") }
    var historyQuery by rememberSaveable { mutableStateOf("") }
    var savedFilter by rememberSaveable { mutableStateOf("") }
    var historyFilter by rememberSaveable { mutableStateOf("") }
    val libraryScroll = rememberLazyListState()
    var gallery by remember { mutableStateOf(platform.read("desktop-grid") != "false") }
    val resultsScroll = rememberLazyListState()
    val savedScroll = rememberLazyListState()
    val historyScroll = rememberLazyListState()
    val annotations = remember(notes) { notes.associateBy { it.book to it.path } }
    val byId = remember(books) { books.associateBy { it.id } }
    var previousSources by remember {
        mutableStateOf(
            platform.read("saved-sources").orEmpty().decode(emptyList()).associate {
                it.book to it.title
            }
        )
    }
    LaunchedEffect(saved, byId, editing) {
        if (editing != null) return@LaunchedEffect
        val current = saved
        val moves = withContext(Dispatchers.Default) { reconnectPages(current, byId) }
        if (current !== saved || editing != null) return@LaunchedEffect
        if (moves.isNotEmpty()) {
            fun move(rows: List<Page>) =
                rows.map { p -> moves[p.book to p.path]?.let { p.copy(book = it) } ?: p }
            saved = move(saved)
            notes = move(notes)
            platform.write("saved", saved.encode())
            platform.write("notes", notes.encode())
        }
        val pages = saved
        val previous = previousSources
        val sources = withContext(Dispatchers.Default) { savedSources(pages, byId, previous) }
        if (pages !== saved || editing != null) return@LaunchedEffect
        if (sources != previousSources) {
            platform.write("saved-sources", sources.map { Page(it.key, "", it.value) }.encode())
            previousSources = sources
        }
    }
    fun note(p: Page) = annotations[p.book to p.path]?.title.orEmpty()
    val snack = remember { SnackbarHostState() }
    var restoringNote by remember { mutableStateOf(false) }
    fun offerNoteUndo(target: Page, previous: String) {
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            val result = snack.showSnackbar("Note deleted", "Undo", duration = SnackbarDuration.Short)
            if (result != SnackbarResult.ActionPerformed) return@launch
            val page = undoNoteTarget(target, saved, notes, editing) ?: return@launch
            incomingDraft = previous
            restoringNote = true
            editing = page
        }
    }
    var book by
        rememberSaveable(
            stateSaver =
                Saver<Book?, List<String>>(
                    save = { it?.let { b -> listOf(b.id, b.title, b.info) } ?: emptyList() },
                    restore = { values ->
                        if (values.size != 3) null
                        else
                            guides.find { it.id == values[0] }
                                ?: Book(values[0], values[1], values[2])
                    },
                )
        ) {
            mutableStateOf(initial.book)
        }
    var query by rememberSaveable { mutableStateOf(if (initial.search) "" else null) }
    var focusRequest by remember { mutableIntStateOf(0) }
    var focusSearch by remember(query != null) { mutableStateOf(true) }
    var searchBook by rememberSaveable { mutableStateOf<String?>(null) }
    var onlyCollections by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(initial.preferences) }
    var confirmPause by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    fun closeSettings() {
        settings = false
        if (initial.preferences) home?.invoke()
    }
    var confirm by remember { mutableStateOf(false) }
    val trail =
        rememberSaveable(
            saver =
                Saver<androidx.compose.runtime.snapshots.SnapshotStateList<Page>, String>(
                    save = { stack ->
                        stack.takeLast(24).encode().takeIf { it.length < 64000 }
                            ?: stack.takeLast(1).encode().takeIf { it.length < 64000 }.orEmpty()
                    },
                    restore = { it.decode(guides).toMutableStateList() },
                )
        ) {
            mutableStateListOf<Page>().apply { initial.page?.let { add(it) } }
        }
    var focus by rememberSaveable { mutableStateOf(false) }
    var firstOpen by rememberSaveable { mutableStateOf(true) }
    val page = trail.lastOrNull()
    var location by remember(page) { mutableStateOf<Page?>(null) }
    val documentText = remember(page) { mutableStateOf<DocumentText?>(null) }
    val reportLocation = remember(page) { { p: Page -> location = p } }
    var tabChooser by rememberSaveable { mutableStateOf(initial.showTabs) }
    var other by remember { mutableStateOf<Page?>(null) }
    var parked by
        rememberSaveable(
            stateSaver =
                Saver<List<List<Page>>, String>(
                    save = { packTabs(it) },
                    restore = { unpackTabs(it) },
                )
        ) {
            mutableStateOf(
                if (tracking)
                    unpackTabs(platform.read("reading-tabs").orEmpty()).filterNot {
                        it.last() == initial.page
                    }
                else emptyList()
            )
        }
    val session =
        remember(parked, page, trail.size, tracking) {
            if (tracking) packTabs(if (page == null) parked else listOf(trail.toList()) + parked)
            else ""
        }
    LaunchedEffect(session) { platform.write("reading-tabs", session) }
    fun park() {
        if (trail.isNotEmpty()) parked = (listOf(trail.toList()) + parked).take(23)
        trail.clear()
        other = null
        focus = false
    }
    val active = book
    // Keep one search in memory while a reader covers the results screen.
    val searchSession = remember(query, searchBook, onlyCollections, active, books, tracking) {
        SearchSession()
    }
    val personalState = remember(searchSession, saved, annotations) {
        val searching = !(onlyCollections && active == null && books.size > 1) && !query.isNullOrBlank() && saved.isNotEmpty()
        mutableStateOf<List<PersonalHit>?>(if (searching) null else emptyList(), referentialEqualityPolicy())
    }
    LaunchedEffect(searchSession) {
        if (!query.isNullOrBlank()) {
            val source = active ?: books.singleOrNull { it.id == searchBook }
                ?: books.singleOrNull()
            if (source != null && source.pages.isEmpty() && !isDocumentId(source.id))
                platform.searchUpdates(source).collect { searchSession.invalidate() }
        }
    }
    var comparison by remember(query, searchBook, onlyCollections, active?.id, books) {
        mutableStateOf<ComparisonSession?>(null)
    }
    var picks by remember(active) { mutableStateOf(emptyList<Page>()) }
    var shuffle by remember(active) { mutableIntStateOf(0) }
    LaunchedEffect(active, shuffle) {
        if (active == null || active.pages.isNotEmpty() || !platform.supportsDownloads)
            return@LaunchedEffect
        val batch = linkedMapOf<String, Page>()
        repeat(8) {
            if (batch.size == 5) return@repeat
            platform.random(active)?.let { batch[it.path] = it }
        }
        picks = batch.values.toList()
    }
    fun open(p: Page) {
        if (p.matchText.isNotEmpty()) {
            open(p.copy(matchText = ""))
            return
        }
        if (p == trail.lastOrNull()) return
        if (trail.size >= 64) trail.removeAt(0)
        if (query != null) focusSearch = false
        trail.add(p)
        if (!tracking) return
        history = history.updated(p.copy(findPassage = "")).take(150)
        platform.write("history", history.encode())
    }
    fun back() {
        when {
            focus -> focus = false
            other != null -> other = null
            trail.isNotEmpty() -> trail.removeAt(trail.lastIndex)
            query != null -> query = null
            book != null -> book = null
            tab == DOWNLOADS_TAB -> tab = returnTab
            else -> tab = 0
        }
    }
    val savedKeys = remember(saved) { saved.mapTo(hashSetOf()) { it.book to it.path } }
    fun marked(p: Page) = (p.book to p.path) in savedKeys
    fun toggle(p: Page) {
        if (p.matchText.isNotEmpty() || p.findPassage.isNotEmpty()) {
            toggle(p.copy(matchText = "", findPassage = ""))
            return
        }
        if (notes.any { it.book == p.book && it.path == p.path && it.title.isNotBlank() }) {
            editing = p
            return
        }
        val wasMissing = p.book !in byId
        val oldTitle = previousSources[p.book]
        val index = saved.indexOfFirst { it.book == p.book && it.path == p.path }
        saved = saved.updated(p, true)
        platform.write("saved", saved.encode())
        if (index >= 0)
            scope.launch {
                snack.currentSnackbarData?.dismiss()
                if (
                    snack.showSnackbar(
                        "Bookmark removed",
                        "Undo",
                        duration = SnackbarDuration.Short,
                    ) == SnackbarResult.ActionPerformed &&
                        saved.none { it.book == p.book && it.path == p.path } &&
                        (wasMissing || (guides + platform.archives.value).any { it.id == p.book })
                ) {
                    if (wasMissing && oldTitle != null) {
                        previousSources = previousSources + (p.book to oldTitle)
                        platform.write(
                            "saved-sources",
                            previousSources.map { Page(it.key, "", it.value) }.encode(),
                        )
                    }
                    saved = saved.toMutableList().apply { add(index.coerceAtMost(size), p) }
                    platform.write("saved", saved.encode())
                }
            }
    }
    LaunchedEffect(Unit) {
        if (!firstOpen) return@LaunchedEffect
        firstOpen = false
        initial.page
            ?.takeIf { tracking }
            ?.let {
                history = history.updated(it).take(150)
                platform.write("history", history.encode())
            }
    }
    if (
        home != null &&
            tab == 0 &&
            active == null &&
            page == null &&
            query == null &&
            !settings &&
            !tabChooser
    ) {
        LaunchedEffect(Unit) { home() }
        return
    }
    LaunchedEffect(notice) {
        notice?.let {
            snack.showSnackbar(it)
            platform.dismiss()
        }
    }
    backHandler(page != null || query != null || active != null || tab != 0, ::back)
    val paper = design.paper.resolve(dark)
    val reader = page != null
    val night = if (reader) paper.night else dark
    val baseScheme =
        if (night)
            darkColorScheme(
                primary = Color(0xff8ee2bd),
                onPrimary = Color(0xff103c33),
                surface = Color(0xff0d201e),
                background = Color(0xff0d201e),
                onSurface = Color(0xfffbf8ef),
                onBackground = Color(0xfffbf8ef),
                surfaceVariant = Color(0xff203a34),
                onSurfaceVariant = Color(0xffb6cbc1),
                outlineVariant = Color(0xff39564d),
                outline = Color(0xff92aba0),
                secondary = Color(0xff9bcfb8),
                onSecondary = Color(0xff102e29),
                surfaceTint = Color(0xff8ee2bd),
                primaryContainer = Color(0xff235447),
                secondaryContainer = Color(0xff235447),
                onPrimaryContainer = Color(0xfffbf8ef),
                onSecondaryContainer = Color(0xfffbf8ef),
                surfaceContainer = Color(0xff162f2a),
                surfaceContainerHigh = Color(0xff1d3731),
                surfaceContainerHighest = Color(0xff244039),
                surfaceContainerLow = Color(0xff122b26),
                inverseSurface = Color(0xfffbf8ef),
                inverseOnSurface = Color(0xff102e29),
                inversePrimary = Color(0xff075a48),
            )
        else
            lightColorScheme(
                primary = Color(0xff075a48),
                onPrimary = Color(0xffffffff),
                surface = Color(0xfffbf8ef),
                background = Color(0xfffbf8ef),
                onSurface = Color(0xff102e29),
                onBackground = Color(0xff102e29),
                surfaceVariant = Color(0xffe9efe5),
                onSurfaceVariant = Color(0xff50665e),
                outlineVariant = Color(0xffd5dfd5),
                outline = Color(0xff647970),
                secondary = Color(0xff375f50),
                onSecondary = Color(0xffffffff),
                surfaceTint = Color(0xff075a48),
                primaryContainer = Color(0xffd4ebdc),
                secondaryContainer = Color(0xffd4ebdc),
                onPrimaryContainer = Color(0xff103c33),
                onSecondaryContainer = Color(0xff103c33),
                surfaceContainer = Color(0xfff1f2e9),
                surfaceContainerHigh = Color(0xffedefe5),
                surfaceContainerHighest = Color(0xffe7ebe1),
                surfaceContainerLow = Color(0xfff5f5ee),
                inverseSurface = Color(0xff102e29),
                inverseOnSurface = Color(0xfffbf8ef),
                inversePrimary = Color(0xff8ee2bd),
            )
    val scheme =
        if (reader)
            baseScheme.copy(
                surface = paper.background,
                background = paper.background,
                onSurface = paper.text,
                onBackground = paper.text,
            )
        else baseScheme
    val ui = LocalInterface.current
    val display = LocalDisplay.current
    val type =
        remember(ui, display) {
            val t = Typography()
            t.copy(
                bodyLarge = t.bodyLarge.copy(fontFamily = ui),
                bodyMedium = t.bodyMedium.copy(fontFamily = ui),
                bodySmall = t.bodySmall.copy(fontFamily = ui),
                labelLarge = t.labelLarge.copy(fontFamily = ui),
                labelMedium = t.labelMedium.copy(fontFamily = ui),
                labelSmall = t.labelSmall.copy(fontFamily = ui),
                titleSmall = t.titleSmall.copy(fontFamily = ui),
                titleMedium = t.titleMedium.copy(fontFamily = ui),
                titleLarge = t.titleLarge.copy(fontFamily = display),
                headlineLarge = t.headlineLarge.copy(fontFamily = display),
                headlineMedium = t.headlineMedium.copy(fontFamily = display),
                headlineSmall = t.headlineSmall.copy(fontFamily = display),
            )
        }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val windowWidth = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() }
    val compactReader = windowWidth < 400.dp || (windowWidth < 480.dp && density.fontScale > 1.25f)
    val wide = windowWidth >= 840.dp
    val compare = if (wide && page != null && !focus) other else null
    fun newTab(target: Page?) {
        if (parked.size >= 23) {
            scope.launch { snack.showSnackbar("Close a tab to open another") }
            return
        }
        park()
        tabChooser = false
        book = null
        query = if (target == null) "" else null
        searchBook = null
        onlyCollections = false
        if (target != null) open(target)
    }
    fun switchTab(i: Int) {
        val stack = parked.getOrNull(i) ?: return
        parked = parked.filterIndexed { j, _ -> i != j }
        park()
        trail.addAll(stack)
        tabChooser = false
    }
    fun destination(i: Int) {
        park()
        book = null
        query = null
        searchBook = null
        onlyCollections = false
        if (i == DOWNLOADS_TAB && tab != i) downloads() else tab = i
    }
    // Session only. Never serialize closed pages or retain them when history is paused.
    var closedTabs by remember(tracking) { mutableStateOf(ClosedTabs()) }
    fun reopenTabs() {
        if (closedTabs.latest.isEmpty()) {
            scope.launch { snack.showSnackbar("No recently closed tabs") }
            return
        }
        val restored = closedTabs.latest.take((24 - parked.size - if (page == null) 0 else 1).coerceAtLeast(0))
        if (restored.isEmpty()) {
            scope.launch { snack.showSnackbar("All reading tabs are in use") }
            return
        }
        park()
        trail.addAll(restored.first())
        parked = restored.drop(1) + parked
        closedTabs = closedTabs.consume(restored.size)
        tabChooser = false
    }
    var shortcuts by remember { mutableStateOf(false) }
    fun handle(command: WorkspaceCommand) {
        if (shortcuts) return
        if (settings || tabChooser || editing != null || confirm) return
        when (command) {
            WorkspaceCommand.Search -> if (query == null || page != null) newTab(null) else {
                focusSearch = true
                focusRequest++
            }
            WorkspaceCommand.NewTab -> newTab(null)
            WorkspaceCommand.Reopen -> reopenTabs()
            WorkspaceCommand.Tabs -> tabChooser = true
            WorkspaceCommand.Open -> pick?.invoke()
            WorkspaceCommand.Back -> back()
            WorkspaceCommand.Focus -> if (page != null) focus = !focus
            WorkspaceCommand.Save -> if (page != null) toggle(location ?: page)
            WorkspaceCommand.Preferences -> settings = true
            WorkspaceCommand.Shortcuts -> shortcuts = true
        }
    }
    val keyboard by rememberUpdatedState<(WorkspaceCommand) -> Unit>(::handle)
    LaunchedEffect(commands) { commands?.collect { keyboard(it) } }
    val rail = commands != null && wide && !focus && compare == null
    MaterialTheme(colorScheme = scheme, typography = type) {
        if (tabChooser) {
            // Exact rollback is available until the chooser closes.
            val openTrail = trail.toList()
            var undo by remember { mutableStateOf<(() -> Unit)?>(null) }
            fun saveTabsForUndo(closed: List<List<Page>>) {
                val prior = closedTabs
                if (tracking) closedTabs = closedTabs.push(closed)
                val before = parked
                val companion = other
                undo = {
                    closedTabs = prior
                    parked = before
                    trail.clear()
                    trail.addAll(openTrail)
                    other = companion
                    undo = null
                }
            }
            TabChooser(
                nav,
                page,
                parked,
                byId,
                { tabChooser = false },
                { newTab(null) },
                ::switchTab,
                { i ->
                    saveTabsForUndo(listOf(if (i < 0) openTrail else parked[i]))
                    if (i < 0) {
                        trail.clear()
                        if (parked.isNotEmpty()) {
                            trail.addAll(parked.first())
                            parked = parked.drop(1)
                        }
                    } else parked = parked.filterIndexed { j, _ -> i != j }
                    other = null
                },
                {
                    saveTabsForUndo((listOf(openTrail) + parked).filter { it.isNotEmpty() })
                    parked = emptyList()
                    trail.clear()
                    other = null
                },
                if (wide && page != null)
                    ({ i: Int ->
                        other = parked[i].last()
                        tabChooser = false
                    })
                else null,
                undo = undo,
                reopen = if (closedTabs.latest.isNotEmpty()) ::reopenTabs else null,
                merge = {
                    val retained = distinctTabs(openTrail, parked)
                    val unique = retained.toMutableSet()
                    saveTabsForUndo(parked.filterNot { unique.remove(it) })
                    parked = retained
                },
                hasCopies = distinctTabs(openTrail, parked).size < parked.size,
            )
        }
        Surface(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                if (rail) {
                    WorkspaceRail(
                        nav,
                        tabs,
                        if (page == null && active == null && query == null) tab else -1,
                        page,
                        parked,
                        byId,
                        ::destination,
                        ::switchTab,
                        ::handle,
                    )
                    VerticalDivider()
                }
                Box(
                    Modifier.weight(1f).fillMaxHeight().safeDrawingPadding(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.widthIn(
                                max =
                                    if (compare != null) 1480.dp
                                    else if (commands != null && page != null) 1200.dp
                                    else if (rail) 880.dp else 720.dp
                            )
                            .fillMaxSize()
                    ) {
                        val root = active == null && page == null && query == null
                        if (!focus || page == null)
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(start = 12.dp, end = 10.dp)
                                    .heightIn(min = 68.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (!root || tab >= STORAGE_TAB)
                                    Action(
                                        Icons.AutoMirrored.Outlined.ArrowBack,
                                        nav("Back"),
                                        ::back,
                                    )
                                when {
                                    page != null -> {
                                        Row(
                                            Modifier.weight(1f)
                                                .heightIn(min = 48.dp)
                                                .clickable(
                                                    role = Role.Button,
                                                    onClickLabel = nav("Reading tabs"),
                                                ) { tabChooser = true },
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                val source = byId[page.book]?.title
                                                Text(
                                                    if (wide && source != null) source else page.title,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = colors.primary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (wide && source != null && page.title != source)
                                                    Text(
                                                        page.title,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                            }
                                            if (compactReader)
                                                Icon(Icons.Outlined.ArrowDropDown, nav("Reading tabs"))
                                        }
                                        if (!compactReader) {
                                            IconButton(
                                                { tabChooser = true },
                                                Modifier.semantics {
                                                    contentDescription = nav("Reading tabs")
                                                },
                                            ) {
                                                val badgeDensity = androidx.compose.ui.platform.LocalDensity.current
                                                Box(
                                                    Modifier.size((24f * badgeDensity.fontScale).coerceIn(24f, 32f).dp)
                                                        .border(
                                                            1.8.dp,
                                                            colors.onSurface,
                                                            RoundedCornerShape(7.dp),
                                                        ),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        "${parked.size+1}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontSize = with(badgeDensity) { minOf(12f, 18.dp.toSp().value).sp },
                                                        lineHeight = with(badgeDensity) { minOf(16f, 24.dp.toSp().value).sp },
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        if (!compactReader) Action(
                                            Icons.Outlined.Fullscreen,
                                            nav("Focus mode"),
                                            { focus = true },
                                        )
                                        Action(
                                            Icons.Outlined.TextFields,
                                            nav("Reading preferences"),
                                            { settings = true },
                                        )
                                        if (!compactReader) Action(
                                            if (note(location ?: page).isBlank()) Icons.Outlined.Edit
                                            else Icons.Outlined.EditNote,
                                            nav("Article note"),
                                            { editing = location ?: page },
                                        )
                                        Mark(marked(location ?: page)) { toggle(location ?: page) }
                                        if (compactReader) {
                                            var more by remember(page) { mutableStateOf(false) }
                                            Box {
                                                Action(Icons.Outlined.MoreVert, "More reading options") { more = true }
                                                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                                    DropdownMenuItem(
                                                        text = { Text(nav("Article note")) },
                                                        leadingIcon = { Icon(Icons.Outlined.EditNote, null) },
                                                        onClick = {
                                                            more = false
                                                            editing = location ?: page
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(nav("Focus mode")) },
                                                        leadingIcon = { Icon(Icons.Outlined.Fullscreen, null) },
                                                        onClick = {
                                                            more = false
                                                            focus = true
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    query != null ->
                                        SearchBox(
                                            query!!,
                                            {
                                                query = it
                                                scope.launch { resultsScroll.scrollToItem(0) }
                                            },
                                            Modifier.weight(1f),
                                            focusSearch,
                                            focusRequest = focusRequest,
                                            hint = nav("Search your library"),
                                            voice = { platform.VoiceSearch(it) },
                                        )
                                    active != null -> {
                                        Heading(active.title, Modifier.weight(1f), 20)
                                        platform.ShareCollection(active)
                                        if (active.pages.isEmpty() || isDocumentId(active.id))
                                            Action(
                                                Icons.Outlined.DeleteOutline,
                                                "Remove archive",
                                                { confirm = true },
                                            )
                                    }
                                    tab == DOWNLOADS_TAB ->
                                        Heading(nav("Downloads"), Modifier.weight(1f), 25)
                                    tab == STORAGE_TAB ->
                                        Heading(nav("Storage"), Modifier.weight(1f), 25)
                                    else -> {
                                        if (tab == 0 && !rail) Logo()
                                        Heading(
                                            if (tab == 0 && !rail) "Folio" else tabs[tab].first,
                                            Modifier.weight(1f).padding(start = 8.dp),
                                            29,
                                        )
                                        if (!rail && (tab == 0 || tab == 2))
                                            Action(Icons.Outlined.Tab, nav("Reading tabs")) {
                                                tabChooser = true
                                            }
                                        if (!rail && tab == 1 && transfers != null)
                                            Action(
                                                Icons.Outlined.Download,
                                                nav("Downloads"),
                                                ::downloads,
                                            )
                                        if (tab == 3 && (history.isNotEmpty() || parked.isNotEmpty()))
                                            TextButton({ confirm = true }) { Text("Clear") }
                                        if (!rail)
                                            Action(
                                                Icons.Outlined.Settings,
                                                nav("Preferences"),
                                                { settings = true },
                                            )
                                        if (!rail && tab == 0 && pick != null)
                                            IconButton(
                                                pick,
                                                Modifier.padding(start = 6.dp, end = 8.dp)
                                                    .size(42.dp)
                                                    .background(colors.primary, CircleShape),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Add,
                                                    platform.openFileLabel,
                                                    tint = colors.surface,
                                                )
                                            }
                                    }
                                }
                            }
                        if (transfers != null && root && tab != DOWNLOADS_TAB)
                            TransferBar(transfers, ::downloads)
                        Box(
                            Modifier.weight(1f)
                                .destinationMotion(
                                    ScreenPosition(tab, active?.id, query != null, trail.size)
                                )
                        ) {
                            when {
                                page != null ->
                                    key(page) {
                                        CompositionLocalProvider(
                                            LocalNewTab provides { p -> newTab(p) }
                                        ) {
                                            Row(Modifier.fillMaxSize()) {
                                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                                    CompositionLocalProvider(
                                                        LocalDocumentLocation provides reportLocation,
                                                        LocalDocumentText provides documentText,
                                                        LocalPassageNotes provides PassageNotes(note(location ?: page)) { draft ->
                                                            incomingDraft = draft
                                                            editing = location ?: page
                                                        },
                                                    ) {
                                                        Column(Modifier.fillMaxSize()) {
                                                            platform.ReaderBar(page, documentText.value)
                                                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                                                ReadingPane(
                                                                    page, platform, zoom, night, design, serif, focus, ::open,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                if (compare != null) {
                                                    VerticalDivider()
                                                    Column(Modifier.weight(1f).fillMaxHeight()) {
                                                        Row(
                                                            verticalAlignment =
                                                                Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                compare.title,
                                                                Modifier.weight(1f)
                                                                    .padding(horizontal = 16.dp),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            IconButton({ other = null }) {
                                                                Icon(
                                                                    Icons.Outlined.Close,
                                                                    "Close comparison",
                                                                )
                                                            }
                                                        }
                                                        ReadingPane(
                                                            compare,
                                                            platform,
                                                            zoom,
                                                            night,
                                                            design,
                                                            serif,
                                                            false,
                                                            { other = it },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (focus)
                                            IconButton(
                                                { focus = false },
                                                Modifier.align(Alignment.BottomEnd)
                                                    .padding(12.dp)
                                                    .background(
                                                        colors.surfaceVariant.copy(alpha = .94f),
                                                        CircleShape,
                                                    ),
                                            ) {
                                                Icon(
                                                    Icons.Outlined.FullscreenExit,
                                                    "Exit focus mode",
                                                )
                                            }
                                    }
                                query != null ->
                                    Results(
                                        platform,
                                        active?.let { listOf(it) } ?: books,
                                        query!!,
                                        resultsScroll,
                                        searchSession,
                                        personalState,
                                        comparison,
                                        { comparison = it },
                                        { term, selected ->
                                            val before = saved
                                            val currentNotes = notes
                                            val names = previousSources
                                            withContext(NonCancellable) {
                                                val next = withContext(Dispatchers.Default) {
                                                    saveComparison(term, selected, before, currentNotes, byId,
                                                        names, platform::commitNotebook)
                                                }
                                                saved = next.pages
                                                notes = next.notes
                                                previousSources = next.sources
                                                next.added
                                            }
                                        },
                                        if (active == null) searchBook else null,
                                        { searchBook = it },
                                        onlyCollections,
                                        { onlyCollections = it },
                                        savedKeys,
                                        saved,
                                        annotations,
                                        { editing = it },
                                        { toggle(it) },
                                        if (tracking)
                                            history
                                                .filter {
                                                    it.book in byId &&
                                                        (active == null || it.book == active.id)
                                                }
                                                .take(4)
                                        else emptyList(),
                                        {
                                            book = it
                                            query = null
                                        },
                                        ::open,
                                    )
                                active != null -> {
                                    val recent =
                                        remember(active, history, tracking) {
                                            if (tracking)
                                                history.filter { it.book == active.id }.take(4)
                                            else emptyList()
                                        }
                                    val within =
                                        remember(active, saved) {
                                            saved.filter { it.book == active.id }
                                        }
                                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                                        item {
                                            SearchBox(
                                                "",
                                                null,
                                                Modifier.padding(horizontal = 20.dp),
                                                hint = "Search this collection",
                                                click = { query = "" },
                                            )
                                        }
                                        item {
                                            platform.CollectionTools(active)
                                            val lead =
                                                recent.firstOrNull()
                                                    ?: active.pages.firstOrNull()
                                                    ?: Page(
                                                        active.id,
                                                        "",
                                                        if (active.isOfflineMap) active.title
                                                        else "Main page",
                                                    )
                                            CollectionBanner(
                                                active,
                                                lead,
                                                recent.isNotEmpty(),
                                                platform.supportsDownloads,
                                                { open(lead) },
                                            ) {
                                                scope.launch {
                                                    val p =
                                                        if (active.pages.isEmpty())
                                                            platform.random(active)
                                                        else active.pages.random()
                                                    p?.let(::open)
                                                        ?: snack.showSnackbar(
                                                            "No random article available"
                                                        )
                                                }
                                            }
                                        }
                                        if (active.pages.isNotEmpty()) {
                                            item { ShelfHeading(if (isDocumentId(active.id)) "Pages" else "In this guide") }
                                            items(active.pages) { p ->
                                                Entry(
                                                    p.title,
                                                    p.body.substringBefore('.'),
                                                    Icons.AutoMirrored.Outlined.Article,
                                                ) {
                                                    open(p)
                                                }
                                            }
                                        } else if (recent.isNotEmpty())
                                            item {
                                                Entry(
                                                    if (active.isOfflineMap) "Open map"
                                                    else "Open main page",
                                                    active.info,
                                                    Icons.Outlined.Home,
                                                ) {
                                                    open(
                                                        Page(
                                                            active.id,
                                                            "",
                                                            if (active.isOfflineMap) active.title
                                                            else "Main page",
                                                        )
                                                    )
                                                }
                                            }
                                        if (picks.isNotEmpty()) {
                                            item {
                                                Row(
                                                    Modifier.fillMaxWidth()
                                                        .padding(
                                                            start = 20.dp,
                                                            end = 12.dp,
                                                            top = 12.dp,
                                                        ),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Heading("Discover", Modifier.weight(1f), 20)
                                                    TextButton({ shuffle++ }) {
                                                        Icon(
                                                            Icons.Outlined.Refresh,
                                                            null,
                                                            Modifier.size(18.dp),
                                                        )
                                                        Text(" New picks")
                                                    }
                                                }
                                            }
                                            items(picks) { p ->
                                                Row(
                                                    Modifier.fillMaxWidth()
                                                        .padding(start = 20.dp, end = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        p.title,
                                                        Modifier.weight(1f)
                                                            .clickable { open(p) }
                                                            .padding(vertical = 15.dp),
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        fontWeight = FontWeight.Medium,
                                                    )
                                                    Mark(marked(p)) { toggle(p) }
                                                }
                                            }
                                        }
                                        if (within.isNotEmpty()) {
                                            item { ShelfHeading("Saved here  ·  " + within.size) }
                                            items(within) { p ->
                                                Entry(
                                                    p.title,
                                                    note(p).ifBlank { active.title },
                                                    Icons.Outlined.Bookmark,
                                                ) {
                                                    open(p)
                                                }
                                            }
                                        }
                                        if (recent.size > 1) {
                                            item { ShelfHeading("Recently read") }
                                            items(recent.drop(1)) { p ->
                                                Entry(
                                                    p.title,
                                                    active.title,
                                                    Icons.Outlined.History,
                                                ) {
                                                    open(p)
                                                }
                                            }
                                        }
                                    }
                                }
                                tab == 0 -> {
                                    var pins by remember {
                                        mutableStateOf(platform.read("pins").orEmpty().lineSequence().filter { it.isNotBlank() }.toSet())
                                    }
                                    fun togglePin(id: String) {
                                        pins = if (id in pins) pins - id else pins + id
                                        platform.write("pins", pins.joinToString("\n"))
                                        if (pins.isEmpty() && shelfKind == ShelfKind.Pinned) shelfKind = ShelfKind.All
                                    }
                                    val shelf = catalogWork(books.size, books, pins, shelfKind) { check ->
                                        libraryShelf(books, pins, shelfKind, check)
                                    }
                                    val visible = shelf?.books.orEmpty()
                                    LazyColumn(
                                        state = libraryScroll,
                                        contentPadding =
                                            PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                    ) {
                                        item {
                                            SearchBox(
                                                "",
                                                null,
                                                Modifier.fillMaxWidth(),
                                                hint = nav("Search your library"),
                                                click = { query = "" },
                                            )
                                            platform.LibraryRecovery(scope)
                                        }
                                        val current = history.firstOrNull { p -> p.book in byId }
                                        val featured = current ?: guides.first().pages.first()
                                        item {
                                            Feature(
                                                featured,
                                                current != null,
                                                marked(featured),
                                                { toggle(featured) },
                                                { open(featured) },
                                            )
                                        }
                                        item {
                                            Row(
                                                Modifier.fillMaxWidth()
                                                    .padding(top = 20.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Heading(nav("My collections"), Modifier.weight(1f))
                                                if (rail)
                                                    Action(
                                                        if (gallery) Icons.Outlined.ViewList
                                                        else Icons.Outlined.GridView,
                                                        if (gallery) "Show as list"
                                                        else "Show as grid",
                                                    ) {
                                                        gallery = !gallery
                                                        platform.write(
                                                            "desktop-grid",
                                                            gallery.toString(),
                                                        )
                                                    }
                                                TextButton({ tab = 1 }) {
                                                    Text("Explore")
                                                    Icon(
                                                        Icons.AutoMirrored.Outlined
                                                            .KeyboardArrowRight,
                                                        null,
                                                        Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                        if (shelf == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                                        else if (shelf.counts.size > 1) item {
                                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                shelf.counts.forEach { (kind, count) ->
                                                    FilterChip(shelf.selected == kind, { shelfKind = kind },
                                                        { Text("${kind.label}  $count") }, shape = CircleShape,
                                                        modifier = Modifier.heightIn(min = 48.dp))
                                                }
                                            }
                                        }
                                        if (rail && gallery) {
                                            val columns = 2
                                            items((visible.size + columns - 1) / columns) { index ->
                                                Row(
                                                    Modifier.fillMaxWidth()
                                                        .padding(vertical = 7.dp),
                                                    horizontalArrangement =
                                                        Arrangement.spacedBy(16.dp),
                                                ) {
                                                    repeat(columns) { column ->
                                                        val b =
                                                            visible.getOrNull(
                                                                index * columns + column
                                                            )
                                                        if (b == null) Spacer(Modifier.weight(1f))
                                                        else
                                                            LibraryTile(b, Modifier.weight(1f), b.id in pins, { togglePin(b.id) }) {
                                                                book = b
                                                            }
                                                    }
                                                }
                                            }
                                        } else
                                            items(visible, key = { it.id }) { b ->
                                                Collection(b, b.id in pins, { togglePin(b.id) }) { book = b }
                                            }
                                    }
                                }
                                tab == STORAGE_TAB ->
                                    screens.SaveableStateProvider("storage") {
                                        StorageScreen(
                                            platform,
                                            archives,
                                            { book = it },
                                            ::downloads,
                                        )
                                    }
                                tab == DOWNLOADS_TAB && transfers != null ->
                                    DownloadCenter(transfers, archives, { book = it }, { tab = 1 })
                                tab == 1 ->
                                    screens.SaveableStateProvider("explore") {
                                        CompositionLocalProvider(LocalCatalogLanguage provides nav) {
                                            Explore(platform, platform.supportsDownloads)
                                        }
                                    }
                                else -> {
                                    val journal = tab == 2
                                    val source = if (journal) saved else history
                                    val notebook = prepareNotebook(source, byId, previousSources, annotations, !journal)
                                    val scroll = if (journal) savedScroll else historyScroll
                                    key(journal) {
                                        Notebook(
                                            platform,
                                            notebook,
                                            !journal,
                                            tracking,
                                            if (journal) savedQuery else historyQuery,
                                            if (journal) savedFilter else historyFilter,
                                            { value ->
                                                if (journal) savedQuery = value
                                                else historyQuery = value
                                                scope.launch { scroll.scrollToItem(0) }
                                            },
                                            { value ->
                                                if (journal) savedFilter = value
                                                else historyFilter = value
                                                scope.launch { scroll.scrollToItem(0) }
                                            },
                                            scroll,
                                            ::open,
                                            { editing = it },
                                            savedKeys,
                                            { toggle(it) },
                                            { tab = 0 },
                                            { settings = true },
                                        )
                                    }
                                }
                            }
                        }
                        if (!rail && root && tab < STORAGE_TAB) {
                            HorizontalDivider(color = colors.outlineVariant)
                            NavigationBar(
                                containerColor = colors.surface,
                                windowInsets = WindowInsets(0),
                            ) {
                                tabs.forEachIndexed { i, (label, icon) ->
                                    NavigationBarItem(
                                        tab == i,
                                        { tab = i },
                                        { Icon(icon, null) },
                                        label = { Text(label) },
                                        colors =
                                            NavigationBarItemDefaults.colors(
                                                selectedIconColor = colors.primary,
                                                selectedTextColor = colors.primary,
                                                indicatorColor = colors.primary.copy(.12f),
                                            ),
                                    )
                                }
                            }
                        }
                    }
                    SnackbarHost(
                        snack,
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 86.dp),
                    )
                }
            }
        }
        editing?.let { target ->
            var field by rememberSaveable(target, stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver) {
                val initialText = incomingDraft ?: note(target)
                mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initialText, TextRange(initialText.length)))
            }
            val draft = field.text
            var saving by remember(target) { mutableStateOf(false) }
            var saveError by remember(target) { mutableStateOf<String?>(null) }
            var deleting by remember(target) { mutableStateOf(false) }
            fun commitDraft(delete: Boolean = false, restore: Boolean = false) {
                if (saving) return
                saving = true
                saveError = null
                deleting = delete
                val previous = note(target)
                val before = saved
                val beforeNotes = notes
                val sources = previousSources
                val booksAtSave = byId
                val bookmarked = (target.book to target.path) in savedKeys
                scope.launch {
                    try {
                        val next = withContext(Dispatchers.Default) {
                            val updatedNotes = if (delete)
                                beforeNotes.filterNot { it.book == target.book && it.path == target.path }
                            else beforeNotes.updated(target.copy(title = if (restore) draft else draft.trim()))
                            if (bookmarked || delete) {
                                platform.commitNotebook(NotebookSnapshot.notesOnly(updatedNotes))
                                Triple(before, updatedNotes, sources)
                            } else {
                                val pages = listOf(target) + before
                                val names = savedSources(pages, booksAtSave, sources)
                                platform.commitNotebook(NotebookSnapshot(pages, updatedNotes, names))
                                Triple(pages, updatedNotes, names)
                            }
                        }
                        saved = next.first
                        notes = next.second
                        previousSources = next.third
                        editing = null
                        if (delete) offerNoteUndo(target, previous)
                    } catch (failure: Exception) {
                        if (failure is CancellationException) throw failure
                        saveError = if (delete) "Couldn’t delete. Your saved note is unchanged."
                            else "Couldn’t save. Check available storage and try again."
                    } finally {
                        saving = false
                    }
                }
            }
            var tooLarge by remember(target) { mutableStateOf(false) }
            LaunchedEffect(target) {
                incomingDraft = null
                if (restoringNote) {
                    restoringNote = false
                    commitDraft(restore = true)
                }
            }
            var discarding by rememberSaveable(target) { mutableStateOf(false) }
            fun cancelEdit() {
                if (saving) return
                if (draft == note(target)) editing = null else discarding = true
            }
            val density = androidx.compose.ui.platform.LocalDensity.current
            val availableHeight = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height -
                WindowInsets.ime.getBottom(density)
            val compactEditor = availableHeight < with(density) { 480.dp.roundToPx() }
            if (discarding)
                AlertDialog(
                    { discarding = false },
                    title = { Text("Discard changes?") },
                    text = { Text("Your latest edits haven’t been saved.") },
                    confirmButton = {
                        TextButton({ editing = null }) { Text("Discard", color = colors.error) }
                    },
                    dismissButton = { TextButton({ discarding = false }) { Text("Keep editing") } },
                )
            else
                AlertDialog(
                    ::cancelEdit,
                    title = if (compactEditor) null else {
                        { Text(target.notebookTitle(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            OutlinedTextField(
                                value = field,
                                readOnly = saving,
                                onValueChange = {
                                    if (it.text != draft) {
                                        tooLarge = it.text.length > NOTE_LIMIT * 2 && it.text.length > draft.length
                                    }
                                    if (!tooLarge || it.text == draft) field = it
                                },
                                isError = tooLarge || draft.length > NOTE_LIMIT,
                                supportingText = {
                                    if (tooLarge) Text("Text too long. Your draft is unchanged.")
                                    else if (draft.length > NOTE_LIMIT)
                                        Text("Remove ${draft.length - NOTE_LIMIT} characters to save")
                                    else Text("${draft.length} / $NOTE_LIMIT")
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text(
                                        if (compactEditor) "Private note · ${target.notebookTitle()}" else "Private note",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                minLines = if (compactEditor) 1 else 3,
                                maxLines = if (compactEditor) 4 else 8,
                            )
                            saveError?.let { message ->
                                Text(
                                    message,
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    color = colors.error,
                                )
                            }
                            if (!compactEditor) Text(
                                "Saved on this device with your bookmark. Use #tags to group notes.",
                                Modifier.padding(top = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (!saving && note(target).isNotBlank())
                                TextButton({ commitDraft(delete = true) }) {
                                    Text("Delete note", color = colors.error)
                                }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            { commitDraft() },
                            enabled = !saving && draft.isNotBlank() && draft.length <= NOTE_LIMIT,
                        ) {
                            Text(if (!saving) "Save note" else if (deleting) "Deleting…" else "Saving…")
                        }
                    },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = !compactEditor),
                    dismissButton = { TextButton(::cancelEdit, enabled = !saving) { Text("Cancel") } },
                )
        }
        if (about) Notices(notices) { about = false }
        fun updateTracking(enabled: Boolean) {
            if (!enabled) {
                parked = emptyList()
                platform.write("reading-tabs", "")
            }
            tracking = enabled
            platform.write("track", enabled.toString())
        }
        if (confirmPause && settings) {
            AlertDialog(
                onDismissRequest = { confirmPause = false },
                title = { Text("Pause reading history?") },
                text = {
                    Text("This closes ${parked.size} open ${if (parked.size == 1) "tab" else "tabs"}. " +
                        "Past visits, bookmarks and notes will stay in Folio.")
                },
                confirmButton = {
                    TextButton({
                        updateTracking(false)
                        confirmPause = false
                    }) { Text("Pause and close") }
                },
                dismissButton = { TextButton({ confirmPause = false }) { Text(nav("Cancel")) } },
            )
        } else if (shortcuts) KeyboardShortcuts { shortcuts = false }
        else if (settings && !about && page != null)
            ReadingSheet(
                platform,
                nav,
                design,
                dark,
                serif,
                zoom,
                ::closeSettings,
                {
                    val document = documentText.value
                    when {
                        page.body.isNotBlank() -> page.body
                        document != null && document.unavailable == null -> document.load()
                        document != null -> ""
                        else -> platform.excerpt(page)
                    }
                },
                { platform.ReaderActions(page, documentText.value) },
            ) { new, classic, size ->
                design = new
                serif = classic
                zoom = size
                platform.write("design", new.encode())
                platform.write("serif", "$classic")
                platform.write("zoom", "$size")
                closeSettings()
            }
        else if (settings && !about)
            AlertDialog(
                ::closeSettings,
                title = { Text(nav("Reading preferences")) },
                text = {
                    Column(Modifier.preferenceScroll(rememberScrollState())) {
                        if (commands != null) TextButton({ shortcuts = true }) { Text("Keyboard shortcuts · F1") }
                        PreferenceHeading("Navigation")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Navigation.entries.forEach { option ->
                                FilterChip(
                                    nav == option,
                                    {
                                        nav = option
                                        platform.write("navigation", option.name)
                                    },
                                    { Text(option.label) },
                                )
                            }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 14.dp))
                        platform.NotebookTools(
                            saved,
                            notes,
                            savedSources(saved, byId, previousSources),
                        ) { marks, annotations, names ->
                            val nextSources = names + previousSources
                            val nextSaved = (saved + marks).distinctBy { it.book to it.path }
                            // The review can add notes or append to the reviewed local text.
                            // Keep any edit made since the review opened.
                            val current = notes.associateBy { it.book to it.path }
                            val approved = annotations.filter { incoming ->
                                val local = current[incoming.book to incoming.path]
                                local == null || (incoming.title.length <= NOTE_LIMIT &&
                                    incoming.title.startsWith(local.title + "\n\n"))
                            }
                            val nextNotes = (approved + notes).distinctBy { it.book to it.path }
                            withContext(NonCancellable) {
                                withContext(Dispatchers.Default) {
                                    platform.commitNotebook(NotebookSnapshot(nextSaved, nextNotes, nextSources))
                                }
                                previousSources = nextSources
                                saved = nextSaved
                                notes = nextNotes
                            }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 14.dp))
                        PreferenceSwitch(
                            nav("Remember history"),
                            tracking,
                            if (tracking) "Turning off history closes other tabs. Past visits stay until you clear them."
                            else "History is paused. New visits won’t appear in History.",
                        ) {
                            if (!it && parked.isNotEmpty()) confirmPause = true
                            else updateTracking(it)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 14.dp))
                        PreferenceHeading("Appearance")
                        PreferenceSwitch(nav("Dark mode"), dark) {
                            dark = it
                            platform.write("dark", it.toString())
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(true, false).forEach { useSerif ->
                                FilterChip(
                                    serif == useSerif,
                                    {
                                        serif = useSerif
                                        platform.write("serif", "$serif")
                                    },
                                    {
                                        Text(
                                            if (useSerif) "Serif" else "Sans serif",
                                            fontFamily =
                                                if (useSerif) FontFamily.Serif
                                                else LocalInterface.current,
                                        )
                                    },
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Text size · $zoom%", Modifier.weight(1f))
                            TextButton(
                                {
                                    zoom = 100
                                    platform.write("zoom", "100")
                                },
                                enabled = zoom != 100,
                            ) {
                                Text("Reset")
                            }
                        }
                        Slider(
                            zoom.toFloat(),
                            { zoom = it.toInt() },
                            modifier =
                                Modifier.semantics {
                                    contentDescription = "Text size"
                                    stateDescription = "$zoom%"
                                },
                            valueRange = 80f..180f,
                            steps = 9,
                            onValueChangeFinished = { platform.write("zoom", "$zoom") },
                        )
                        Text(
                            "The night sky",
                            Modifier.fillMaxWidth()
                                .clip(rounded)
                                .background(colors.surfaceVariant)
                                .padding(16.dp),
                            lineHeight = (zoom * .305f).sp,
                            fontFamily = if (serif) FontFamily.Serif else LocalInterface.current,
                            fontSize = (zoom * .19f).sp,
                        )
                    }
                },
                dismissButton = {
                    if (notices.isNotEmpty())
                        TextButton({ about = true }) { Text("Privacy & licenses") }
                },
                confirmButton = { TextButton(::closeSettings) { Text("Done") } },
            )
        if (confirm) {
            var working by remember { mutableStateOf(false) }
            var erase by remember(active?.id) { mutableStateOf(false) }
            val count = saved.count { it.book == active?.id }
            AlertDialog(
                { if (!working) confirm = false },
                title = { Text(if (active != null) "Remove this archive?" else "Clear history?") },
                text = {
                    if (active == null) {
                        Text(
                            "This clears past visits and reading positions and closes other tabs. Saved articles and notes will stay."
                        )
                    } else
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text(platform.removalDescription(active))
                            if (count > 0) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(top = 12.dp)
                                        .toggleable(
                                            value = erase,
                                            enabled = !working,
                                            role = androidx.compose.ui.semantics.Role.Checkbox,
                                            onValueChange = { erase = it },
                                        )
                                        .heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(erase, null)
                                    Text(
                                        "Also delete bookmarks and notes",
                                        Modifier.padding(start = 12.dp),
                                    )
                                }
                                Text(
                                    if (erase)
                                        "Permanently delete " +
                                            clipCount(count) +
                                            " and associated notes."
                                    else
                                        "Keep " +
                                            clipCount(count) +
                                            " in Saved. Notes remain editable without the collection.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (erase) colors.error else colors.onSurfaceVariant,
                                )
                            }
                        }
                },
                confirmButton = {
                    TextButton(
                        enabled = !working,
                        onClick = {
                            working = true
                            scope.launch {
                                if (active != null) {
                                    if (!platform.remove(active)) {
                                        confirm = false
                                        return@launch
                                    }
                                    book = null
                                    if (erase) {
                                        notes = notes.filterNot { it.book == active.id }
                                        platform.write("notes", notes.encode())
                                        saved = saved.filterNot { it.book == active.id }
                                        platform.write("saved", saved.encode())
                                    }
                                }
                                closedTabs = ClosedTabs()
                                parked =
                                    if (active == null) emptyList()
                                    else
                                        parked
                                            .map { stack -> stack.filterNot { it.book == active.id } }
                                            .filter { it.isNotEmpty() }
                                if (active == null) platform.clearReadingPositions()
                                history = history.filter { active != null && it.book != active.id }
                                platform.write("history", history.encode())
                                confirm = false
                            }
                        },
                    ) {
                        Text(if (working) "Removing…" else if (active != null) "Remove" else "Clear")
                    }
                },
                dismissButton = {
                    TextButton({ confirm = false }, enabled = !working) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun PreferenceHeading(label: String) {
    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun PreferenceSwitch(
    label: String,
    checked: Boolean,
    detail: String? = null,
    change: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(label, Modifier.weight(1f))
            Switch(checked, onCheckedChange = null)
        }
        if (detail != null)
            Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun Logo() {
    Canvas(
        Modifier.padding(start = 8.dp)
            .size(36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xff103c33))
    ) {
        val u = size.width / 100f
        drawCircle(Color(0xffff945a), 21 * u, Offset(50 * u, 45 * u))
        for (side in listOf(-1, 1)) {
            fun x(distance: Int) = (50 + side * distance) * u
            fun leaf(top: Int, inner: Int, bottom: Int, edge: Int) =
                Path().apply {
                    moveTo(x(33), top * u)
                    quadraticTo(x(15), (top + 2) * u, x(2), inner * u)
                    lineTo(x(2), bottom * u)
                    quadraticTo(x(15), (edge + 2) * u, x(33), edge * u)
                    close()
                }
            drawPath(leaf(39, 53, 74, 62), Color(0xff103c33))
            drawPath(leaf(43, 57, 69, 57), Color(0xfffff7df))
            drawPath(leaf(62, 74, 80, 70), Color(0xff83deb5))
        }
        drawRect(
            Color(0xff103c33),
            Offset(48 * u, 53 * u),
            androidx.compose.ui.geometry.Size(4 * u, 20 * u),
        )
    }
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier, size: Int = 22) {
    Text(
        text,
        modifier.semantics { heading() },
        fontSize = size.sp,
        fontFamily = if (size >= 22) LocalDisplay.current else LocalInterface.current,
        letterSpacing = (-.7).sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Action(image: ImageVector, label: String, click: () -> Unit) {
    IconButton(click) { Icon(image, label) }
}

@Composable
private fun Mark(selected: Boolean, click: () -> Unit) {
    IconButton(click) {
        Icon(
            if (selected) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
            if (selected) "Unsave" else "Save",
            Modifier.selectionMotion(selected),
        )
    }
}

@Composable
private fun Feature(p: Page, resume: Boolean, marked: Boolean, save: () -> Unit, open: () -> Unit) {
    Box(
        Modifier.padding(top = 20.dp)
            .fillMaxWidth()
            .heightIn(min = 200.dp)
            .clip(rounded)
            .clickable(onClick = open)
    ) {
        Landscape(
            if (p.book in listOf("earth", "past", "sea")) p.book else "sky",
            Modifier.matchParentSize(),
            true,
        )
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.padding(21.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (resume) Icons.Outlined.History else Icons.Outlined.AutoAwesome,
                        null,
                        Modifier.size(17.dp),
                        tint = Color(0xffffdeaa),
                    )
                    Text(
                        if (resume) "Continue reading" else "Featured read",
                        Modifier.padding(start = 7.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    p.title,
                    Modifier.fillMaxWidth(.78f).padding(top = 20.dp, bottom = 20.dp),
                    fontSize = 31.sp,
                    lineHeight = 35.sp,
                    fontFamily = LocalDisplay.current,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.background(Color.White, CircleShape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (resume) "Resume" else "Read article",
                        color = Color(0xff102e29),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowForward,
                        null,
                        Modifier.padding(start = 8.dp).size(17.dp),
                        tint = Color(0xff102e29),
                    )
                }
            }
            IconButton(
                save,
                Modifier.align(Alignment.TopEnd)
                    .padding(10.dp)
                    .background(Color.Black.copy(.2f), CircleShape),
            ) {
                Icon(
                    if (marked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                    if (marked) "Unsave" else "Save",
                )
            }
        }
    }
}

@Composable
private fun ShelfHeading(title: String) =
    Heading(title, Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp), 20)

internal val Book.isOfflineMap
    get() = pages.isEmpty() && "Offline map" in info.split(" · ")

@Composable
private fun CollectionBanner(
    book: Book,
    lead: Page,
    resume: Boolean,
    random: Boolean,
    open: () -> Unit,
    shuffle: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(20.dp, 16.dp).clip(rounded)) {
        val cover =
            if (book.isOfflineMap) "maps"
            else if (book.pages.isNotEmpty()) book.id else topicCover(book.title) ?: "library"
        Landscape(cover, Modifier.matchParentSize(), true)
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(Color(0xdd092b26), Color(0x3010312b))))
                .padding(20.dp)
        ) {
            Text(book.info, fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Medium)
            Text(
                if (resume || book.pages.isNotEmpty()) lead.title else book.title,
                Modifier.padding(top = 18.dp, bottom = 20.dp).fillMaxWidth(.86f),
                color = Color.White,
                fontFamily = LocalDisplay.current,
                fontSize = 29.sp,
                lineHeight = 34.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    open,
                    Modifier.weight(1f, false),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xff102e29),
                        ),
                ) {
                    Text(
                        if (resume) "Resume"
                        else if (book.isOfflineMap) "Open map"
                        else if (book.pages.isEmpty()) "Open main page" else "Start reading"
                    )
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowForward,
                        null,
                        Modifier.padding(start = 8.dp).size(17.dp),
                    )
                }
                if (random || book.pages.isNotEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    IconButton(
                        shuffle,
                        Modifier.background(Color.Black.copy(alpha = .42f), CircleShape),
                    ) {
                        Icon(Icons.Outlined.Shuffle, "Surprise me", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryTile(book: Book, modifier: Modifier, pinned: Boolean, pin: () -> Unit, open: () -> Unit) {
    Surface(open, modifier = modifier, shape = rounded, color = colors.surfaceContainerLow) {
        Column {
            ShelfCover(book, pinned, pin)
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {

                Column(Modifier.weight(1f)) {
                    Text(
                        book.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        book.info,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = colors.primary)
            }
        }
    }
}

@Composable
private fun Collection(book: Book, pinned: Boolean, pin: () -> Unit, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = click).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (book.isOfflineMap) Landscape("maps", Modifier.size(58.dp).clip(rounded))
        else if (book.pages.isEmpty()) ArchiveMark(book.title, 58)
        else Landscape(book.id, Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)), false)
        Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
            Text(
                book.title,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(book.info, color = colors.onSurfaceVariant, fontSize = 13.sp)
                Icon(
                    Icons.Outlined.OfflinePin,
                    "Available offline",
                    Modifier.padding(start = 7.dp).size(15.dp),
                    tint = Color(0xff269779),
                )
            }
        }
        ShelfPin(book, pinned, pin)
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun Entry(title: String, detail: String, icon: ImageVector, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = click).padding(20.dp, 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.primary)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(
                detail,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(30.dp), contentAlignment = Alignment.Center) {
        Text(text, color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun SearchBox(
    value: String,
    change: ((String) -> Unit)?,
    modifier: Modifier,
    focus: Boolean = false,
    hint: String = "Search your library",
    voice: @Composable ((String) -> Unit) -> Unit = {},
    focusRequest: Int = 0,
    click: () -> Unit = {},
) {
    val shell = modifier.clip(CircleShape).background(colors.surfaceVariant).heightIn(min = 54.dp)
    if (change == null) {
        Row(
            shell.clickable(role = Role.Button, onClick = click).padding(horizontal = 17.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, tint = colors.onSurfaceVariant)
            Text(hint, Modifier.weight(1f).padding(start = 12.dp), color = colors.onSurfaceVariant)
        }
        return
    }
    // Keep the whole visible search surface inside the text field's input target.
    val requester = remember { FocusRequester() }
    val manager = androidx.compose.ui.platform.LocalFocusManager.current
    val state = rememberTextFieldState(value)
    val handler by rememberUpdatedState(change)
    LaunchedEffect(state) {
        var last = value
        snapshotFlow { state.text.toString() }
            .collect {
                if (it != last) {
                    last = it
                    handler(it)
                }
            }
    }
    BasicTextField(
        state = state,
        modifier = shell.focusRequester(requester).semantics { contentDescription = hint },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions =
            androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Search
            ),
        onKeyboardAction = { manager.clearFocus() },
        textStyle =
            TextStyle(
                color = colors.onSurface,
                fontSize = 16.sp,
                fontFamily = LocalInterface.current,
            ),
        cursorBrush = SolidColor(colors.primary),
        decorator = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 17.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, null, tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(start = 12.dp)) {
                    if (state.text.isEmpty())
                        Text(
                            hint,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    inner()
                }
                if (state.text.isEmpty()) voice { state.setTextAndPlaceCursorAtEnd(it) }
                if (state.text.isNotEmpty())
                    Action(
                        Icons.Outlined.Close,
                        "Clear search",
                        {
                            state.setTextAndPlaceCursorAtEnd("")
                            requester.requestFocus()
                        },
                    )
            }
        },
    )
    LaunchedEffect(focusRequest) { if (focus) requester.requestFocus() }
}

@Composable
private fun SearchLead(
    platform: Platform,
    page: Page,
    source: String,
    query: String,
    marked: Boolean,
    toggle: () -> Unit,
    open: (Page) -> Unit,
) {
    var fallback by remember(page.book, page.path) { mutableStateOf("") }
    var photo by remember(page.book, page.path) { mutableStateOf<ImageBitmap?>(null) }
    val snippet = page.matchText.ifBlank { fallback }
    LaunchedEffect(page.book, page.path, page.matchText) {
        if (snippet.isBlank()) {
            delay(105)
            fallback = platform.excerpt(page)
        }
    }
    LaunchedEffect(page.book, page.path) {
        delay(235)
        photo = platform.cover(page)
    }
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(rounded)
            .background(colors.primary.copy(alpha = .09f))
            .clickable(onClickLabel = "Open article") { open(page.openSearchResult(query)) }
            .padding(start = 18.dp, top = 8.dp, end = 12.dp, bottom = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                source,
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Mark(marked, toggle)
        }
        photo?.let {
            Image(
                it,
                null,
                Modifier.fillMaxWidth()
                    .padding(end = 6.dp, bottom = 6.dp)
                    .height(120.dp)
                    .clip(RoundedCornerShape(15.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
        Text(
            highlight(page.title, query),
            Modifier.padding(top = 5.dp),
            fontFamily = LocalDisplay.current,
            fontSize = 24.sp,
            lineHeight = 29.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (snippet.isNotBlank())
            Text(
                rememberSearchExcerpt(snippet, query, before = 24),
                Modifier.fillMaxWidth().openPreview(page, query, snippet, open).padding(top = 6.dp),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant,
            )
    }
}

private class SearchSession {
    val documents = mutableStateOf(false)
    val expanded = mutableStateOf(false)
    val pageOffset = mutableStateOf<Int?>(null)
    val visible = mutableIntStateOf(120)
    val notesVisible = mutableIntStateOf(2)
    val revision = mutableIntStateOf(0)
    var ranked: Batch? = null
    var page: Batch? = null

    fun invalidate() {
        ranked = null
        page = null
        pageOffset.value = null
        revision.intValue++
    }
}

@Composable
private fun Results(
    platform: Platform,
    books: List<Book>,
    query: String,
    scroll: LazyListState,
    session: SearchSession,
    personalState: MutableState<List<PersonalHit>?>,
    comparison: ComparisonSession?,
    setComparison: (ComparisonSession?) -> Unit,
    saveSelection: suspend (String, List<Page>) -> Int,
    searchBook: String?,
    choose: (String?) -> Unit,
    onlyCollections: Boolean,
    setCollections: (Boolean) -> Unit,
    savedKeys: Set<Pair<String, String>>,
    saved: List<Page>,
    annotations: Map<Pair<String, String>, Page>,
    editNote: (Page) -> Unit,
    toggle: (Page) -> Unit,
    recent: List<Page>,
    select: (Book) -> Unit,
    open: (Page) -> Unit,
) {
    val titles = remember(books) { books.associate { it.id to it.title } }
    val scoped = remember(books, searchBook) { books.firstOrNull { it.id == searchBook } }
    val allSources = scoped?.let { listOf(it) } ?: books
    val searchable = remember(allSources, platform.supportsPdfSearch) {
        if (platform.supportsPdfSearch) allSources
        else allSources.filterNot { it.id.startsWith("link-doc-") && it.info.endsWith("PDF") }
    }
    val linkedCount = remember(searchable) { searchable.count { it.id.startsWith("link-doc-") } }
    var includeDocuments by session.documents
    val sources = remember(searchable, includeDocuments) {
        if (linkedCount == 0 || includeDocuments) searchable
        else searchable.filterNot { it.id.startsWith("link-doc-") }
    }
    var picking by remember { mutableStateOf(false) }
    val browse = books.size > 1 && onlyCollections
    val notebookQuery = remember(query) { NotebookQuery(query) }
    var personal by personalState
    LaunchedEffect(personalState) {
        if (personal == null) personal = withContext(Dispatchers.Default) {
            personalMatches(saved, annotations, titles.keys, scoped?.id, query, titles) {
                ensureActive()
            }
        }
    }
    val notebook = personal.orEmpty()
    val archive = sources.singleOrNull()?.takeIf { it.pages.isEmpty() && !isDocumentId(it.id) }
    var deeper by session.expanded
    val revision = session.revision.intValue
    var fullTextOffset by session.pageOffset
    val offset = fullTextOffset
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(scroll, focusManager) {
        scroll.interactionSource.interactions.collect { event ->
            if (event is androidx.compose.foundation.interaction.DragInteraction.Start) focusManager.clearFocus()
        }
    }
    fun changeTextPage(next: Int?) {
        focusManager.clearFocus()
        session.page = null
        fullTextOffset = next
        scope.launch { scroll.scrollToItem(0) }
    }
    var retry by remember(sources, query, browse, deeper, revision, offset) { mutableIntStateOf(0) }
    var personalLimit by session.notesVisible
    var limit by session.visible
    var result by remember(session, revision, offset) {
        val completed = if (offset == null) session.ranked else session.page
        mutableStateOf(completed ?: Batch(emptyList(), 0, false))
    }
    // Android lazy keys must be saveable. Length-prefix the book ID and distinguish
    // repeated paths from providers that return more than one hit per article.
    val visibleHits = remember(result.pages, limit) {
        val occurrences = mutableMapOf<Pair<String, String>, Int>()
        result.pages.take(limit).map { page ->
            val identity = page.book to page.path
            val occurrence = occurrences[identity] ?: 0
            occurrences[identity] = occurrence + 1
            "hit:$occurrence:${page.book.length}:${page.book}${page.path}" to page
        }
    }
    val loading = personal == null || (query.isNotBlank() && result.scanned < sources.size)
    comparison?.let { session ->
        ComparePassages(session.pages, query, titles, { setComparison(null) }, open, session) {
            saveSelection(query, it)
        }
    }
    val documentPreviewFull = remember(result.matchesByBook) {
        result.matchesByBook.any { (id, count) ->
            count >= DOCUMENT_PREVIEW && isDocumentId(id)
        }
    }
    LaunchedEffect(session, sources, query, browse, retry, deeper, revision, offset) {
        if (retry == 0 && (if (offset == null) session.ranked else session.page) != null)
            return@LaunchedEffect
        if (offset != null && archive != null) {
            val batch = textPage(archive, query, offset, platform::fullTextPage)
            ensureActive()
            if (revision == session.revision.intValue && session.pageOffset.value == offset) session.page = batch
            result = batch
            return@LaunchedEffect
        }
        if (query.isBlank() || browse) return@LaunchedEffect
        // Single-volume title lookups should respond at typing speed.
        val previous = result.takeIf { retry > 0 && it.incomplete.isNotEmpty() }
        if (previous == null && (sources.size > 8 || query.trim().length < 3)) delay(140)
        if (deeper && archive != null) {
            expandedArchiveSearch(archive, query, LIBRARY_LIMIT, platform::searchArchive).collect {
                if (it.scanned == 1 && revision == session.revision.intValue) session.ranked = it
                result = it
            }
            return@LaunchedEffect
        }
        searchSources(sources, query, LIBRARY_LIMIT, previous) { book, term, early ->
            if (sources.size == 1 && isDocumentId(book.id))
                platform.searchSingleDocument(book, term, early)
            else platform.searchInStages(book, term, early)
        }.collect {
            if (it.scanned == sources.size && revision == session.revision.intValue) session.ranked = it
            result = it
        }
    }
    val collections =
        remember(books, query, browse, scoped) {
            when {
                browse -> books.filter { it.title.contains(query.trim(), true) }
                allSources.size < 2 || query.isBlank() -> emptyList()
                else ->
                    allSources
                        .asSequence()
                        .filter { it.title.contains(query.trim(), true) }
                        .take(5)
                        .toList()
            }
        }
    if (picking)
        SourcePicker(
            books,
            scoped?.id,
            if (scoped == null && !browse) result else null,
            { picking = false },
        ) { id ->
            choose(id)
            setCollections(false)
            picking = false
            scope.launch { scroll.scrollToItem(0) }
        }
    Column {
        if (books.size > 1)
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    !browse && scoped == null,
                    {
                        choose(null)
                        setCollections(false)
                        scope.launch { scroll.scrollToItem(0) }
                    },
                    { Text("All results") },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = CircleShape,
                )
                FilterChip(
                    !browse && scoped != null,
                    { picking = true },
                    {
                        Text(
                            when {
                                browse -> "Source"
                                scoped != null -> scoped.title
                                result.matchesByBook.isNotEmpty() ->
                                    "Sources · ${result.matchesByBook.size}"
                                else -> "Source"
                            },
                            Modifier.widthIn(max = 160.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    shape = CircleShape,
                    trailingIcon = {
                        Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(18.dp))
                    },
                )
                FilterChip(
                    browse,
                    {
                        choose(null)
                        setCollections(true)
                        scope.launch { scroll.scrollToItem(0) }
                    },
                    { Text("Collections") },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = CircleShape,
                )
            }
        val latest = recent.filter { scoped == null || it.book == scoped.id }
        val missed =
            if (browse) collections.isEmpty()
            else
                !loading &&
                    result.pages.isEmpty() &&
                    notebook.isEmpty() &&
                    result.failures == 0 &&
                    collections.isEmpty() &&
                    query.isNotBlank()
        var alternatives by
            remember(query, missed, searchBook, browse) { mutableStateOf<List<Suggestion>?>(null) }
        LaunchedEffect(missed, sources, query, browse, saved) {
            if (!missed) return@LaunchedEffect
            delay(160)
            alternatives =
                withContext(Dispatchers.Default) {
                    suggestTitles(
                        if (browse) books else sources,
                        saved,
                        query,
                        browse,
                        platform::nearbyTitles,
                    )
                }
        }
        val shortcuts = remember(result.matchesByBook, books, loading, scoped, browse, query) {
            if (loading || browse || scoped != null || query.isBlank() || result.matchesByBook.size < 2) emptyList()
            else topSources(books, result.matchesByBook)
        }
        LazyColumn(state = scroll) {
            if (shortcuts.size > 1) item(key = "matching-sources") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    shortcuts.forEach { (book, count) ->
                        Surface(onClick = {
                            focusManager.clearFocus()
                            choose(book.id)
                            scope.launch { scroll.scrollToItem(0) }
                        }, shape = RoundedCornerShape(16.dp), color = colors.primary.copy(alpha = .08f)) {
                            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(book.title, Modifier.widthIn(max = 160.dp), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(10.dp))
                                Text("$count", color = colors.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            if (linkedCount > 0 && !browse && query.isNotBlank())
                item(key = "linked-documents") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        FilterChip(
                            selected = includeDocuments,
                            onClick = {
                                focusManager.clearFocus()
                                includeDocuments = !includeDocuments
                                session.invalidate()
                            },
                            label = { Text("Search linked documents · $linkedCount") },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = CircleShape,
                        )
                        Text(
                            if (includeDocuments && sources.size == 1) "Up to $LIBRARY_LIMIT matching pages or chapters"
                            else if (includeDocuments) "Up to $DOCUMENT_PREVIEW matches per document"
                            else "For this search only. Your file provider may use data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            if (!browse && query.isNotBlank() && searchable.size < allSources.size)
                item {
                    Text(
                        "Searching inside linked PDFs requires Android 15 or newer.",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            if (missed) {
                item {
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (browse) "No collections match this name"
                            else if (linkedCount > 0 && !includeDocuments) "No matches outside linked documents"
                            else "No matches for “$query”",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (alternatives == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else
                            Text(
                                if (alternatives!!.isNotEmpty()) "Similar titles"
                                else if (scoped != null) "Try fewer words or choose All results."
                                else "Try fewer words or a different spelling.",
                                color = colors.onSurfaceVariant,
                            )
                    }
                }
                items(alternatives.orEmpty()) { hit ->
                    val page = hit.page
                    if (page == null)
                        Entry(
                            hit.title,
                            "Collection · " + hit.book.info,
                            Icons.Outlined.LocalLibrary,
                        ) {
                            select(hit.book)
                        }
                    else Entry(hit.title, hit.book.title, Icons.Outlined.Search) { open(page) }
                }
            }
            if (
                !browse &&
                    scoped != null &&
                    query.isBlank() &&
                    latest.isEmpty() &&
                    scoped.pages.isEmpty()
            ) {
                item {
                    Text(
                        "Type to search in ${scoped.title}",
                        Modifier.padding(20.dp),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (!browse && query.isBlank() && latest.isNotEmpty()) {
                item {
                    Text(
                        "Recent reads",
                        Modifier.padding(20.dp, 12.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(latest) { p ->
                    Entry(p.title, titles[p.book].orEmpty(), Icons.Outlined.History) { open(p) }
                }
            }
            if (!browse && query.isBlank()) item { DiscoverGuides(allSources, open) }
            if (!browse && query.isNotBlank())
                item {
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else Spacer(Modifier.height(4.dp))
                    if (result.pages.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (offset != null) {
                                    val first = offset.toLong() + 1
                                    val last = offset.toLong() + result.pages.size
                                    if (first == last) "Match ${first.grouped()}"
                                    else "Matches ${first.grouped()}–${last.grouped()}"
                                } else "${result.pages.size}${if(result.more)"+" else ""} " +
                                    if (result.pages.size == 1) "match" else "matches",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (offset == null && result.pages.any { it.matchText.isNotBlank() })
                                Text(
                                    if (sources.size == 1 && isDocumentId(sources.first().id)) "Document text" else "Includes text",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primary,
                                )
                        }
                    }
                    if (result.pages.asSequence().filter { it.matchText.isNotBlank() }.take(2).count() == 2) {
                        TextButton({ setComparison(ComparisonSession(comparisonPages(result.pages))) }, Modifier.padding(horizontal = 12.dp)) {
                            Icon(Icons.Outlined.CompareArrows, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Compare passages")
                        }
                    }
                    if (archive != null) platform.SearchCoverage(archive)
                    if (offset != null) {
                        TextButton({ changeTextPage(null) }, Modifier.padding(horizontal = 12.dp)) {
                            Text("Back to ranked results")
                        }
                        TextPageControls(offset, result.more, !loading, ::changeTextPage)
                    } else if (archive != null && !loading && result.failures == 0) {
                        if (deeper && result.hasFullText && result.more)
                            TextButton({ changeTextPage(0) }, Modifier.padding(horizontal = 12.dp)) {
                                Text("Browse all full-text matches")
                            }
                        else if (deeper) Text(
                            "Expanded search · Up to $LIBRARY_LIMIT matches",
                            Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                        ) else TextButton({ focusManager.clearFocus(); deeper = true; session.invalidate() }, Modifier.padding(horizontal = 12.dp)) {
                            Text("Search deeper in this archive")
                        }
                    }
                    if (!loading && sources.size > 1 && documentPreviewFull)
                        TextButton({ picking = true }, Modifier.padding(horizontal = 12.dp)) {
                            Text("First $DOCUMENT_PREVIEW per document · Choose one to search further")
                        }
                    if (sources.size > 12 && loading)
                        Text(
                            "Searched ${result.scanned} of ${sources.size} collections",
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                }
            if (!browse && result.failures > 0 && !loading)
                item(key = "incomplete-search") {
                    SearchRecovery(sources, result, select) {
                        focusManager.clearFocus()
                        retry++
                    }
                }
            if (notebook.isNotEmpty()) {
                item { ShelfHeading("From your notebook · ${notebook.size}") }
                items(minOf(notebook.size, personalLimit)) { index ->
                    val hit = remember(personalState, index) { notebook[index] }
                    val hasNote = (hit.page.book to hit.page.path) in annotations
                    val action = if (hasNote) "Edit note" else "Add note"
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .clickable(onClickLabel = "Open page") { open(hit.page) }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(
                                notebookQuery.marked(hit.displayTitle),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                (if (hasNote) "Note" else "Bookmark") + " · " + titles[hit.page.book].orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primary,
                            )
                        }
                        if (hit.excerpt == null)
                            IconButton({ editNote(hit.page) }) {
                                Icon(
                                    if (hasNote) Icons.Outlined.EditNote else Icons.Outlined.Edit,
                                    "$action for ${hit.displayTitle}",
                                )
                            }
                    }
                    if (hit.excerpt != null)
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp)
                                .background(colors.surfaceContainer, RoundedCornerShape(12.dp))
                                .heightIn(min = 48.dp)
                                .clickable(onClickLabel = action, role = Role.Button) { editNote(hit.page) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                notebookQuery.marked(hit.excerpt, note = true),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Outlined.EditNote, null, tint = colors.primary)
                        }
                }
                if (notebook.size > personalLimit)
                    item {
                        TextButton({ personalLimit += 20 }, Modifier.padding(horizontal = 10.dp)) {
                            Text("More from your notebook")
                        }
                    }
                if (result.pages.isNotEmpty()) item { ShelfHeading("In your library") }
            }
            items(collections) { b ->
                Entry(b.title, "Collection · " + b.info, Icons.Outlined.LocalLibrary) { select(b) }
            }
            if (!browse) {
                val first = visibleHits.firstOrNull()?.second
                if (first != null)
                    item(key = visibleHits.first().first) {
                        SearchLead(
                            platform,
                            first,
                            titles[first.book].orEmpty(),
                            query,
                            (first.book to first.path) in savedKeys,
                            { toggle(first) },
                            open,
                        )
                    }
                items(visibleHits.drop(1), key = { it.first }) { (_, page) ->
                    ResultRow(
                        platform,
                        page,
                        titles[page.book].orEmpty(),
                        query,
                        (page.book to page.path) in savedKeys,
                        { toggle(page) },
                        open,
                    )
                }
            }
            if (offset != null && !loading && result.pages.isNotEmpty())
                item { TextPageControls(offset, result.more, true, ::changeTextPage) }
            else if (!browse && (result.more || result.pages.size > limit) && !loading)
                item {
                    if (limit < LIBRARY_LIMIT) TextButton({ limit *= 2 }) { Text("Show more matches") }
                    else if (deeper && result.hasFullText)
                        TextButton({ changeTextPage(0) }) { Text("Browse all full-text matches") }
                    else Text("Narrow your search to see more results.", Modifier.padding(20.dp))
                }
        }
    }
}

private fun Long.grouped() = toString().reversed().chunked(3).joinToString(",").reversed()

@Composable
internal fun TextPageControls(offset: Int, more: Boolean, ready: Boolean, change: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ change(offset - TEXT_PAGE_SIZE) }, enabled = ready && offset > 0) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Previous")
        }
        Text(
            "Full text · Page ${offset / TEXT_PAGE_SIZE + 1}",
            Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.labelLarge,
        )
        IconButton({ change(offset + TEXT_PAGE_SIZE) },
            enabled = ready && more && offset <= Int.MAX_VALUE - TEXT_PAGE_SIZE) {
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Next")
        }
    }
}
