package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private fun Listing.inLanguage(lang: String) =
    lang.isEmpty() || language.equals(lang, true) || language.split(',').any { it.trim().equals(lang, true) }

internal fun Listing.sourceKey(): String {
    val directory = url.substringAfter("/zim/", "").substringBefore('/', "").lowercase()
    return when {
        url.substringAfterLast('/').startsWith("gutenberg_") -> "gutenberg"
        directory.isEmpty() -> "other"
        else -> directory
    }
}

internal class Category(val title: String, vararg val members: String)

internal val categories = mapOf(
    "@books" to Category("Books & literature", "gutenberg", "books", "wikisource", "wikibooks", "libretexts"),
    "@learning" to Category("Education & courses", "wikibooks", "libretexts", "wikiversity", "phet", "mooc", "freecodecamp"),
    "@tech" to Category("Technology & repair", "devdocs", "freecodecamp", "ifixit"),
    "@video" to Category("Videos & talks", "videos", "ted"),
    "@reference" to Category("Reference works", "wikipedia", "vikidia", "wikiquote", "wiktionary"),
)
private val memberships = categories.flatMap { (id, category) ->
    category.members.map { it to id }
}.groupBy({ it.first }, { it.second })

internal fun String.matchesSource(selection: String) =
    selection.isEmpty() || this == selection || categories[selection]?.members?.contains(this) == true

private fun String.categoryText() = buildString {
    for (ch in this@categoryText.lowercase()) when (ch) {
        in "àáâä" -> append('a')
        in "èéêë" -> append('e')
        in "íîï" -> append('i')
        in "óôö" -> append('o')
        in "úùûü" -> append('u')
        'ç' -> append('c')
        'ñ' -> append('n')
        'œ' -> append("oe")
        else -> when {
            ch.isLetterOrDigit() -> append(ch)
            ch.category == CharCategory.NON_SPACING_MARK -> Unit
            isNotEmpty() && last() != ' ' -> append(' ')
        }
    }
}.trimEnd()

internal fun Navigation.categoryChoices(
    keys: Collection<String>, query: String, current: String?, counts: Map<String, Int>? = null,
): List<String> {
    val phrase = query.categoryText()
    val words = phrase.split(' ')
    val ranked = keys.mapNotNull { key ->
        if (phrase.isEmpty()) return@mapNotNull key to when (key) {
            "" -> 0
            current -> 1
            else -> 2
        }
        val names = listOfNotNull(categoryLabel(key), sourceName(key)).flatMap { listOf(it, catalog(it)) }
            .map { it.categoryText() }
        val members = categories[key]?.members.orEmpty().joinToString(" ") { catalog(sourceName(it)) }
        val parents = memberships[key].orEmpty().joinToString(" ") { catalog(sourceName(it)) }
        val terms = (names.joinToString(" ") + " " + sourceTerms(key) + " $members $parents").categoryText()
        key to when {
            phrase in names -> 0
            names.any { it.startsWith(phrase) } -> 1
            names.any { name -> words.all { it in name } } -> 2
            words.all { it in terms } -> 3
            else -> return@mapNotNull null
        }
    }
    // Preserve the curated topic order for ties in the online picker.
    return ranked.sortedWith(compareBy({ it.second }, { counts?.get(it.first) == 0 },
        { counts != null && it.first !in categories },
        { if (counts == null) "" else catalog(categoryLabel(it.first) ?: sourceName(it.first)).categoryText() }))
        .map { it.first }
}

internal fun sourceTerms(key: String): String {
    val label = sourceName(key)
    val compact = label.filter { it.isLetterOrDigit() }
    val aliases = when (key) {
        "wikivoyage" -> "travel guides"
        "wikibooks" -> "books textbooks education"
        "phet" -> "science simulations physics"
        "wiktionary" -> "dictionary dictionaries languages"
        "gutenberg" -> "books ebooks"
        "ted" -> "talks video"
        "devdocs", "freecodecamp" -> "coding programming"
        "ifixit" -> "repair"
        "wikipedia" -> "encyclopedia"
        else -> ""
    }
    val topics = memberships[key].orEmpty().joinToString(" ") { sourceName(it) }
    return "$key $label $compact $aliases $topics"
}

