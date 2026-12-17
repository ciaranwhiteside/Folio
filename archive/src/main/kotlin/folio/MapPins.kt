package folio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray

// A pin is an explicit user action. Do not persist GPS fixes, trails or camera history.
internal object SavedPins {
    private const val key = "map-pins-v1"

    @Synchronized
    fun read(platform: Platform): List<MapStop> {
        val data = JSONArray(platform.read(key) ?: "[]")
        require(data.length() <= 500)
        return List(data.length()) { i ->
            val row = data.getJSONArray(i)
            val x = row.getDouble(0)
            val y = row.getDouble(1)
            require(x in 0.0..1.0 && y in 0.0..1.0)
            MapStop(MapPoint(x, y), row.getDouble(2).coerceIn(0.0, 21.0), row.getString(3).take(80))
        }
    }

    @Synchronized
    fun update(platform: Platform, pin: MapStop, remove: Boolean): List<MapStop> {
        val next = read(platform).filterNot { it.point == pin.point }.toMutableList()
        if (!remove) next.add(0, pin)
        require(next.size <= 500)
        val output = JSONArray()
        next.forEach { output.put(JSONArray(listOf(it.point.x, it.point.y, it.zoom, it.title))) }
        platform.write(key, output.toString())
        return next
    }
}

@Composable
internal fun EditMapPin(
    platform: Platform,
    pin: MapStop,
    saved: Boolean,
    close: () -> Unit,
    updated: (List<MapStop>, MapStop?) -> Unit,
) {
    var title by remember(pin) { mutableStateOf(pin.title) }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit() {
        if (working) return
        val item = pin.copy(title = title.trim())
        working = true
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching { SavedPins.update(platform, item, deleting) }
                }
            working = false
            if (result.isSuccess) updated(result.getOrThrow(), item.takeUnless { deleting })
            else failed = true
        }
    }
    AlertDialog(
        { if (!working) close() },
        title = {
            Text(
                when {
                    deleting -> "Remove saved place?"
                    saved -> "Edit saved place"
                    else -> "Save this place"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!deleting)
                    OutlinedTextField(
                        title,
                        { title = it.take(80) },
                        label = { Text("Name") },
                        singleLine = true,
                        enabled = !working,
                    )
                Text(pin.point.coordinates(), style = MaterialTheme.typography.labelLarge)
                Text(
                    if (deleting) "This removes the pin from all your offline maps."
                    else "Saved on this device until you remove it, even if you delete the map.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (saved && !deleting)
                    TextButton({ deleting = true }, enabled = !working) {
                        Text("Remove place", color = MaterialTheme.colorScheme.error)
                    }
                if (failed)
                    Text("Couldn’t update saved places. Check storage and the 500-place limit.")
            }
        },
        confirmButton = {
            TextButton(::submit, enabled = !working && (deleting || title.isNotBlank())) {
                Text(if (deleting) "Remove" else "Save place")
            }
        },
        dismissButton = {
            TextButton({ if (deleting) deleting = false else close() }, enabled = !working) {
                Text("Cancel")
            }
        },
    )
}
