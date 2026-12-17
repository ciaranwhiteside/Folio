package io.folio.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import folio.Page
import kotlinx.coroutines.*
import org.jsoup.Jsoup

@Composable
internal fun ReaderProblem(
    page: Page,
    retry: () -> Unit,
    open: (Page) -> Unit,
    browse: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Icon(
            Icons.Outlined.MenuBook,
            null,
            Modifier.size(42.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            "Can’t open this page",
            Modifier.padding(vertical = 12.dp),
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            "This entry may be missing, unreadable or in an unsupported format. If you linked the file, check that it’s still available."
        )
        Spacer(Modifier.height(20.dp))
        Button(retry) { Text("Try again") }
        if (browse != null) TextButton(browse) { Text("Browse collection") }
        else if (page.path.isNotBlank())
            TextButton({ open(Page(page.book, "", "Collection home")) }) { Text("Collection home") }
    }
}

@Composable
private fun TalkPoster(source: ArticleSource, path: String) {
    val poster by
        produceState<ImageBitmap?>(null, path) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching {
                            val html = source.resource(path).second
                            require(html.size < 512000)
                            val src =
                                Jsoup.parse(html.decodeToString())
                                    .selectFirst("video[poster]")!!
                                    .attr("poster")
                            decodePhoto(
                                source,
                                ArchivePhoto(requireNotNull(assetPath(path, src)), ""),
                                true,
                            )
                        }
                        .getOrNull()
                }
        }
    Box(
        Modifier.size(96.dp, 72.dp).clip(MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center,
    ) {
        poster?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (poster == null) Icon(Icons.Outlined.PlayCircle, null)
    }
}

internal fun bookPath(path: String) = path.replace(Regex("""_cover(?=\.\d+$)"""), "")

@Composable
internal fun ArchiveShelf(
    source: ArticleSource,
    page: Page,
    kind: String,
    open: (Page) -> Unit,
    close: (() -> Unit)?,
    interactive: () -> Unit,
) {
    var start by rememberSaveable { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val title =
        when (kind) {
            "talks" -> "Talks"
            "books" -> "Books"
            else -> "Browse collection"
        }
    var query by rememberSaveable { mutableStateOf("") }
    val library = (LocalContext.current.applicationContext as FolioApp).store
    var enableSearch by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            if (close != null)
                IconButton(close) { Icon(Icons.Outlined.Close, "Close collection browser") }
        }
        TextButton(interactive, Modifier.padding(horizontal = 12.dp)) {
            Icon(Icons.Outlined.Code, null)
            Spacer(Modifier.width(8.dp))
            Text("Open interactive view")
        }
        if (enableSearch)
            OutlinedTextField(
                query,
                {
                    query = it
                    start = 0
                },
                placeholder = { Text("Search this collection") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                trailingIcon = {
                    if (query.isNotEmpty())
                        IconButton({ query = "" }) { Icon(Icons.Outlined.Close, "Clear search") }
                },
            )
        key(start, attempt, query) {
            val batch by
                produceState<Result<Pair<Int, List<Pair<String, String>>>>?>(null) {
                    if (query.isNotBlank()) delay(200)
                    value =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                if (query.isBlank()) source.titles(start)
                                else {
                                    val matches =
                                        library.search(folio.Book(page.book, "", ""), query.trim())
                                    matches.size to matches.map { it.path to it.title }
                                }
                            }
                        }
                    if (query.isBlank() && (value?.getOrNull()?.first ?: 0) > 48)
                        enableSearch = true
                }
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) results@{
                val data = batch?.getOrNull()
                if (data == null) {
                    if (batch == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else {
                        Text("Couldn’t read the title index.")
                        TextButton({ attempt++ }) { Text("Try again") }
                    }
                    return@results
                }
                val (total, entries) = data
                val covers = kind == "books" && entries.any { bookPath(it.first) != it.first }
                val rows =
                    entries.filterNot {
                        it.first == page.path ||
                            (kind == "talks" && it.first == "index") ||
                            (covers && bookPath(it.first) == it.first)
                    }
                Text(
                    if (query.isNotBlank()) "${rows.size} matches"
                    else if (total <= 48)
                        "${rows.size} offline " + if (rows.size == 1) "title" else "titles"
                    else "Index ${start+1}–${minOf(start+48,total)} of $total",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (rows.isEmpty())
                        item {
                            Text(
                                if (query.isNotBlank()) "Try another title or keyword."
                                else "No readable titles in this part of the index."
                            )
                        }
                    items(rows) { (path, name) ->
                        val target =
                            if (kind == "books" || path.contains("_cover.")) bookPath(path)
                            else path
                        Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceVariant) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { open(Page(page.book, target, name)) }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (kind == "talks") TalkPoster(source, path)
                                else Icon(Icons.Outlined.MenuBook, null, tint = colors.primary)
                                Text(
                                    name,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Icon(
                                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    null,
                                    tint = colors.primary,
                                )
                            }
                        }
                    }
                }
                if (total > 48 && query.isBlank())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ start -= 48 }, enabled = start > 0) { Text("Previous") }
                        TextButton({ start += 48 }, enabled = start + 48 < total) { Text("Next") }
                    }
            }
        }
    }
}
