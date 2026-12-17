import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import folio.*
import io.folio.reader.*
import java.awt.FileDialog
import kotlinx.coroutines.*

@Composable
internal fun DesktopNotebook(
    saved: List<Page>,
    notes: List<Page>,
    sources: Map<String, String>,
    merge: (List<Page>, List<Page>, Map<String, String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<ImportResult?>(null) }
    pending?.let { file ->
        ImportReview(file, saved, notes, sources, merge) {
            message = it
            pending = null
        }
    }
    fun choose(export: Boolean) {
        val dialog =
            FileDialog(
                null as java.awt.Frame?,
                if (export) "Export Folio notebook" else "Import Folio JSON or Kiwix XML",
                if (export) FileDialog.SAVE else FileDialog.LOAD,
            )
        if (export) dialog.file = "Folio-notebook.json"
        dialog.isVisible = true
        val file = dialog.files.firstOrNull()
        dialog.dispose()
        if (file == null) return
        scope.launch {
            message =
                runCatching {
                        val exchange =
                            NotebookExchange(Desktop.archives.value.associate { it.id to it.id })
                        if (export) {
                            withContext(Dispatchers.IO) {
                                val data = exchange.encode(saved, notes, sources)
                                java.nio.file.Files.write(
                                    file.toPath(),
                                    data,
                                    java.nio.file.StandardOpenOption.CREATE_NEW,
                                )
                            }
                            "Notebook exported"
                        } else {
                            val result =
                                withContext(Dispatchers.IO) {
                                    exchange.decode(
                                        file.inputStream().use { it.limitedBytes(4000000) }
                                    )
                                }
                            pending = result
                            ""
                        }
                    }
                    .getOrDefault(
                        if (export) "Choose a new filename. The export limit is 4 MB."
                        else "Choose Folio JSON or Kiwix XML up to 4 MB."
                    )
        }
    }
    Text("Bookmarks and notes", style = MaterialTheme.typography.titleMedium)
    Text(
        "Import Folio JSON or Kiwix XML. Keep bookmarks even when collections are unavailable.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row {
        TextButton({ choose(true) }) { Text("Export") }
        TextButton({ choose(false) }) { Text("Import") }
    }
    if (message.isNotEmpty()) Text(message)
}
