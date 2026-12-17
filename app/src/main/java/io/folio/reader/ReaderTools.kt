package io.folio.reader

import android.content.Intent
import android.speech.tts.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import folio.*
import kotlinx.coroutines.*

@Composable
internal fun ListenTools(page: Page, load: suspend () -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var listen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ listen = !listen }) { Text(if (listen) "Stop" else "Read aloud") }
        OutlinedButton(
            {
                scope.launch {
                    busy = true
                    try {
                        val text = load()
                        require(text.isNotBlank())
                        val share =
                            Intent(Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, page.title)
                                .putExtra(
                                    Intent.EXTRA_TEXT,
                                    page.title +
                                        "\n\n" +
                                        text.take(50000) +
                                        if (text.length > 50000) "…" else "",
                                )
                        context.startActivity(Intent.createChooser(share, "Share text"))
                    } catch (e: Exception) {
                        error = "No article text available to share."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
        ) {
            Text("Share text")
        }
    }
    if (error.isNotEmpty()) Text(error)
    if (!listen) return
    val chunks by
        produceState<List<String>?>(null, page) {
            value =
                runCatching {
                        load()
                            .lineSequence()
                            .filter { it.isNotBlank() }
                            .flatMap { it.chunked(1800) }
                            .toList()
                    }
                    .getOrDefault(emptyList())
        }
    var speech by remember { mutableStateOf<TextToSpeech?>(null) }
    var voices by remember { mutableStateOf(emptyList<Voice>()) }
    var selected by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    var rate by remember { mutableFloatStateOf(1f) }
    var play by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf("") }
    var token by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine =
            TextToSpeech(context) { status ->
                scope.launch {
                    val t = engine ?: return@launch
                    val options =
                        if (status == TextToSpeech.SUCCESS)
                            t.voices
                                .orEmpty()
                                .filter {
                                    !it.isNetworkConnectionRequired &&
                                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in
                                            it.features.orEmpty()
                                }
                                .sortedBy { it.name != t.defaultVoice?.name }
                        else emptyList()
                    if (options.isEmpty())
                        failure = "Install an offline voice in Android speech settings."
                    else {
                        voices = options
                        t.setOnUtteranceProgressListener(
                            object : UtteranceProgressListener() {
                                override fun onStart(id: String) {}

                                override fun onDone(id: String) {
                                    scope.launch {
                                        if (id == token.toString()) {
                                            if (index + 1 < (chunks?.size ?: 0)) index++
                                            else listen = false
                                        }
                                    }
                                }

                                @Deprecated("Android callback")
                                override fun onError(id: String) {
                                    scope.launch {
                                        if (id == token.toString())
                                            failure = "Unable to play this voice."
                                    }
                                }
                            }
                        )
                        speech = t
                    }
                }
            }
        onDispose {
            token++
            engine?.stop()
            engine?.shutdown()
            engine = null
        }
    }
    LaunchedEffect(speech, play, index, rate, selected, chunks) {
        val t = speech ?: return@LaunchedEffect
        token++
        t.stop()
        val chunk = chunks?.getOrNull(index) ?: return@LaunchedEffect
        if (play) {
            if (t.setVoice(voices[selected]) != TextToSpeech.SUCCESS)
                failure = "Unable to use this voice."
            else {
                t.setSpeechRate(rate)
                if (
                    t.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, token.toString()) ==
                        TextToSpeech.ERROR
                )
                    failure = "Unable to read this section."
            }
        }
    }
    when {
        failure.isNotBlank() -> Text(failure)
        chunks?.isEmpty() == true -> Text("No readable text in this entry.")
        speech == null || chunks == null -> LinearProgressIndicator()
        else -> {
            Text(
                "Passage ${index+1} of ${chunks?.size}",
                style = MaterialTheme.typography.labelLarge,
            )
            Text(chunks?.getOrNull(index).orEmpty(), maxLines = 3)
            Row {
                TextButton({ index-- }, enabled = index > 0) { Text("Previous") }
                FilledTonalButton({ play = !play }) { Text(if (play) "Pause" else "Resume") }
                TextButton({ index++ }, enabled = index + 1 < (chunks?.size ?: 0)) { Text("Next") }
            }
            var expanded by remember { mutableStateOf(false) }
            Box {
                TextButton({ expanded = true }) {
                    Text(voices[selected].locale.displayName + " · " + voices[selected].name)
                }
                DropdownMenu(expanded, { expanded = false }) {
                    voices.forEachIndexed { i, v ->
                        DropdownMenuItem(
                            { Text(v.locale.displayName + " · " + v.name) },
                            {
                                selected = i
                                expanded = false
                            },
                        )
                    }
                }
            }
            Row {
                listOf(.75f, 1f, 1.25f, 1.5f).forEach { v ->
                    FilterChip(rate == v, { rate = v }, { Text("$v×") })
                }
            }
        }
    }
}

@Composable
internal fun NotebookFiles(
    exchange: () -> NotebookExchange,
    saved: List<Page>,
    notes: List<Page>,
    sources: Map<String, String>,
    merge: NotebookMerge,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<ImportResult?>(null) }
    pending?.let { file ->
        ImportReview(file, saved, notes, sources, merge) {
            message = it
            pending = null
        }
    }
    val backup = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    val data = exchange().backup(saved, notes, sources)
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use { data.write(it) }
                }
                "Backup saved"
            }.getOrDefault("Couldn’t save. Backup limit is 100,000 entries or 32 MB before compression.")
        }
    }
    val export =
        rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
            if (uri != null)
                scope.launch {
                    message =
                        runCatching {
                                withContext(Dispatchers.IO) {
                                    val bytes = exchange().encode(saved, notes, sources)
                                    requireNotNull(resolver.openOutputStream(uri, "wt")).use {
                                        it.write(bytes)
                                    }
                                }
                                "Notebook exported"
                            }
                            .getOrDefault("Could not export. Use Back up for notebooks over 4 MB.")
                }
        }
    val importFile =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    message =
                        runCatching {
                                val result =
                                    withContext(Dispatchers.IO) {
                                        requireNotNull(resolver.openInputStream(uri)).use(exchange()::read)
                                    }
                                pending = result
                                ""
                            }
                            .getOrDefault("Choose a Folio backup, Folio JSON or Kiwix XML.")
                }
        }
    Text("Bookmarks and notes", style = MaterialTheme.typography.titleMedium)
    Text(
        BACKUP_HINT,
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow {
        TextButton({ backup.launch("Folio-notebook.zip") }) { Text("Back up") }
        TextButton({ export.launch("Folio-notebook.json") }) { Text("Export JSON") }
        TextButton({
            importFile.launch(
                arrayOf("application/zip", "application/x-zip-compressed", "application/json", "text/plain", "application/xml", "text/xml")
            )
        }) {
            Text("Import")
        }
    }
    if (message.isNotEmpty()) Text(message)
}
