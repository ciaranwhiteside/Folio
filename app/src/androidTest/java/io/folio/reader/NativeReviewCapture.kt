package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import java.io.File
import org.junit.Test

/** For an isolated test AVD only. Captures stay in the test device cache. */
class NativeReviewCapture {
    @Test fun screens() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("review") == "true")
        val run = InstrumentationRegistry.getInstrumentation()
        val context = run.targetContext
        val device = UiDevice.getInstance(run)
        val book = guides.first()
        fun shot(name: String) {
            device.waitForIdle(1500)
            Thread.sleep(450)
            check(device.takeScreenshot(File(context.cacheDir, "native-$name.png")))
        }
        for (name in listOf("library", "explore", "saved", "history", "storage", "downloads",
            "search", "collection", "preferences", "tabs", "reader")) {
            val activityType = if (name == "library") MainActivity::class.java else WorkspaceActivity::class.java
            val intent = Intent(context, activityType)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            when (name) {
                "reader" -> intent.putExtra("page", listOf(book.pages.first()).encode())
                "collection" -> intent.putExtra("book", book.id)
                "search", "preferences", "tabs" -> intent.putExtra(name, true)
                else -> intent.putExtra("tab", listOf("library", "explore", "saved", "history", "storage", "downloads").indexOf(name))
            }
            val activity = run.startActivitySync(intent)
            try {
                check(device.wait(Until.hasObject(By.pkg(context.packageName)), 10000))
                Thread.sleep(if (name == "library") 1800 else 500)
                shot(name)
                if (name == "search") {
                    device.findObject(By.clazz("android.widget.EditText")).text = "night"
                    device.pressBack()
                    shot("results")
                }
                if (name == "reader") {
                    device.findObject(By.desc("More reading options"))?.let {
                        it.click()
                        check(device.wait(Until.hasObject(By.text("Article note")), 4000))
                        shot("reader-actions")
                        device.pressBack()
                        device.waitForIdle()
                    }
                    device.findObject(By.desc("Reading preferences")).click()
                    shot("reader-settings")
                }
            } finally {
                run.runOnMainSync { activity.finish() }
            }
        }
    }
}
