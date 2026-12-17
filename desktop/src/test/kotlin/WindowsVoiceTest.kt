@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.Density
import folio.DocumentText
import kotlin.test.*
import kotlinx.coroutines.*

class WindowsVoiceTest {
    @Test fun waveTransportAndCleanup() {
        val phrase = "Café 🌊 --help"
        var path: java.io.File? = null
        SystemVoice { output ->
            path = output
            for (mac in listOf(true, false)) {
                val args = speechCommand(mac, output)
                assertFalse(args.any { phrase in it })
                assertTrue(output.absolutePath in args)
            }
            listOf(java.io.File(System.getProperty("java.home"), "bin/java").absolutePath,
                "-cp", java.io.File(WaveFixture::class.java.protectionDomain.codeSource.location.toURI()).path +
                    java.io.File.pathSeparator + java.io.File(Unit::class.java.protectionDomain.codeSource.location.toURI()).path,
                "WaveFixture", output.absolutePath)
        }.use { voice ->
            assertEquals(4410, voice.render(phrase).size)
            assertFalse(path!!.exists())
            assertFails { voice.render("invalid") }
            assertFalse(path!!.exists())
            assertFalse(voice.running)
        }
    }

    @Test fun localSpeech() {
        if (System.getenv("CI") == "true") assertTrue(voiceAvailable)
        org.junit.Assume.assumeTrue(voiceAvailable)
        openSpeechEngine().use { voice ->
            for (text in listOf("Hello from Folio.", "Café\n<break/> & 'quote'")) {
                val audio = voice.render(text)
                assertTrue(audio.size > 4400 && audio.size % 2 == 0)
                assertTrue(audio.any { it.toInt() != 0 })
            }
        }
    }

    @Test fun pauseResumeAndCancel() = runBlocking {
        if (System.getenv("CI") == "true") assertTrue(voiceAvailable)
        org.junit.Assume.assumeTrue(voiceAvailable)
        val session = Narration(DocumentText("Example", null) { "Hello" })
        val voice = CompletableDeferred<SpeechEngine>()
        val first = CompletableDeferred<Unit>()
        val resumed = CompletableDeferred<Unit>()
        val writes = java.util.concurrent.atomic.AtomicInteger()
        val job = launch {
            session.stream("An example passage for narration. ".repeat(100),
                { openSpeechEngine().also { voice.complete(it) } }) { _, _, size ->
                session.paused = true
                if (writes.incrementAndGet() == 1) first.complete(Unit) else resumed.complete(Unit)
                size
            }
        }
        withTimeout(15000) {
            first.await()
            delay(180)
            assertEquals(1, writes.get())
            session.paused = false
            resumed.await()
            withTimeout(3000) { job.cancelAndJoin() }
            assertFalse(voice.await().running)
            assertEquals(2, writes.get())
        }
    }

    @Test fun boundaries() {
        val text = "a".repeat(319) + "🌊" + "海".repeat(800)
        val parts = speechSections(text).toList()
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.all { it.length <= 320 && !it.first().isLowSurrogate() })
        assertTrue(speechSections("  \n ").none())
    }

    @Test fun controls() {
        val session = Narration(DocumentText("Example", null) { "Hello" })
        session.state = VoiceState.Playing
        var stopped = false
        val scene = ImageComposeScene(width = 460, height = 100, density = Density(1f)) {
            MaterialTheme {
                NarrationControls(session) { stopped = true }
            }
        }
        try {
            with(ReaderControls(scene)) {
                click("Pause")
                await("Paused")
                assertTrue(session.paused)
                click("Resume")
                await("Reading aloud")
                assertFalse(session.paused)
                click("Stop")
                assertTrue(stopped)
            }
        } finally { scene.close() }
    }
}

object WaveFixture {
    @JvmStatic fun main(args: Array<String>) {
        val file = java.io.File(args.single())
        if (System.`in`.bufferedReader(Charsets.UTF_8).readText() != "Café 🌊 --help") {
            file.writeText("invalid wave")
            return
        }
        val format = javax.sound.sampled.AudioFormat(22050f, 16, 1, true, false)
        javax.sound.sampled.AudioInputStream(ByteArray(4410).inputStream(), format, 2205).use {
            javax.sound.sampled.AudioSystem.write(it, javax.sound.sampled.AudioFileFormat.Type.WAVE, file)
        }
    }
}
