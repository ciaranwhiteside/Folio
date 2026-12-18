package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Store page references, never document contents or running WebViews.
internal fun packTabs(stacks: List<List<Page>>): String {
    val out = StringBuilder()
    for (stack in stacks.take(24)) {
        var data = stack.takeLast(32).encode()
        if (data.length > 24000) data = stack.takeLast(1).encode()
        if (data.isNotEmpty() && out.length + data.length < 60000)
            out.append(data.length).append(':').append(data)
    }
    return out.toString()
}

internal fun unpackTabs(encoded: String): List<List<Page>> =
    runCatching {
            require(encoded.length <= 61000)
            buildList {
                var cursor = 0
                while (cursor < encoded.length) {
                    require(size < 24)
                    val end = encoded.indexOf(':', cursor)
                    val length = encoded.substring(cursor, end).toInt()
                    require(length in 1..60000)
                    cursor = end + 1
                    val stack = encoded.substring(cursor, cursor + length).decode(guides)
                    require(stack.size in 1..32)
                    add(stack)
                    cursor += length
                }
            }
        }
        .getOrDefault(emptyList())

val LocalNewTab = staticCompositionLocalOf<((Page) -> Unit)?> { null }

/** Session-only, newest closure first. Keep at most one workspace worth of closed tabs. */
internal class ClosedTabs private constructor(private val batches: List<List<List<Page>>>) {
    constructor() : this(emptyList())

    val latest: List<List<Page>> get() = batches.firstOrNull().orEmpty()

    fun push(tabs: List<List<Page>>): ClosedTabs {
        if (tabs.isEmpty()) return this
        var remaining = 24
        val kept = (listOf(tabs) + batches).mapNotNull { batch ->
            if (remaining == 0) null else batch.take(remaining).also { remaining -= it.size }
        }
        return ClosedTabs(kept)
    }

    fun consume(count: Int): ClosedTabs {
        require(count in 0..latest.size)
        if (count == 0) return this
        val rest = latest.drop(count)
        return ClosedTabs(if (rest.isEmpty()) batches.drop(1) else listOf(rest) + batches.drop(1))
    }
}

// Different back stacks, fragments and search targets must remain separately reachable.
internal fun distinctTabs(current: List<Page>, parked: List<List<Page>>): List<List<Page>> {
    val seen = mutableSetOf(current)
    return parked.filter { seen.add(it) }
}

internal fun tabContext(page: Page, book: Book?, nav: Navigation): String {
    if (book == null) return nav.localized("Collection unavailable", "Collection indisponible", "Colección no disponible")
    val index = book.pages.indexOfFirst { it.path == page.path }
    return if (index < 0) book.title else "${book.title} · ${index + 1} / ${book.pages.size}"
}

internal fun matchingTabs(stacks: List<List<Page>>, books: Map<String, Book>, term: String): List<Int> {
    val query = term.trim()
    return stacks.indices.filter { index ->
        val page = stacks[index].last()
        page.title.contains(query, ignoreCase = true) ||
            books[page.book]?.title?.contains(query, ignoreCase = true) == true
    }
}

