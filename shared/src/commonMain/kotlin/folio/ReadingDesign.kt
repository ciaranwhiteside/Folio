package folio

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CancellationException

enum class Paper(val label: String, val bg: String, val ink: String, val night: Boolean) {
    Auto("Auto", "#fbf8ef", "#102e29", false),
    Day("Day", "#ffffff", "#172723", false),
    Warm("Sepia", "#f6e7ca", "#402f20", false),
    Night("Night", "#081412", "#e4eee5", true),
    Mist("Mist", "#e3eee9", "#16362f", false),
    Dusk("Dusk", "#202337", "#f4e8da", true);

    fun resolve(dark: Boolean) = if (this == Auto && dark) Night else this

    fun color(hex: String) = Color(hex.drop(1).toLong(16) or 0xff000000L)

    val background
        get() = color(bg)

    val text
        get() = color(ink)
}

data class ReadingDesign(val paper: Paper = Paper.Auto, val spacing: Int = 1, val margin: Int = 1) {
    val leading
        get() = listOf(1.4f, 1.65f, 1.95f)[spacing]

    val inset
        get() = listOf(14, 24, 36)[margin]

    fun encode() = "${paper.name},$spacing,$margin"

    companion object {
        fun read(value: String?): ReadingDesign {
            val fields = value.orEmpty().split(',')
            fun index(i: Int) = fields.getOrNull(i)?.toIntOrNull()?.takeIf { it in 0..2 } ?: 1
            return ReadingDesign(
                Paper.entries.firstOrNull { it.name == fields.first() } ?: Paper.Auto,
                index(1),
                index(2),
            )
        }
    }
}

val LocalReadingDesign = compositionLocalOf { ReadingDesign() }

