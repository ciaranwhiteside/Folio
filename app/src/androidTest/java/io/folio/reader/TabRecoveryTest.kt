package io.folio.reader

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import org.junit.Test

class TabRecoveryTest {
    @Test fun populatedNotebook() {
        val run = InstrumentationRegistry.getInstrumentation()
        val context = run.targetContext
        val device = UiDevice.getInstance(run)
        val pages = guides.flatMap { it.pages }.take(8)
        val platform = object : Platform by (context.applicationContext as FolioApp).store {
            override fun read(key: String) = when (key) {
                "saved" -> pages.encode()
                "notes" -> listOf(pages.first().copy(title = "Look for dark lanes #sky")).encode()
                else -> null
            }
            override fun write(key: String, value: String) {}
        }
        val activity = run.startActivitySync(Intent(context, WorkspaceActivity::class.java)
            .putExtra("tab", 2)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as WorkspaceActivity
        fun find(selector: BySelector) = checkNotNull(device.wait(Until.findObject(selector), 8000)) {
            device.takeScreenshot(context.cacheDir.resolve("tabs-saved-error.png"))
            "Missing $selector"
        }
        try {
            run.runOnMainSync {
                activity.setContent { Folio(platform, initial = Destination(tab = 2)) }
            }
            find(By.desc("Manage bookmark for " + pages.first().title))
            find(By.text("Notes · 1")).click()
            find(By.textContains("dark lanes"))
            check(device.wait(Until.gone(By.text(pages[1].title)), 4000))
            device.takeScreenshot(context.cacheDir.resolve("tabs-saved-filter.png"))
            find(By.text("All · 8")).click()
            find(By.text(pages[1].title))
            find(By.desc("Search notes, titles or #tags")).click()
            find(By.clazz("android.widget.EditText")).text = pages[1].title
            find(By.desc("Clear search"))
            device.pressEnter()
            check(device.wait(Until.gone(By.textContains("dark lanes")), 4000))
            find(By.desc("Add note for " + pages[1].title))
            device.waitForIdle()
            device.takeScreenshot(context.cacheDir.resolve("tabs-saved-search.png"))
            find(By.desc("Add note for " + pages[1].title)).click()
            find(By.text("Cancel"))
        } finally {
            run.runOnMainSync { activity.finish() }
        }
    }

    @Test fun filterCloseAndUndo() {
        val run = InstrumentationRegistry.getInstrumentation()
        val context = run.targetContext
        val device = UiDevice.getInstance(run)
        fun find(selector: BySelector) = checkNotNull(device.wait(Until.findObject(selector), 6000)) {
            device.takeScreenshot(context.cacheDir.resolve("tabs-error.png"))
            "Missing $selector"
        }
        fun shot(name: String) {
            device.waitForIdle()
            device.takeScreenshot(context.cacheDir.resolve("tabs-$name.png"))
        }
        val pages = guides.flatMap { it.pages }.take(6)
        val tabs = (pages + pages.first()).joinToString("") {
            val encoded = listOf(it).encode()
            "${encoded.length}:$encoded"
        }
        val writes = java.util.concurrent.ConcurrentHashMap<String, String>()
        val platform = object : Platform by (context.applicationContext as FolioApp).store {
            override fun read(key: String) = if (key == "reading-tabs") tabs else null
            override fun write(key: String, value: String) { writes[key] = value }
        }
        val activity = run.startActivitySync(Intent(context, WorkspaceActivity::class.java)
            .putExtra("tab", 2)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as WorkspaceActivity
        try {
            run.runOnMainSync {
                activity.setContent {
                    Folio(platform, initial = Destination(showTabs = true),
                        backHandler = { enabled, back -> androidx.activity.compose.BackHandler(enabled, back) })
                }
            }
            find(By.text("Close duplicate tabs"))
            shot("many")
            find(By.text("Close duplicate tabs")).click()
            find(By.text("Undo close"))
            check(!device.hasObject(By.text("Close duplicate tabs")))
            find(By.text("Undo close")).click()
            find(By.text("Close duplicate tabs"))
            val field = By.clazz("android.widget.EditText")
            find(field).text = pages.last().title
            find(By.desc("Clear search"))
            device.waitForIdle()
            find(By.desc("Close " + pages.last().title)).click()
            find(By.text("No matching tabs"))
            shot("undo")
            find(By.text("Undo close")).click()
            find(By.desc("Close " + pages.last().title))
            find(By.text("Close all")).click()
            find(By.text("Close all tabs?"))
            find(By.text("Close all")).click()
            find(By.text("Undo close")).click()
            find(By.text("Close duplicate tabs"))
            find(By.text("Done")).click()
            find(By.desc("Reading tabs")).click()
            find(By.desc("Close " + pages.first().title)).click()
            find(By.text("Done")).click()
            find(By.desc("Reading tabs")).click()
            find(By.text("Reopen closed tabs")).click()
            find(By.desc("Reading preferences"))
            find(By.desc("Reading tabs")).click()
            find(By.text("Reading now"))
            shot("active")
            find(By.text("Done")).click()
            device.pressBack()
            find(By.desc("Preferences")).click()
            find(By.text("Remember history")).click()
            find(By.text("Pause reading history?"))
            shot("privacy")
            find(By.text("Cancel")).click()
            find(By.text("Remember history"))
            check(writes["track"] != "false" && !writes["reading-tabs"].isNullOrBlank())
            find(By.text("Remember history")).click()
            find(By.text("Pause and close")).click()
            find(By.text("Done"))
            check(writes["track"] == "false" && writes["reading-tabs"] == "")
        } finally {
            run.runOnMainSync { activity.finish() }
        }
    }
}
