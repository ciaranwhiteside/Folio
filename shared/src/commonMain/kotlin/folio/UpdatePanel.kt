package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdatePanel(
    checks: UpdateChecks,
    index: EditionIndex,
    close: () -> Unit,
    choose: (Listing) -> Unit,
) {
    val state by checks.report.collectAsState()
    val auto by checks.automatic.collectAsState()
    val matches = remember(index, state.items) { state.items.filter(index::update) }
    ModalBottomSheet(
        close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        LazyColumn(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Library updates",
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    IconButton(close) { Icon(Icons.Outlined.Close, "Close library updates") }
                }
                Text(
                    "Checks dated catalog downloads. Imported files and older downloads without edition details are excluded.",
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(auto, role = Role.Switch, onValueChange = checks::schedule)
                        .heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(checks.scheduleLabel, Modifier.weight(1f))
                    Switch(auto, null)
                }
                Text(
                    "Folio compares the public catalog on this device. New editions download only when you choose them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                if (state.busy) LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth())
                Button(
                    { if (state.busy) checks.cancel() else checks.refresh() },
                    Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    Icon(if (state.busy) Icons.Outlined.Close else Icons.Outlined.Refresh, null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.busy) "Cancel check · ${(state.progress*100).toInt()}%"
                        else if (state.failed) "Try again" else "Check now"
                    )
                }
            }
            if (state.failed)
                item {
                    Text(
                        "Couldn’t complete the catalog check. Previous results are still shown when available.",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            if (state.checked.isNotBlank())
                item {
                    Text(
                        if (matches.isEmpty()) "No updates found in the last check"
                        else "Available · ${matches.size}",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "${state.checked} · Matched ${state.matched} of ${state.total} editions",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            items(matches, key = { it.url }) { item ->
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(onClickLabel = "Review download") { choose(item) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ArchiveMark(item.subject(), 44)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            item.subject(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            listOf(
                                    item.languageLine(),
                                    item.editionName(),
                                    item.date,
                                    item.amount(),
                                )
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Icon(Icons.Outlined.Download, null)
                }
                HorizontalDivider()
            }
        }
    }
}
