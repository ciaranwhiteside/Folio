package io.folio.reader

import java.io.SequenceInputStream
import org.jsoup.Jsoup
import folio.hasRowLabels
import org.jsoup.nodes.Element

// Keep standards mode and any UTF-8 BOM. Stream the stylesheet before first paint,
// without copying or decoding the entire archive document.
private val prologue =
    Regex(
        """^\s*(?:<!doctype\s+html\s*>\s*)?(?:<html(?:\s+[^>]*)?>\s*)?(?:<head\s*>)?""",
        RegexOption.IGNORE_CASE,
    )

internal fun styledArticle(bytes: ByteArray, style: String): java.io.InputStream {
    val bom =
        if (
            bytes.size >= 3 &&
                bytes[0] == 0xef.toByte() &&
                bytes[1] == 0xbb.toByte() &&
                bytes[2] == 0xbf.toByte()
        )
            3
        else 0
    val prefix = String(bytes, bom, minOf(bytes.size - bom, 4096), Charsets.ISO_8859_1)
    val start = bom + (prologue.find(prefix)?.value?.length ?: 0)
    return SequenceInputStream(
        SequenceInputStream(bytes.inputStream(0, start), style.byteInputStream()),
        bytes.inputStream(start, bytes.size - start),
    )
}

/** Avoid a second DOM for oversized articles. Keep the original facts accessible without script. */
internal fun readingCopy(
    bytes: ByteArray,
    path: String = "",
    photos: MutableList<ArchivePhoto>? = null,
    onShelf: ((String) -> Unit)? = null,
    archive: ArticleSource? = null,
    references: MutableList<String>? = null,
    onExcerpt: ((String) -> Unit)? = null,
): ByteArray {
    if (bytes.size > 1_500_000) return bytes
    val html = bytes.decodeToString()
    if (
        references == null && photos == null &&
            onExcerpt == null &&
            !html.contains("infobox") &&
            !html.contains("preview-warning") &&
            !html.contains("alt-text-clip")
    )
        return bytes
    return runCatching {
            val doc = Jsoup.parse(html)
            val warnings = doc.select(".preview-warning")
            warnings.remove()
            onExcerpt?.invoke(
                doc.select("p")
                    .firstOrNull {
                        it.text().length > 55 && it.parents().none { p -> p.tagName() == "table" }
                    }
                    ?.clone()
                    ?.apply { select("sup.reference,sup.mw-ref,.mw-editsection").remove() }
                    ?.text()
                    ?.replace(Regex("\\s+"), " ")
                    ?.take(360)
                    .orEmpty()
            )
            val boxes =
                doc.select("table.infobox").filterNot { table ->
                    table.parents().any { it.tagName() == "details" || it.tagName() == "table" }
                }
            var changed = prepareOffline(doc, onShelf)
            for (table in doc.select("table")) {
                if (table.hasRowLabels()) {
                    table.addClass("folio-data")
                    changed = true
                }
            }
            if (references != null) {
                val notes = folio.referenceTexts(doc)
                if (notes.isNotEmpty()) {
                    val indices = mutableMapOf<String, Int>()
                    for (link in doc.select("a[href]")) {
                        val href = link.attr("href")
                        if ('#' !in href) continue
                        val dest = folio.localReference(path, href) ?: continue
                        if (!dest.startsWith("$path#")) continue
                        val id = dest.substringAfter('#')
                        val note = notes[id] ?: continue
                        val index = indices.getOrPut(id) { references.add(note); references.lastIndex }
                        link.attr("href", "https://folio.invalid/.folio/reference/$index")
                        if (link.attr("aria-label").isBlank()) {
                            val label = link.text().trim().removeSurrounding("[", "]").take(48)
                            link.attr("aria-label", if (label.isBlank()) "Read reference" else "Read reference $label")
                        }
                        changed = true
                    }
                }
            }
            if (archive != null && html.contains("<track", true)) addTranscript(doc, path, archive)
            if (archive != null && (html.contains("<video", true) || html.contains("<audio", true)))
                nativePlayers(doc, path, archive)
            if (html.contains("alt-text-clip")) {
                // Some no-picture Wikipedia editions encode empty SVGs at full image size.
                // Fold only placeholder-only figures, retaining captions, anchors and alt text.
                for (figure in doc.select("figure")) {
                    if (
                        figure.closest("details") != null ||
                            figure.selectFirst("video,audio,picture,svg,table") != null
                    )
                        continue
                    val images = figure.select("img")
                    if (
                        images.isEmpty() ||
                            images.any { img ->
                                val src = img.attr("src")
                                !src.startsWith("data:image/svg+xml", true) ||
                                    !src.contains("alt-text-clip") ||
                                    img.hasAttr("srcset")
                            }
                    )
                        continue
                    for (img in images) {
                        val label = img.attr("alt").trim()
                        if (label.isNotBlank() && !figure.text().contains(label))
                            img.before(Element("span").text(label))
                        img.remove()
                    }
                    val group =
                        figure.previousElementSibling()?.takeIf {
                            it.hasClass("folio-captions") && it.tagName() == "details"
                        }
                            ?: Element("details").addClass("folio-captions").apply {
                                appendElement("summary").text("Image captions")
                                figure.before(this)
                            }
                    group.appendChild(figure)
                    changed = true
                }
            }
            if (photos != null && html.contains("<img", true)) {
                val found = collectPhotos(doc, path)
                photos.addAll(found)
                if (found.isNotEmpty()) changed = true
            }
            // Stable anchors also make plain HTML headings navigable in Contents.
            if (onExcerpt != null) {
                val headings = doc.select("h2,h3,h4").take(250)
                for ((i, h) in headings.withIndex()) {
                    if (h.id().isNotBlank() || h.selectFirst("[id]") != null || h.text().isBlank())
                        continue
                    val id = "folio-heading-$i"
                    if (doc.getElementById(id) == null) {
                        h.attr("id", id)
                        changed = true
                    }
                }
            }
            if (!changed && boxes.isEmpty() && warnings.isEmpty()) return bytes
            // A page may include a separate name or transliteration infobox.
            for ((index, table) in boxes.withIndex()) {
                val facts = Element("details").addClass("folio-facts")
                facts
                    .appendElement("summary")
                    .text(
                        if (index == 0) "Quick facts"
                        else
                            table.selectFirst("caption,th")?.text()?.take(64)?.takeIf {
                                it.isNotBlank()
                            } ?: "More facts"
                    )
                table.before(facts)
                facts.appendChild(table)
            }
            doc.outputSettings().prettyPrint(false)
            doc.outerHtml().encodeToByteArray()
        }
        .getOrDefault(bytes)
}
