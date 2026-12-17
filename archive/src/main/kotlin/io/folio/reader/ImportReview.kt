package io.folio.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import folio.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Page.key get() = book to path
internal data class NoteConflict(val page: Page, val local: Page, val incoming: Page) {
    val combined = local.copy(title = local.title + "\n\n" + incoming.title)
    val fits get() = combined.title.length <= NOTE_LIMIT
}

internal class ImportPlan(val file: ImportResult, saved: List<Page>, notes: List<Page>) {
    val additions: List<Page>
    val newNotes = mutableListOf<Page>()
    val addedPages: List<Page>
    val addedNotes: Map<Pair<String, String>, Page>
    val conflicts = mutableListOf<NoteConflict>()
    val skipped: Int

    init {
        val existing = saved.associateBy { it.key }
        val incoming = file.saved.distinctBy { it.key }
        additions = incoming.filterNot { it.key in existing }
        val pages = incoming.associateBy { it.key }
        val current = notes.associateBy { it.key }
        val seen = hashSetOf<Pair<String, String>>()
        var ignored = file.skipped + file.saved.size - incoming.size
        for (note in file.notes) {
            val page = pages[note.key]
            val local = current[note.key]
            when {
                page == null || note.title.isBlank() || !seen.add(note.key) -> ignored++
                local == null -> newNotes.add(note)
                local.title == note.title || local.title.endsWith("\n\n" + note.title) -> Unit
                else -> conflicts.add(NoteConflict(existing[note.key] ?: page, local, note))
            }
        }
        addedNotes = newNotes.associateBy { it.key }
        addedPages = (additions + newNotes.map { pages.getValue(it.key) }).distinctBy { it.key }
        skipped = ignored
    }

    fun approved(choices: Set<Int>) =
        newNotes + conflicts.mapIndexedNotNull { i, item ->
            item.combined.takeIf { i in choices && item.fits }
        }
}

@Composable
internal fun ImportReview(
    file: ImportResult,
    saved: List<Page>,
    notes: List<Page>,
    sources: Map<String, String>,
    merge: NotebookMerge,
    finish: (String) -> Unit,
) {
    val plan by key(file, saved, notes) {
        produceState<ImportPlan?>(null) {
            value = withContext(Dispatchers.Default) { ImportPlan(file, saved, notes) }
        }
    }
    val selected = remember(plan) { mutableStateMapOf<Int, Boolean>() }
    var expanded by remember(plan) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun cancel() { if (!saving) finish("") }
    AlertDialog(
        ::cancel,
        title = {
            Column {
                Text("Review import")
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text("Couldn’t save. Check free space and try again.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        },
        text = {
            val preview = plan
            if (preview == null) LinearProgressIndicator()
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("${preview.additions.size} new bookmarks · ${preview.newNotes.size} new notes")
                    if (preview.skipped > 0) Text("Skipped ${preview.skipped} invalid or duplicate entries.")
                    if (preview.conflicts.isNotEmpty())
                        Text("Keep your notes or select text to append. Nothing is replaced.")
                    else if (preview.additions.isEmpty() && preview.newNotes.isEmpty())
                        Text("Nothing new to import.")
                }
                if (preview.conflicts.isNotEmpty()) item {
                    Text("${preview.conflicts.size} different · ${selected.size} selected",
                        style = MaterialTheme.typography.labelLarge)
                }
                itemsIndexed(preview.conflicts) { index, item ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HorizontalDivider()
                        Text(item.page.notebookTitle(), style = MaterialTheme.typography.titleMedium)
                        Text(sources[item.page.book] ?: file.sources[item.page.book] ?: item.page.book,
                            style = MaterialTheme.typography.bodySmall)
                        Text("On this device", fontWeight = FontWeight.SemiBold)
                        Text(item.local.title)
                        Text("From the file", fontWeight = FontWeight.SemiBold)
                        Text(item.incoming.title)
                        if (item.fits) {
                            val checked = selected[index] == true
                            Row(
                                Modifier.fillMaxWidth().toggleable(checked, enabled = !saving, role = Role.Checkbox) {
                                    if (it) selected[index] = true else selected.remove(index)
                                }.heightIn(min = 48.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Checkbox(checked, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Append to my note")
                            }
                        } else Text("Too long to combine. Your note stays unchanged.")
                    }
                }
                if (preview.addedPages.isNotEmpty()) {
                    item {
                        TextButton({ expanded = !expanded }) {
                            Text(if (expanded) "Hide additions" else "Review additions")
                        }
                    }
                    if (expanded) {
                        items(preview.addedPages) { page ->
                            Column {
                                Text(page.notebookTitle(), style = MaterialTheme.typography.titleMedium)
                                Text(sources[page.book] ?: file.sources[page.book] ?: page.book,
                                    style = MaterialTheme.typography.bodySmall)
                                preview.addedNotes[page.key]?.let { Text(it.title) }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(::cancel, enabled = !saving) { Text("Cancel") } },
        confirmButton = {
            plan?.let { preview ->
                val count = preview.additions.size + preview.newNotes.size + selected.size
                TextButton({
                    val approved = preview.approved(selected.keys)
                    saving = true
                    failed = false
                    scope.launch {
                        try {
                            merge(preview.additions, approved, file.sources)
                            finish("Added ${preview.additions.size} bookmarks · ${approved.size} notes updated")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            saving = false
                        }
                    }
                }, enabled = count > 0 && !saving) { Text("Import changes") }
            }
        },
    )
}
