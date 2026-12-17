package io.folio.reader

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    private fun find(selector: BySelector) =
        requireNotNull(device.wait(Until.findObject(selector), 12000)) {
            "Could not find $selector"
        }

    @Test
    fun pinnedShelfAndOfflineNotices() {
        val context = instrumentation.targetContext
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        find(By.text("Search your library"))
        val pin = find(By.desc("Pin Wild Earth"))
        val min = (context.resources.displayMetrics.density * 48).toInt()
        Assert.assertTrue(pin.visibleBounds.width() >= min && pin.visibleBounds.height() >= min)
        pin.click()
        try {
            find(By.text("Pinned")).click()
            find(By.desc("Unpin Wild Earth"))
            Assert.assertTrue(device.wait(Until.gone(By.desc("Pin The Night Sky")), 5000))
        } finally {
            find(By.desc("Unpin Wild Earth")).click()
        }
        find(By.desc("Pin The Night Sky"))
        find(By.desc("Preferences")).click()
        find(By.text("Privacy & licenses")).click()
        find(By.text("On this device"))
        find(By.text("Back")).click()
        find(By.text("Done")).click()
        find(By.desc("Pin Wild Earth"))
    }

    @Test
    fun offlineSearchAndBack() {
        val context = instrumentation.targetContext
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        find(By.text("Search your library")).click()
        find(By.clazz("android.widget.EditText"))
        device.executeShellCommand("input text meteor")
        find(By.text("meteor"))
        find(By.text("Meteor showers")).click()
        find(By.desc("Guide contents")).click()
        find(By.text("Moonlight")).click()
        find(By.text("Moonlight"))
        find(By.desc("Back")).click()
        find(By.text("Meteor showers"))
        find(By.desc("Focus mode")).click()
        find(By.desc("Exit focus mode")).click()
        find(By.desc("Article note")).click()
        find(By.text("Private note"))
        find(By.text("Cancel")).click()
        find(By.desc("Reading preferences")).click()
        find(By.text("Sepia")).click()
        find(By.desc("Larger text")).click()
        find(By.text("110%"))
        find(By.text("Reset")).click()
        find(By.text("Sans serif")).click()
        find(By.text("Serif")).click()
        find(By.text("Done")).click()
        find(By.desc("Back")).click()
        find(By.text("Meteor showers"))
        find(By.desc("Back")).click()
        find(By.desc("Storage")).click()
        find(By.text("Available on device"))
        find(By.desc("Back")).click()
        find(By.text("Search your library"))
    }
}
