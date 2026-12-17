package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
internal fun Reader(page: Page, zoom: Int, platform: Platform, open: (Page) -> Unit) {
    val key = "offset-${page.book}-${page.path}"
    val save = remember(platform, key) { platform.positionSaver(key) }
    val start = remember(platform, key) {
        if (save == null) 0
        else platform.read(key)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    }
    val scroll = rememberScrollState(start)
    DisposableEffect(page) {
        onDispose {
            save?.invoke(scroll.value.toString())
        }
    }
    val guide = guides.find { it.id == page.book }
        ?: platform.archives.value.find { it.id == page.book }
    val index = guide?.pages?.indexOfFirst { it.path == page.path } ?: -1
    val next = guide?.pages?.getOrNull(index + 1)
    val design = LocalReadingDesign.current
    val focus = LocalReadingFocus.current
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            if (!isDocumentId(page.book)) Landscape(page.book, Modifier.fillMaxWidth().height(190.dp), true)
            else Spacer(Modifier.height(22.dp))
            Column(
                Modifier.fillMaxWidth()
                    .offset(y = (-22).dp)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(c.surface)
                    .padding(horizontal = design.inset.dp, vertical = 12.dp)
            ) {
                if (guide != null && index >= 0) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        Row(
                            Modifier.clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !focus, onClickLabel = "Guide contents") {
                                    expanded = true
                                }
                                .heightIn(min = if (focus) 0.dp else 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                guide.title.uppercase() +
                                    "   ·   " +
                                    (index + 1) +
                                    " / " +
                                    guide.pages.size,
                                Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.labelMedium,
                                letterSpacing = 1.2.sp,
                                color = c.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!focus)
                                Icon(
                                    Icons.Outlined.ExpandMore,
                                    "Guide contents",
                                    Modifier.padding(start = 6.dp),
                                    tint = c.primary,
                                )
                        }
                        DropdownMenu(
                            expanded,
                            { expanded = false },
                            containerColor = c.surfaceContainer,
                        ) {
                            guide.pages.forEachIndexed { i, item ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            item.title,
                                            color = if (i == index) c.primary else c.onSurface,
                                            fontWeight =
                                                if (i == index) FontWeight.Bold
                                                else FontWeight.Normal,
                                        )
                                    },
                                    leadingIcon = { Text((i + 1).toString().padStart(2, '0')) },
                                    modifier = Modifier.semantics { selected = i == index },
                                    onClick = {
                                        expanded = false
                                        if (i != index) open(item)
                                    },
                                )
                            }
                        }
                    }
                }
                SelectionContainer {
                    Column {
                        Text(
                            page.title,
                            Modifier.padding(top = 2.dp).semantics { heading() },
                            fontSize = 34.sp,
                            lineHeight = 39.sp,
                            fontFamily = LocalDisplay.current,
                        )
                        page.body.split("\n\n").forEach { paragraph ->
                            if (paragraph.length < 50 && !paragraph.endsWith("."))
                                Text(
                                    paragraph,
                                    Modifier.padding(top = 26.dp).semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontSize = (zoom * .24f).sp,
                                    lineHeight = (zoom * .29f).sp,
                                )
                            else
                                Text(
                                    paragraph,
                                    Modifier.padding(top = 20.dp),
                                    fontFamily =
                                        if (LocalUseSerif.current) FontFamily.Serif
                                        else LocalInterface.current,
                                    fontSize = (zoom * .19f).sp,
                                    lineHeight = (zoom * .19f * design.leading).sp,
                                )
                        }
                    }
                }
                if (next != null && !focus) {
                    HorizontalDivider(Modifier.padding(vertical = 24.dp), color = c.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(c.surfaceVariant)
                            .clickable(onClickLabel = "Read next article") { open(next) }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                "Next in " + guide.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = c.primary,
                            )
                            Text(
                                next.title,
                                Modifier.padding(top = 4.dp),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = c.primary)
                    }
                }
                Spacer(Modifier.height(48.dp))
            }
        }
        if (!focus)
            ReadingProgress {
                if (scroll.maxValue <= 0) 1f else scroll.value.toFloat() / scroll.maxValue
            }
    }
}

@Composable
fun ReadingProgress(fraction: () -> Float) {
    val c = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(3.dp)) {
        drawRect(c.primary.copy(.1f))
        drawRect(c.primary, size = size.copy(width = size.width * fraction().coerceIn(0f, 1f)))
    }
}

@Composable
internal fun DiscoverGuides(books: List<Book>, open: (Page) -> Unit) {
    val available = remember(books) { books.filter { it.pages.isNotEmpty() } }
    if (available.isEmpty()) {
        Text(
            "Search titles and indexed text",
            Modifier.padding(20.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    var round by remember { mutableIntStateOf(0) }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "From your guides",
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        IconButton({ round++ }) { Icon(Icons.Outlined.Refresh, "Show different articles") }
    }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    ) {
        itemsIndexed(available, key = { _, b -> b.id }) { index, book ->
            val p = book.pages[(round + index) % book.pages.size]
            Column(Modifier.width(176.dp).clip(RoundedCornerShape(18.dp)).clickable { open(p) }) {
                Landscape(
                    book.id,
                    Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(18.dp)),
                    true,
                )
                Text(
                    book.title,
                    Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    p.title,
                    style = MaterialTheme.typography.titleLarge,
                    lineHeight = 25.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
