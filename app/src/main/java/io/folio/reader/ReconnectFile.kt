package io.folio.reader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import folio.Book
import kotlinx.coroutines.*

@Composable
internal fun ReconnectFile(book: Book, links: LinkedArchives, restored: () -> Unit) = key(book.id) {
    var missing by remember { mutableStateOf<Boolean?>(null) }
    val document = book.id.startsWith("link-doc-")
    var movable by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(book.id) {
        movable = document && withContext(Dispatchers.IO) { links.canMoveDocument(book.id) }
        missing = withContext(Dispatchers.IO) {
            try { !links.hasGrant(book.id) } catch (_: SecurityException) { true }
        }
    }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            checking = true
            error = null
            try {
                withContext(Dispatchers.IO) { links.reconnect(book.id, uri) { ensureActive() } }
                movable = document
                missing = false
                restored()
            } catch (e: CancellationException) {
                throw e
            } catch (_: DocumentAlreadyLinked) {
                error = "That file is linked to another collection. Choose a separate copy."
            } catch (_: IllegalArgumentException) {
                error = "That file doesn’t match this collection. Choose the original file."
            } catch (_: Exception) {
                error = "Couldn’t restore access. Check the drive and available storage."
            } finally {
                checking = false
            }
        }
    }
    if (missing != null && (missing == true || !document || movable || error != null)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (missing == true) {
                Text("File access lost", style = MaterialTheme.typography.titleMedium)
            }
            if (missing == true || movable) {
                Text(when {
                    movable -> "Moved or renamed this file? Choose an identical copy to keep your notes and reading position."
                    document -> "Choose the original file in its original location to keep your notes and reading position."
                    else -> "Select the original file to keep your notes and reading position."
                }, style = MaterialTheme.typography.bodyMedium)
            }
            if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !checking) {
                Text(if (checking) "Checking file…" else "Reconnect file")
            }
        }
    }
}
