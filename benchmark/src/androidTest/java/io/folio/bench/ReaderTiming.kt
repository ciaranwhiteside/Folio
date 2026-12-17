package io.folio.bench

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock.*
import android.util.Log
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Test

/** External driver. Both apps are unmodified, independently installed release-optimized APKs. */
class ReaderTiming {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val auto = inst.uiAutomation
    private val args = InstrumentationRegistry.getArguments()
    private val output = inst.targetContext.filesDir

    private fun shell(s: String) =
        ParcelFileDescriptor.AutoCloseInputStream(auto.executeShellCommand(s))
            .bufferedReader()
            .use { it.readText() }

    private fun Node.bounds() = Rect().apply { getBoundsInScreen(this) }

    private fun Node.find(test: (Node) -> Boolean): Node? {
        if (isVisibleToUser && test(this)) return this
        for (i in 0 until childCount) getChild(i)?.find(test)?.let {
            return it
        }
        return null
    }

    private fun until(label: String, test: (Node) -> Boolean): Node {
        val start = elapsedRealtime()
        while (elapsedRealtime() - start < 6500) {
            auto.rootInActiveWindow?.find(test)?.let {
                return it
            }
            sleep(12)
        }
        error("Timed out looking for $label")
    }

    private fun tap(node: Node) {
        val r = node.bounds()
        val t = uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e =
                MotionEvent.obtain(t, uptimeMillis(), action, r.exactCenterX(), r.exactCenterY(), 0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            check(auto.injectInputEvent(e, true))
            e.recycle()
        }
    }

    private fun label(s: String) =
        until(s) { it.text?.toString() == s || it.contentDescription?.toString() == s }

    private fun screenshot() = requireNotNull(auto.takeScreenshot())

    private fun save(b: Bitmap, name: String) {
        File(output, name + ".png").outputStream().use {
            b.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    // Match the title and first part of the article against the final viewport.
    // Ignore status, toolbars, IME and scrolling indicators.
    private fun fingerprint(b: Bitmap): IntArray {
        val region =
            Bitmap.createBitmap(
                b,
                b.width / 20,
                b.height * 15 / 100,
                b.width * 9 / 10,
                b.height * 32 / 100,
            )
        val sample = Bitmap.createScaledBitmap(region, 160, 120, true)
        val pixels = IntArray(160 * 120)
        sample.getPixels(pixels, 0, 160, 0, 0, 160, 120)
        region.recycle()
        sample.recycle()
        return pixels
    }

    private fun trial(folio: Boolean, word: String, index: Int) {
        val name = if (folio) "Folio" else "Kiwix"
        val launcher =
            if (folio) "io.folio.reader/.MainActivity"
            else "org.kiwix.kiwixmobile.standalone/org.kiwix.kiwixmobile.main.KiwixMainActivity"
        shell(
            "am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $launcher"
        )
        sleep(650)
        if (folio) {
            val collection = "Search this collection"
            if (auto.rootInActiveWindow?.find { it.text?.toString() == collection } == null) {
                tap(label("Best of Wikipedia"))
                sleep(600)
            }
            tap(label(collection))
        } else tap(label("Search"))
        val input = until("query field") { it.isEditable }
        sleep(550)
        val text =
            Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, word) }
        check(
            auto.rootInActiveWindow?.find {
                !it.isEditable &&
                    it.text?.toString()?.equals(word, true) == true &&
                    it.bounds().top > 300
            } == null
        ) {
            "Target already visible: $word"
        }
        val start = elapsedRealtime()
        check(input.performAction(Node.ACTION_SET_TEXT, text))
        val exact =
            runCatching {
                    until(word) {
                        !it.isEditable &&
                            it.text?.toString()?.let { s ->
                                s.equals(word, true) || s.equals("$word, $word", true)
                            } == true &&
                            it.bounds().top > 300
                    }
                }
                .getOrNull()
        if (exact == null) {
            Log.i("FolioTiming", "$index,$name,$word,MISS,MISS,0")
            save(screenshot(), "$name-$index-MISS")
            if (folio) tap(label("Back"))
            else {
                shell("input keyevent KEYCODE_BACK")
                sleep(400)
                if (auto.rootInActiveWindow?.find { it.isEditable } != null)
                    shell("input keyevent KEYCODE_BACK")
            }
            sleep(600)
            return
        }
        val resultTime = elapsedRealtime() - start
        sleep(550)
        val result =
            until(word) {
                !it.isEditable &&
                    it.text?.toString()?.let { s ->
                        s.equals(word, true) || s.equals("$word, $word", true)
                    } == true &&
                    it.bounds().top > 300
            }
        val samples = mutableListOf<Pair<Long, IntArray>>()
        val tapTime = elapsedRealtime()
        tap(result)
        while (elapsedRealtime() - tapTime < 1850) {
            val b = screenshot()
            val at = elapsedRealtime() - tapTime
            samples.add(at to fingerprint(b))
            b.recycle()
            sleep(12)
        }
        val last = screenshot()
        val expected = fingerprint(last)
        save(last, "$name-$index-$word")
        last.recycle()
        check(
            auto.rootInActiveWindow?.find {
                it.className?.toString()?.endsWith("WebView") == true
            } != null
        ) {
            "No reader for $word"
        }
        val different =
            samples.indexOfLast { (_, pixels) ->
                pixels.indices.count { k -> pixels[k] != expected[k] } > pixels.size / 100
            }
        val settled = samples.getOrNull(different + 1)?.first ?: error("Unsettled viewport $word")
        Log.i("FolioTiming", "$index,$name,$word,$resultTime,$settled,${samples.size}")
        if (folio) {
            tap(label("Back"))
            sleep(400)
            tap(label("Back"))
            sleep(450)
        }
    }

    @Test
    fun compare() {
        val words =
            args
                .getString(
                    "words",
                    "Vienna,Berlin,Tokyo,Dublin,Madrid,Sydney,Toronto,Chicago,Moscow,Beijing,Lisbon,Bangkok,Montreal",
                )
                .split(",")
        for ((i, word) in words.withIndex()) {
            for (folio in listOf(i % 2 == 0, i % 2 != 0)) {
                try {
                    trial(folio, word, i)
                } catch (t: Throwable) {
                    save(screenshot(), "failed")
                    throw t
                }
            }
        }
    }
}
