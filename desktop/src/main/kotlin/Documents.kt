import folio.*
import io.folio.reader.*
import java.io.*
import java.util.UUID
import kotlinx.coroutines.*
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
    if (kind == "epub") EpubSource.open(this).use(block)
    else LocalZim(this).use { block(DesktopZim(it)) }

internal suspend fun findDocument(file: File, book: Book, query: String): List<Page> {
    val context = currentCoroutineContext()
    val q = documentTerm(query)
    if (q.isEmpty()) return emptyList()
    return when (file.kind) {
        "pdf" ->
            Loader.loadPDF(file).use { pdf ->
                if (!pdf.currentAccessPermission.canExtractContent()) return emptyList()
                // Traverse the page tree once. Keep only one page of extracted text at a time.
                val hits = mutableListOf<Page>()
                val writer = StringWriter()
                val limit = object : IOException() {}
                val strip = object : PDFTextStripper() {
                    override fun processPage(page: PDPage) {
                        context.ensureActive()
                        writer.buffer.setLength(0)
                        super.processPage(page)
                        val i = currentPageNo
                        documentExcerpt(writer.toString(), q)?.let {
                            hits.add(Page(book.id, i.toString(), "Page $i", matchText = it, findPassage = q))
                        }
                        if (hits.size == 30) throw limit
                    }
                }
                try {
                    strip.writeText(pdf, writer)
                } catch (e: IOException) {
                    if (e !== limit) throw e
                }
                hits
            }
        "epub" ->
            EpubSource.open(file).use { epub ->
                buildList {
                    for ((path, title) in epub.chapters) {
                        context.ensureActive()
                        val excerpt = runCatching { epub.chapterExcerpt(path, q) }.getOrNull()
                        if (excerpt != null || title.contains(q, true))
                            add(Page(book.id, path, title, matchText = excerpt.orEmpty(),
                                findPassage = if (excerpt != null) q else ""))
                        if (size >= 30) break
                    }
                }
            }
        else -> LocalZim(file).use { it.search(q) }
    }
}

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
    val temp = File.createTempFile("folio-document-", ".$extension")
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
