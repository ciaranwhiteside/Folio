package io.folio.reader

import android.content.res.AssetFileDescriptor
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import folio.Book
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LinkedPdfTest {
    @Test fun searchAndRenderWithoutWritableCache() = runBlocking<Unit> {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("linked", ".pdf", cache)
        val slice = File.createTempFile("bounded", ".bin", cache)
        try {
            val pdf = PdfDocument()
            try {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(400, 600, 1).create())
                page.canvas.drawText("Aurora", 20f, 100f, Paint().apply { textSize = 30f })
                pdf.finishPage(page)
                file.outputStream().use { pdf.writeTo(it) }
            } finally { pdf.close() }
            slice.outputStream().use { out ->
                out.write(ByteArray(128))
                file.inputStream().use { it.copyTo(out) }
                out.write(ByteArray(4096))
            }
            fun source(data: File, offset: Long) = object : LinkedDocumentSource {
                override fun asset() = AssetFileDescriptor(
                    ParcelFileDescriptor.open(data, ParcelFileDescriptor.MODE_READ_ONLY), offset, file.length())
                override fun canonical(path: String) = "document.pdf"
                override fun resource(path: String): Pair<String, ByteArray> = error("Unexpected resource read")
            }
            // A regular file in place of the cache directory makes any staging attempt fail.
            val linked = source(file, 0)
            linked.openPdf("document.pdf", file, StagedContent.READER).use {
                assertEquals(1, it.count)
                assertTrue(it.sections().isEmpty())
                assertEquals(400, it.render(0, 400).width)
            }
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                val book = Book("link-doc-fixture", "Aurora", "Linked · PDF")
                val hit = searchLinkedDocument(file, linked, book, "aurora", null).single()
                assertEquals("1", hit.path)
                assertTrue(hit.matchText.orEmpty().contains("Aurora"))
            }
            source(slice, 128).openPdf("document.pdf", cache, StagedContent.READER).use {
                assertEquals(400, it.render(0, 400).width)
            }
        } finally {
            file.delete()
            slice.delete()
        }
    }
}
