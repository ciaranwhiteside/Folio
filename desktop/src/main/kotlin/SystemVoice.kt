import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

internal interface SpeechEngine : AutoCloseable {
    val running: Boolean
    fun render(text: String): ByteArray
}

private val macVoice = System.getProperty("os.name").startsWith("Mac")
private val synthesizer = File(if (macVoice) "/usr/bin/say" else "/usr/bin/espeak-ng")
internal val voiceAvailable by lazy { windowsVoice || synthesizer.isFile && synthesizer.canExecute() }

internal fun openSpeechEngine(): SpeechEngine {
    check(voiceAvailable)
    return if (windowsVoice) WindowsVoice() else SystemVoice()
}

internal fun speechCommand(mac: Boolean, output: File): List<String> =
    if (mac) listOf("/usr/bin/say", "--file-format=WAVE", "--data-format=LEI16@22050", "-o", output.absolutePath)
    else listOf("/usr/bin/espeak-ng", "-b", "1", "--stdin", "-w", output.absolutePath)

// One short phrase at a time. Keep untrusted archive text off the command line.
internal class SystemVoice(
    private val command: (File) -> List<String> = { speechCommand(macVoice, it) },
) : SpeechEngine {
    private var active: Process? = null
    private var closed = false
    override val running: Boolean @Synchronized get() = active?.isAlive == true

    override fun render(text: String): ByteArray {
        require(text.length in 1..320)
        val file = desktopReaderSession.create("wav")
        try {
            val process = synchronized(this) {
                check(!closed && active == null)
                ProcessBuilder(command(file))
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start().also { active = it }
            }
            try {
                process.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
                check(process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0)
                return readSpeech(file)
            } finally {
                if (process.isAlive) process.destroyForcibly().waitFor(2, TimeUnit.SECONDS)
                synchronized(this) { active = null }
            }
        } finally {
            Files.deleteIfExists(file.toPath())
        }
    }

    @Synchronized override fun close() {
        closed = true
        active?.destroyForcibly()
    }
}

internal fun readSpeech(file: File): ByteArray {
    require(file.length() in 1..8_388_608L)
    return AudioSystem.getAudioInputStream(file).use { input ->
        val target = AudioFormat(22050f, 16, 1, true, false)
        AudioSystem.getAudioInputStream(target, input).use { stream ->
            val bytes = stream.readNBytes(8_388_609)
            check(bytes.isNotEmpty() && bytes.size <= 8_388_608 && bytes.size % 2 == 0)
            bytes
        }
    }
}
