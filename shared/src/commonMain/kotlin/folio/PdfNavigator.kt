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
    val strip = rememberLazyListState((current - 1).coerceAtLeast(0))
    val target = number.toIntOrNull()?.takeIf { it in 1..count }?.minus(1)
    val chosen = target ?: current
    var scrubbing by remember { mutableStateOf(false) }
    LaunchedEffect(target, scrubbing) {
        if (!scrubbing && target != null) strip.scrollToItem((target - 1).coerceAtLeast(0))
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
                OutlinedTextField(search, { search = it.take(120) }, singleLine = true,
                    label = { Text("Find a section") })
                val matches = remember(sections, search) { sections.filter { it.title.contains(search.trim(), true) } }
                if (matches.isEmpty()) Text("No matching sections", Modifier.padding(vertical = 12.dp))
                LazyColumn {
                    items(matches) { section ->
                        Row(Modifier.fillMaxWidth().clickable { select(section.page) }
                            .heightIn(min = 48.dp).padding(start = (section.depth.coerceAtMost(3) * 12).dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(section.title, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text("${section.page + 1}", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            } else Column(Modifier.verticalScroll(rememberScrollState())) {
                LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(count) { i ->
                        val bitmap by produceState<ImageBitmap?>(null, i) {
                            delay(70)
                            value = try { thumbnail(i) } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { null }
                        }
                        val c = MaterialTheme.colorScheme
                        Column(Modifier.width(84.dp).clickable(onClickLabel = "Go to page ${i+1}") { select(i) }
                            .semantics { selected = i == chosen }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(112.dp).background(c.surfaceVariant)
                                .border(if (i == chosen) 2.dp else 1.dp, if (i == chosen) c.primary else c.outlineVariant)) {
                                bitmap?.let { Image(it, "Preview page ${i+1}", Modifier.fillMaxSize().padding(3.dp)) }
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
                    modifier = Modifier.semantics { stateDescription = "Page ${chosen+1} of $count" },
                ) else Spacer(Modifier.height(12.dp))
                OutlinedTextField(number, { number = it.filter(Char::isDigit).take(9) },
                    label = { Text("Page 1–$count") }, isError = number.isNotBlank() && target == null,
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { target?.let(::select) }))
                if (sections.isNotEmpty()) TextButton({ contents = true }) { Text("Contents · ${sections.size}") }
            }
        },
        confirmButton = {
            if (contents) TextButton({ contents = false }) { Text("Pages") }
            else TextButton({ target?.let(::select) }, enabled = target != null) { Text("Go") }
        },
        dismissButton = { TextButton(close) { Text("Close") } },
    )
}
