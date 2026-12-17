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
    merge: NotebookMerge,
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
    fun choose(export: Boolean, backup: Boolean = false) {
        val dialog =
            FileDialog(
                null as java.awt.Frame?,
                if (export) "Export Folio notebook" else "Import Folio ZIP, JSON or Kiwix XML",
                if (export) FileDialog.SAVE else FileDialog.LOAD,
            )
        if (export) dialog.file = if (backup) "Folio-notebook.zip" else "Folio-notebook.json"
        dialog.isVisible = true
        val file = dialog.files.firstOrNull()
        dialog.dispose()
        if (file == null) return
        scope.launch {
            message =
                runCatching {
                        val exchange =
                            NotebookExchange(Desktop.archives.value.associate { it.id to it.id })
                        if (backup) {
                            withContext(Dispatchers.IO) {
                                val data = exchange.backup(saved, notes, sources)
                                java.nio.file.Files.newOutputStream(
                                    file.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW
                                ).use { data.write(it) }
                            }
                            "Backup saved"
                        } else if (export) {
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
                                    file.inputStream().use(exchange::read)
                                }
                            pending = result
                            ""
                        }
                    }
                    .getOrDefault(
                        if (backup) "Choose a new filename. Backup limit is 100,000 entries or 32 MB before compression."
                        else if (export) "Choose a new filename or use Back up for notebooks over 4 MB."
                        else "Choose a Folio backup, Folio JSON or Kiwix XML."
                    )
        }
    }
    Text("Bookmarks and notes", style = MaterialTheme.typography.titleMedium)
    Text(
        BACKUP_HINT,
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow {
        TextButton({ choose(true, backup = true) }) { Text("Back up") }
        TextButton({ choose(true) }) { Text("Export JSON") }
        TextButton({ choose(false) }) { Text("Import") }
    }
    if (message.isNotEmpty()) Text(message)
}
