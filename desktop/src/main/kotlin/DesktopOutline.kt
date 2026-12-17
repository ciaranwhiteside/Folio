import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import folio.*
import kotlinx.coroutines.*

@Composable
internal fun DesktopOutline(
    blocks: List<ArticleBlock>,
    state: LazyListState,
    active: String,
    highlightMatches: (String) -> Unit,
    browse: @Composable () -> Unit,
) {
    var mode by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val headings =
        remember(blocks) { blocks.indices.filter { blocks[it].tag in listOf("h1", "h2", "h3") } }
    val found by
        produceState<List<Int>>(emptyList(), query, blocks) {
            value =
                if (query.isBlank()) headings
                else
                    withContext(Dispatchers.Default) {
                        blocks.indices.filter { blocks[it].text.contains(query, true) }
                    }
        }
    Row(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        browse()
        TextButton(
            {
                query = ""
                mode = "Contents"
            },
            enabled = headings.isNotEmpty(),
        ) {
            Text("Contents")
        }
        TextButton({
            query = active
            mode = "Find in page"
        }) {
            Text("Find in page")
        }
        if (active.isNotBlank())
            IconButton({ highlightMatches("") }) {
                Icon(androidx.compose.material.icons.Icons.Outlined.Close, "Clear highlights")
            }
        Spacer(Modifier.weight(1f))
        Text(
            "${100*(state.firstVisibleItemIndex+1)/blocks.size}%",
            style = MaterialTheme.typography.labelLarge,
        )
    }
    LinearProgressIndicator(
        progress = { (state.firstVisibleItemIndex + 1).toFloat() / blocks.size },
        modifier = Modifier.fillMaxWidth(),
    )
    if (mode.isNotEmpty())
        AlertDialog(
            { mode = "" },
            title = { Text(mode) },
            text = {
                Column {
                    if (mode == "Find in page")
                        OutlinedTextField(
                            query,
                            { query = it },
                            singleLine = true,
                            placeholder = { Text("Search this article") },
                        )
                    if (found.isEmpty()) Text("No matches", Modifier.padding(12.dp))
                    key(query) {
                        LazyColumn(Modifier.heightIn(max = 380.dp)) {
                            items(found) { index ->
                                val block = blocks[index]
                                val start =
                                    if (query.isBlank()) 0
                                    else
                                        (block.text.indexOf(query, ignoreCase = true) - 26)
                                            .coerceAtLeast(0)
                                Text(
                                    highlight(
                                        (if (start > 0) "…" else "") + block.text.drop(start),
                                        query,
                                    ),
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            highlightMatches(query)
                                            mode = ""
                                            scope.launch { state.scrollToItem(index) }
                                        }
                                        .padding(14.dp),
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ mode = "" }) { Text("Done") } },
        )
}
