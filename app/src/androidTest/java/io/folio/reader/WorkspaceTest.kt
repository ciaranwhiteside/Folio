package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import org.junit.Test

class WorkspaceTest {
    @Test
    fun switchAndClose() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun get(by: BySelector) =
            requireNotNull(device.wait(Until.findObject(by), 10000)) { "Missing $by" }
        val original = guides.flatMap { it.pages }.first { it.title != "Meteor showers" }
        context.startActivity(
            Intent(context, WorkspaceActivity::class.java)
                .putExtra("page", listOf(original).encode())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        get(By.desc("Reading tabs")).click()
        get(By.text("New tab")).click()
        get(By.clazz("android.widget.EditText")).text = "meteor"
        get(By.desc("Clear search"))
        device.waitForIdle()
        get(By.text("Meteor showers")).click()
        get(By.desc("Reading tabs")).click()
        get(By.text(original.title))
        device.waitForIdle()
        device.takeScreenshot(java.io.File(context.cacheDir, "tabs15.png"))
        val compare = device.findObject(By.desc("Compare with " + original.title))
        if (compare != null) {
            compare.click()
            get(By.text(original.title))
            device.waitForIdle()
            device.takeScreenshot(java.io.File(context.cacheDir, "split15.png"))
            get(By.desc("Reading tabs")).click()
        }
        get(By.text(original.title)).click()
        get(By.desc("Reading preferences")).click()
        get(By.text("Read aloud"))
        device.pressBack()
        device.waitForIdle()
        get(By.desc("Reading tabs")).click()
        get(By.desc("Close Meteor showers")).click()
        get(By.text("Done")).click()
    }
}
