package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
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
    Night("Night", "#081412", "#e4eee5", true);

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
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
        dragHandle = null,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val pin = maxHeight >= 620.dp && LocalDensity.current.fontScale <= 1.4f
            val preview: @Composable () -> Unit = {
                Surface(
                    color = paper.background,
                    contentColor = paper.text,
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
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!pin) preview()
                    tools()
                    FlowRow(
                        Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Paper.entries.forEach { p ->
                            val sample = p.resolve(dark)
                            val chosen = draft.paper == p
                            Column(
                                Modifier.clip(RoundedCornerShape(16.dp))
                                    .selectable(
                                        chosen,
                                        role = Role.RadioButton,
                                        onClick = { encoded = draft.copy(paper = p).encode() },
                                    )
                                    .padding(3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.size(65.dp, 46.dp)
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
                    HorizontalDivider()
                    Text(nav("Quick styles"), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        @Composable
                        fun style(label: String, book: Boolean, zoom: Int, spacing: Int, margin: Int) {
                            val selected = classic == book && size == zoom &&
                                draft.spacing == spacing && draft.margin == margin
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    classic = book
                                    size = zoom
                                    encoded = draft.copy(spacing = spacing, margin = margin).encode()
                                },
                                label = { Text(nav(label)) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = CircleShape,
                            )
                        }
                        style("Book", true, 110, 1, 1)
                        style("Compact", false, 100, 0, 0)
                        style("Large print", false, 130, 2, 0)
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
