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

internal val windowsVoice = System.getProperty("os.name").startsWith("Windows")

// One fixed program per reading session. Only base64 UTF-8 data travels over stdin.
internal class WindowsVoice : AutoCloseable {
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

    fun render(text: String): ByteArray {
        input.write(Base64.getEncoder().encodeToString(text.toByteArray()))
        input.newLine()
        input.flush()
        return Base64.getDecoder().decode(checkNotNull(output.readLine()))
    }

    override fun close() {
        process.destroyForcibly()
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

internal class Narration(val source: DocumentText) {
    var paused by mutableStateOf(false)
    var status by mutableStateOf("Preparing voice…")

    suspend fun play() {
        val text = source.load()
        if (text.isBlank()) {
            status = "No readable text here"
            return
        }
        withContext(Dispatchers.IO) {
            WindowsVoice().use { voice ->
                val worker = async(Dispatchers.IO) {
                    val format = AudioFormat(22050f, 16, 1, true, false)
                    AudioSystem.getSourceDataLine(format).use { line ->
                        line.open(format, 8820)
                        line.start()
                        for (section in speechSections(text)) {
                            ensureActive()
                            val audio = voice.render(section)
                            var offset = 0
                            while (offset < audio.size) {
                                ensureActive()
                                if (paused) {
                                    delay(50)
                                    continue
                                }
                                status = "Reading aloud"
                                offset += line.write(audio, offset, minOf(4410, audio.size - offset))
                            }
                        }
                        line.drain()
                    }
                }
                try { worker.await() } finally { voice.close() }
            }
        }
        status = "Finished reading"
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
            session.status = "Text extraction restricted"
        } catch (_: Exception) {
            session.status = "Check your Windows voice and audio output"
        }
    }
    NarrationControls(session, close)
}

@Composable
internal fun NarrationControls(session: Narration, close: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val active = session.status == "Reading aloud"
            Text(if (active && session.paused) "Paused" else session.status, Modifier.weight(1f))
            if (active) TextButton({ session.paused = !session.paused }) {
                Text(if (session.paused) "Resume" else "Pause")
            }
            TextButton(close) { Text(if (active || session.status == "Preparing voice…") "Stop" else "Close") }
        }
    }
}
