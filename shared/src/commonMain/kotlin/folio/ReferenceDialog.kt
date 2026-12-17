package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

// Resolve cross-chapter notes only on demand. Keep the original chapter mounted.
@Composable
fun referenceNavigation(
    navigate: (Page) -> Unit,
    lookup: suspend (String, String) -> String?,
): (Page) -> Unit {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    note?.let { ReferenceDialog(it) { note = null } }
    return { target ->
        job?.cancel()
        val anchor = target.anchor
        if (anchor.isNullOrEmpty()) navigate(target)
        else job = scope.launch {
            val text = try {
                lookup(target.path.substringBefore('?'), anchor)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            ensureActive()
            if (text == null) navigate(target) else note = text
        }
    }
}

@Composable
fun ReferenceDialog(text: String, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Reference", fontFamily = LocalDisplay.current) },
        text = {
            SelectionContainer {
                Text(text, Modifier.verticalScroll(rememberScrollState()),
                    fontFamily = if (LocalUseSerif.current) FontFamily.Serif else LocalInterface.current,
                    fontSize = 17.sp, lineHeight = (17 * LocalReadingDesign.current.leading).sp)
            }
        },
        confirmButton = { TextButton(close) { Text("Back to reading") } },
    )
}
