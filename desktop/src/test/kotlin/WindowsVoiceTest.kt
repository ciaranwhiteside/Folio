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
                { object : SpeechEngine {
                    override var running = true
                    override fun render(text: String) = ByteArray(44100)
                    override fun close() { running = false }
                }.also { voice.complete(it) } }) { _, _, size ->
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

    @Test fun navigationStopsOldAudioAndPreservesPause() = runBlocking {
        val session = Narration(DocumentText("Example", null) { "unused" })
        val starts = mutableListOf<Int>()
        var live = false
        val job = launch {
            session.navigate("a".repeat(700)) { sections, start, progress ->
                assertFalse(live)
                live = true
                try {
                    assertEquals(listOf(320, 320, 60), sections.map { it.length })
                    starts.add(start)
                    progress(start)
                    if (start != 2) awaitCancellation()
                } finally {
                    if (start != 2) progress(start) // A late update from cancelled audio.
                    live = false
                }
            }
        }
        val scene = ImageComposeScene(width = 460, height = 160, density = Density(1f)) {
            MaterialTheme { NarrationControls(session) {} }
        }
        suspend fun untilState(value: VoiceState) = withTimeout(3000) {
            while (session.state != value) delay(10)
        }
        try {
            untilState(VoiceState.Playing)
            with(ReaderControls(scene)) {
                await("1 / 3")
                click("Pause")
                click("Next")
                untilState(VoiceState.Playing)
                await("2 / 3")
                await("Paused")
                click("Previous")
                untilState(VoiceState.Playing)
                await("1 / 3")
                click("Resume")
                session.seek(2)
                untilState(VoiceState.Finished)
                click("Replay")
                untilState(VoiceState.Playing)
                await("1 / 3")
                assertFalse(session.paused)
                assertEquals(listOf(0, 1, 0, 2, 0), starts)
            }
        } finally {
            job.cancelAndJoin()
            scene.close()
        }
        assertFalse(live)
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