@Composable
private fun Options(title: String, choices: List<String>, selected: Int, change: (Int) -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        choices.forEachIndexed { i, name ->
            FilterChip(
                i == selected,
                { change(i) },
                { Text(name) },
                Modifier.heightIn(min = 48.dp),
                shape = CircleShape,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingSheet(
    platform: Platform,
    nav: Navigation,
    design: ReadingDesign,
    dark: Boolean,
    serif: Boolean,
    zoom: Int,
    close: () -> Unit,
    passage: suspend () -> String,
    tools: @Composable () -> Unit = {},
    apply: (ReadingDesign, Boolean, Int) -> Unit,
) {
    var encoded by rememberSaveable { mutableStateOf(design.encode()) }
    val draft = remember(encoded) { ReadingDesign.read(encoded) }
    var size by rememberSaveable { mutableIntStateOf(zoom) }
    var classic by rememberSaveable { mutableStateOf(serif) }
    val sample by produceState("") {
        value = try {
            passage().take(480).replace(Regex("\\s+"), " ").trim()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { "" }
    }
    val paper = draft.paper.resolve(dark)
    val previewBg by animateColorAsState(paper.background)
    val previewFg by animateColorAsState(paper.text)
    var favourite by remember { mutableStateOf(ReaderStyle.read(platform.read("reader-favourite"))) }
    val current = ReaderStyle(draft, classic, size)
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
        dragHandle = null,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val pin = maxHeight >= 620.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val preview: @Composable () -> Unit = {
                Surface(
                    color = previewBg,
                    contentColor = previewFg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, c.outlineVariant),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) {
                    Text(
                        sample.ifBlank { "Beyond the last ridge, the forest rises into a sea of clouds." },
                        Modifier.padding(horizontal = draft.inset.dp, vertical = 12.dp),
                        fontFamily = if (classic) FontFamily.Serif else LocalInterface.current,
                        fontSize = (size * .19f).sp,
                        lineHeight = (size * .19f * draft.leading).sp,
                        maxLines = if (size > 130) 2 else 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        nav("Reading preferences"),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton({
                        encoded = ReadingDesign().encode()
                        classic = true
                        size = 100
                    }) {
                        Text(nav("Reset"))
                    }
                }
                if (pin) preview()
                Column(
                    Modifier.weight(1f, fill = false).preferenceScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!pin) preview()
                    tools()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(nav("Quick styles"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (favourite == current) {
                            Text("Style saved", color = c.primary, style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(12.dp))
                        } else PreferenceAction(platform, "reader-favourite", current.encode(), { favourite = current }) {
                            Text(if (favourite == null) "Save my style" else "Update my style")
                        }
                    }
                    FlowRow(
                        Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val styles = listOfNotNull(favourite?.let { "My style" to it }) + readerStyles(draft.paper)
                        styles.forEach { (label, style) ->
                            val chosen = current == style && (label == "My style" || favourite != current)
                            val swatch = style.design.paper.resolve(dark)
                            val shape = RoundedCornerShape(18.dp)
                            Column(Modifier.width(if (this@BoxWithConstraints.maxWidth < 320.dp) 112.dp else 132.dp).clip(shape).background(swatch.background)
                                .border(if (chosen) 3.dp else 1.dp, if (chosen) c.primary else c.outlineVariant, shape)
                                .selectable(chosen, role = Role.RadioButton) {
                                    encoded = style.design.encode()
                                    classic = style.serif
                                    size = style.size
                                }.padding(10.dp)) {
                                Text(nav(label), color = swatch.text, fontFamily = if (style.serif) FontFamily.Serif else LocalInterface.current,
                                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                Text("${style.size}% · ${swatch.label}", color = swatch.text,
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    Text("Paper", style = MaterialTheme.typography.titleMedium)
                    val swatches = when {
                        this@BoxWithConstraints.maxWidth >= 350.dp && LocalDensity.current.fontScale <= 1.15f -> 6
                        this@BoxWithConstraints.maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.6f -> 3
                        else -> 2
                    }
                    FlowRow(
                        Modifier.fillMaxWidth().selectableGroup(),
                        maxItemsInEachRow = swatches,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Paper.entries.forEach { p ->
                            val sample = p.resolve(dark)
                            val chosen = draft.paper == p
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                                    .selectable(
                                        chosen,
                                        role = Role.RadioButton,
                                        onClick = { encoded = draft.copy(paper = p).encode() },
                                    )
                                    .padding(3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().height(46.dp)
                                        .background(sample.background, RoundedCornerShape(13.dp))
                                        .border(
                                            if (chosen) 3.dp else 1.dp,
                                            if (chosen) c.primary else c.outlineVariant,
                                            RoundedCornerShape(13.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "Aa",
                                        Modifier.clearAndSetSemantics {},
                                        color = sample.text,
                                        fontFamily = LocalDisplay.current,
                                        fontSize = 20.sp,
                                    )
                                }
                                Text(
                                    p.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Text size",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        FilledTonalIconButton(
                            { size = (size - 10).coerceAtLeast(80) },
                            enabled = size > 80,
                            modifier = Modifier.semantics { contentDescription = "Smaller text" },
                        ) {
                            Text("−", fontSize = 22.sp)
                        }
                        Text(
                            "$size%",
                            Modifier.padding(horizontal = 10.dp).semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                        FilledTonalIconButton(
                            { size = (size + 10).coerceAtMost(180) },
                            enabled = size < 180,
                            modifier = Modifier.semantics { contentDescription = "Larger text" },
                        ) {
                            Text("+", fontSize = 22.sp)
                        }
                    }
                    Options("Typeface", listOf("Serif", "Sans serif"), if (classic) 0 else 1) {
                        classic = it == 0
                    }
                    Options("Line spacing", listOf("Tight", "Regular", "Airy"), draft.spacing) {
                        encoded = draft.copy(spacing = it).encode()
                    }
                    Options("Margins", listOf("Narrow", "Standard", "Wide"), draft.margin) {
                        encoded = draft.copy(margin = it).encode()
                    }

                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(close) { Text(nav("Cancel")) }
                    Button({ apply(draft, classic, size) }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(nav("Done"))
                    }
                }
            }
        }
    }
}

/** The fixed action row otherwise hides the fact that the middle pane scrolls. */
@Composable
internal fun Modifier.preferenceScroll(state: ScrollState): Modifier {
    val ink = MaterialTheme.colorScheme.primary.copy(alpha = .68f)
    return drawWithContent {
        drawContent()
        val range = state.maxValue
        val height = size.height
        if (range > 0 && height > 0f) {
            val stroke = 3.dp.toPx()
            val x = if (layoutDirection == LayoutDirection.Rtl) stroke else size.width - stroke
            val length = maxOf(24.dp.toPx(), height * height / (height + range)).coerceAtMost(height)
            val y = (height - length) * (state.value.toFloat() / range)
            drawLine(ink, Offset(x, y), Offset(x, y + length), stroke, StrokeCap.Round)
        }
    }.padding(end = 8.dp).verticalScroll(state)
}
