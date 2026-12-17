import folio.*
import io.folio.reader.*
import java.io.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper

internal val File.kind
    get() = extension.lowercase()

private fun File.documentId() = "doc-" + UUID.nameUUIDFromBytes(canonicalPath.encodeToByteArray())

internal fun describeFile(file: File): Book =
    when (file.kind) {
        "pdf" ->
            Loader.loadPDF(file).use { pdf ->
                require(pdf.numberOfPages > 0)
                Book(
                    file.documentId(),
                    pdf.documentInformation.title?.takeIf { it.isNotBlank() }?.take(300)
                        ?: file.nameWithoutExtension,
                    "PDF · ${pdf.numberOfPages} pages · ${file.length().sizeLabel()}",
                )
            }
        "epub" ->
            EpubSource.open(file).use {
                Book(
                    file.documentId(),
                    it.title.ifBlank { file.nameWithoutExtension },
                    "EPUB · ${it.chapters.size} chapters · ${file.length().sizeLabel()}",
                )
            }
        else -> LocalZim(file).use { it.describe() }
    }

internal class DesktopZim(private val zim: LocalZim) : ArticleSource {
    override fun canonical(path: String) = zim.canonical(path)

    override fun resource(path: String) = zim.resource(path)

    override fun titles(start: Int) = zim.titles(start)

    override fun mime(path: String) = zim.mime(path)
}

internal fun <T> File.source(block: (ArticleSource) -> T): T =
    if (kind == "epub") EpubSource.open(this, probeHeadings = false).use(block)
    else LocalZim(this).use { block(DesktopZim(it)) }

internal suspend fun findDocument(
    file: File,
    book: Book,
    query: String,
    early: (suspend (List<Page>) -> Unit)? = null,
    maxHits: Int = DOCUMENT_PREVIEW,
): List<Page> {
    val q = documentTerm(query)
    if (q.isEmpty()) return emptyList()
    return when (file.kind) {
        "pdf" -> {
            val hits = mutableListOf<Page>()
            pdfMatches(file, book, q, maxHits).collect { batch ->
                if (early == null) hits.addAll(batch) else early(batch)
            }
            hits
        }
        "epub" ->
            EpubSource.open(file).use { epub ->
                epub.searchChapters(book.id, q, early, maxHits)
            }
        else -> LocalZim(file).use { it.search(q) }
    }
}

// PDFBox invokes processPage synchronously. Keep the scanner on IO and invoke the
// suspending result callback in the caller's context, even with a slow consumer.
private fun pdfMatches(file: File, book: Book, query: String, maxHits: Int) = channelFlow<List<Page>> {
    require(maxHits > 0)
    val pending = mutableListOf<Page>()
    val scanner = currentCoroutineContext()
    var total = 0
    try {
        Loader.loadPDF(file).use { pdf ->
            if (!pdf.currentAccessPermission.canExtractContent())
                throw SecurityException("PDF text extraction is restricted")
            val writer = StringWriter()
            val limit = object : IOException() {}
            val strip = object : PDFTextStripper() {
                override fun processPage(page: PDPage) {
                    scanner.ensureActive()
                    writer.buffer.setLength(0)
                    super.processPage(page)
                    val i = currentPageNo
                    val excerpt = pdfExcerpt(writer.toString(), query) ?: return
                    pending.add(Page(book.id, i.toString(), "Page $i", matchText = excerpt, findPassage = query))
                    total++
                    // If the consumer is busy, retain hits up to the search limit.
                    if ((total == 1 || pending.size % 8 == 0) && trySend(pending.toList()).isSuccess)
                        pending.clear()
                    if (total == maxHits) throw limit
                }
            }
            try {
                strip.writeText(pdf, writer)
            } catch (e: IOException) {
                if (e !== limit) throw e
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (pending.isNotEmpty()) send(pending.toList())
        close(e)
        return@channelFlow
    }
    if (pending.isNotEmpty()) send(pending.toList())
}.buffer(2).flowOn(Dispatchers.IO)

internal fun pdfPageText(file: File, index: Int): String = readPdfText(file, index).second

internal fun readPdfText(file: File, index: Int): Pair<Int, String> =
    Loader.loadPDF(file).use { pdf ->
        require(index in 0 until pdf.numberOfPages)
        if (!pdf.currentAccessPermission.canExtractContent()) throw SecurityException()
        pdf.numberOfPages to PDFTextStripper().apply {
            startPage = index + 1
            endPage = index + 1
        }.getText(pdf).trim()
    }

internal fun renderPdf(
    file: File,
    index: Int,
    width: Int,
): Pair<Int, java.awt.image.BufferedImage> =
    Loader.loadPDF(file).use { pdf ->
        val i = index.coerceIn(0, pdf.numberOfPages - 1)
        val box = pdf.getPage(i).cropBox
        require(box.width.isFinite() && box.height.isFinite() && box.width > 0 && box.height > 0)
        val scale = minOf(width.coerceIn(320, 3200) / box.width, 4096f / box.height, 6f)
        pdf.numberOfPages to
            PDFRenderer(pdf).apply { isSubsamplingAllowed = true }.renderImage(i, scale)
    }

internal suspend fun extractDocument(file: File, path: String, extension: String): File {
    require(extension in setOf("pdf", "epub") || extension in mediaExtensions.values)
    val context = currentCoroutineContext()
    val temp = desktopReaderSession.create(extension)
    try {
        LocalZim(file).use { z ->
            temp.outputStream().buffered().use { out ->
                z.copyEntry(
                    path,
                    out,
                    minOf(536870912L, (temp.usableSpace - 64000000L).coerceAtLeast(0)),
                ) {
                    context.ensureActive()
                }
            }
        }
        return temp
    } catch (e: Throwable) {
        temp.delete()
        throw e
    }
}
