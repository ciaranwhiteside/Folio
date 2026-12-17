package io.folio.reader

import java.net.URI
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal fun transcriptLines(vtt: String): List<String> {
    if (!vtt.removePrefix("\uFEFF").startsWith("WEBVTT")) return emptyList()
    val result = mutableListOf<String>()
    val line = StringBuilder()
    var active = false
    for (s in vtt.lineSequence().take(25000)) {
        if (s.isBlank()) active = false
        else if ("-->" in s) active = true
        else if (active) {
            if (line.isNotEmpty()) line.append(' ')
            line.append(
                org.jsoup.parser.Parser.unescapeEntities(
                        s.replace(Regex("<[^>]{0,120}>"), ""),
                        false,
                    )
                    .trim()
            )
            if (
                line.length > 380 ||
                    line.length >= 180 && line.lastOrNull() in listOf('.', '!', '?')
            ) {
                result.add(line.toString())
                line.clear()
            }
        }
    }
    if (line.isNotBlank()) result.add(line.toString())
    return result
}

internal fun nativePlayers(doc: Document, path: String, archive: ArticleSource) {
    for (media in doc.select("video,audio").take(12)) {
        val key =
            (listOf(media.attr("src")) + media.select("source[src]").map { it.attr("src") })
                .mapNotNull { assetPath(path, it) }
                .firstOrNull { archive.playable(it) } ?: continue
        val href = URI("https", "folio.invalid", "/.folio/play/" + key, null).toASCIIString()
        val link = Element("a").addClass("folio-player").attr("href", href)
        if (media.attr("poster").isNotBlank())
            link.appendElement("img").attr("src", media.attr("poster")).attr("alt", "")
        link
            .appendElement("span")
            .text(if (media.tagName() == "video") "Play video" else "Play audio")
        media.replaceWith(link)
    }
}

internal fun addTranscript(doc: Document, path: String, archive: ArticleSource) {
    val track =
        doc.selectFirst("video track[src][default],audio track[src][default]")
            ?: doc.selectFirst("video track[src],audio track[src]")
            ?: return
    val key = assetPath(path, track.attr("src")) ?: return
    if (!key.endsWith(".vtt", true)) return
    val bytes = runCatching { archive.resource(key).second }.getOrNull() ?: return
    if (bytes.size > 512000) return
    val lines = transcriptLines(bytes.decodeToString())
    if (lines.isEmpty()) return
    val section = doc.body().appendElement("section").addClass("folio-transcript")
    section.appendElement("h2").text("Transcript")
    if (track.attr("label").isNotBlank())
        section.appendElement("div").addClass("folio-credit").text(track.attr("label"))
    lines.forEach { section.appendElement("p").text(it) }
}
