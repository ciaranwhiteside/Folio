package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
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
) {
    var confirm by remember { mutableStateOf(false) }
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
                    if (current != null) {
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
                                }
                                IconButton({ close(-1) }) {
                                    Icon(Icons.Outlined.Close, "Close current tab")
                                }
                            }
                        }
                    }
                    if (stacks.isEmpty())
                        Text(
                            if (current == null) "Search your library to start a tab."
                            else "Open a new tab to keep this page handy.",
                            Modifier.padding(vertical = 16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    LazyColumn(Modifier.weight(1f, false)) {
                        itemsIndexed(stacks) { i, stack ->
                            val p = stack.last()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.weight(1f)
                                        .clickable { switch(i) }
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
                                        books[p.book]?.title ?: "Collection unavailable",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.onSurfaceVariant,
                                        maxLines = 1,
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
            if (confirm) TextButton(clear) { Text(nav("Close all")) }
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
