package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import folio.NotebookSnapshot
import folio.Page
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class QuoteExportTest {
    @Test fun filteredQuotesThroughDocumentsUi() = runBlocking<Unit> {
        val mode = InstrumentationRegistry.getArguments().getString("quoteExport")
        assumeTrue(mode == "yes" || mode == "guide")
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val library = (context.applicationContext as FolioApp).store
        library.ready.await()
        val pages = listOf(Page("ocean", "sea", "Waves"), Page("sky", "sun", "Sun"))
        val snapshot = NotebookSnapshot(
            pages,
            listOf(pages[0].copy(title = "private #field\n“海 🌊”\n“海 🌊”\n“Wind”"),
                pages[1].copy(title = "“Unrelated”")),
            mapOf("ocean" to "Ocean", "sky" to "Sky"),
        )
        check(snapshot.entries.all { (key, value) -> library.read(key).let { it.isNullOrEmpty() || it == value } })
        check(device.executeShellCommand("ls -A /sdcard/Download").isBlank())
        library.commitNotebook(snapshot)
        fun see(label: String) = requireNotNull(device.wait(Until.findObject(By.text(label)), 10000)) {
            "Missing $label"
        }
        try {
            context.startActivity(Intent(context, WorkspaceActivity::class.java)
                .putExtra("tab", 2).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            if (mode == "guide") {
                see("2 saved pages")
                see("Export").click()
                see("Reading guide (HTML)").click()
                val input = requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
                input.text = "Tides & currents"
                see("Review guide").click()
                see("2 of 2 selected")
                see("Sky")
                see("“Unrelated”").click()
                see("1 of 2 selected")
                see("Back").click()
                see("Review guide").click()
                see("1 of 2 selected")
                device.waitForIdle()
                device.takeScreenshot(context.cacheDir.resolve("guide-review.png"))
                see("Choose file").click()
                see("Folio-guide.html")
                requireNotNull(device.wait(Until.findObject(By.res("android", "button1")), 5000)).click()
                see("Reading guide saved")
                val html = device.executeShellCommand("cat /sdcard/Download/Folio-guide.html")
                val doc = org.jsoup.Jsoup.parse(html)
                assertEquals("Tides & currents", doc.title())
                assertEquals(listOf("Waves"), doc.select("article h2").eachText())
                assertEquals(listOf("海 🌊", "Wind"), doc.select("blockquote").eachText())
                for (word in listOf("private", "#field", "Unrelated", "Sun")) check(word !in html)
                return@runBlocking
            }
            see("#field").click()
            see("1 saved page")
            see("Export").click()
            see("Quotes only (Markdown)").click()
            check(device.wait(Until.hasObject(By.textContains("2 quotes from 1 saved page")), 5000))
            device.waitForIdle()
            device.takeScreenshot(context.cacheDir.resolve("quote-dialog.png"))
            see("Choose file").click()
            see("Folio-quotes.md")
            requireNotNull(device.wait(Until.findObject(By.res("android", "button1")), 5000)).click()
            see("Quotes saved")
            assertEquals("# Folio quotes\n\n## Waves\n\n**Collection** · Ocean\n\n> 海 🌊\n\n> Wind\n",
                device.executeShellCommand("cat /sdcard/Download/Folio-quotes.md"))
        } catch (failure: Throwable) {
            device.takeScreenshot(context.cacheDir.resolve("quote-failure.png"))
            throw failure
        }
    }
}