internal fun sourceName(key: String) =
    categories[key]?.title ?: when (key) {
        "books" -> "Other book collections"
        "" -> "All sources"
        "devdocs" -> "DevDocs"
        "freecodecamp" -> "freeCodeCamp"
        "gutenberg" -> "Project Gutenberg"
        "ifixit" -> "iFixit"
        "libretexts" -> "LibreTexts"
        "mooc" -> "Online courses"
        "phet" -> "PhET"
        "stack_exchange" -> "Stack Exchange"
        "ted" -> "TED"
        "zimit" -> "Archived websites"
        else -> key.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

@Composable
internal fun OfflineSources(
    copy: CatalogCopy?,
    matches: OfflineMatches?,
    lang: String,
    current: String,
    criteria: SourceCriteria,
    choose: (String) -> Unit,
    manage: () -> Unit,
) {
    val ui = LocalCatalogLanguage.current
    var open by remember { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(manage, Modifier.heightIn(min = 48.dp)) {
            Text(
                copy?.let { "Offline catalog · ${it.date}" } ?: "Manage offline catalog",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (copy != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ open = true }, Modifier.weight(1f, false).heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Category, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f, false)) {
                        Text(ui.catalog("Categories"), style = MaterialTheme.typography.labelSmall)
                        Text(ui.catalog(sourceName(current)))
                    }
                    Icon(Icons.Outlined.ArrowDropDown, null)
                }
                if (current.isNotEmpty()) IconButton({ choose("") }) {
                    Icon(Icons.Outlined.Close, ui.catalog("Clear category"))
                }
            }
        }
    }
    if (!open || copy == null || matches == null) return
    SourceDialog(matches.all, lang, current, false, criteria.copy(term = ""), { open = false }, choose)
}

// Keep one query's result and its source buckets. Switching sources never scans
// the catalog again, and clearing the source restores the original result order.
internal class OfflineMatches(
    items: List<Listing>, term: String, language: String, check: () -> Unit = {},
) {
    val all = items.localCatalogSearch(term, language, "", check)
    private val sources = mutableMapOf<String, MutableList<Listing>>()

    init {
        all.forEachIndexed { index, item ->
            if (index % 128 == 0) check()
            val source = item.sourceKey()
            sources.getOrPut(source) { mutableListOf() }.add(item)
            memberships[source]?.forEach { sources.getOrPut(it) { mutableListOf() }.add(item) }
        }
    }

    operator fun get(key: String): List<Listing> = if (key.isEmpty()) all else sources[key].orEmpty()
}

internal data class SourceCriteria(
    val term: String = "",
    val filters: EditionFilters = EditionFilters(),
    val updates: EditionIndex? = null,
) {
    fun matches(item: Listing) = filters.matches(item) && updates?.update(item) != false
}

