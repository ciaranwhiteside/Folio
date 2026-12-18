package folio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.*

@Composable
internal fun PreferenceAction(
    platform: Platform,
    key: String,
    value: String,
    saved: () -> Unit,
    label: @Composable RowScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Column {
        TextButton(enabled = !saving, onClick = {
            saving = true
            failed = false
            scope.launch {
                try {
                    withContext(NonCancellable) { platform.savePreference(key, value) }
                    saved()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                } finally {
                    saving = false
                }
            }
        }) {
            if (saving) Text("Saving…") else label()
        }
        if (failed) Text("Couldn’t save. Try again.",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
}
