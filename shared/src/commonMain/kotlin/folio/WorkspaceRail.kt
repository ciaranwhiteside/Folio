package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class WorkspaceCommand {
    Search,
    NewTab,
    Reopen,
    Tabs,
    Open,
    Back,
    Focus,
    Save,
    Preferences,
    Shortcuts,
}

@Composable
internal fun WorkspaceRail(
    nav: Navigation,
    tabs: List<Pair<String, ImageVector>>,
    selected: Int,
    current: Page?,
    parked: List<List<Page>>,
    books: Map<String, Book>,
    go: (Int) -> Unit,
    switch: (Int) -> Unit,
    command: (WorkspaceCommand) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.width(248.dp)
            .fillMaxHeight()
            .background(c.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 16.dp)
    ) {
        Row(
            Modifier.height(52.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo()
            Spacer(Modifier.width(10.dp))
            Text("Folio", style = MaterialTheme.typography.headlineMedium)
        }
        Spacer(Modifier.height(12.dp))
        Button({ command(WorkspaceCommand.Open) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Open files")
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item {
                TextButton({ command(WorkspaceCommand.Search) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Search, null)
                    Spacer(Modifier.width(12.dp))
                    Text("Search", Modifier.weight(1f))
                    Text("Ctrl K", style = MaterialTheme.typography.labelSmall)
                }
            }
            itemsIndexed(
                tabs +
                    listOf(
                        nav("Storage") to Icons.Outlined.Storage,
                        nav("Downloads") to Icons.Outlined.Download,
                    )
            ) { i, (title, icon) ->
                NavigationDrawerItem(
                    label = { Text(title) },
                    selected = selected == i,
                    onClick = { go(i) },
                    icon = { Icon(icon, null) },
                )
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ command(WorkspaceCommand.Tabs) }, Modifier.weight(1f)) {
                        Text(
                            nav("Reading tabs"),
                            Modifier.fillMaxWidth(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton({ command(WorkspaceCommand.NewTab) }) {
                        Icon(Icons.Outlined.Add, nav("New tab"))
                    }
                }
            }
            if (current != null)
                item { TabRowLabel(current, books, true) { command(WorkspaceCommand.Tabs) } }
            itemsIndexed(parked) { i, stack ->
                TabRowLabel(stack.last(), books, false) { switch(i) }
            }
        }
        HorizontalDivider()
        TextButton(
            { command(WorkspaceCommand.Shortcuts) },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Outlined.Keyboard, null)
            Spacer(Modifier.width(12.dp))
            Text("Shortcuts", Modifier.weight(1f))
            Text("F1", style = MaterialTheme.typography.labelSmall)
        }
        TextButton(
            { command(WorkspaceCommand.Preferences) },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Outlined.Settings, null)
            Spacer(Modifier.width(12.dp))
            Text(nav("Preferences"), Modifier.weight(1f))
        }
    }
}

@Composable
private fun TabRowLabel(
    page: Page,
    books: Map<String, Book>,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) c.primaryContainer else c.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                page.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                books[page.book]?.title ?: "Unavailable",
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun KeyboardShortcuts(close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Keyboard shortcuts") },
        text = {
            Column(Modifier.preferenceScroll(rememberScrollState())) {
                Shortcut("Search library", "Ctrl + K")
                Shortcut("Open files", "Ctrl + O")
                Shortcut("New tab", "Ctrl + T")
                Shortcut("Reading tabs", "Ctrl + Tab")
                Shortcut("Reopen closed tabs", "Ctrl + Shift + T")
                Shortcut("Go back", "Alt + ←")
                Shortcut("Preferences", "Ctrl + ,")
                Shortcut("Shortcuts", "F1")
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("While reading", style = MaterialTheme.typography.titleMedium)
                Shortcut("Toggle bookmark", "Ctrl + D")
                Shortcut("Focus mode", "F11")
                Shortcut("Find in supported documents", "Ctrl + F")
                Shortcut("Next match", "F3")
                Shortcut("Previous match", "Shift + F3")
            }
        },
        confirmButton = { TextButton(close) { Text("Done") } },
    )
}

@Composable
private fun Shortcut(action: String, binding: String) {
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(action, Modifier.padding(end = 12.dp))
        Text(binding, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary)
    }
}
