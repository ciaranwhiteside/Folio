package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

data class PdfSection(val title: String, val page: Int, val depth: Int)

@Composable
fun PdfNavigator(
    current: Int, count: Int, close: () -> Unit, go: (Int) -> Unit,
    outline: (suspend () -> List<PdfSection>)? = null,
    thumbnail: suspend (Int) -> ImageBitmap?,
) {
    var number by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var contents by remember { mutableStateOf(false) }
    val sections by produceState(emptyList<PdfSection>()) {
        if (outline != null) value = try { outline() } catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
    }
    val active = remember(sections, current) {
        var best = -1
        sections.forEachIndexed { index, section ->
            if (section.page <= current && (best < 0 || section.page > sections[best].page)) best = index
        }
        best
    }
    val strip = rememberLazyListState((current - 1).coerceAtLeast(0))
    val target = number.toIntOrNull()?.takeIf { it in 1..count }?.minus(1)
    val chosen = target ?: current
    var scrubbing by remember { mutableStateOf(false) }
    LaunchedEffect(target, scrubbing) {
        if (!scrubbing && (target != null || number.isEmpty())) strip.scrollToItem((chosen - 1).coerceAtLeast(0))
    }
    fun select(i: Int) {
        close()
        go(i)
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (contents) "PDF contents" else "Go to page") },
        text = {
            if (contents) Column {
                val query = search.trim()
                val matches = remember(sections, query) {
                    if (query.isEmpty()) sections else sections.filter { it.title.contains(query, true) }
                }
                val list = rememberLazyListState()
                LaunchedEffect(query, active) {
                    list.scrollToItem(if (query.isEmpty()) active.coerceAtLeast(0) else 0)
                }
                OutlinedTextField(search, { search = it.take(120) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Find a section") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { matches.firstOrNull()?.let { select(it.page) } }),
                    trailingIcon = if (search.isEmpty()) null else {
                        { TextButton({ search = "" }) { Text("Clear") } }
                    })
                if (matches.isEmpty()) Column(Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text("No matching sections")
                    Text("Try a shorter title or clear the search.", style = MaterialTheme.typography.bodySmall)
                }
                LazyColumn(state = list, modifier = Modifier.padding(top = 8.dp)) {
                    items(matches) { section ->
                        val here = section === sections.getOrNull(active)
                        val colors = MaterialTheme.colorScheme
                        Row(Modifier.fillMaxWidth()
                            .background(if (here) colors.secondaryContainer else colors.surface.copy(alpha = 0f),
                                MaterialTheme.shapes.medium)
                            .semantics { selected = here }
                            .clickable(onClickLabel = "Go to page ${section.page + 1}") { select(section.page) }
                            .heightIn(min = 48.dp).padding(start = (8 + section.depth.coerceIn(0, 3) * 12).dp,
                                end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(section.title, Modifier.weight(1f).padding(end = 8.dp), maxLines = 3,
                                color = if (here) colors.onSecondaryContainer else colors.onSurface,
                                overflow = TextOverflow.Ellipsis)
                            Text("${section.page + 1}", color = if (here) colors.onSecondaryContainer else colors.primary)
                        }
                    }
                }
            } else Column(Modifier.verticalScroll(rememberScrollState())) {
                if (sections.isNotEmpty()) TextButton({ contents = true }) { Text("Contents · ${sections.size}") }
                LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(count) { i ->
                        var loaded by remember(i) { mutableStateOf(false) }
                        val bitmap by produceState<ImageBitmap?>(null, i) {
                            delay(70)
                            value = try { thumbnail(i) } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { null }
                            loaded = true
                        }
                        val c = MaterialTheme.colorScheme
                        Column(Modifier.width(84.dp).clickable(onClickLabel = "Go to page ${i+1}") { select(i) }
                            .semantics { selected = i == chosen }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(112.dp).background(c.surfaceVariant)
                                .border(if (i == chosen) 2.dp else 1.dp, if (i == chosen) c.primary else c.outlineVariant)) {
                                val preview = bitmap
                                if (preview != null) Image(preview, "Preview page ${i+1}", Modifier.fillMaxSize().padding(3.dp))
                                else if (loaded) Text("No preview", Modifier.align(Alignment.Center).padding(4.dp),
                                    color = c.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                else CircularProgressIndicator(Modifier.align(Alignment.Center).size(20.dp), strokeWidth = 2.dp)
                            }
                            Text("${i+1}", color = if (i == chosen) c.primary else c.onSurfaceVariant)
                        }
                    }
                }
                if (count > 4) Slider(
                    chosen.toFloat(), {
                        scrubbing = true
                        number = (it.roundToInt() + 1).toString()
                    }, valueRange = 0f..(count - 1).toFloat(), onValueChangeFinished = { scrubbing = false },
                    modifier = Modifier.semantics {
                        contentDescription = "Choose PDF page"
                        stateDescription = "Page ${chosen+1} of $count"
                    },
                ) else Spacer(Modifier.height(12.dp))
                val invalid = number.isNotEmpty() && target == null
                OutlinedTextField(number, { number = it.filter(Char::isDigit).take(9) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Page 1–$count") }, isError = invalid,
                    supportingText = if (invalid) {{ Text("Enter a page from 1 to $count.") }} else null,
                    trailingIcon = if (number.isNotEmpty()) {{ TextButton({ number = "" }) { Text("Clear") } }} else null,
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { target?.let(::select) }))
            }
        },
        confirmButton = {
            if (contents) TextButton({ contents = false }) { Text("Pages") }
            else TextButton({ target?.let(::select) }, enabled = target != null) { Text("Go") }
        },
        dismissButton = { TextButton(close) { Text("Close") } },
    )
}
