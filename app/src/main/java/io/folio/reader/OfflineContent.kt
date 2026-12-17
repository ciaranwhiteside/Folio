package io.folio.reader

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal fun prepareOffline(doc: Document, onShelf: ((String) -> Unit)?): Boolean {
    var changed = false
    for (link in doc.select(".zim_epub a[href]")) {
        link.text("Read EPUB")
        changed = true
    }
    if (doc.selectFirst("#video-items, #books_table") != null) {
        when {
            doc.selectFirst("#video-items") != null &&
                doc.selectFirst("video, #video-items a[href]") == null -> onShelf?.invoke("talks")
            doc.selectFirst("#books_table") != null &&
                doc.selectFirst("#books_table a[href]") == null -> onShelf?.invoke("books")
        }
    }
    for (block in doc.select("pre")) if (
        block.text().isBlank() && block.childrenSize() == 0 && !block.hasAttr("id")
    ) {
        block.remove()
        changed = true
    }
    if (doc.selectFirst("video#ted-video") != null) {
        doc.select("#backtolist").remove()
        val descriptions = doc.select(".description:not(.lang-default)")
        if (descriptions.isNotEmpty()) {
            val group = doc.body().appendElement("details").addClass("folio-languages")
            group.appendElement("summary").text("Other languages")
            for (description in descriptions) {
                val lang =
                    description
                        .classNames()
                        .firstOrNull { it.startsWith("lang-") }
                        ?.removePrefix("lang-") ?: continue
                val title = doc.select(".title").firstOrNull { it.hasClass("lang-$lang") }
                val label =
                    doc.select("track").firstOrNull { it.attr("srclang") == lang }?.attr("label")
                        ?: lang
                val entry = group.appendElement("div").attr("lang", lang).attr("dir", "auto")
                entry.appendElement("p").addClass("folio-credit").text(label)
                if (title != null) entry.appendElement("strong").text(title.text())
                entry.appendChild(description)
            }
        }
        doc.select(".title:not(.lang-default)").remove()
        doc.selectFirst(".title.lang-default")?.tagName("h1")
        doc.selectFirst("#speaker")?.addClass("folio-credit")
        changed = true
    }
    if (doc.selectFirst(".js-post-body, .s-post-summary") != null) {
        doc.body().addClass("folio-qa")
        doc.select(
                ".s-topbar,#left-sidebar,.site-header,.js-vote-up-btn,.js-vote-down-btn,.js-accepted-answer-indicator,.post-menu,.js-post-menu"
            )
            .remove()
        doc.select(".answer").forEachIndexed { i, a ->
            val label = if (a.hasClass("accepted-answer")) "Accepted answer" else "Answer ${i+1}"
            a.prependChild(Element("h3").text(label))
        }
        changed = true
    }
    // A page may depend on a script just to populate src or unhide the reader.
    for (img in doc.select("img[data-src],img[data-original],img[data-lazy-src]")) {
        val src =
            listOf("data-src", "data-original", "data-lazy-src").firstNotNullOfOrNull {
                img.attr(it).trim().takeIf(String::isNotBlank)
            } ?: continue
        if (src.startsWith("//") || ':' in src.substringBefore('/') || '\\' in src) continue
        if (
            img.attr("src").isBlank() ||
                img.attr("src").startsWith("data:") ||
                img.attr("src").contains("placeholder")
        ) {
            img.attr("src", src).removeAttr("hidden")
            changed = true
        }
    }
    for (media in doc.select("video,audio")) {
        media.attr("controls", "").attr("preload", "metadata").removeAttr("autoplay")
        changed = true
    }
    if (doc.selectFirst("base[href]") != null) {
        doc.select("base[href]")
            .filter {
                it.attr("href").startsWith("//") || ':' in it.attr("href").substringBefore('/')
            }
            .forEach {
                it.remove()
                changed = true
            }
    }
    if (doc.selectFirst("script") != null) {
        doc.select("script").remove()
        changed = true
        if (
            doc.body().text().length < 45 &&
                doc.selectFirst("a[href],img,svg,video,audio,pre,math") == null
        )
            onShelf?.invoke("index")
    }
    return changed
}
