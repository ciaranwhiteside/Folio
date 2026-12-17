package folio

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

const val DOWNLOADS_TAB = 5

@Composable
internal fun TransferBar(queue: Transfers, open: () -> Unit) {
    val tasks by queue.tasks.collectAsState()
    val current = tasks.firstOrNull { !it.paused } ?: tasks.firstOrNull() ?: return

    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(colors.primary.copy(.08f))
            .clickable(onClick = open)
            .padding(20.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Outlined.Download, null, tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(
                current.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
            Text(current.status, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Manage (${tasks.size})",
            color = colors.primary,
            style = MaterialTheme.typography.labelLarge,
        )
    }
    current.progress?.let { fraction ->
        key(current.id) { TransferProgress(fraction, Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun TransferProgress(fraction: Float, modifier: Modifier) {
    val progress = animateFloatAsState(fraction, tween(220, easing = LinearEasing))
    LinearProgressIndicator({ progress.value }, modifier)
}

private fun remaining(seconds: Long) =
    when {
        seconds < 60 -> "Under a minute"
        seconds < 3600 -> "About ${(seconds+30)/60} min"
        else -> "About ${seconds/3600} h ${seconds%3600/60} min"
    }

@Composable
internal fun DownloadCenter(
    queue: Transfers,
    archives: List<Book>,
    open: (Book) -> Unit,
    explore: () -> Unit,
) {
    val tasks by queue.tasks.collectAsState()
    val colors = MaterialTheme.colorScheme
    var remove by remember { mutableStateOf<Transfer?>(null) }
    val space = rememberDownloadSpace(queue)
    val free = space?.free
    val local =
        remember(archives) {
            archives.asSequence().filterNot { it.id.startsWith("link-") }.take(8).toList()
        }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp, 6.dp, 18.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    free?.let { "${it.sizeLabel()} free" }.orEmpty(),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                FilledTonalButton(explore) {
                    Icon(Icons.Outlined.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Explore")
                }
            }
        }
        if (space != null && space.summary.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(space.summary, style = MaterialTheme.typography.bodyMedium)
                if (space.overBudget)
                    Text("Low storage. Pause a download or free up space.",
                        color = colors.error, style = MaterialTheme.typography.labelLarge)
                else if (space.active > 0)
                    Text("About ${space.available.sizeLabel()} free after active downloads",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (tasks.isEmpty())
            item {
                Surface(shape = RoundedCornerShape(24.dp), color = colors.surfaceVariant) {
                    Column(
                        Modifier.fillMaxWidth().padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.DownloadDone, null, tint = colors.primary)
                        Text("Queue empty", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Downloads and file imports appear here. You can keep reading while they run.",
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        items(tasks, key = { it.id }) { t ->
            Surface(shape = RoundedCornerShape(24.dp), color = colors.surfaceVariant) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t.label.substringBefore(" · "),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        t.progress?.let {
                            Text(
                                "${(it*100).toInt()}%",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.primary,
                            )
                        }
                    }
                    val detail =
                        t.label.substringAfter(" · ", "").split(" · ").joinToString(" · ") { code ->
                            when (code) {
                                "mini" -> "Mini"
                                "full",
                                "maxi" -> "Full"
                                "nopic" -> "Text only"
                                else -> catalogLanguages[code]?.takeIf { code.isNotBlank() } ?: code
                            }
                        }
                    val subtitle =
                        listOf(
                                detail,
                                if (t.unmetered && !t.canChangeNetwork) "Unmetered only" else "",
                            )
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                    if (subtitle.isNotEmpty())
                        Text(subtitle, style = MaterialTheme.typography.bodySmall)
                    val fraction =
                        t.progress
                            ?: if (t.total > 0) (t.retained.toFloat() / t.total).coerceIn(0f, 1f)
                            else 0f
                    TransferProgress(fraction, Modifier.fillMaxWidth().height(8.dp))
                    Text(
                        t.status.removeSuffix(" · Unmetered only"),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (t.progress == null && (t.retained > 0 || t.total > 0))
                        Text(
                            listOfNotNull(
                                    if (t.retained > 0) "${t.retained.sizeLabel()} saved" else null,
                                    if (t.total > 0) "${t.total.sizeLabel()} total" else null,
                                )
                                .joinToString(" · ")
                        )
                    if (t.speed > 0)
                        Text(
                            "${t.speed.sizeLabel()}/s" +
                                (t.seconds?.let { " · ${remaining(it)} left" } ?: ""),
                            color = colors.primary,
                        )
                    if (t.canChangeNetwork && t.paused) {
                        Row(
                            Modifier.fillMaxWidth()
                                .toggleable(t.unmetered, role = Role.Switch) {
                                    queue.setUnmetered(t.id, it)
                                }
                                .heightIn(min = 52.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Unmetered only", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (t.unmetered) "Wait for an unmetered connection"
                                    else "May use mobile data when resumed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Switch(t.unmetered, null)
                        }
                        if (t.networkSavePending)
                            Text(
                                "Unmetered only couldn’t be saved. Resume will try again before downloading. Check this setting if you restart Folio.",
                                color = colors.error,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button({ if (t.paused) queue.resume(t.id) else queue.pause(t.id) }) {
                            Icon(
                                if (t.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                null,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (!t.paused) "Pause"
                                else if (t.status == "Paused") "Resume" else "Retry"
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton({ remove = t }) { Text("Cancel") }
                    }
                }
            }
        }
        if (local.isNotEmpty())
            item {
                Text(
                    "Offline copies",
                    Modifier.padding(top = 14.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        items(local, key = { "copy-" + it.id }) { b ->
            Row(
                Modifier.fillMaxWidth().clickable { open(b) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(Icons.Outlined.CheckCircle, null, tint = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = MaterialTheme.typography.titleMedium)
                    Text(b.info, style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Outlined.MenuBook, null, tint = colors.primary)
            }
        }
    }
    remove?.let { t ->
        AlertDialog(
            { remove = null },
            title = { Text("Cancel transfer?") },
            text = {
                Text(
                    "This removes any partial copy of ${t.label.substringBefore(" · ")}. The original file stays intact."
                )
            },
            confirmButton = {
                TextButton({
                    queue.cancel(t.id)
                    remove = null
                }) {
                    Text("Cancel transfer", color = colors.error)
                }
            },
            dismissButton = { TextButton({ remove = null }) { Text("Keep transfer") } },
        )
    }
}
