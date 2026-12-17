package io.folio.reader

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import folio.*
import kotlinx.coroutines.runBlocking
import org.junit.*

class SourceReaderTest {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val context = run.targetContext
    private val device = UiDevice.getInstance(run)
    private val store = (context.applicationContext as FolioApp).store

    private fun see(label: String) =
        requireNotNull(device.wait(Until.findObject(By.textContains(label)), 10000)) {
            "Missing $label"
        }

    private fun shot(label: String) {
        device.waitForIdle()
        device.takeScreenshot(java.io.File(context.cacheDir, "$label.png"))
    }

    @Test
    fun linkedSourceTitlesAndMedia() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sources") == "yes")
        for ((name, count) in
            mapOf(
                "talk" to 6,
                "book" to 4,
                "qa" to 1385,
                "dev" to 252,
                "travel" to 280,
                "wiki" to 17008,
            )) {
            val source = DocumentSource {
                LocalZim(java.io.File(context.filesDir, "archives/${name}13.zim"))
            }
            val (total, rows) = source.titles(0)
            Assert.assertEquals(name, count, total)
            Assert.assertEquals(minOf(48, total), rows.size)
            Assert.assertTrue(source.resource(source.canonical("")).first.startsWith("text/html"))
            if (name == "talk")
                source.openStreamSource().use { zim ->
                    val (type, size) = requireNotNull(zim.media("videos/139080/video.webm"))
                    Assert.assertEquals("video/webm", type)
                    Assert.assertTrue(size > 1024)
                    zim.mediaStream(0, 4).use {
                        Assert.assertArrayEquals(byteArrayOf(26, 69, -33, -93), it.readBytes())
                    }
                }
        }
    }

    @Test
    fun realSources() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sources") == "yes")
        runBlocking { store.ready.await() }
        fun visit(id: String, path: String, needle: String) {
            val b = store.archives.value.first { it.id == id + "13" }
            context.startActivity(
                Intent(context, WorkspaceActivity::class.java)
                    .putExtra("book", b.id)
                    .putExtra("title", b.title)
                    .putExtra("page", listOf(Page(b.id, path, b.title)).encode())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            try {
                see(needle)
            } finally {
                shot(id)
            }
        }
        visit("dev", "", "HyperText Markup Language")
        requireNotNull(device.wait(Until.findObject(By.desc("Browse collection")), 4000)).click()
        see("Next").click()
        see("Index 49")
        shot("browse")
        requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 4000))
            .text = "comment"
        see("matches")
        shot("lookup")
        visit("qa", "questions/1/how-do-you-moderate-the-moderators", "moderate the moderators")
        visit("travel", "", "विकियात्रा")
        visit("wiki", "Glacier", "Glacier")
        visit("book", "", "Libahunt")
        see("Libahunt").click()
        try {
            see("Kitzberg")
        } finally {
            shot("novel")
        }
        visit("talk", "", "How art transforms")
        see("How art transforms").click()
        try {
            see("Contents").click()
            see("Top of page").click()
            see("Lily")
        } finally {
            shot("video")
            device.dumpWindowHierarchy(java.io.File(context.cacheDir, "video.xml"))
        }
        see("Play video").click()
        val advances =
            device.wait(
                Until.hasObject(By.text(java.util.regex.Pattern.compile("0:0[1-9] / 13:15"))),
                10000,
            )
        shot("playing")
        requireNotNull(device.findObject(By.desc("Forward 10 seconds"))).click()
        requireNotNull(device.wait(Until.findObject(By.textStartsWith("0:1")), 4000))
        device.findObject(By.desc("Close player")).click()
        see("Contents").click()
        see("Transcript").click()
        shot("transcript")
        Assert.assertTrue("Video clock did not advance", advances)
    }
}
