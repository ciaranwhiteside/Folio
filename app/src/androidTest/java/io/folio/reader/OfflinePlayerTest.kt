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
    fun pausedSpeedAndSeek() = withPlayer(false) {
        find(By.desc("Pause")).click()
        find(By.desc("Play"))
        val elapsed = find(By.textEndsWith(" / 1:00")).text
        find(By.desc("Playback speed")).click()
        find(By.text("1.5×")).click()
        find(By.desc("Play"))
        Thread.sleep(1200)
        check(find(By.textEndsWith(" / 1:00")).text == elapsed)
        find(By.desc("Forward 10 seconds")).click()
        val seek = find(By.textStartsWith("0:1")).text
        find(By.desc("Play")).click()
        find(By.desc("Pause"))
        check(device.wait(Until.gone(By.text(seek)), 3000))
        find(By.text("1.5×"))
        check(!device.hasObject(By.textContains("Speed unavailable")))
    }

    private val prefs = context.getSharedPreferences("media-test", 0)

    @Test
    fun playbackRecovery() {
        val phase = InstrumentationRegistry.getArguments().getString("recoveryPhase")
        org.junit.Assume.assumeTrue(phase != null)
        if (phase == "save") {
            prefs.edit().clear().putInt("pid", android.os.Process.myPid()).apply()
            withPlayer(true) {
                find(By.desc("Pause")).click()
                repeat(3) { find(By.desc("Forward 10 seconds")).click() }
                find(By.textStartsWith("0:3"))
                find(By.desc("Play")).click()
                find(By.desc("Pause"))
                device.pressHome()
                device.waitForIdle()
                check(prefs.getInt("wav", 0) in 30000..39999)
            }
        } else {
            check(prefs.getInt("pid", -1) != android.os.Process.myPid())
            val saved = prefs.getInt("wav", 0)
            check(saved in 30000..39999)
            withPlayer(false) {
                find(By.desc("Pause")).click()
                find(By.textStartsWith("0:0"))
                // Force the privacy setting to change before the old player disposes.
                prefs.edit().putString("track", "true").apply()
            }
            run.waitForIdleSync()
            check(prefs.getInt("wav", 0) == saved)
            withPlayer(true) {
                find(By.textStartsWith("0:3"))
                find(By.desc("Pause")).click()
                find(By.desc("Play"))
            }
        }
    }

    private fun withPlayer(tracking: Boolean, verify: () -> Unit) {
        val source = object : ArticleSource {
            override fun canonical(path: String) = path
            override fun mime(path: String) = "audio/wav"
            override fun resource(path: String) = mime(path) to
                ByteBuffer.allocate(960044).order(ByteOrder.LITTLE_ENDIAN)
                    .put("RIFF".toByteArray()).putInt(960036)
                    .put("WAVEfmt ".toByteArray()).putInt(16)
                    .putShort(1).putShort(1).putInt(8000).putInt(16000)
                    .putShort(2).putShort(16).put("data".toByteArray()).putInt(960000)
                    .array()
        }
        prefs.edit().putString("track", tracking.toString()).apply()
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
            verify()
        } finally {
            run.runOnMainSync { activity.finish() }
        }
    }
}
