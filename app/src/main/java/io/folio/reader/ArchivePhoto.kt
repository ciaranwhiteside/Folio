package io.folio.reader

import java.net.URI
import org.jsoup.nodes.Element

internal data class ArchivePhoto(val path: String, val caption: String)

internal fun collectPhotos(doc: Element, path: String): List<ArchivePhoto> {
    val base = URI("https", "folio.invalid", "/" + path, null)
    val images = linkedMapOf<String, ArchivePhoto>()
    val indices = hashMapOf<String, Int>()
    var lead: Element? = null
    for (img in doc.select("img[src]")) {
        if (images.size >= 512) break
        val src = img.attr("src")
        if (
            src.length !in 1..2048 ||
                src.startsWith("data:", true) ||
                src.startsWith("//") ||
                src.contains('\\')
        )
            continue
        val width = img.attr("width").removeSuffix("px").toIntOrNull()
        val height = img.attr("height").removeSuffix("px").toIntOrNull()
        if ((width != null && width < 96) || (height != null && height < 64)) continue
        val figure = img.closest("figure,.thumb,.gallerybox")
        if (width == null && figure == null && img.closest(".infobox") == null) continue
        val url =
            runCatching { base.resolve(src.replace(" ", "%20")).normalize() }.getOrNull()
                ?: continue
        if (url.scheme != "https" || url.authority != "folio.invalid") continue
        val local = url.path.removePrefix("/")
        if (
            local.split('/').any { it == ".." || it == "." } ||
                local.contains('\\') ||
                local.contains('\u0000') ||
                local.substringAfterLast('.').lowercase() !in
                    setOf("jpg", "png", "jpeg", "webp", "gif", "avif")
        )
            continue
        val caption =
            figure
                ?.selectFirst("figcaption,.thumbcaption,.gallerytext")
                ?.text()
                .orEmpty()
                .ifBlank {
                    img.closest(".ib-settlement-cols-cell,.infobox-image,.ib-settlement-image")
                        ?.selectFirst(
                            ".infobox-caption,.ib-settlement-caption,.ib-settlement-cols-caption"
                        )
                        ?.text()
                        .orEmpty()
                }
                .ifBlank {
                    img.parent()
                        ?.nextElementSibling()
                        ?.takeIf { it.className().contains("caption") }
                        ?.text()
                        .orEmpty()
                }
                .ifBlank { img.attr("alt") }
                .take(700)
        if (images.isEmpty() && img.closest("table.infobox") != null && (width ?: 240) >= 180)
            lead = img
        val index = indices.getOrPut(local) {
            images[local] = ArchivePhoto(local, caption)
            images.size - 1
        }
        figure?.addClass("folio-plate")
        if (img.closest("a,button,picture") == null && !img.hasAttr("usemap")) {
            val link =
                Element("a")
                    .addClass("folio-photo")
                    .attr("href", "https://folio.invalid/.folio/photo/$index")
                    .attr("aria-label", "Enlarge image ${index+1} " + caption.take(100))
            img.before(link)
            link.appendChild(img)
        }
    }
    lead?.let { img ->
        val hero =
            Element("a")
                .addClass("folio-lead")
                .attr("href", "https://folio.invalid/.folio/photo/0")
                .attr("aria-label", "Open gallery, ${images.size} images")
        hero.appendElement("img").attr("src", img.attr("src")).attr("alt", img.attr("alt"))
        hero
            .appendElement("span")
            .text(if (images.size == 1) "View image" else "${images.size} images")
        doc.selectFirst("h1")?.after(hero)
    }
    return images.values.toList()
}
