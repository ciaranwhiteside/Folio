package io.folio.reader

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Test

class OfflinePlayerTest {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val context = run.targetContext
    private val device = UiDevice.getInstance(run)

    private fun find(selector: BySelector) =
        requireNotNull(device.wait(Until.findObject(selector), 8000)) { "Missing $selector" }

    @Test
    fun pausedSpeedAndSeek() {
        val source = object : ArticleSource {
            override fun canonical(path: String) = path
            override fun mime(path: String) = "audio/wav"
            override fun resource(path: String) = mime(path) to
                ByteBuffer.allocate(320044).order(ByteOrder.LITTLE_ENDIAN)
                    .put("RIFF".toByteArray()).putInt(320036)
                    .put("WAVEfmt ".toByteArray()).putInt(16)
                    .putShort(1).putShort(1).putInt(8000).putInt(16000)
                    .putShort(2).putShort(16).put("data".toByteArray()).putInt(320000)
                    .array()
        }
        val prefs = context.getSharedPreferences("media-test", 0)
        prefs.edit().putString("track", "false").apply()
        val activity = run.startActivitySync(
            Intent(context, WorkspaceActivity::class.java).putExtra("tab", 2)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ) as WorkspaceActivity
        try {
            run.runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        OfflinePlayer(source, "silent.wav", "Test", ReadingPositions(prefs, prefs), "wav") {}
                    }
                }
            }
            find(By.desc("Pause")).click()
            find(By.desc("Play"))
            val elapsed = find(By.textEndsWith(" / 0:20")).text
            find(By.desc("Playback speed")).click()
            find(By.text("1.5×")).click()
            find(By.desc("Play"))
            Thread.sleep(1200)
            check(find(By.textEndsWith(" / 0:20")).text == elapsed)
            find(By.desc("Forward 10 seconds")).click()
            val seek = find(By.textStartsWith("0:1")).text
            find(By.desc("Play")).click()
            find(By.desc("Pause"))
            check(device.wait(Until.gone(By.text(seek)), 3000))
            find(By.text("1.5×"))
            check(!device.hasObject(By.textContains("Speed unavailable")))
        } finally {
            run.runOnMainSync { activity.finish() }
        }
    }
}
