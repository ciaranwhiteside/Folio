@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.*
import androidx.compose.material3.MaterialTheme
import java.io.File
import java.nio.ShortBuffer
import kotlin.test.*
import kotlinx.coroutines.*

class PlayerTest {
    @Test fun checkpointsRespectPrivacyAndPendingSeeks() {
        var enabled = true
        val writes = mutableListOf<Long>()
        val checkpoint = PlaybackCheckpoint({ enabled }) { writes.add(it) }
        val player = Playback(12000)
        checkpoint.save(player)
        assertTrue(writes.isEmpty())
        player.duration = 80000
        player.takeSeek()
        player.position = 24000
        checkpoint.save(player)
        checkpoint.save(player)
        enabled = false
        player.position = 32000
        checkpoint.save(player)
        enabled = true
        player.ended = true
        checkpoint.save(player)
        player.seek(42000)
        checkpoint.save(player, closing = true)
        player.seek(60000)
        checkpoint.save(player)
        assertEquals(listOf(24000L, 0L, 42000L), writes)
    }

    @Test fun failedCheckpointRetries() {
        val player = Playback(12000).apply { duration = 30000 }
        var attempts = 0
        val checkpoint = PlaybackCheckpoint({ true }) {
            if (++attempts == 1) throw java.io.IOException("Disk full")
            assertEquals(12000L, it)
        }
        repeat(3) { checkpoint.save(player) }
        assertEquals(2, attempts)
    }

    @Test fun keyboardTransport() {
        val player = Playback().apply { duration = 3723000 }
        val scene = ImageComposeScene(width = 440, height = 500) {
            MaterialTheme { MediaControls(player, "Ocean", true) }
        }
        try {
            with(ReaderControls(scene)) {
                fun key(key: Key) {
                    assertTrue(scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown)))
                    scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
                }
                await("1:02:03")
                await("Playback position")
                key(Key.Spacebar)
                await("Pause")
                key(Key.K)
                await("Play")
                click("Playback surface")
                await("Pause")
                click("Playback surface")
                await("Play")
                key(Key.M)
                await("Unmute")
                key(Key.L)
                key(Key.DirectionRight)
                key(Key.J)
                assertEquals(10000L, player.takeSeek())
                player.position = 5000
                key(Key.DirectionLeft)
                assertEquals(0L, player.takeSeek())
                player.position = 3722000
                key(Key.L)
                assertEquals(player.duration, player.takeSeek())
                key(Key.MoveHome)
                assertEquals(0L, player.takeSeek())
                assertFalse(scene.sendKeyEvent(KeyEvent(Key.K, KeyEventType.KeyDown, isCtrlPressed = true)))
                assertFalse(player.running)
                player.ended = true
                await("Replay")
                click("Replay")
                await("Pause")
                assertEquals(0L, player.takeSeek())
            }
        } finally { scene.close() }
    }

    @Test
    fun transport() =
        runBlocking<Unit> {
            val player = Playback()
            player.muted = true
            val job =
                launch(Dispatchers.IO) { player.play(File("src/test/resources/fixture.webm")) }
            try {
                withTimeout(12000) {
                    while (player.image == null) delay(25)
                    assertEquals(240, player.image!!.width)
                    player.toggle()
                    while (player.position < 200) delay(15)
                    player.toggle()
                    delay(120)
                    val paused = player.position
                    delay(100)
                    assertEquals(paused, player.position)
                    player.seek(1100)
                    while (player.position != 1100L) delay(25)
                    player.toggle()
                    while (!player.ended) delay(25)
                    assertFalse(player.running)
                    assertEquals(player.duration, player.position)
                }
            } finally {
                job.cancelAndJoin()
            }
        }

    @Test
    fun decodeAndSeek() {
        decoder(File("src/test/resources/fixture.webm")).use { g ->
            g.start()
            assertTrue(g.hasVideo() && g.hasAudio())
            var samples = 0
            var images = 0
            while (true) {
                val f = g.grab() ?: break
                if (f.image != null) images++
                val pcm = f.samples?.firstOrNull() as? ShortBuffer
                if (pcm != null) samples += pcm.remaining()
            }
            assertEquals(48, images)
            assertTrue(samples > 150000)
            g.timestamp = 1000000
            assertNotNull(g.grabImage())
        }
    }
}
