import java.io.File
import java.nio.ShortBuffer
import kotlin.test.*
import kotlinx.coroutines.*

class PlayerTest {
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
