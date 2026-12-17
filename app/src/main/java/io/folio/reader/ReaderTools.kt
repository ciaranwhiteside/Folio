package io.folio.reader

import android.content.Intent
import android.speech.tts.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import folio.*
import kotlinx.coroutines.*

@Composable
internal fun ListenTools(page: Page, load: suspend () -> String) {
    key(page) { ArticleSpeech(page, load) }
}

@Composable
private fun ArticleSpeech(page: Page, load: suspend () -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var listen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<SharedExcerpt?>(null) }
    preview?.let { excerpt ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Review shared text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (excerpt.shortened) "Excerpt only · Up to 50,000 characters"
                        else "Full text · ${excerpt.text.length} characters",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(page.title, style = MaterialTheme.typography.titleMedium)
                        Text(excerpt.text, Modifier.padding(top = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton({
                    val share = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, page.title)
                        .putExtra(Intent.EXTRA_TEXT, page.title + "\n\n" + excerpt.text)
                    try {
                        context.startActivity(Intent.createChooser(share, "Share text"))
                        preview = null
                    } catch (_: android.content.ActivityNotFoundException) {
                        preview = null
                        error = "No app available to share text."
                    }
                }) { Text("Choose app") }
            },
            dismissButton = { TextButton({ preview = null }) { Text("Cancel") } },
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ listen = !listen }) { Text(if (listen) "Stop" else "Read aloud") }
        OutlinedButton(
            {
                scope.launch {
                    busy = true
                    try {
                        error = ""
                        preview = sharedExcerpt(load())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = "No readable text available to share."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
        ) {
            Text(if (busy) "Preparing…" else "Share text")
        }
    }
    if (error.isNotEmpty()) Text(error)
    if (!listen) return
    val chunks by
        produceState<List<String>?>(null, page) {
            value =
                runCatching {
                        val text = load()
                        withContext(Dispatchers.Default) { speechPassages(text) }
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
    val playback = remember(page) { SpeechPlayback() }
    var spoken by remember(page) { mutableStateOf<IntRange?>(null) }
    var request by remember { mutableIntStateOf(0) }
    fun interrupt(reset: Boolean = false) {
        playback.stop(reset)
        if (reset) spoken = null
        speech?.stop()
        failure = ""
        request++
    }
    fun seek(target: Int) {
        interrupt(reset = true)
        index = target
    }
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

                                override fun onRangeStart(id: String, start: Int, end: Int, frame: Int) {
                                    scope.launch {
                                        playback.word(id, start, end)?.let { spoken = it }
                                    }
                                }

                                override fun onDone(id: String) {
                                    scope.launch {
                                        if (playback.complete(id)) {
                                            spoken = null
                                            if (index + 1 < (chunks?.size ?: 0)) index++
                                            else listen = false
                                        }
                                    }
                                }

                                @Deprecated("Android callback")
                                override fun onError(id: String) {
                                    scope.launch {
                                        if (playback.complete(id, reset = false))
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
            playback.stop(reset = true)
            engine?.stop()
            engine?.shutdown()
            engine = null
        }
    }
    LaunchedEffect(speech, index, request, chunks) {
        val t = speech ?: return@LaunchedEffect
        val chunk = chunks?.getOrNull(index) ?: return@LaunchedEffect
        if (play) {
            if (t.setVoice(voices[selected]) != TextToSpeech.SUCCESS)
                failure = "Unable to use this voice."
            else {
                t.setSpeechRate(rate)
                val (id, utterance) = playback.begin(chunk)
                if (
                    t.speak(utterance, TextToSpeech.QUEUE_FLUSH, null, id) ==
                        TextToSpeech.ERROR
                ) {
                    playback.stop()
                    failure = "Unable to read this section."
                }
            }
        }
    }
    when {
        failure.isNotBlank() && speech == null -> Text(failure)
        chunks?.isEmpty() == true -> Text("No readable text in this entry.")
        speech == null || chunks == null -> LinearProgressIndicator()
        else -> {
            val passages = chunks.orEmpty()
            var seeking by remember { mutableStateOf<Int?>(null) }
            val shown = seeking ?: index
            Text("Passage ${shown + 1} of ${passages.size}", style = MaterialTheme.typography.labelLarge)
            if (passages.size > 1) {
                Slider(
                    value = shown.toFloat(),
                    onValueChange = { seeking = it.roundToInt() },
                    valueRange = 0f..passages.lastIndex.toFloat(),
                    onValueChangeFinished = { seeking?.let(::seek); seeking = null },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Choose passage" },
                )
            }
            val passage = passages[shown]
            val word = spoken
            val highlight = MaterialTheme.colorScheme.primaryContainer
            val ink = MaterialTheme.colorScheme.onPrimaryContainer
            Text(buildAnnotatedString {
                append(passage)
                if (seeking == null && word != null && word.last < passage.length)
                    addStyle(SpanStyle(color = ink, background = highlight, fontWeight = FontWeight.Bold),
                        word.first, word.last + 1)
            })
            if (failure.isNotBlank()) Text(failure, color = MaterialTheme.colorScheme.error)
            FlowRow {
                TextButton({ seek(index - 1) }, enabled = index > 0) { Text("Previous") }
                FilledTonalButton({
                    play = !play || failure.isNotBlank()
                    interrupt()
                }) { Text(if (failure.isNotBlank()) "Retry" else if (play) "Pause" else "Resume") }
                TextButton({ seek(index + 1) }, enabled = index < passages.lastIndex) { Text("Next") }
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
                                interrupt()
                                expanded = false
                            },
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(.75f, 1f, 1.25f, 1.5f).forEach { v ->
                    FilterChip(rate == v, { rate = v; interrupt() }, { Text("$v×") })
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
