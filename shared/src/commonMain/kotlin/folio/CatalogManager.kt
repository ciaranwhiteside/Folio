package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal fun List<Listing>.localCatalogSearch(
    term: String,
    lang: String,
    browse: Boolean,
): List<Listing> {
    val words = term.trim().split(Regex("\\s+")).distinct()
    return filter { item ->
        if (lang.isNotEmpty() && item.language.split(',').none { it.trim().equals(lang, true) })
            return@filter false
        val name = item.url.substringAfterLast('/')
        if (browse) name.startsWith(term + "_", true)
        else
            words.all { word ->
                item.title.contains(word, true) ||
                    item.description.contains(word, true) ||
                    name.contains(word, true) ||
                    item.flavour.contains(word, true)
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
