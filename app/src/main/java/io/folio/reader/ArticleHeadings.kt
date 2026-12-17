package io.folio.reader

import folio.SectionHeading
import org.jsoup.Jsoup

internal fun articleHeadings(html: String): List<SectionHeading> {
    val anchors = hashSetOf<String>()
    return Jsoup.parse(html).select("h1,h2,h3,h4,h5,h6")
        .asSequence()
        .filterNot { it.closest("nav,aside,footer,[hidden],[aria-hidden=true]") != null }
        .mapNotNull { heading ->
            val label = heading.text().trim()
            if (label.isEmpty()) return@mapNotNull null
            val anchor = heading.id()
                .ifEmpty { heading.selectFirst("[id]")?.id().orEmpty() }
                .ifEmpty {
                    heading.parent()?.takeIf { heading.previousElementSibling() == null }?.id().orEmpty()
                }
            // Fragment navigation always lands on the first occurrence of an ID.
            SectionHeading(label, heading.tagName()[1] - '0', anchor.takeIf(anchors::add).orEmpty())
        }
        .take(10_000)
        .toList()
}
