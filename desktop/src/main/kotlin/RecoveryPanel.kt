import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
internal fun RecoveryPanel(files: List<String>, busy: Boolean, check: () -> Unit) {
    if (files.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    var start by remember(files) { mutableIntStateOf(0) }
    val end = minOf(files.size, start + 4)
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (files.size == 1) "1 collection unavailable" else "${files.size} collections unavailable",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
            )
            Text("Reconnect the drive and check again. If a file moved, open it from its new location.",
                style = MaterialTheme.typography.bodyMedium)
            if (expanded) {
                Surface(shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        files.subList(start, end).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        if (files.size > 4) {
                            Text("${start + 1}–$end of ${files.size}", style = MaterialTheme.typography.labelMedium)
                            FlowRow {
                                TextButton({ start = (start - 4).coerceAtLeast(0) }, enabled = start > 0) { Text("Previous") }
                                TextButton({ if (start + 4 < files.size) start += 4 }, enabled = end < files.size) { Text("Next") }
                            }
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(check, enabled = !busy) { Text(if (busy) "Checking files…" else "Check again") }
                TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide files" else "Show files") }
            }
        }
    }
}
