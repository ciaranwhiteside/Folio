import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import folio.DocumentText
import java.io.File
import java.util.Base64
import javax.sound.sampled.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt

internal val windowsVoice = System.getProperty("os.name").startsWith("Windows")

// One fixed program per reading session. Only base64 UTF-8 data travels over stdin.
internal class WindowsVoice : SpeechEngine {
    private val process = ProcessBuilder(
        File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe").absolutePath,
        "-NoProfile", "-NonInteractive", "-Command", """
            ${'$'}ErrorActionPreference = 'Stop'
            Add-Type -AssemblyName System.Speech
            ${'$'}voice = New-Object System.Speech.Synthesis.SpeechSynthesizer
            ${'$'}format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(22050,16,1)
            try {
                while (${'$'}null -ne (${'$'}line = [Console]::ReadLine())) {
                    ${'$'}text = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(${'$'}line))
                    ${'$'}pcm = New-Object IO.MemoryStream
                    ${'$'}voice.SetOutputToAudioStream(${'$'}pcm, ${'$'}format)
                    ${'$'}voice.Speak(${'$'}text)
                    ${'$'}voice.SetOutputToNull()
                    [Console]::WriteLine([Convert]::ToBase64String(${'$'}pcm.ToArray()))
                    ${'$'}pcm.Dispose()
                }
            } finally { ${'$'}voice.Dispose() }
        """.trimIndent()
    ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    private val input = process.outputStream.bufferedWriter(Charsets.US_ASCII)
    private val output = process.inputStream.bufferedReader(Charsets.US_ASCII)

    override fun render(text: String): ByteArray {
        input.write(Base64.getEncoder().encodeToString(text.toByteArray()))
        input.newLine()
        input.flush()
        return Base64.getDecoder().decode(checkNotNull(output.readLine()))
    }

    override val running get() = process.isAlive

    override fun close() {
        process.destroyForcibly()
        check(process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS))
    }
}

internal fun speechSections(text: String) = sequence {
    var start = 0
    while (start < text.length) {
        val limit = minOf(start + 320, text.length)
        var end = limit
        if (limit < text.length) {
            val range = limit - 1 downTo start + 80
            end = (range.firstOrNull { text[it] in ".!?。！？\n" }
                ?: range.firstOrNull { text[it].isWhitespace() }
                ?: (limit - 1)) + 1
            if (text[end].isLowSurrogate()) end--
        }
        val part = text.substring(start, end).trim()
        if (part.isNotEmpty()) yield(part)
        start = end
    }
}

internal enum class VoiceState(val label: String) {
    Preparing("Preparing voice…"), Playing("Reading aloud"), Finished("Finished reading"),
    Empty("No readable text here"), Restricted("Text extraction restricted"),
    Failed("Check your system voice and audio output")
}

internal class Narration(val source: DocumentText) {
    var paused by mutableStateOf(false)
    var state by mutableStateOf(VoiceState.Preparing)

    private val requests = MutableStateFlow(0L to 0)
    var position by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set

    @Synchronized fun seek(index: Int) {
        if (index !in 0 until total) return
        requests.value = requests.value.first + 1 to index
        position = index
        state = VoiceState.Preparing
    }

    suspend fun play() {
        val text = source.load()
        if (text.isBlank()) {
            state = VoiceState.Empty
            return
        }
        navigate(text) { sections, start, progress ->
            withContext(Dispatchers.IO) {
                val format = AudioFormat(22050f, 16, 1, true, false)
                AudioSystem.getSourceDataLine(format).use { line ->
                    line.open(format, 8820)
                    line.start()
                    try {
                        streamSections(sections, start, ::openSpeechEngine, progress) { audio, offset, size ->
                            line.write(audio, offset, size)
                        }
                        line.drain()
                    } finally {
                        line.stop()
                        line.flush()
                    }
                }
            }
        }
    }

    // Cancel and join the old audio producer before opening a replacement line.
    internal suspend fun navigate(
        text: String,
        render: suspend (List<String>, Int, (Int) -> Unit) -> Unit,
    ) {
        val sections = withContext(Dispatchers.Default) { speechSections(text).toList() }
        total = sections.size
        requests.collectLatest { request ->
            render(sections, request.second) { current ->
                synchronized(this@Narration) {
                    if (requests.value == request) {
                        position = current
                        state = VoiceState.Playing
                    }
                }
            }
            synchronized(this@Narration) {
                if (requests.value == request) state = VoiceState.Finished
            }
        }
    }

    // Prepare the next phrase during playback, keeping memory bounded even for whole books.
    internal suspend fun stream(
        text: String,
        open: () -> SpeechEngine = ::openSpeechEngine,
        write: (ByteArray, Int, Int) -> Int,
    ) = streamSections(speechSections(text).asIterable(), 0, open, { state = VoiceState.Playing }, write)

    private suspend fun streamSections(
        sections: Iterable<String>, start: Int, open: () -> SpeechEngine,
        progress: (Int) -> Unit, write: (ByteArray, Int, Int) -> Int,
    ) = withContext(Dispatchers.IO) {
        val voice = open()
        val queue = Channel<ByteArray>(Channel.RENDEZVOUS)
        val producer = launch {
            try {
                for (section in sections.asSequence().drop(start)) {
                    ensureActive()
                    queue.send(voice.render(section))
                }
            } finally {
                queue.close()
            }
        }
        try {
            var current = start
            for (audio in queue) {
                progress(current++)
                var offset = 0
                while (offset < audio.size) {
                    ensureActive()
                    if (paused) {
                        delay(50)
                        continue
                    }
                    val size = minOf(4410, audio.size - offset)
                    val written = write(audio, offset, size)
                    check(written in 1..size)
                    offset += written
                }
            }
        } finally {
            producer.cancel()
            voice.close()
        }
    }
}

@Composable
internal fun NarrationBar(session: Narration, close: () -> Unit) {
    LaunchedEffect(session) {
        try {
            session.play()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            session.state = VoiceState.Restricted
        } catch (_: Exception) {
            session.state = VoiceState.Failed
        }
    }
    NarrationControls(session, close)
}

@Composable
internal fun NarrationControls(session: Narration, close: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            val active = session.state == VoiceState.Playing
            val finished = session.state == VoiceState.Finished
            val last = session.total - 1
            var preview by remember(session) { mutableStateOf<Int?>(null) }
            val index = preview ?: session.position
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (active && session.paused) "Paused" else session.state.label, Modifier.weight(1f))
                if (active) TextButton({ session.paused = !session.paused }) {
                    Text(if (session.paused) "Resume" else "Pause")
                }
                if (finished) TextButton({ session.paused = false; session.seek(0) }) { Text("Replay") }
                TextButton(close) { Text(if (active || session.state == VoiceState.Preparing) "Stop" else "Close") }
            }
            if (last > 0 && (active || finished || session.state == VoiceState.Preparing)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ session.seek(session.position - 1) }, enabled = session.position > 0) { Text("Previous") }
                    Slider(
                        value = index.toFloat(),
                        onValueChange = { preview = it.roundToInt() },
                        valueRange = 0f..last.toFloat(),
                        onValueChangeFinished = { preview?.let(session::seek); preview = null },
                        modifier = Modifier.weight(1f).semantics {
                            contentDescription = "Choose passage"
                            stateDescription = "Passage ${index + 1} of ${session.total}"
                        },
                    )
                    Text("${index + 1} / ${session.total}", style = MaterialTheme.typography.labelMedium)
                    TextButton({ session.seek(session.position + 1) }, enabled = session.position < last) { Text("Next") }
                }
            }
        }
    }
}
