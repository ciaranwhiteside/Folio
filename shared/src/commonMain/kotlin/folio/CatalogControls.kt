package folio

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
private fun Option(label: String, checked: Boolean, count: Int?, modifier: Modifier, change: (Boolean) -> Unit) {
    val ui = LocalCatalogLanguage.current
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val fg by animateColorAsState(if (checked) c.onPrimary else c.onSurface, tween(140))
    val fill by animateColorAsState(if (checked) c.primary else c.surface, tween(140))
    Row(
        modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, if (checked) c.primary else c.outlineVariant, shape)
            .toggleable(checked, role = Role.Checkbox, onValueChange = change)
            .heightIn(min = 56.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            if (checked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            null,
            Modifier.size(19.dp).selectionMotion(checked),
            tint = if (checked) fg else c.onSurfaceVariant,
        )
        Spacer(Modifier.width(7.dp))
        Column {
            Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (count != null) Text(
                if (checked) ui.localized("Remove to show $count", "Sans ce filtre · $count", "Sin este filtro · $count")
                else if (count == 0) ui.catalog("No matches")
                else ui.localized("Show $count", "Afficher $count", "Mostrar $count"),
                color = if (checked) fg else c.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

// Measure wrapped labels at the actual half width before equalizing the two cells.
@Composable
private fun FilterPair(
    stacked: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (stacked) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val cell = Modifier.weight(1f).fillMaxHeight()
            first(cell)
            second(cell)
        }
    }
}

@Composable
internal fun CatalogControls(
    lang: String,
    language: () -> Unit,
    order: CatalogOrder,
    sort: (CatalogOrder) -> Unit,
    small: Boolean,
    onSize: (Boolean) -> Unit,
    images: Boolean,
    onImages: (Boolean) -> Unit,
    indexed: Boolean,
    onIndex: (Boolean) -> Unit,
    fits: Boolean,
    onFits: (Boolean) -> Unit,
    counts: Map<CatalogConstraint, Int>,
) {
    val ui = LocalCatalogLanguage.current
    val c = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        // Keep results within reach at intermediate text scales. Labels can wrap within each cell.
        val stacked = maxWidth < 252.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
        FlowRow(
            Modifier.fillMaxWidth(),
            maxItemsInEachRow = if (stacked) 1 else 2,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.weight(1f)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = ui.catalog("Choose language")) {
                        focus.clearFocus()
                        language()
                    }
                    .heightIn(min = 48.dp)
                    .padding(start = 4.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Language, null, Modifier.size(19.dp), tint = c.primary)
                Spacer(Modifier.width(7.dp))
                Text(
                    ui.catalog(catalogLanguages[lang] ?: lang),
                    Modifier.weight(1f, false),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Outlined.ArrowDropDown, null, tint = c.primary)
            }
            Box(Modifier.weight(1f), contentAlignment = if (stacked) Alignment.CenterStart else Alignment.CenterEnd) {
                Row(
                    Modifier.then(if (stacked) Modifier.fillMaxWidth() else Modifier)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = ui.catalog("Sort collections")) {
                            focus.clearFocus()
                            menu = true
                        }
                        .heightIn(min = 48.dp)
                        .padding(end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Sort, null, Modifier.size(19.dp), tint = c.primary)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        ui.catalog(order.label),
                        color = c.primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                DropdownMenu(menu, { menu = false }) {
                    CatalogOrder.entries.forEach { o ->
                        DropdownMenuItem(
                            { Text(ui.catalog(o.label)) },
                            {
                                sort(o)
                                menu = false
                            },
                            trailingIcon = {
                                if (o == order) Icon(Icons.Outlined.Check, ui.catalog("Selected"))
                            },
                        )
                    }
                }
            }
            FilterPair(stacked, { cell ->
                Option(ui.catalog("Under 1 GB"), small, counts[CatalogConstraint.Size], cell) {
                    focus.clearFocus()
                    onSize(it)
                }
            }) { cell ->
                Option(ui.catalog("With images"), images, counts[CatalogConstraint.Images], cell) {
                    focus.clearFocus()
                    onImages(it)
                }
            }
            FilterPair(stacked, { cell ->
                Option(ui.catalog("Fits storage"), fits, counts[CatalogConstraint.Space], cell) {
                    focus.clearFocus()
                    onFits(it)
                }
            }) { cell ->
                Option(ui.catalog("Full-text index"), indexed, counts[CatalogConstraint.Index], cell) {
                    focus.clearFocus()
                    onIndex(it)
                }
            }
        }
    }
}

@Composable
internal fun CatalogSummary(
    title: String,
    loaded: Int,
    shown: Int,
    active: Boolean,
    clear: () -> Unit,
) {
    val ui = LocalCatalogLanguage.current
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            if (loaded > 0)
                Text(
                    if (shown < 0) ui.localized("Filtering $loaded editions…", "Filtrage en cours…", "Filtrando…")
                    else if (active) ui.localized("$shown of $loaded editions match", "$shown sur $loaded", "$shown de $loaded")
                    else if (loaded == 1) ui.localized("1 edition loaded", "1 édition chargée", "1 edición cargada")
                    else ui.localized("$loaded editions loaded", "$loaded éditions chargées", "$loaded ediciones cargadas"),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                )
        }
        if (active) TextButton(clear) { Text(ui.catalog("Clear filters")) }
    }
}
