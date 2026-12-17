import folio.PdfSection
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem

// Follow local destinations only. Never execute PDF actions or open external files.
internal class PdfBrowser(private val file: File) {
    private val gate = Mutex()
    private var document: PDDocument? = null
    private var closed = false

    // PDFBox documents are not thread-safe. Serialize visible thumbnails and
    // outline reads and close only after the last in-flight render returns.
    private suspend fun <T> read(block: suspend (PDDocument) -> T) = withContext(Dispatchers.IO) {
        gate.withLock {
            check(!closed)
            val doc = document ?: Loader.loadPDF(file).also { document = it }
            block(doc)
        }
    }

    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        gate.withLock {
            closed = true
            document?.close()
            document = null
        }
    }

    suspend fun thumbnail(index: Int) = read { pdf ->
        val box = pdf.getPage(index).cropBox
        require(box.width.isFinite() && box.height.isFinite() && box.width > 0 && box.height > 0)
        val scale = minOf(320f / box.width, 420f / box.height, 6f)
        org.apache.pdfbox.rendering.PDFRenderer(pdf).apply { isSubsamplingAllowed = true }
            .renderImage(index, scale)
    }

    suspend fun sections(): List<PdfSection> = read { doc ->
        val root = doc.documentCatalog.documentOutline?.firstChild ?: return@read emptyList()
        val pages = doc.pages.mapIndexed { index, page -> page.cosObject to index }.toMap()
        val seen = hashSetOf<org.apache.pdfbox.cos.COSDictionary>()
        val pending = ArrayDeque<Pair<PDOutlineItem, Int>>()
        pending.add(root to 0)
        buildList {
            while (pending.isNotEmpty() && seen.size < 10000) {
                currentCoroutineContext().ensureActive()
                val (node, depth) = pending.removeLast()
                if (!seen.add(node.cosObject)) continue
                val page = runCatching { node.findDestinationPage(doc)?.cosObject?.let(pages::get) }.getOrNull()
                val title = node.title?.trim()?.take(300)
                if (page != null && !title.isNullOrBlank()) add(PdfSection(title, page, depth))
                node.nextSibling?.let { pending.add(it to depth) }
                if (depth < 32) node.firstChild?.let { pending.add(it to depth + 1) }
            }
        }
    }
}
