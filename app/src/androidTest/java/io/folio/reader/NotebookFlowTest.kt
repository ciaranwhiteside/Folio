package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.*
import org.junit.Assume.assumeTrue

class NotebookFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    private fun get(by: BySelector) =
        requireNotNull(device.wait(Until.findObject(by), 12000)) { "Missing $by" }

    @Test
    fun saveFilterAndUndo() {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("folio", 0)
        // Keep any existing user annotations intact.
        assumeTrue(
            prefs.getString("notes", null).isNullOrEmpty() &&
                prefs.getString("saved", null).isNullOrEmpty()
        )
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        get(By.text("Search your library")).click()
        get(By.clazz("android.widget.EditText")).text = "meteor"
        get(By.desc("Clear search"))
        device.waitForIdle()
        get(By.text("Meteor showers")).click()
        get(By.desc("Article note")).click()
        get(By.clazz("android.widget.EditText")).text = "August nights #sky"
        get(By.text("Save note")).click()
        get(By.desc("Back")).click()
        get(By.desc("Clear search"))
        get(By.clazz("android.widget.EditText")).text = "August nights"
        get(By.textContains("From your notebook"))
        get(By.text("August nights #sky"))
        get(By.desc("Back")).click()
        get(By.text("Saved")).click()
        get(By.text("#sky")).click()
        get(By.text("Export Markdown")).click()
        get(By.textContains("1 private note"))
        get(By.text("Cancel")).click()
        if (InstrumentationRegistry.getArguments().getString("saveMarkdown") == "true") {
            get(By.text("Export Markdown")).click()
            get(By.text("Choose file")).click()
            // Wait for DocumentsUI so a slow transition cannot edit Folio's search field.
            get(By.clazz("android.widget.EditText").textContains("Folio-notebook"))
            get(By.text(java.util.regex.Pattern.compile("(?i)save"))).click()
            get(By.text("Markdown saved"))
        }
        get(By.text("August nights #sky")).click()
        get(By.text("Delete note")).click()
        get(By.text("Undo")).click()
        get(By.text("August nights #sky")).click()
        get(By.text("Delete note")).click()
        get(By.desc("Unsave Meteor showers")).click()
        get(By.text("Keep a field notebook"))
        get(By.text("Browse library")).click()
        get(By.text("Search your library"))
    }
}
