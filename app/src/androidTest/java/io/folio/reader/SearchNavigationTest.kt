package io.folio.reader

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test

class SearchNavigationTest {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val context = run.targetContext
    private val device = UiDevice.getInstance(run)

    private fun find(selector: BySelector) =
        requireNotNull(device.wait(Until.findObject(selector), 8000)) {
            device.takeScreenshot(context.cacheDir.resolve("search-error.png"))
            "Missing $selector"
        }

    @Test fun returnToDeepResult() {
        val book = Book("atlas", "River atlas", "")
        val offsets = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val platform = object : Platform by (context.applicationContext as FolioApp).store {
            override val archives = MutableStateFlow(listOf(book))
            override fun read(key: String): String? = null
            override fun write(key: String, value: String) {}
            @Composable override fun SearchCoverage(book: Book) {}
            @Composable override fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit) {
                Text("Reading ${page.title}")
            }
            override suspend fun searchInStages(book: Book, query: String,
                early: suspend (List<Page>) -> Unit) = listOf(Page(book.id, "river", "River"))
            override suspend fun searchArchive(book: Book, query: String,
                early: suspend (List<Page>) -> Unit) = List(961) { entry(it) }
            override suspend fun fullTextPage(book: Book, query: String, offset: Int): List<Page> {
                offsets.add(offset)
                return List(minOf(121, 1050 - offset)) { entry(offset + it) }
            }
            private fun entry(i: Int) = Page(book.id, "$i", "Basin $i", matchText = "River systems and habitats")
        }
        val activity = run.startActivitySync(Intent(context, WorkspaceActivity::class.java).putExtra("tab", 2)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as WorkspaceActivity
        try {
            run.runOnMainSync {
                activity.setContent {
                    Folio(platform, initial = Destination(book = book, search = true),
                        backHandler = { enabled, back -> androidx.activity.compose.BackHandler(enabled, back) })
                }
            }
            find(By.clazz("android.widget.EditText")).text = "River"
            device.waitForIdle()
            find(By.text("Search deeper in this archive")).click()
            find(By.text("Browse all full-text matches")).click()
            for (i in 1..9) {
                find(By.text("Full text · Page $i"))
                if (i < 9) find(By.desc("Next").enabled(true)).click()
            }
            device.waitForIdle()
            find(By.text("Matches 961–1,050"))
            device.takeScreenshot(context.cacheDir.resolve("search-page.png"))
            val x = device.displayWidth / 2
            repeat(3) {
                device.swipe(x, device.displayHeight * 4 / 5, x, device.displayHeight / 3, 45)
                device.waitForIdle()
            }
            device.takeScreenshot(context.cacheDir.resolve("search-scroll.png"))
            val target = device.findObjects(By.textStartsWith("Basin ")).first {
                it.visibleCenter.y in device.displayHeight / 3..device.displayHeight * 4 / 5
            }
            val title = target.text
            val y = target.visibleCenter.y
            target.click()
            find(By.text("Reading $title"))
            device.pressBack()
            find(By.text(title))
            device.waitForIdle()
            val restored = find(By.text(title)).visibleCenter.y
            check(kotlin.math.abs(restored - y) <= 2) { "$title moved from $y to $restored" }
            check(offsets.toList() == (0..8).map { it * TEXT_PAGE_SIZE })
        } finally {
            run.runOnMainSync { activity.finish() }
        }
    }
}
