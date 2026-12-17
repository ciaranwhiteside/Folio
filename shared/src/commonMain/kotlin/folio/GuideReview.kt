package folio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

internal class ExportSelection {
    var default by mutableStateOf(true)
    val changed = mutableStateMapOf<Int, Boolean>()
}

internal fun guideBook(title: String, includeNotes: Boolean, selected: () -> List<Clip>) =
    GuideBook(title.trim().ifEmpty { "Reading guide" }) {
        selected().asSequence().map { clip ->
            GuideChapter(clip.displayTitle.ifBlank { "Untitled" }, clip.source.ifBlank { "Saved page" },
                if (includeNotes && clip.note.isNotBlank()) listOf(clip.note)
                else clip.exportQuotes().map { "“$it”" }.toList())
        }
    }

@Composable
internal fun ExportReview(
    selection: ExportSelection,
    pages: List<Clip>,
    title: String,
    notes: Boolean,
    references: Boolean,
    back: () -> Unit,
    save: (() -> List<Clip>) -> Unit,
) {
    // Store exceptions so selecting or clearing the whole library stays constant time.
    val default = selection.default
    val changed = selection.changed
    val count = if (default) pages.size - changed.size else changed.size
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = back,
        title = { Text(if (references) "Review references" else "Review guide") },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("$count of ${pages.size} selected", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                    TextButton({
                        selection.default = count != pages.size
                        changed.clear()
                    }) { Text(if (count == pages.size) "Clear all" else "Select all") }
                }
                HorizontalDivider()
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    item {
                        Text(title.trim().ifBlank { "Reading guide" }, Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (references) "Check PDF viewer numbers against the printed pages."
                            else if (notes) "Private notes and tags included" else "Titles, collections and standalone quotes",
                            color = if (notes) colors.error else colors.onSurfaceVariant,
                        )
                    }
                    itemsIndexed(pages) { index, clip ->
                        val selected = changed[index] ?: default
                        Row(
                            Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox) {
                                if (it == default) changed.remove(index) else changed[index] = it
                            }.padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(selected, null, Modifier.semantics {
                                contentDescription = if (references) "Include reference ${index + 1}"
                                    else "Include page ${index + 1} in guide"
                            })
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!references || clip.source.isNotBlank()) Text(clip.source.ifBlank { "Saved page" },
                                    style = MaterialTheme.typography.labelMedium, color = colors.primary)
                                Text(clip.displayTitle.ifBlank { "Untitled" },
                                    style = MaterialTheme.typography.titleMedium)
                                if (references) clip.pdfPage()?.let { Text("PDF page $it") }
                                else if (notes && clip.note.isNotBlank()) Text(clip.note)
                                else for (quote in clip.exportQuotes()) Text("“$quote”")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        dismissButton = { TextButton(back) { Text("Back") } },
        confirmButton = {
            Button({
                // Freeze the selection before leaving Compose for the platform file picker.
                val baseline = default
                val exceptions = changed.toMap()
                save {
                    if (baseline && exceptions.isEmpty()) pages
                    else pages.filterIndexed { index, _ -> exceptions[index] ?: baseline }
                }
            }, enabled = count > 0) { Text("Choose file") }
        },
    )
}