@Composable
internal fun TabChooser(
    nav: Navigation,
    current: Page?,
    stacks: List<List<Page>>,
    books: Map<String, Book>,
    dismiss: () -> Unit,
    create: () -> Unit,
    switch: (Int) -> Unit,
    close: (Int) -> Unit,
    clear: () -> Unit,
    split: ((Int) -> Unit)?,
    undo: (() -> Unit)?,
    reopen: (() -> Unit)?,
    merge: () -> Unit,
    hasCopies: Boolean,
) {
    var confirm by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val matches = matchingTabs(stacks, books, filter)
    val c = MaterialTheme.colorScheme
    AlertDialog(
        dismiss,
        title = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    if (confirm) nav("Close all tabs?") else nav("Reading tabs"),
                    Modifier.semantics { heading() }.align(Alignment.CenterVertically),
                )
                if (!confirm && stacks.isNotEmpty() && (current != null || stacks.size > 1))
                    TextButton({ confirm = true }) { Text(nav("Close all"), color = c.error) }
            }
        },
        text = {
            if (confirm) Text("Your bookmarks and notes will stay in Folio.")
            else
                Column {
                    if (undo != null)
                        TextButton(undo, Modifier.fillMaxWidth()) {
                            Icon(Icons.AutoMirrored.Outlined.Undo, null)
                            Spacer(Modifier.width(8.dp))
                            Text(nav.localized("Undo close", "Annuler la fermeture", "Deshacer cierre"))
                        }
                    else if (reopen != null)
                        TextButton(reopen, Modifier.fillMaxWidth()) {
                            Text(nav.localized("Reopen closed tabs", "Rouvrir les onglets", "Reabrir pestañas"))
                        }
                    if (stacks.size >= 5 || filter.isNotEmpty())
                        SearchBox(filter, { filter = it }, Modifier.fillMaxWidth(),
                            hint = nav.localized("Find a tab", "Rechercher un onglet", "Buscar pestaña"))
                    LazyColumn(Modifier.weight(1f, false)) {
                        if (hasCopies && filter.isBlank()) item {
                            TextButton(merge, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(nav.localized("Close duplicate tabs", "Fermer les doublons", "Cerrar duplicados"))
                                    Text(
                                        nav.localized(
                                            "Keeps different sections and back histories. Scroll position alone doesn’t count.",
                                            "Les sections et historiques distincts sont conservés. Le défilement seul ne compte pas.",
                                            "Se conservan secciones e historiales distintos. El desplazamiento por sí solo no cuenta.",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (current != null && filter.isBlank()) item {
                            Surface(
                                color = c.primaryContainer,
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.padding(
                                        start = 16.dp,
                                        end = 4.dp,
                                        top = 8.dp,
                                        bottom = 8.dp,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f).clickable { dismiss() }) {
                                        Text(
                                            nav("Reading now"),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                        Text(
                                            current.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            tabContext(current, books[current.book], nav),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton({ close(-1) }) {
                                        Icon(Icons.Outlined.Close, "Close current tab")
                                    }
                                }
                            }
                        }
                        if (stacks.isEmpty() && filter.isBlank()) item {
                            Text(
                                if (current == null) "Search your library to start a tab."
                                else "Open a new tab to keep this page handy.",
                                Modifier.padding(vertical = 16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (filter.isNotBlank() && matches.isEmpty()) item {
                            Text(nav.localized("No matching tabs", "Aucun onglet trouvé", "Sin coincidencias"),
                                Modifier.padding(vertical = 16.dp))
                        }
                        items(matches) { i ->
                            val stack = stacks[i]
                            val p = stack.last()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.weight(1f)
                                        .clickable(role = Role.Button) { switch(i) }
                                        .heightIn(min = 56.dp)
                                        .padding(vertical = 12.dp)
                                ) {
                                    Text(
                                        p.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        listOfNotNull(
                                            tabContext(p, books[p.book], nav),
                                            stack.getOrNull(stack.lastIndex - 1)?.let { previous ->
                                                nav.localized("From ", "Depuis ", "Desde ") + previous.title
                                            },
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (split != null)
                                    IconButton({ split(i) }) {
                                        Icon(
                                            Icons.Outlined.VerticalSplit,
                                            "Compare with ${p.title}",
                                        )
                                    }
                                IconButton({ close(i) }) {
                                    Icon(Icons.Outlined.Close, "Close ${p.title}")
                                }
                            }
                            HorizontalDivider(color = c.outlineVariant)
                        }
                    }
                }
        },
        confirmButton = {
            if (confirm) TextButton({ confirm = false; filter = ""; clear() }) { Text(nav("Close all")) }
            else
                Button(create, enabled = stacks.size < 23) {
                    Icon(Icons.Outlined.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text(nav("New tab"))
                }
        },
        dismissButton = {
            if (confirm) TextButton({ confirm = false }) { Text(nav("Cancel")) }
            else TextButton(dismiss) { Text(nav("Done")) }
        },
    )
}

@Composable
internal fun ReadingPane(
    page: Page,
    platform: Platform,
    zoom: Int,
    night: Boolean,
    design: ReadingDesign,
    serif: Boolean,
    focus: Boolean,
    open: (Page) -> Unit,
) {
    key(page) {
        CompositionLocalProvider(
            LocalReadingDesign provides design,
            LocalUseSerif provides serif,
            LocalReadingFocus provides focus,
        ) {
            if (page.body.isNotEmpty()) Reader(page, zoom, platform, open)
            else platform.Article(page, zoom, night, open)
        }
    }
}
