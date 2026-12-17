package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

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
                        Text("On this device", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Library searches run locally. Folio keeps bookmarks, notes, preferences and reading history in app storage. Turn off Remember history to stop recording visits and scroll positions. Clear both in History. Bookmarks and notes stay until you remove them."
                        )
                        Text("When you go online", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Online Explore searches send terms and language filters to Kiwix. Folio caches topic previews. You can save all listings and search them locally in offline catalog mode. Download servers see your IP address and requested files. A cloud file provider may use the network when you open a file. Folio includes no advertising or analytics SDK."
                        )
                        Text("Your files", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Removing a collection leaves its original file intact. Only open archives you trust. Nearby sharing uses an unencrypted link. Stop sharing when you are finished."
                        )
                        Text("Acknowledgements", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Folio uses Kotlin, Compose, jsoup, ZXing and Zstandard. The Android reader also uses libkiwix and libzim. Each archive has its own authors and terms."
                        )
                        documents.keys.forEach { label ->
                            TextButton({ selected = label }) { Text(label) }
                        }
                    } else {
                        val body by
                            produceState("Loading…", selected) {
                                value =
                                    try {
                                        load()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        "This notice could not be opened."
                                    }
                            }
                        SelectionContainer { Text(body) }
                    }
                }
            }
        },
        confirmButton = { TextButton(::back) { Text("Back") } },
    )
}
