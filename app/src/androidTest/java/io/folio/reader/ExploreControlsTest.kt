package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.*

class ExploreControlsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private fun find(by: BySelector) =
        requireNotNull(device.wait(Until.findObject(by), 12000)) { "Missing $by" }

    private fun option(name: String, checked: Boolean) =
        find(By.checkable(true).checked(checked).hasDescendant(By.text(name)))

    @Test
    fun filtersAreIndependentlySelectable() {
        context.startActivity(
            Intent(context, WorkspaceActivity::class.java)
                .putExtra("tab", 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        val size = "Under 1 GB"
        val images = "With images"
        option(images, false)
        device.waitForIdle()
        for (name in listOf(size, images)) {
            val bounds = option(name, false).visibleBounds
            Assert.assertTrue(
                "$name has bounds $bounds at density ${context.resources.displayMetrics.density}",
                bounds.width() >= 48 * context.resources.displayMetrics.density &&
                    bounds.height() >= 48 * context.resources.displayMetrics.density,
            )
        }
        option(images, false).click()
        option(images, true)
        option(size, false).click()
        option(size, true)
        option(images, true).click()
        option(images, false)
        option(size, true)
        find(By.text("Saved")).click()
        Assert.assertTrue(
            "Saved navigation did not complete",
            device.wait(Until.gone(By.text(size)), 8000),
        )
        find(By.text("Explore")).click()
        option(size, true)
        device.waitForIdle()
        device.takeScreenshot(java.io.File(context.cacheDir, "filters16.png"))
        find(By.text("Clear filters")).click()
        option(size, false)
        option(images, false)
    }
}
