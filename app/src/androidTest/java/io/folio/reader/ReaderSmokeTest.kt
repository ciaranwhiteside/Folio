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
            find(By.text("Pinned  1")).click()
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
    fun formatShelves() {
        val context = instrumentation.targetContext
        val library = (context.applicationContext as FolioApp).store
        kotlinx.coroutines.runBlocking { library.ready.await() }
        Assume.assumeTrue(library.archives.value.isEmpty())
        val sample = listOf(
            folio.Book("link-doc-one", "First PDF", "Linked · PDF"),
            folio.Book("link-doc-two", "Field guide", "Linked · EPUB"),
            folio.Book("zim-one", "Reference", "ZIM"),
        )
        library.archives.value = sample
        try {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            find(By.text("PDF  1")).click()
            find(By.desc("Pin First PDF")).click()
            find(By.desc("Unpin First PDF"))
            find(By.text("EPUB  1")).click()
            find(By.desc("Pin Field guide"))
            Assert.assertTrue(device.wait(Until.gone(By.desc("Unpin First PDF")), 3000))
            find(By.text("Pinned  1")).click()
            find(By.desc("Unpin First PDF"))
            find(By.text("All  7")).click()
            find(By.desc("Pin Field guide"))
            find(By.desc("Unpin First PDF")).click()
        } finally {
            library.archives.value = emptyList()
        }
    }

    private fun reveal(label: String, direction: Direction = Direction.DOWN): UiObject2 {
        val selector = By.text(label)
        repeat(8) {
            device.findObject(selector)?.let { if (it.visibleBounds.height() > 36) return it }
            val panel = find(By.scrollable(true))
            panel.setGestureMargin(35)
            panel.scroll(direction, 0.65f)
        }
        return find(selector)
    }

    @Test
    fun readingStyles() {
        val context = instrumentation.targetContext
        context.startActivity(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        find(By.text("Search your library")).click()
        find(By.clazz("android.widget.EditText"))
        device.executeShellCommand("input text meteor")
        find(By.text("Meteor showers")).click()
        fun preferences() {
            find(By.desc("Reading preferences")).click()
            find(By.textStartsWith("A comet sheds dust"))
            device.waitForIdle()
        }
        preferences()
        find(By.text("Reset")).click()
        find(By.text("Done")).click()
        preferences()
        reveal("Large print").click()
        find(By.text("Cancel")).click()
        preferences()
        reveal("Night").click()
        reveal("100%")
        reveal("Large print").click()
        find(By.text("Done")).click()
        preferences()
        fun selected(label: String) {
            val node = reveal(label)
            Assert.assertTrue("$label should be selected", generateSequence(node) { it.parent }
                .take(3).any { it.isSelected || it.isChecked })
        }
        selected("Night")
        reveal("130%")
        selected("Large print")
        find(By.text("Reset")).click()
        find(By.text("Done")).click()
        find(By.desc("Reading preferences"))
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