@Composable
internal fun SourceDialog(
    editions: List<Listing>, lang: String, current: String, loadedOnly: Boolean,
    criteria: SourceCriteria,
    close: () -> Unit, choose: (String) -> Unit,
) {
    val ui = LocalCatalogLanguage.current
    var query by remember { mutableStateOf("") }
    val totals = catalogWork(editions.size, editions, lang, criteria) { check ->
        editions.sourceCounts(lang, check, criteria)
    }
    val counts = remember(totals, current) {
        totals?.toMutableMap()?.apply {
            categories.forEach { (key, category) ->
                val present = category.members.filter { containsKey(it) }
                if (present.size > 1 || key == current) put(key, present.sumOf { getValue(it) })
            }
        }
    }
    val rows =
        remember(counts, query, ui, current) {
            ui.categoryChoices(counts.orEmpty().keys, query, current, counts)
        }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (loadedOnly) ui.catalog("Browse by source") else ui.catalog("Browse categories")) },
        text = {
            Column {
                SearchBox(query, { query = it }, Modifier.fillMaxWidth(),
                    hint = if (loadedOnly) ui.catalog("Find a source") else ui.catalog("Category or source"))
                Text(
                    if (loadedOnly) ui.catalog("Matching editions in loaded results")
                    else "Matching editions in ${if (lang.isEmpty()) "all languages" else catalogLanguages[lang] ?: lang}",
                    Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
                if (counts == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(ui.catalog("Counting editions…"), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                } else key(query) { LazyColumn(Modifier.selectableGroup()) {
                    if (rows.isEmpty()) item { Text(ui.catalog("No matching sources")) }
                    items(rows, key = { it }) { key ->
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(key == current, role = Role.RadioButton) {
                                    choose(key)
                                    close()
                                }
                                .heightIn(min = 60.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SourceArt(key)
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                                val name = ui.catalog(sourceName(key))
                                val label = categoryLabel(key)?.let { ui.catalog(it) }
                                Text(label ?: name, style = MaterialTheme.typography.titleSmall)
                                val group = categories[key]
                                if (group != null) {
                                    Text(group.members.filter { it in counts }.joinToString(" · ") { ui.catalog(sourceName(it)) },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else if (label != null && !label.equals(name, true))
                                    Text(name, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (key == current)
                                Icon(
                                    Icons.Outlined.Check,
                                    null,
                                    Modifier.padding(end = 8.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            Text(
                                counts.getValue(key).toString(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } }
            }
        },
        confirmButton = { TextButton(close) { Text(ui.catalog("Cancel")) } },
        dismissButton = {
            if (current.isNotEmpty()) TextButton({ choose(""); close() }) { Text(ui.catalog("Clear source")) }
        },
    )
}

// Prefer sibling sources (e.g. Wikibooks after Gutenberg) over a larger unrelated catalog.
internal fun Map<String, Int>.sourceSuggestions(current: String): List<Map.Entry<String, Int>> {
    val related = memberships[current].orEmpty().flatMap { categories.getValue(it).members.toList() }.toSet()
    return entries.filter { it.key.isNotEmpty() && it.value > 0 && !it.key.matchesSource(current) }
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.key in related }
            .thenByDescending { it.value }.thenBy { it.key })
        .take(3)
}

internal fun List<Listing>.sourceCounts(
    lang: String, check: () -> Unit = {}, criteria: SourceCriteria = SourceCriteria(),
): Map<String, Int> {
    val counts = mutableMapOf<String, Int>()
    val seen = hashSetOf<String>()
    var total = 0
    // Keep the search and edition filters, replacing only the source constraint.
    val candidates = if (criteria.term.isBlank()) this else localCatalogSearch(criteria.term, lang, "", check)
    candidates.forEachIndexed { i, item ->
        if (i % 128 == 0) check()
        if (item.inLanguage(lang) && seen.add(item.url)) {
            val key = item.sourceKey()
            val matches = criteria.matches(item)
            counts[key] = (counts[key] ?: 0) + if (matches) 1 else 0
            if (matches) total++
        }
    }
    counts[""] = total
    return counts
}

internal fun List<Listing>.localCatalogSearch(
    term: String,
    lang: String,
    source: String,
    check: () -> Unit = {},
): List<Listing> {
    val blank = term.isBlank()
    if (blank && lang.isEmpty() && source.isEmpty()) return this
    val words = term.trim().split(Regex("\\s+")).distinct()
    val sources = mutableMapOf<String, String>()
    val languageCodes = if (blank) emptyMap() else words.mapNotNull { word ->
        val codes = catalogLanguages.filter { (code, label) ->
            code.isNotEmpty() && (word.equals(code, true) || word.equals(languageAliases[code], true) ||
                label.split(' ').any { word.equals(it, true) })
        }.keys
        if (codes.isEmpty()) null else word to codes
    }.toMap()
    return filterIndexed { i, item ->
        if (i % 128 == 0) check()
        if (!item.inLanguage(lang)) return@filterIndexed false
        val key = if (source.isEmpty()) null else item.sourceKey()
        if (key != null && !key.matchesSource(source)) return@filterIndexed false
        if (blank) return@filterIndexed true
        val name = item.url.substringAfterLast('/')
        var terms: String? = null
        words.all { word ->
            if (item.title.contains(word, true) || item.description.contains(word, true) ||
                name.contains(word, true) || item.flavour.contains(word, true)) return@all true
            if (languageCodes[word]?.any { item.inLanguage(it) } == true) return@all true
            val metadata = terms ?: run {
                val id = key ?: item.sourceKey()
                sources.getOrPut(id) { sourceTerms(id) }.also { terms = it }
            }
            metadata.contains(word, true)
        }
    }
}

@Composable
internal fun CatalogManager(
    store: OfflineCatalog,
    copy: CatalogCopy?,
    ready: Boolean,
    damaged: Boolean,
    offline: Boolean,
    close: () -> Unit,
    select: (CatalogCopy?, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var failed by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val busy = job != null
    fun run(remove: Boolean) {
        failed = false
        progress = 0f
        job =
            scope.launch {
                try {
                    if (remove) {
                        store.deleteCatalog()
                        select(null, false)
                    } else {
                        val saved = store.refreshCatalog { progress = it }
                        select(saved, true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                } finally {
                    job = null
                }
            }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(if (removing) "Remove offline catalog?" else "Offline catalog") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (removing)
                    Text(
                        "Explore will switch online. Your collections and notes will stay on this device."
                    )
                else {
                    if (copy != null)
                        Text(
                            "${copy.items.size} editions · ${copy.date}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    Text(
                        "Save the catalog in all languages to search on this device. Only listings are saved. Downloading collections still needs a connection."
                    )
                    if (!ready || busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (busy) Text("Saving catalog · ${(progress * 100).toInt()}%")
                    } else {
                        if (damaged) Text("The saved catalog could not be read.")
                        if (copy != null || offline)
                            TextButton({ select(copy, !offline) }) {
                                Text(
                                    if (offline) "Switch to online search"
                                    else "Search saved catalog"
                                )
                            }
                        if (copy != null || damaged)
                            TextButton({
                                removing = true
                                failed = false
                            }) {
                                Text("Remove saved catalog")
                            }
                    }
                }
                if (failed)
                    Text(
                        if (removing) "Couldn’t remove the catalog."
                        else "Couldn’t save the catalog. Check your connection and free space.",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
            }
        },
        confirmButton = {
            if (!busy && ready)
                Button({ run(removing) }) {
                    Text(
                        if (removing) "Remove"
                        else if (copy == null) "Save catalog" else "Refresh catalog"
                    )
                }
        },
        dismissButton = {
            TextButton({
                if (busy) job?.cancel() else if (removing) removing = false else close()
            }) {
                Text(if (busy || removing) "Cancel" else "Close")
            }
        },
    )
}
