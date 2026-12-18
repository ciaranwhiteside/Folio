package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

@Composable
private fun NoticeHeading(label: String) {
    Text(label, Modifier.padding(top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun Notices(documents: Map<String, suspend () -> String>, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    fun back() {
        if (selected == null) close() else selected = null
    }
    AlertDialog(
        onDismissRequest = ::back,
        title = { Text(selected ?: "Privacy & licenses") },
        text = {
            key(selected) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val load = documents[selected]
                    if (load == null) {
                        NoticeHeading("On this device")
                        Text(
                            "Library searches run locally. Folio keeps bookmarks, notes, preferences and reading history in app storage. Turn off Remember history to stop recording visits and scroll positions. Clear both in History. Bookmarks and notes stay until you remove them."
                        )
                        NoticeHeading("When you go online")
                        Text(
                            "Online Explore searches send terms and language filters to Kiwix. Folio caches topic previews. You can save all listings and search them locally in offline catalog mode. Download servers see your IP address and requested files. A cloud file provider may use the network when you open a file. Folio includes no advertising or analytics SDK."
                        )
                        NoticeHeading("Your files")
                        Text(
                            "Removing a collection leaves its original file intact. Only open archives you trust. Nearby sharing uses an unencrypted link. Stop sharing when you are finished."
                        )
                        Text("Notebook backups include private notes. The ZIP is unencrypted. Keep your backup in a private location.")
                        NoticeHeading("Acknowledgements")
                        Text(
                            "Folio uses Kotlin, Compose, jsoup, ZXing and Zstandard. The Android reader also uses libkiwix and libzim. Each archive has its own authors and terms."
                        )
                        documents.keys.forEach { label ->
                            TextButton({ selected = label }) { Text(label) }
                        }
                    } else {
                        var attempt by remember { mutableIntStateOf(0) }
                        var body by remember(attempt) { mutableStateOf<String?>(null) }
                        LaunchedEffect(attempt) {
                            body = try {
                                load()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                ""
                            }
                        }
                        val text = body
                        when {
                            text == null -> LinearProgressIndicator(
                                Modifier.fillMaxWidth().semantics { contentDescription = "Loading notice" })
                            text.isBlank() -> {
                                Text("This notice could not be opened.",
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    color = MaterialTheme.colorScheme.error)
                                OutlinedButton({ attempt++ }) { Text("Try again") }
                            }
                            else -> SelectionContainer { Text(text) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(::back) { Text("Back") } },
    )
}
